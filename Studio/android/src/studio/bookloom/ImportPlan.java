package studio.bookloom;

import android.text.*;
import android.util.Xml;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import org.json.*;
import org.xmlpull.v1.XmlPullParser;

/** Explicit local text dialects. No macro execution, external entities or manuscript rewriting. */
public final class ImportPlan {
  public static final String[] FORMATS = {
    "Auto / Markdown fallback",
    "Plain text",
    "Markdown",
    "HTML",
    "XML manuscript",
    "JSON manuscript",
    "LaTeX subset",
    "Custom markers"
  };
  public static final String[] SCOPES = {
    "Auto structure", "Continuous flow", "Pages / explicit breaks", "Chapters"
  };

  public static JSONObject defaults() {
    return Model.object(
        "format",
        FORMATS[0],
        "scope",
        SCOPES[0],
        "chapterOpen",
        "[",
        "chapterClose",
        "]",
        "subOpen",
        "{",
        "subClose",
        "}",
        "pageMarker",
        "<!-- pagebreak -->",
        "minimumPages",
        0,
        "targetPages",
        0);
  }

  public static String detect(String text) { return detect(text, defaults()); }

  public static String detect(String text, JSONObject options) {
    String s = text.trim();
    if (s.startsWith("{") || s.startsWith("["))
      try {
        Object v = new JSONTokener(s).nextValue();
        if (v instanceof JSONArray
            || v instanceof JSONObject
                && (((JSONObject) v).has("chapters")
                    || ((JSONObject) v).has("pages")
                    || ((JSONObject) v).has("sections"))) return FORMATS[5];
      } catch (Exception ignored) {
      }
    if (s.startsWith("<?xml") || s.matches("(?is)^<(book|manuscript)[ >].*")) return FORMATS[4];
    if (s.matches("(?is).*<(html|body|h1|p)(\\s|>).*")) return FORMATS[3];
    if (Pattern.compile("\\\\(?:chapter|section)\\*?\\{").matcher(s).find()) return FORMATS[6];
    for(String[] pair:new String[][]{{"chapterOpen","chapterClose"},{"subOpen","subClose"}}){
      String open=options.optString(pair[0]),close=options.optString(pair[1]);
      if(!open.isEmpty()&&!close.isEmpty()&&Pattern.compile("(?m)^[ \t]*"+Pattern.quote(open)+"[^\n]+?"+Pattern.quote(close)+"[ \t]*$").matcher(text).find())return FORMATS[7];
    }
    return FORMATS[2];
  }

  public static Manuscript.Document parse(byte[] bytes, String filename, JSONObject options)
      throws Exception {
    if (filename.toLowerCase(Locale.ROOT).endsWith(".docx"))
      return Manuscript.parse(bytes, filename);
    String text = Manuscript.decode(bytes), format = options.optString("format", FORMATS[0]);
    if (format.equals(FORMATS[0])) format = detect(text, options);
    if (format.equals(FORMATS[5])) return json(text,options);
    String marker = options.optString("pageMarker", "<!-- pagebreak -->");
    if (!marker.isEmpty()) text = text.replace(marker, format.equals(FORMATS[4])?"<pagebreak/>":"\f");
    if (format.equals(FORMATS[3]))
      text =
          text.replaceAll(
              "(?i)<(?:hr|div)[^>]*(?:class=[\"']pagebreak[\"']|style=[\"'][^\"']*page-break-before[^\"']*[\"'])[^>]*>",
              "\f");

    if (format.equals(FORMATS[4])) return xml(text);
    if (format.equals(FORMATS[6])) {
      text = text.replaceAll("\\\\(?:newpage|pagebreak|clearpage)\\b(?:\\[[0-9]\\])?", "\f");
      text =
          text.replaceAll("(?m)\\\\chapter\\*?\\{([^{}]*)\\}", "# $1")
              .replaceAll("(?m)\\\\section\\*?\\{([^{}]*)\\}", "## $1")
              .replaceAll("(?m)\\\\subsection\\*?\\{([^{}]*)\\}", "### $1");
      text =
          text.replaceAll("\\\\textbf\\{([^{}]*)\\}", "**$1**")
              .replaceAll("\\\\(?:emph|textit)\\{([^{}]*)\\}", "*$1*");
      format = FORMATS[2];
    }
    if (format.equals(FORMATS[7])) {
      text =
          markers(
              text,
              options.optString("chapterOpen", "["),
              options.optString("chapterClose", "]"),
              "# ");
      text =
          markers(
              text, options.optString("subOpen", "{"), options.optString("subClose", "}"), "## ");
      format = FORMATS[2];
    }
    if(format.equals(FORMATS[3]))return html(text);
    Manuscript.Document doc =
        Manuscript.parse(
            text.getBytes(StandardCharsets.UTF_8),
            format.equals(FORMATS[3])
                ? "source.html"
                : format.equals(FORMATS[1]) ? "source.txt" : "source.md");
    return format.equals(FORMATS[2]) ? headings(doc) : doc;
  }

  static Manuscript.Document html(String text)throws Exception {
    StringBuilder out=new StringBuilder();JSONArray runs=new JSONArray();
    String[] pieces=text.split("\f",-1);
    for(int i=0;i<pieces.length;i++){
      Manuscript.Document part=Manuscript.parse(pieces[i].getBytes(StandardCharsets.UTF_8),"source.html");
      RichText.append(runs,RichText.shifted(part.rich,out.length()));out.append(part.text);
      if(i+1<pieces.length)out.append('\f');
    }
    return new Manuscript.Document(out.toString(),runs);
  }

  static String markers(String text, String open, String close, String prefix) {
    if (open.isEmpty() || close.isEmpty())
      throw new IllegalArgumentException("Heading markers must not be empty.");
    return text.replaceAll(
        "(?m)^[ \\t]*" + Pattern.quote(open) + "([^\\n]+?)" + Pattern.quote(close) + "[ \\t]*$",
        prefix + "$1");
  }

  static Manuscript.Document headings(Manuscript.Document doc) {
    StringBuilder out = new StringBuilder();
    JSONArray rich = new JSONArray();
    Matcher m = Pattern.compile("(?m)^(#{1,6})[ \\t]+([^\\n]*)").matcher(doc.text);
    int offset = 0;
    while (m.find()) {
      int before = out.length();
      out.append(doc.text.substring(offset, m.start()));
      RichText.append(rich, RichText.shifted(RichText.slice(doc.rich, offset, m.start()), before));
      int from = out.length();
      out.append(m.group(2));
      RichText.append(rich, RichText.shifted(RichText.slice(doc.rich, m.start(2), m.end(2)), from));
      rich.put(
          Model.object(
              "start",
              from,
              "end",
              out.length(),
              "type",
              "role",
              "value",
              m.group(1).length() == 1 ? "h1" : "h2"));
      offset = m.end();
    }
    int before = out.length();
    out.append(doc.text.substring(offset));
    RichText.append(
        rich, RichText.shifted(RichText.slice(doc.rich, offset, doc.text.length()), before));
    return new Manuscript.Document(out.toString(), rich);
  }

  static Manuscript.Document json(String text, JSONObject options) throws Exception {
    Object v = new JSONTokener(text).nextValue();
    JSONArray items = v instanceof JSONArray ? (JSONArray) v : null;
    boolean pageEntries=false,chapterEntries=false;
    if (v instanceof JSONObject) {
      JSONObject o = (JSONObject) v;
      for (String k : new String[] {"chapters", "pages", "sections"})
        if (o.has(k)) {
          items = o.getJSONArray(k);
          pageEntries=k.equals("pages");chapterEntries=k.equals("chapters");
          break;
        }
    }
    if (items == null)
      throw new IOException(
          "JSON manuscript needs chapters, pages or sections array with title/text entries.");
    StringBuilder s = new StringBuilder();
    JSONArray rich = new JSONArray();
    for (int i = 0; i < items.length(); i++) {
      JSONObject p = items.getJSONObject(i);
      if (!p.has("text")) throw new IOException("Each JSON entry needs a text string.");
      String title = p.optString("title");
      if(title.isEmpty()&&chapterEntries)title="Chapter "+(i+1);
      if (!title.isEmpty()) {
        int at = s.length();
        s.append(title);
        rich.put(
            Model.object(
                "start",
                at,
                "end",
                s.length(),
                "type",
                "role",
                "value",
                pageEntries || p.optInt("level", 1) > 1 ? "h2" : "h1"));
        s.append('\n');
      }
      String body=p.getString("text"),marker=options.optString("pageMarker");
      if(!marker.isEmpty())body=body.replace(marker,"\f");
      s.append(body);
      if (p.optBoolean("pageBreak") || pageEntries && i+1<items.length()) s.append('\f');
      else s.append("\n\n");
    }
    return new Manuscript.Document(s.toString(), rich,pageEntries?"pages":chapterEntries?"chapters":"");
  }

  static Manuscript.Document xml(String text) throws Exception {
    if (text.toUpperCase(Locale.ROOT).contains("<!DOCTYPE")
        || text.toUpperCase(Locale.ROOT).contains("<!ENTITY"))
      throw new IOException("XML DTDs and entities are not supported.");
    XmlPullParser p = Xml.newPullParser();
    p.setInput(new StringReader(text));
    StringBuilder out = new StringBuilder();
    JSONArray runs = new JSONArray();
    int hs = -1;
    String role = "";
    for (int event = p.getEventType(); event != XmlPullParser.END_DOCUMENT; event = p.next()) {
      String name = p.getName();
      if (event == XmlPullParser.START_TAG) {
        if ("pagebreak".equals(name)) out.append('\f');
        if (Arrays.asList("chapter", "section", "subchapter").contains(name)) {
          String title = p.getAttributeValue(null, "title");
          if (title != null) {
            int at = out.length();
            out.append(title);
            runs.put(
                Model.object(
                    "start",
                    at,
                    "end",
                    out.length(),
                    "type",
                    "role",
                    "value",
                    name.equals("chapter") ? "h1" : "h2"));
            out.append('\n');
          }
        }
        if ("h1".equals(name) || "h2".equals(name)) {
          hs = out.length();
          role = name;
        }
      }
      if (event == XmlPullParser.TEXT) out.append(p.getText());
      if (event == XmlPullParser.END_TAG) {
        if (("h1".equals(name) || "h2".equals(name)) && hs >= 0) {
          runs.put(Model.object("start", hs, "end", out.length(), "type", "role", "value", role));
          hs = -1;
        }
        if (Arrays.asList("p", "chapter", "section", "subchapter", "h1", "h2").contains(name))
          out.append('\n');
      }
    }
    return new Manuscript.Document(out.toString(), runs);
  }

  public static JSONArray blocks(Manuscript.Document doc, JSONObject o) {
    String scope = o.optString("scope", SCOPES[0]);
    if(scope.equals(SCOPES[0])&&doc.structure.equals("pages"))scope=SCOPES[2];
    if(scope.equals(SCOPES[0])&&doc.structure.equals("chapters"))scope=SCOPES[3];
    JSONArray
        parts =
            scope.equals(SCOPES[1]) || scope.equals(SCOPES[2])
                ? Manuscript.sections(doc, false)
                : Manuscript.sections(doc, true),
        out = new JSONArray();
    boolean chapters =
        scope.equals(SCOPES[3])
            || scope.equals(SCOPES[0]) && (parts.length() > 1 || hasHeading(doc));
    for (int i = 0; i < parts.length(); i++) {
      JSONObject part = parts.optJSONObject(i);
      String text = part.optString("text");
      int from = 0, n = 0;
      do {
        int end = text.indexOf('\f', from);
        if (end < 0) end = text.length();
        out.put(
            Model.object(
                "title",
                n == 0 ? part.optString("title") : "Story page",
                "text",
                text.substring(from, end),
                "rich",
                RichText.slice(part.optJSONArray("rich"), from, end),
                "hardBreak",
                n > 0 || scope.equals(SCOPES[2]),
                "chapter",
                chapters && n == 0 && !(i == 0 && part.optString("title").equals("Opening"))));
        n++;
        from = end + 1;
      } while (from <= text.length());
    }
    if (out.length() > 3000)
      throw new IllegalArgumentException("Import exceeds 3000 source blocks.");
    return out;
  }

  static boolean hasHeading(Manuscript.Document d) {
    for (int i = 0; i < d.rich.length(); i++) {
      JSONObject r = d.rich.optJSONObject(i);
      if (r.optString("type").equals("role") && r.optString("value").equals("h1")) return true;
    }
    return Pattern.compile("(?im)^chapter\\s+\\S+").matcher(d.text).find();
  }

  public static JSONObject install(
      JSONObject book,
      JSONArray blocks,
      JSONObject o,
      JSONObject config,
      JSONObject current,
      boolean replace) {
    Publication.validate(config);
    for(int i=0;i<blocks.length();i++)if(blocks.optJSONObject(i).optBoolean("hardBreak"))Model.put(config,"chapterPlacement","New page");
    if(blocks.length()==0)throw new IllegalArgumentException("The manuscript has no importable blocks.");
    JSONObject defaultFonts=config.optJSONObject("defaultFonts");
    JSONObject fontStore=LayoutModel.studio(book).optJSONObject("fonts");
    if(defaultFonts!=null){Iterator<String> ids=defaultFonts.keys();while(ids.hasNext()){
      String id=ids.next();if(fontStore.has(id)&&!fontStore.opt(id).toString().equals(defaultFonts.opt(id).toString()))throw new IllegalArgumentException("Saved font conflicts with a book font. Choose the current book layout or another font.");
    }}
    int target=o.optInt("targetPages",0);
    if(target<0||target>3000)throw new IllegalArgumentException("Requested pages must be 0–3000.");
    int minimum = o.optInt("minimumPages", 0);
    if (minimum < 0 || minimum > 3000)
      throw new IllegalArgumentException("Minimum pages must be 0–3000.");
    JSONArray old = book.optJSONArray("pages"), next = new JSONArray();
    int at = BookStructure.insertAt(book, current);
    JSONObject selected = null;
    JSONObject starter = BookStructure.find(book, "chapter-title");
    boolean reuseStarter =
        starter != null
            && starter.optBoolean("autoChapterLabel")
            && blocks.length() > 0
            && blocks.optJSONObject(0).optBoolean("chapter");
    if (reuseStarter)
      for (int i = 0; i < old.length(); i++) {
        JSONObject x = old.optJSONObject(i);
        if (x.optString("role").equals("story") && !x.optString("text").isEmpty())
          reuseStarter = false;
      }
    boolean replaced = false;
    if (replace && current != null && current.optBoolean("locked"))
      throw new IllegalArgumentException("Unlock this story source before replacing it.");
    if (replace
        && (current == null
            || BookStructure.automatic(current)
            || !current.optString("role").equals("story")))
      throw new IllegalArgumentException(
          "Replace requires an editable story source. Choose append for title/generated pages.");
    if (replace && (blocks.length() != 1 || blocks.optJSONObject(0).optBoolean("chapter")))
      throw new IllegalArgumentException(
          "Replacing a page requires one continuous block. Use append for chapters or explicit page breaks.");
    if (replace) {
      current.optJSONArray("versions").put(RichText.version(current, "Before reflow import"));
      JSONObject block = blocks.optJSONObject(0);
      Model.put(current, "text", block.optString("text"));
      Model.put(current, "rich", block.optJSONArray("rich"));
      Model.put(current, "minimumPages", minimum);
      Model.put(current, "targetPages", target);
      selected = current;
      replaced = true;
    }
    if (!replaced) {
      for (int i = 0; i <= old.length(); i++) {
        if (i == at) {
          for (int j = 0; j < blocks.length(); j++) {
            JSONObject b = blocks.optJSONObject(j);
            if (b.optBoolean("chapter")) {
              JSONObject opener =
                  j == 0 && reuseStarter
                      ? starter
                      : BookStructure.page(
                          b.optString("title"), "chapter-title", BookStructure.BODY);
              Model.put(opener, "text", b.optString("title"));
              Model.put(opener, "autoChapterLabel", false);
              if (opener != starter) next.put(opener);
            }
            JSONObject page = BookStructure.page("Story page", "story", BookStructure.BODY);
            Model.put(page, "text", b.optString("text"));
            Model.put(page, "rich", b.optJSONArray("rich"));
            Model.put(
                page, "versions", new JSONArray().put(RichText.version(page, "Reflow import")));
            if (blocks.length() == 1){Model.put(page, "minimumPages", minimum);Model.put(page,"targetPages",target);}
            next.put(page);
            if (selected == null) selected = page;
          }
        }
        if (i < old.length()) next.put(old.optJSONObject(i));
      }
      Model.put(book, "pages", next);
    }
    if(defaultFonts!=null){Iterator<String> ids=defaultFonts.keys();while(ids.hasNext()){String id=ids.next();Model.put(fontStore,id,defaultFonts.opt(id));}config.remove("defaultFonts");}
    Model.put(config, "autoFlow", true);
    Model.put(book, "publication", config);
    Model.put(book, "lastImportSettings", LayoutModel.copy(o));
    BookStructure.normalize(book);
    return selected;
  }
}
