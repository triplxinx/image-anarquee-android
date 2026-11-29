package studio.bookloom;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Book-local import wizard entered from reflow. Candidate settings apply only on import. */
public final class ReflowImport {
  public static final int REQUEST = 7112;

  public static void menu(MainActivity a) {
    a.flush();
    JSONObject o = ImportPlan.defaults();
    try { JSONObject saved=new JSONObject(a.prefs.getString("importDefaults","{}"));if(saved.optJSONObject("options")!=null)o=saved.optJSONObject("options"); }catch(Exception ignored){}
    setup(a,LayoutModel.copy(o),candidate(a));
  }

  static JSONObject candidate(MainActivity a){
    JSONObject current=LayoutModel.copy(Publication.config(a.book));
    if(a.advancedMode)try{JSONObject saved=new JSONObject(a.prefs.getString("importDefaults","{}"));if(saved.optJSONObject("publication")!=null)return LayoutModel.copy(saved.optJSONObject("publication"));}catch(Exception ignored){}
    return current;
  }

  static JSONObject portableCandidate(MainActivity a,JSONObject candidate){
    JSONObject result=LayoutModel.copy(candidate),fonts=LayoutModel.copy(LayoutModel.studio(a.book).optJSONObject("fonts"));
    JSONObject bundled=result.optJSONObject("defaultFonts");
    if(bundled!=null){Iterator<String> ids=bundled.keys();while(ids.hasNext()){String id=ids.next();Model.put(fonts,id,bundled.opt(id));}}
    Model.put(result,"defaultFonts",fonts);return result;
  }

  static EditText field(MainActivity a, LinearLayout f, String label, String value) {
    a.add(f,a.text(label,14,a.ink));
    EditText e = a.field(label, value, false);
    a.add(f, e);
    return e;
  }

  static AlertDialog form(MainActivity a, String title, LinearLayout f) {
    ScrollView s = new ScrollView(a);
    s.addView(f);
    return a.dialog().setTitle(title).setView(s).setNegativeButton("Close", null).create();
  }

  public static void setup(MainActivity a, JSONObject o, JSONObject c) {
    setup(a,o,c,null,null,null);
  }

  static void replaceCandidate(JSONObject target, JSONObject source){
    ArrayList<String> keys=new ArrayList<>();Iterator<String> it=target.keys();while(it.hasNext())keys.add(it.next());
    for(String k:keys)target.remove(k);it=source.keys();while(it.hasNext()){String k=it.next();Model.put(target,k,source.opt(k));}
  }

  static void setup(MainActivity a, JSONObject o, JSONObject c, byte[] retained, String filename, JSONObject selected) {
    LinearLayout f = a.col();
    f.setPadding(a.dp(18), a.dp(10), a.dp(18), a.dp(18));
    a.add(
        f,
        a.text(
            "Basic starts with this book’s current layout; Advanced can use your saved import defaults. Preview before applying. Overflow creates more pages without cutting text.",
            14,
            a.muted));
    Spinner format = a.spinner(ImportPlan.FORMATS, o.optString("format", ImportPlan.FORMATS[0])),
        scope = a.spinner(ImportPlan.SCOPES, o.optString("scope", ImportPlan.SCOPES[0]));
    a.add(f, a.text("Structure format", 14, a.ink));
    a.add(f, format);
    a.add(f, a.text("Import as", 14, a.ink));
    a.add(f, scope);
    EditText target =
        field(
            a,
            f,
            "Requested flowing pages (0 = automatic)",
            "" + o.optInt("targetPages"));
    CheckBox replace = new CheckBox(a);
    replace.setText("Replace selected story text (saves a version); otherwise append");
    replace.setTextColor(a.ink);
    replace.setChecked(o.optBoolean("replace"));
    a.add(f, replace);
    Runnable collect =
        () -> {
          Model.put(o, "format", format.getSelectedItem().toString());
          Model.put(o, "scope", scope.getSelectedItem().toString());
          int n = Integer.parseInt(target.getText().toString());
          if (n < 0 || n > 3000) throw new IllegalArgumentException("Requested pages must be 0–3000");
          Model.put(o, "targetPages", n);
          Model.put(o, "minimumPages", 0);
          Model.put(o, "replace", replace.isChecked());
        };
    a.add(f,a.text("A page target distributes one continuous source across that many text pages when it fits. Small frames, typography and character limits can require more pages. Separate chapter/page blocks use their natural count. No text is cut to meet a count.",14,a.muted));
    LinearLayout inputActions=a.col();a.add(f,inputActions);
    a.add(f,a.button("Choose layout template",()->template(a,c)));
    a.add(f, a.button("Advanced structure and custom markers", () -> structure(a, o)));
    a.add(f, a.button("Page dimensions, bleed and text area", () -> geometry(a, c)));
    a.add(f, a.button("Typesetting, spacing and font details", () -> typography(a, c)));
    a.add(
        f,
        a.button(
            "Save as default import setup",
            () -> {
              try {
                collect.run();
                Publication.validate(c);
                JSONObject saved =
                    Model.object(
                        "options", LayoutModel.copy(o), "publication", portableCandidate(a,c));
                a.prefs.edit().putString("importDefaults", saved.toString()).apply();
                a.msg(
                    "Import defaults saved. Basic imports continue to inherit their current book geometry.");
              } catch (Exception e) {
                a.msg(e.getMessage());
              }
            }));
    a.add(
        f,
        a.button(
            "Reset candidate to this book’s current layout",
            () -> {
              try {
                JSONObject source = LayoutModel.copy(Publication.config(a.book));
                Iterator<String> keys = c.keys();
                ArrayList<String> all = new ArrayList<>();
                while (keys.hasNext()) all.add(keys.next());
                for (String k : all) c.remove(k);
                keys = source.keys();
                while (keys.hasNext()) {
                  String k = keys.next();
                  Model.put(c, k, source.opt(k));
                }
                a.msg("Current book layout selected.");
              } catch (Exception e) {
                a.msg(e.getMessage());
              }
            }));
    AlertDialog dialog = form(a, "Import text into reflow", f);
    if(retained!=null)a.add(inputActions,a.button("Preview selected manuscript again",()->{
      try{collect.run();Publication.validate(c);preview(a,retained,filename,o,c,a.book,selected);}catch(Exception e){a.msg(e.getMessage());}
    }));
    a.add(
        inputActions,
        a.button(
            "Paste text / manuscript",
            () -> {
              try {
                collect.run();
                Publication.validate(c);
                paste(a, o, c);
                dialog.dismiss();
              } catch (Exception e) {
                a.msg(e.getMessage());
              }
            }));
    a.add(
        inputActions,
        a.button(
            "Choose manuscript file",
            () -> {
              try {
                collect.run();
                Publication.validate(c);
                Model.put(
                    a.book,
                    "pendingReflowImport",
                    Model.object(
                        "options",
                        LayoutModel.copy(o),
                        "publication",
                        LayoutModel.copy(c),
                        "pageId",
                        a.page == null ? "" : a.page.optString("id")));
                a.persist();
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.setType("*/*");
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                a.startActivityForResult(intent, REQUEST);
                dialog.dismiss();
              } catch (Exception e) {
                a.msg(e.getMessage());
              }
            }));
    dialog.show();
  }

  static void template(MainActivity a,JSONObject candidate){
    String[] names={"Current book layout","Children’s book","Novel","Magazine","Newsprint","Newsletter","My saved arrangement"};
    a.dialog().setTitle("Import layout template").setItems(names,(d,n)->{
      try{
        JSONObject source=n==0?LayoutModel.copy(Publication.config(a.book)):n==6?new JSONObject(a.prefs.getString("publicationDefault",Publication.preset("Novel").toString())):Publication.preset(names[n]);
        Publication.validate(source);replaceCandidate(candidate,source);a.msg("Candidate template selected. Applied only when you import.");
      }catch(Exception e){a.msg(e.getMessage());}
    }).setNegativeButton("Cancel",null).show();
  }

  static void structure(MainActivity a, JSONObject o) {
    LinearLayout f = a.col();
    f.setPadding(a.dp(16), 0, a.dp(16), 0);
    String[] keys = {"chapterOpen", "chapterClose", "subOpen", "subClose", "pageMarker"},
        labels =
            {
              "Chapter opening delimiter",
              "Chapter closing delimiter",
              "Subchapter opening delimiter",
              "Subchapter closing delimiter",
              "Explicit page-break marker"
            };
    EditText[] fields = new EditText[keys.length];
    for (int i = 0; i < keys.length; i++) fields[i] = field(a, f, labels[i], o.optString(keys[i]));
    a.add(
        f,
        a.text(
            "Markers match a whole heading line: [Chapter title] and {Subchapter title}. Markdown # is chapter, ## and deeper are subheadings. XML uses chapter/section title attributes, h1/h2, p and pagebreak. JSON uses chapters/pages/sections arrays of {title,text,level,pageBreak}. LaTeX supports chapter/section/subsection, newpage/pagebreak and simple textbf/emph; it does not execute TeX or macros.",
            14,
            a.muted));
    AlertDialog d = form(a, "Structure rules", f);
    a.add(
        f,
        a.button(
            "Use these markers",
            () -> {
              for (int i = 0; i < keys.length; i++)
                if (fields[i].getText().length() == 0) {
                  a.msg("Markers cannot be empty.");
                  return;
                }
              for (int i = 0; i < keys.length; i++)
                Model.put(o, keys[i], fields[i].getText().toString());
              d.dismiss();
            }));
    d.show();
  }

  static void geometry(MainActivity a, JSONObject c) {
    LinearLayout f = a.col();
    f.setPadding(a.dp(16), 0, a.dp(16), 0);
    JSONObject print = c.optJSONObject("print");
    String[] keys = {"trimW", "trimH", "bleed", "margin", "columns", "gap", "reserve"},
        labels =
            {
              "Book trim width (mm)",
              "Book trim height (mm)",
              "Page bleed on each side (mm)",
              "Text margin (mm)",
              "Columns (1–6)",
              "Column gap (mm)",
              "Reserved artwork height (mm)"
            };
    EditText[] fields = new EditText[keys.length];
    for (int i = 0; i < keys.length; i++)
      fields[i] =
          field(a, f, labels[i], "" + (i < 3 ? print.optDouble(keys[i]) : c.optDouble(keys[i])));
    a.add(
        f,
        a.text(
            "Applying dimensions clears custom frames and per-page overrides in the imported arrangement so old boxes cannot lie outside new trim. Existing visual revisions remain recoverable.",
            14,
            a.muted));
    AlertDialog d = form(a, "Import geometry", f);
    a.add(
        f,
        a.button(
            "Use geometry",
            () -> {
              try {
                JSONObject trial = LayoutModel.copy(c), p = LayoutModel.copy(print);
                for (int i = 0; i < keys.length; i++) {
                  double v = Double.parseDouble(fields[i].getText().toString());
                  Model.put(i < 3 ? p : trial, keys[i], v);
                }
                Model.put(trial, "print", p);
                trial.remove("customFrames");
                Model.put(trial, "overrides", new JSONObject());
                Publication.validate(trial);
                for (int i = 0; i < keys.length; i++)
                  Model.put(
                      i < 3 ? print : c,
                      keys[i],
                      Double.parseDouble(fields[i].getText().toString()));
                c.remove("customFrames");
                Model.put(c, "overrides", new JSONObject());
                d.dismiss();
              } catch (Exception e) {
                a.msg(e.getMessage());
              }
            }));
    d.show();
  }

  static void typography(MainActivity a, JSONObject c) {
    LinearLayout f = a.col();
    f.setPadding(a.dp(16), 0, a.dp(16), 0);
    String[] keys = {
      "pt",
      "lineHeight",
      "letterSpacing",
      "wordSpacePt",
      "lineExtraPt",
      "paragraphSpacePt",
      "firstIndentMm",
      "tabSpaces",
      "textScaleX",
      "textSkewX",
      "maxCharsPerPage",
      "paragraphCharTarget",
      "paragraphWordTarget",
      "fontFeatures",
      "fontVariations",
      "language",
      "chapterPt",
      "headerY",
      "chapterY",
      "footerBottom",
      "header",
      "footer"
    };
    String[] labels = {
      "Point size",
      "Line-height multiplier",
      "Letter spacing (em)",
      "Extra word spacing (pt)",
      "Extra line/newline spacing (pt)",
      "Paragraph-ending space (pt)",
      "First-line paragraph indent (mm)",
      "Tab stop width (space units)",
      "Font width scale (0.5–2)",
      "Font skew (-1 to 1)",
      "Maximum code points per physical story page (0 = natural)",
      "Paragraph character target (advisory; 0 = off)",
      "Paragraph word target (advisory; 0 = off)",
      "OpenType features, e.g. 'liga' 1, 'kern' 1",
      "Variable-font axes, e.g. 'wght' 500",
      "Language tag, e.g. en-US",
      "Chapter heading point size",
      "Header offset from top (mm)",
      "Chapter heading offset from top (mm)",
      "Footer offset from bottom (mm)",
      "Running header text ({book}, {chapter}, {page})",
      "Footer text ({page})"
    };
    EditText[] fields = new EditText[keys.length];
    for (int i = 0; i < keys.length; i++) {
      String k = keys[i];
      String value =
          c.has(k)
              ? c.optString(k)
              : k.equals("textScaleX") ? "1" : k.equals("tabSpaces") ? "4" : i >= 13 ? "" : "0";
      fields[i] = field(a, f, labels[i], value);
    }
    ArrayList<String> fonts = new ArrayList<>(Arrays.asList("serif", "sans-serif", "monospace"));
    Iterator<String> it = LayoutModel.studio(a.book).optJSONObject("fonts").keys();
    while (it.hasNext()) fonts.add(it.next());
    JSONObject bundled=c.optJSONObject("defaultFonts");
    if(bundled!=null){it=bundled.keys();while(it.hasNext()){String id=it.next();if(!fonts.contains(id))fonts.add(id);}}
    Spinner font = a.spinner(fonts.toArray(new String[0]), c.optString("font", "serif"));
    a.add(f, a.text("Body font (import custom fonts in Advanced first)", 14, a.ink));
    a.add(f, font);
    Spinner align =
        a.spinner(
            new String[] {"left", "center", "right", "justify"}, c.optString("align", "left"));
    a.add(f, align);
    CheckBox hyph = new CheckBox(a);
    hyph.setText("Language-aware hyphenation");
    hyph.setChecked(c.optBoolean("hyphenate"));
    hyph.setTextColor(a.ink);
    a.add(f, hyph);
    a.add(
        f,
        a.text(
            "Targets report long paragraphs without rewriting or deleting words. Font axes/features take effect only when supported by the chosen font. Spacing belongs to publication layout, not the editable source text.",
            14,
            a.muted));
    AlertDialog d = form(a, "Import typesetting", f);
    a.add(
        f,
        a.button(
            "Use typesetting",
            () -> {
              try {
                JSONObject trial = LayoutModel.copy(c);
                for (int i = 0; i < keys.length; i++)
                  Model.put(
                      trial,
                      keys[i],
                      (i >= 13 && i <= 15 || i >= 20)
                          ? fields[i].getText().toString()
                          : Double.parseDouble(fields[i].getText().toString()));
                Model.put(trial, "font", font.getSelectedItem().toString());
                Model.put(trial, "align", align.getSelectedItem().toString());
                Model.put(trial, "hyphenate", hyph.isChecked());
                Publication.validate(trial);
                for (String k : keys) Model.put(c, k, trial.opt(k));
                Model.put(c, "font", trial.optString("font"));
                Model.put(c, "align", trial.optString("align"));
                Model.put(c, "hyphenate", hyph.isChecked());
                d.dismiss();
              } catch (Exception e) {
                a.msg(e.getMessage());
              }
            }));
    d.show();
  }

  static void paste(MainActivity a, JSONObject o, JSONObject c) {
    EditText e = a.field("Paste manuscript text", "", true);
    a.dialog()
        .setTitle("Paste into reflow")
        .setView(e)
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Preview",
            (d, w) ->
                preview(
                    a,
                    e.getText().toString().getBytes(StandardCharsets.UTF_8),
                    "Pasted.txt",
                    o,
                    c,
                    a.book,
                    a.page))
        .show();
  }

  public static void read(MainActivity a, Uri uri) {
    JSONObject b = a.book, pending = b == null ? null : b.optJSONObject("pendingReflowImport");
    if (pending == null) {
      a.msg("Import setup expired; reopen Layout & reflow import.");
      return;
    }
    String id = pending.optString("pageId");
    JSONObject current = null;
    for (int i = 0; i < b.optJSONArray("pages").length(); i++)
      if (id.equals(b.optJSONArray("pages").optJSONObject(i).optString("id")))
        current = b.optJSONArray("pages").optJSONObject(i);
    JSONObject selected = current;
    new Thread(
            () -> {
              try {
                String name = "Manuscript.txt";
                try (Cursor cursor =
                    a.getContentResolver()
                        .query(
                            uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                  if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (InputStream in = a.getContentResolver().openInputStream(uri)) {
                  if (in == null) throw new IOException("Cannot open manuscript.");
                  byte[] buf = new byte[8192];
                  int n;
                  while ((n = in.read(buf)) != -1) {
                    if (out.size() + n > 30 * 1024 * 1024)
                      throw new IOException("Import limit is 30 MB.");
                    out.write(buf, 0, n);
                  }
                }
                String filename = name;
                a.handler.post(
                    () ->
                        preview(
                            a,
                            out.toByteArray(),
                            filename,
                            pending.optJSONObject("options"),
                            pending.optJSONObject("publication"),
                            b,
                            selected));
              } catch (Exception e) {
                a.handler.post(() -> a.msg("Import failed: " + e.getMessage()));
              }
            },
            "reflow-import-read")
        .start();
  }

  static void preview(
      MainActivity a,
      byte[] bytes,
      String name,
      JSONObject o,
      JSONObject c,
      JSONObject book,
      JSONObject current) {
    if (bytes.length > 30 * 1024 * 1024) {
      a.msg("Import limit is 30 MB.");
      return;
    }
    a.flush();
    String signature = Publication.signature(book);
    JSONObject snapshot=LayoutModel.copy(book);
    new Thread(
            () -> {
              try {
                Manuscript.Document doc = ImportPlan.parse(bytes, name, o);
                if(doc.text.trim().isEmpty())throw new IllegalArgumentException("This manuscript contains no text.");
                JSONArray blocks = ImportPlan.blocks(doc, o);
                JSONObject trialCurrent=null;
                if(current!=null)for(int i=0;i<snapshot.optJSONArray("pages").length();i++){
                  JSONObject page=snapshot.optJSONArray("pages").optJSONObject(i);
                  if(page.optString("id").equals(current.optString("id")))trialCurrent=page;
                }
                JSONObject imported=ImportPlan.install(snapshot,blocks,o,LayoutModel.copy(c),trialCurrent,o.optBoolean("replace"));
                JSONArray proposed=new FlowEngine(a,Publication.input(snapshot)).build();
                int importedPages=0;
                for(int i=0;i<proposed.length();i++)if(proposed.optJSONObject(i).optString("sourceId").equals(imported.optString("id")) || snapshot.optJSONArray("pages").length()==1 && proposed.optJSONObject(i).optString("sourceId").equals("continuous"))importedPages++;

                StringBuilder summary =
                    new StringBuilder(
                        blocks.length()
                            + " source block(s). All text will flow to fit; no page cap truncates it.\n\n");
                for (int i = 0; i < Math.min(blocks.length(), 15); i++) {
                  JSONObject b = blocks.optJSONObject(i);
                  summary
                      .append(b.optBoolean("chapter") ? "Chapter: " : "Text: ")
                      .append(b.optString("title"))
                      .append(" · ")
                      .append(Model.words(b.optString("text")))
                      .append(" words\n");
                }
                summary.append("\nLayout preview: ").append(proposed.length()).append(" physical pages in the book, including matter and binding blanks.\n");
                int requested=o.optInt("targetPages");
                if(blocks.length()==1 && importedPages>0){
                  summary.append("Imported source: ").append(importedPages).append(" flowing page(s).\n");
                  if(requested>0)summary.append(importedPages==requested?"Requested count fits these settings.\n":"Requested count is not applicable or cannot fit; natural capacity and text limits take priority.\n");
                }else if(requested>0)summary.append("Requested count applies only to one separately flowing source. Structured blocks or merged sources use natural capacity.\n");
                if (blocks.length() != 1 && o.optInt("minimumPages") > 0)
                  summary.append(
                      "\nMinimum-page override applies only to one continuous block; structural imports use their natural page count.\n");
                int longParagraphs = 0;
                for (String p : doc.text.split("\\n")) {
                  if (c.optInt("paragraphCharTarget") > 0
                          && p.codePointCount(0, p.length()) > c.optInt("paragraphCharTarget")
                      || c.optInt("paragraphWordTarget") > 0
                          && Model.words(p) > c.optInt("paragraphWordTarget")) longParagraphs++;
                }
                if (longParagraphs > 0)
                  summary
                      .append("\n")
                      .append(longParagraphs)
                      .append(" paragraph(s) exceed advisory targets; wording will stay intact.\n");
                String detected =
                    name.toLowerCase(java.util.Locale.ROOT).endsWith(".docx")
                        ? "DOCX"
                        : o.optString("format").equals(ImportPlan.FORMATS[0])
                            ? ImportPlan.detect(Manuscript.decode(bytes),o)
                            : o.optString("format");
                summary
                    .append("\nFormat: ")
                    .append(detected)
                    .append(
                        ". Source markup is interpreted only by the documented subset. Review the result before publication.");
                a.handler.post(
                    () -> {
                      if (a.isDestroyed() || a.book != book) return;
                      a.dialog()
                          .setTitle("Review reflow import")
                          .setMessage(summary.toString())
                          .setNegativeButton("Cancel", null)
                          .setNeutralButton("Change setup", (d, w) -> setup(a, o, c, bytes, name, current))
                          .setPositiveButton(
                              o.optBoolean("replace") ? "Replace with version" : "Append & reflow",
                              (d, w) -> {
                                try {
                                  a.flush();
                                  if (!signature.equals(Publication.signature(book)))
                                    throw new IllegalStateException(
                                        "The book changed during preview. Preview the import again before applying.");
                                  a.flush();
                                  a.page =
                                      ImportPlan.install(
                                          book,
                                          blocks,
                                          o,
                                          LayoutModel.copy(c),
                                          current,
                                          o.optBoolean("replace"));
                                  book.remove("pendingReflowImport");
                                  a.persist();
                                  a.tab = "Write";
                                  a.showBook();
                                  a.flow.request(true);
                                } catch (Exception e) {
                                  a.msg("Import not applied: " + e.getMessage());
                                }
                              })
                          .show();
                    });
              } catch (Exception | OutOfMemoryError e) {
                a.handler.post(
                    () -> {
                      if (!a.isDestroyed() && a.book==book) a.dialog().setTitle("Import needs a different setup").setMessage(e.getMessage()).setNegativeButton("Cancel",null).setPositiveButton("Change setup",(d,w)->setup(a,o,c,bytes,name,current)).show();
                    });
              }
            },
            "reflow-import-preview")
        .start();
  }
}
