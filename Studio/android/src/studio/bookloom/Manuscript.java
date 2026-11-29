package studio.bookloom;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.*;
import android.text.style.*;
import android.util.Xml;
import android.widget.*;
import java.io.*;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;
import org.json.*;
import org.xmlpull.v1.XmlPullParser;

public final class Manuscript {

  public static final class Document {
    public final String text;
    public final JSONArray rich;
    public final String structure;

    Document(String text, JSONArray rich) { this(text,rich,""); }

    Document(String text,JSONArray rich,String structure){
      this.text=text;this.rich=rich;this.structure=structure;
    }
  }

  public static Document parse(byte[] bytes, String name) throws Exception {
    String lower = name.toLowerCase(Locale.ROOT);
    if (lower.endsWith(".docx")) return docx(bytes);
    if (lower.contains(".")
        && !lower.matches(".*\\.(txt|text|md|markdown|html|htm|xml|json|tex|latex)$"))
      throw new IOException("Choose a TXT, Markdown, HTML or DOCX manuscript file.");
    String text = decode(bytes);
    if (lower.endsWith(".html") || lower.endsWith(".htm")) {
      // Preserve heading semantics from tags; font-size heuristics confuse h2 with h1.
      String html=text.replaceAll("(?i)<h([1-6])(?:\\s[^>]*)?>","<p><bookloom-h$1>")
          .replaceAll("(?i)</h([1-6])\\s*>","</bookloom-h$1></p>");
      java.util.Map<String,java.util.ArrayDeque<Integer>> starts=new java.util.HashMap<>();
      SpannableStringBuilder styled=new SpannableStringBuilder(Html.fromHtml(html,Html.FROM_HTML_MODE_LEGACY,null,
        (opening,tag,output,reader)->{
          if(!tag.matches("bookloom-h[1-6]"))return;
          java.util.ArrayDeque<Integer> stack=starts.get(tag);
          if(stack==null){stack=new java.util.ArrayDeque<>();starts.put(tag,stack);}
          if(opening)stack.push(output.length());
          else if(!stack.isEmpty()){int from=stack.pop();if(output.length()>from)output.setSpan(new RichText.Role(tag.equals("bookloom-h1")?"h1":"h2"),from,output.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
        }));
      return new Document(styled.toString(), RichText.runs(styled));
    }
    if (lower.endsWith(".md") || lower.endsWith(".markdown")) {
      SpannableStringBuilder value = new SpannableStringBuilder(text);
      markdown(value, "\\*\\*(.+?)\\*\\*|__(.+?)__", new StyleSpan(Typeface.BOLD));
      markdown(
          value,
          "(?<!\\*)\\*([^*\\n]+)\\*(?!\\*)|(?<!_)_([^_\\n]+)_(?!_)",
          new StyleSpan(Typeface.ITALIC));
      markdown(value, "~~(.+?)~~", new StrikethroughSpan());
      return new Document(value.toString(), RichText.runs(value));
    }
    if (lower.matches(".*\\.(xml|json|tex|latex)$"))
      return ImportPlan.parse(bytes, name, ImportPlan.defaults());
    return new Document(text, new JSONArray());
  }

  static String decode(byte[] bytes) throws IOException {
    Charset charset = StandardCharsets.UTF_8;
    int start = 0;
    if (bytes.length >= 2 && bytes[0] == (byte) 0xff && bytes[1] == (byte) 0xfe) {
      charset = StandardCharsets.UTF_16LE;
      start = 2;
    } else if (bytes.length >= 2 && bytes[0] == (byte) 0xfe && bytes[1] == (byte) 0xff) {
      charset = StandardCharsets.UTF_16BE;
      start = 2;
    }
    try {
      String text =
          charset
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPORT)
              .onUnmappableCharacter(CodingErrorAction.REPORT)
              .decode(java.nio.ByteBuffer.wrap(bytes, start, bytes.length - start))
              .toString();
      if (text.startsWith("\ufeff")) text = text.substring(1);
      return text.replace("\r\n", "\n");
    } catch (CharacterCodingException e) {
      throw new IOException(
          "Save this manuscript as UTF-8, or UTF-16 with a byte-order marker, then import it again.");
    }
  }

  static void markdown(SpannableStringBuilder value, String pattern, Object prototype) {
    Pattern p = Pattern.compile(pattern);
    int from = 0;
    while (from < value.length()) {
      Matcher m = p.matcher(value);
      if (!m.find(from)) break;
      String inner = m.group(1) != null ? m.group(1) : m.group(2);
      int start = m.start(), end = m.end();
      value.replace(start, end, inner);
      Object span =
          prototype instanceof StyleSpan
              ? new StyleSpan(((StyleSpan) prototype).getStyle())
              : new StrikethroughSpan();
      value.setSpan(span, start, start + inner.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      from = start + inner.length();
    }
  }

  static String attr(XmlPullParser p, String name) {
    for (int i = 0; i < p.getAttributeCount(); i++)
      if (name.equals(p.getAttributeName(i))) return p.getAttributeValue(i);
    return "";
  }

  static Document docx(byte[] bytes) throws Exception {
    byte[] xml = null;
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
      ZipEntry e;
      while ((e = zip.getNextEntry()) != null) {
        if (e.getName().equals("word/document.xml")) {
          ByteArrayOutputStream out = new ByteArrayOutputStream();
          byte[] b = new byte[8192];
          int n;
          while ((n = zip.read(b)) != -1) {
            if (out.size() + n > 20 * 1024 * 1024)
              throw new IOException("DOCX text exceeds 20 MB.");
            out.write(b, 0, n);
          }
          xml = out.toByteArray();
          break;
        }
      }
    }
    if (xml == null) throw new IOException("This is not a readable DOCX manuscript.");
    XmlPullParser p = Xml.newPullParser();
    p.setInput(new ByteArrayInputStream(xml), "UTF-8");
    StringBuilder text = new StringBuilder();
    JSONArray rich = new JSONArray();
    int run = 0, paragraph = 0;
    boolean bold = false, italic = false, underline = false;
    String heading = "", color = "";
    double pt = 0;
    for (int event = p.getEventType(); event != XmlPullParser.END_DOCUMENT; event = p.next()) {
      String tag = p.getName();
      if (event == XmlPullParser.START_TAG) {
        if ("p".equals(tag)) {
          paragraph = text.length();
          heading = "";
        }
        if ("pStyle".equals(tag)) {
          String style = attr(p, "val").toLowerCase(Locale.ROOT);
          if (style.equals("heading1") || style.equals("title")) heading = "h1";
          if (style.equals("heading2")) heading = "h2";
        }
        if ("r".equals(tag)) {
          run = text.length();
          bold = false;
          italic = false;
          underline = false;
          color = "";
          pt = 0;
        }
        if ("b".equals(tag)) bold = !attr(p, "val").equals("0");
        if ("i".equals(tag)) italic = !attr(p, "val").equals("0");
        if ("u".equals(tag)) underline = !attr(p, "val").equals("none");
        if ("color".equals(tag)) {
          String v = attr(p, "val");
          if (v.matches("[0-9A-Fa-f]{6}")) color = "#" + v;
        }
        if ("sz".equals(tag))
          try {
            pt = Double.parseDouble(attr(p, "val")) / 2;
          } catch (Exception ignored) {
          }
        if ("t".equals(tag)) text.append(p.nextText());
        if ("tab".equals(tag)) text.append('\t');
        if ("br".equals(tag) || "cr".equals(tag)) text.append('\n');
      }
      if (event == XmlPullParser.END_TAG) {
        if ("r".equals(tag)) {
          int end = text.length();
          if (bold) add(rich, run, end, "bold", "");
          if (italic) add(rich, run, end, "italic", "");
          if (underline) add(rich, run, end, "underline", "");
          if (!color.isEmpty()) add(rich, run, end, "color", color);
          if (pt >= 4 && pt <= 300) add(rich, run, end, "size", pt);
        }
        if ("p".equals(tag)) {
          if (!heading.isEmpty()) add(rich, paragraph, text.length(), "role", heading);
          text.append("\n\n");
        }
      }
    }
    return new Document(text.toString(), rich);
  }

  static void add(JSONArray a, int start, int end, String type, Object value) {
    if (end > start) a.put(Model.object("start", start, "end", end, "type", type, "value", value));
  }

  public static JSONArray sections(Document document, boolean detect) {
    JSONArray sections = new JSONArray();
    if (!detect) {
      sections.put(
          Model.object("title", "Manuscript", "text", document.text, "rich", document.rich));
      return sections;
    }
    ArrayList<int[]> heads = new ArrayList<>();
    ArrayList<String> titles = new ArrayList<>();
    Pattern pattern =
        Pattern.compile(
            "(?im)^(?:#{1,3}[ \\t]+[^\\n]+|(?:chapter|part|book)[ \\t]+(?:[0-9IVXLCDM]+|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty)\\b[^\\n]*)$");
    Matcher m = pattern.matcher(document.text);
    while (m.find()) {
      heads.add(new int[] {m.start(), m.end()});
      titles.add(m.group().replaceFirst("^#{1,3}\\s+", ""));
    }
    for (int i = 0; i < document.rich.length(); i++) {
      JSONObject r = document.rich.optJSONObject(i);
      if ("role".equals(r.optString("type")) && "h1".equals(r.optString("value"))) {
        int start = r.optInt("start"), end = r.optInt("end");
        boolean duplicate = false;
        for (int[] h : heads) if (Math.abs(h[0] - start) < 2) duplicate = true;
        if (!duplicate && start >= 0 && end <= document.text.length()) {
          heads.add(new int[] {start, end});
          titles.add(document.text.substring(start, end));
        }
      }
    }
    ArrayList<Integer> order = new ArrayList<>();
    for (int i = 0; i < heads.size(); i++) order.add(i);
    order.sort((a, b) -> Integer.compare(heads.get(a)[0], heads.get(b)[0]));
    if (order.isEmpty()) {
      sections.put(
          Model.object("title", "Manuscript", "text", document.text, "rich", document.rich));
      return sections;
    }
    int first = heads.get(order.get(0))[0];
    if (!document.text.substring(0, first).trim().isEmpty())
      sections.put(
          Model.object(
              "title",
              "Opening",
              "text",
              document.text.substring(0, first),
              "rich",
              RichText.slice(document.rich, 0, first)));
    for (int j = 0; j < order.size(); j++) {
      int i = order.get(j),
          start = heads.get(i)[1],
          end = j + 1 < order.size() ? heads.get(order.get(j + 1))[0] : document.text.length();
      if (start < document.text.length() && document.text.charAt(start) == '\n') start++;
      sections.put(
          Model.object(
              "title",
              titles.get(i),
              "text",
              document.text.substring(start, end),
              "rich",
              RichText.slice(document.rich, start, end)));
    }
    return sections;
  }

  public static void read(MainActivity a, Uri uri) {
    String name = "Manuscript.txt";
    try (Cursor cursor =
        a.getContentResolver()
            .query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
      if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
    } catch (Exception ignored) {
    }
    String filename = name;
    new Thread(
            () -> {
              try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (InputStream in = a.getContentResolver().openInputStream(uri)) {
                  if (in == null) throw new IOException("File unavailable.");
                  byte[] buffer = new byte[8192];
                  int n;
                  while ((n = in.read(buffer)) != -1) {
                    if (out.size() + n > 30 * 1024 * 1024)
                      throw new IOException("Manuscript import is limited to 30 MB.");
                    out.write(buffer, 0, n);
                  }
                }
                Document doc = parse(out.toByteArray(), filename);
                a.handler.post(
                    () -> {
                      if (!a.isDestroyed()) wizard(a, doc, filename);
                    });
              } catch (Exception | OutOfMemoryError e) {
                a.handler.post(
                    () -> {
                      if (!a.isDestroyed()) a.msg("Import failed: " + e.getMessage());
                    });
              }
            },
            "manuscript-import")
        .start();
  }

  public static void wizard(MainActivity a, Document doc, String filename) {
    LinearLayout f = a.col();
    f.setPadding(a.dp(18), a.dp(8), a.dp(18), a.dp(16));
    EditText title = a.field("Book title", filename.replaceFirst("\\.[^.]+$", ""), false),
        author = a.field("Author (optional)", "", false);
    a.add(f, title);
    a.add(f, author);
    String defaultName = a.prefs.contains("publicationDefault") ? Publication.NAMES[5] : "Novel";
    Spinner template = a.spinner(Publication.NAMES, defaultName);
    a.add(f, a.text("Initial layout template", 13, a.muted));
    a.add(f, template);
    CheckBox detect = new CheckBox(a);
    detect.setText("Detect chapter / part / Heading 1 breaks");
    detect.setChecked(true);
    detect.setTextColor(a.ink);
    a.add(f, detect);
    CheckBox layout = new CheckBox(a);
    layout.setText("Create initial visual layout automatically");
    layout.setChecked(a.prefs.getBoolean("importLayout", true));
    layout.setTextColor(a.ink);
    a.add(f, layout);
    CheckBox sync = new CheckBox(a);
    sync.setText("Keep that layout in sync quietly after edits");
    sync.setTextColor(a.ink);
    sync.setChecked(false);
    a.add(f, sync);
    a.add(
        f,
        a.button(
            "Preview detected sections",
            () -> {
              JSONArray parts = sections(doc, detect.isChecked());
              StringBuilder s = new StringBuilder(parts.length() + " section(s)\n\n");
              for (int i = 0; i < Math.min(parts.length(), 30); i++)
                s.append(parts.optJSONObject(i).optString("title")).append('\n');
              a.dialog()
                  .setTitle("Import structure")
                  .setMessage(s.toString())
                  .setPositiveButton("Close", null)
                  .show();
            }));
    a.add(
        f,
        a.text(
            "TXT, Markdown, HTML and DOCX text are supported. DOCX imports text, paragraphs and common inline formatting, not embedded art, footnotes or Word page geometry. Unusual chapter labels can be adjusted in Outline after import. The app stays in Basic mode; initial visual pages are available in Advanced.",
            14,
            a.muted));
    ScrollView sc = new ScrollView(a);
    sc.addView(f);
    AlertDialog dialog =
        a.dialog()
            .setTitle("Import & arrange manuscript")
            .setView(sc)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Import", null)
            .create();
    dialog.setOnShowListener(
        v ->
            dialog
                .getButton(-1)
                .setOnClickListener(
                    vv -> {
                      String bookTitle = title.getText().toString().trim();
                      if (bookTitle.isEmpty()) {
                        title.setError("Add a book title");
                        return;
                      }
                      try {
                        JSONObject c;
                        if (template.getSelectedItemPosition() == 5)
                          c =
                              new JSONObject(
                                  a.prefs.getString(
                                      "publicationDefault",
                                      Publication.preset("Novel").toString()));
                        else c = Publication.preset(template.getSelectedItem().toString());
                        Model.put(c, "enabled", sync.isChecked());
                        Model.put(c, "overrides", new JSONObject());
                        Publication.validate(c);
                        JSONObject b = Model.book(bookTitle, author.getText().toString());
                        JSONArray parts = sections(doc, detect.isChecked());
                        for (int i = 0; i < parts.length(); i++) {
                          JSONObject part = parts.optJSONObject(i),
                              p = Model.page(part.optString("title"), "Chapter", "Manuscript");
                          Model.put(p, "text", part.optString("text"));
                          Model.put(p, "rich", part.optJSONArray("rich"));
                          Model.put(
                              p,
                              "versions",
                              new JSONArray().put(RichText.version(p, "Imported manuscript")));
                          b.optJSONArray("pages").put(p);
                        }
                        JSONObject defaultFonts = c.optJSONObject("defaultFonts");
                        if (defaultFonts != null) {
                          Model.put(LayoutModel.studio(b), "fonts", defaultFonts);
                          c.remove("defaultFonts");
                        }
                        Model.put(b, "publication", c);
                        if (c.optString("template").equals("Novel")
                            || c.optString("template").equals(Publication.NAMES[0]))
                          BookStructure.initialize(b, false);
                        a.books.put(b);
                        a.book = b;
                        a.page = null;
                        Model.put(
                            LayoutModel.studio(b),
                            "settings",
                            LayoutModel.copy(c.optJSONObject("print")));
                        a.prefs.edit().putBoolean("importLayout", layout.isChecked()).apply();
                        a.persist();
                        dialog.dismiss();
                        a.tab = "Outline";
                        a.showBook();
                        if (layout.isChecked()) a.flow.request(true);
                      } catch (Exception e) {
                        a.msg("Could not apply arrangement: " + e.getMessage());
                      }
                    }));
    dialog.show();
  }
}
