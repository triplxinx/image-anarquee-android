package studio.bookloom;

import android.app.*;
import android.os.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/**
 * Debounced, optional synchronization. Work is planned off-thread and stale plans are discarded.
 */
public final class FlowController {
  final MainActivity a;
  final ExecutorService worker = Executors.newSingleThreadExecutor();
  boolean busy = false, again = false, pendingExplicit = false;
  JSONObject runningBook;
  Runnable delayed;

  public FlowController(MainActivity a) {
    this.a = a;
  }

  public void schedule() {
    if (delayed != null) a.handler.removeCallbacks(delayed);
    delayed = () -> request(false);
    a.handler.postDelayed(delayed, 850);
  }

  public void request(boolean explicit) {
    JSONObject book = a.book;
    if (book == null || a.isDestroyed()) return;
    if (a.designer.active
        && (a.designer.editingLayer || (a.designer.canvas != null && a.designer.canvas.changing))) {
      a.handler.postDelayed(() -> request(explicit), 500);
      return;
    }
    JSONObject c = book.optJSONObject("publication");
    if (c == null || (!explicit && !c.optBoolean("enabled") && !BookStructure.active(book))) return;
    String signature = Publication.signature(book);
    if (!explicit && signature.equals(book.optString("flowLastSignature"))) return;
    if (busy) {
      again = true;
      pendingExplicit |= explicit;
      return;
    }
    try {
      Publication.validate(c);
    } catch (Exception e) {
      if (explicit) a.msg(e.getMessage());
      return;
    }
    JSONObject input = Publication.input(book);
    busy = true;
    runningBook = book;
    if (explicit) a.msg("Laying out manuscript…");
    worker.execute(
        () -> {
          try {
            JSONArray plan = new FlowEngine(a, input).build();
            a.handler.post(
                () -> {
                  if (a.isDestroyed()) return;
                  busy = false;
                  if (a.designer.active
                      && (a.designer.editingLayer
                          || (a.designer.canvas != null && a.designer.canvas.changing))) {
                    a.handler.postDelayed(() -> request(explicit), 500);
                    return;
                  }
                  if (!signature.equals(Publication.signature(book))
                      || (!explicit
                          && !Publication.config(book).optBoolean("enabled")
                          && !BookStructure.active(book))) {
                    if (a.book == book) {
                      boolean force = explicit || pendingExplicit;
                      pendingExplicit = false;
                      again = false;
                      a.handler.post(() -> request(force));
                    }
                    return;
                  }
                  if (!BookStructure.active(book)
                      || Publication.config(book).optBoolean("enabled")
                      || explicit) FlowEngine.commit(book, plan);
                  else BookStructure.applyPlan(book, plan);
                  Model.put(book, "flowLastSignature", signature);
                  a.persist();
                  if (a.book == book) a.refreshPageLabels();
                  if (a.book == book && a.designer.active) {
                    String id = a.designer.doc == null ? "" : a.designer.doc.optString("id");
                    a.designer.studio = LayoutModel.studio(book);
                    JSONObject target = a.designer.findDoc(id);
                    if (target == null) {
                      for (int i = 0; i < plan.length(); i++) {
                        String key = plan.optJSONObject(i).optString("flowKey");
                        JSONArray docs = a.designer.docs();
                        for (int j = 0; j < docs.length(); j++)
                          if (key.equals(docs.optJSONObject(j).optString("flowKey"))) {
                            target = docs.optJSONObject(j);
                            break;
                          }
                        if (target != null) break;
                      }
                    }
                    if (target != null) a.designer.doc = target;
                    a.designer.show();
                  }
                  if (a.saveState != null && a.book == book)
                    a.saveState.setText("Saved · layout synchronized");
                  if (explicit)
                    a.msg(
                        plan.length()
                            + " layout page(s) ready. Use Advanced → Choose canvas to inspect"
                            + " them.");
                  if (again) {
                    again = false;
                    boolean force = pendingExplicit;
                    pendingExplicit = false;
                    a.handler.post(() -> request(force));
                  }
                });
          } catch (Exception | OutOfMemoryError e) {
            a.handler.post(
                () -> {
                  if (a.isDestroyed()) return;
                  busy = false;
                  if (explicit) a.msg("Layout was not changed: " + e.getMessage());
                  else if (a.saveState != null && a.book == book)
                    a.saveState.setText(
                        "Text saved · reflow needs attention (open Layout & reflow)");
                });
          }
        });
  }

  public void stop() {
    if (delayed != null) a.handler.removeCallbacks(delayed);
    worker.shutdownNow();
  }

  public void menu() {
    if (a.book == null) {
      a.msg("Open a book first.");
      return;
    }
    a.dialog()
        .setTitle("Layout & reflow")
        .setItems(
            new String[] {
              "Template and default arrangement",
              "Reflow manuscript now",
              "Keep layout in sync: "
                  + (Publication.config(a.book).optBoolean("enabled") ? "ON" : "OFF"),
              "Restore default frames for this page",
              "Archived reflow pages",
              "Save these settings as my default",
              "Use this canvas’s boxes as my default frames",
              "Import text / advanced import setup",
              "Book spread proof (landscape facing pages)"
            },
            (d, n) -> {
              if (n == 7) ReflowImport.menu(a);
              if (n == 8) {
                a.tab = "Read";
                a.showBook();
              }
              if (n == 0) settings();
              if (n == 1) request(true);
              if (n == 2) {
                JSONObject c = Publication.config(a.book);
                boolean on = !c.optBoolean("enabled");
                Model.put(c, "enabled", on);
                a.persist();
                if (on) request(false);
                a.msg(
                    on
                        ? "Linked pages will update quietly after manuscript edits. Explicit saved"
                            + " revisions remain available."
                        : "Automatic synchronization paused. Existing layouts are retained.");
              }
              if (n == 3) {
                if (!a.designer.active
                    || a.designer.doc == null
                    || !a.designer.doc.optBoolean("flowManaged")) {
                  a.msg("Open a linked page in the layout studio first.");
                  return;
                }
                Publication.config(a.book)
                    .optJSONObject("overrides")
                    .remove(a.designer.doc.optString("flowKey"));
                request(true);
              }
              if (n == 4) archive();
              if (n == 6) captureDefaultFrames();
              if (n == 5) {
                JSONObject defaults = LayoutModel.copy(Publication.config(a.book));
                Model.put(defaults, "overrides", new JSONObject());
                Model.put(
                    defaults,
                    "defaultFonts",
                    LayoutModel.copy(LayoutModel.studio(a.book).optJSONObject("fonts")));
                a.prefs.edit().putString("publicationDefault", defaults.toString()).apply();
                a.msg("Default arrangement saved for the import wizard.");
              }
            })
        .setNegativeButton("Close", null)
        .show();
  }

  public void applyDefaultTo(JSONObject book) {
    try {
      JSONObject c =
          new JSONObject(
              a.prefs.getString("publicationDefault", Publication.preset("Novel").toString()));
      JSONObject fonts = c.optJSONObject("defaultFonts");
      if (fonts != null) {
        Model.put(LayoutModel.studio(book), "fonts", fonts);
        c.remove("defaultFonts");
      }
      Model.put(c, "overrides", new JSONObject());
      Model.put(book, "publication", c);
    } catch (Exception ignored) {
      Model.put(book, "publication", Publication.preset("Novel"));
    }
  }

  void captureDefaultFrames() {
    if (!a.designer.active
        || a.designer.doc == null
        || !"page".equals(a.designer.doc.optString("kind"))) {
      a.msg("Open an interior canvas, arrange its text boxes, then choose this option.");
      return;
    }
    ArrayList<JSONObject> boxes = new ArrayList<>();
    JSONArray layers = a.designer.doc.optJSONArray("layers");
    for (int i = 0; i < layers.length(); i++) {
      JSONObject l = layers.optJSONObject(i);
      if ("text".equals(l.optString("type"))
          && (l.optString("flowRole").isEmpty() || "body".equals(l.optString("flowRole"))))
        boxes.add(l);
    }
    if (boxes.isEmpty()) {
      a.msg("Add a body text box first.");
      return;
    }
    String[] labels = new String[boxes.size()];
    boolean[] selected = new boolean[boxes.size()];
    for (int i = 0; i < boxes.size(); i++) {
      labels[i] = (i + 1) + ". " + boxes.get(i).optString("text").replace('\n', ' ');
      selected[i] = true;
    }
    a.dialog()
        .setTitle("Body frames · use Layers order for reading order")
        .setMultiChoiceItems(labels, selected, (d, n, on) -> selected[n] = on)
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Use as defaults",
            (d, w) -> {
              JSONArray frames = new JSONArray();
              JSONObject first = null;
              for (int i = 0; i < boxes.size(); i++)
                if (selected[i]) {
                  JSONObject l = LayoutModel.copy(boxes.get(i));
                  if (first == null) first = l;
                  l.remove("text");
                  l.remove("rich");
                  l.remove("flowFrom");
                  l.remove("flowTo");
                  Model.put(l, "locked", false);
                  frames.put(l);
                }
              if (frames.length() == 0) {
                a.msg("Select at least one frame.");
                return;
              }
              JSONObject c = Publication.config(a.book);
              Model.put(c, "customFrames", frames);
              Model.put(c, "template", "Custom default");
              Model.put(c, "print", LayoutModel.copy(a.designer.doc.optJSONObject("settings")));
              Model.put(c, "pt", first.optDouble("pt", 12));
              Model.put(c, "font", first.optString("font", "serif"));
              a.persist();
              a.msg(
                  "Default frames set for this book. Save these settings as my default to reuse them on import.");
            })
        .show();
  }

  void archive() {
    JSONArray archive = LayoutModel.studio(a.book).optJSONArray("flowArchive");
    if (archive == null || archive.length() == 0) {
      a.msg("No displaced reflow pages.");
      return;
    }
    String[] labels = new String[archive.length()];
    for (int i = 0; i < labels.length; i++) labels[i] = archive.optJSONObject(i).optString("name");
    a.dialog()
        .setTitle("Recover an archived page as a manual copy")
        .setItems(
            labels,
            (d, n) -> {
              JSONObject copy = LayoutModel.copy(archive.optJSONObject(n));
              Model.put(copy, "id", Model.id());
              Model.put(copy, "name", copy.optString("name") + " recovered");
              Model.put(copy, "flowManaged", false);
              copy.remove("flowKey");
              JSONArray layers = copy.optJSONArray("layers");
              for (int i = 0; i < layers.length(); i++) layers.optJSONObject(i).remove("flowRole");
              LayoutModel.studio(a.book).optJSONArray("documents").put(copy);
              a.persist();
              a.msg("Recovered as an independent layout page.");
            })
        .setNegativeButton("Close", null)
        .show();
  }

  public void settings() {
    JSONObject current = Publication.config(a.book);
    final JSONObject[] selectedPreset = {LayoutModel.copy(current)};
    LinearLayout f = a.col();
    f.setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(16));
    Spinner template = a.spinner(Publication.NAMES, current.optString("template", "Novel"));
    a.add(f, a.text("Start from a preset, then adjust it", 13, a.muted));
    a.add(f, template);
    JSONObject p = current.optJSONObject("print");
    EditText width = num(f, "Trim width (mm)", p.optDouble("trimW")),
        height = num(f, "Trim height (mm)", p.optDouble("trimH")),
        margin = num(f, "Body margin (mm)", current.optDouble("margin")),
        columns = num(f, "Columns (1–6)", current.optInt("columns")),
        gap = num(f, "Column gap (mm)", current.optDouble("gap")),
        pt = num(f, "Body type (points)", current.optDouble("pt")),
        line = num(f, "Line spacing multiplier", current.optDouble("lineHeight")),
        reserve = num(f, "Artwork space above body (mm)", current.optDouble("reserve")),
        titlePt = num(f, "Chapter title (points)", current.optDouble("chapterPt"));
    EditText headerY = num(f, "Header top below trim (mm)", current.optDouble("headerY", 4)),
        chapterY =
            num(
                f,
                "Chapter title top below trim (mm)",
                current.optDouble("chapterY", current.optDouble("margin"))),
        footerBottom =
            num(f, "Footer bottom above trim (mm)", current.optDouble("footerBottom", 4));
    Spinner titleAlign =
        a.spinner(
            new String[] {"left", "center", "right"}, current.optString("titleAlign", "left"));
    a.add(f, a.text("Chapter title alignment", 12, a.muted));
    a.add(f, titleAlign);
    ArrayList<String> fontIds = new ArrayList<>(Arrays.asList("serif", "sans-serif", "monospace")),
        fontNames = new ArrayList<>(Arrays.asList("Serif", "Sans serif", "Monospace"));
    JSONObject availableFonts = LayoutModel.copy(LayoutModel.studio(a.book).optJSONObject("fonts"));
    try {
      JSONObject defaults = new JSONObject(a.prefs.getString("publicationDefault", "{}")),
          defaultFonts = defaults.optJSONObject("defaultFonts");
      if (defaultFonts != null) {
        Iterator<String> keys = defaultFonts.keys();
        while (keys.hasNext()) {
          String id = keys.next();
          Model.put(availableFonts, id, defaultFonts.opt(id));
        }
      }
    } catch (Exception ignored) {
    }
    Iterator<String> availableFontKeys = availableFonts.keys();
    while (availableFontKeys.hasNext()) {
      String id = availableFontKeys.next();
      fontIds.add(id);
      fontNames.add(availableFonts.optJSONObject(id).optString("name"));
    }
    Spinner
        font =
            a.spinner(
                fontNames.toArray(new String[0]),
                fontNames.get(Math.max(0, fontIds.indexOf(current.optString("font"))))),
        placement =
            a.spinner(
                new String[] {"New page", "Right-hand page", "Continuous"},
                current.optString("chapterPlacement"));
    Spinner bodyAlign =
        a.spinner(
            new String[] {"left", "justify", "center", "right"},
            current.optString("align", "left"));
    a.add(f, a.text("Body alignment", 12, a.muted));
    a.add(f, bodyAlign);
    a.add(f, a.text("Default font", 12, a.muted));
    a.add(f, font);
    a.add(f, a.text("Chapter / article starts", 12, a.muted));
    a.add(f, placement);
    CheckBox wrap = check(f, "Wrap words within text boxes", current.optBoolean("wordWrap", true)),
        flow =
            check(
                f,
                "Continue overflowing text onto more pages",
                current.optBoolean("autoFlow", true)),
        titles =
            check(
                f,
                "Place chapter / article titles automatically",
                current.optBoolean("chapterTitles", true)),
        headers = check(f, "Running headers", current.optBoolean("runningHeader", true)),
        sync =
            check(
                f,
                "Keep layout in sync quietly after manuscript edits",
                current.optBoolean("enabled"));
    EditText header = a.field("Running header", current.optString("header"), false),
        footer = a.field("Footer", current.optString("footer"), false);
    a.add(f, header);
    a.add(f, footer);
    a.add(
        f,
        a.text(
            "Fields: {book}, {author}, {chapter}, {page}. A linked page’s body boxes can be"
                + " moved/resized in Advanced; those page-specific frames are retained. Turn sync"
                + " off to edit its body text independently. Reflow preserves non-linked artwork"
                + " and explicit revisions, and archives surplus pages.",
            14,
            a.muted));
    CheckBox reset = check(f, "Clear all per-page frame overrides when applying", false);
    final boolean[] first = {true};
    template.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          public void onNothingSelected(AdapterView<?> v) {}

          public void onItemSelected(AdapterView<?> parent, android.view.View v, int at, long id) {
            if (first[0]) {
              first[0] = false;
              return;
            }
            JSONObject chosen;
            if (at == 5) {
              try {
                chosen =
                    new JSONObject(
                        a.prefs.getString(
                            "publicationDefault", Publication.preset("Novel").toString()));
              } catch (Exception e) {
                chosen = Publication.preset("Novel");
              }
            } else chosen = Publication.preset(Publication.NAMES[at]);
            selectedPreset[0] = LayoutModel.copy(chosen);
            String alignment = chosen.optString("align", "left");
            for (int i = 0; i < 4; i++)
              if (bodyAlign.getItemAtPosition(i).equals(alignment)) bodyAlign.setSelection(i);
            JSONObject print = chosen.optJSONObject("print");
            width.setText("" + print.optDouble("trimW"));
            height.setText("" + print.optDouble("trimH"));
            margin.setText("" + chosen.optDouble("margin"));
            columns.setText("" + chosen.optInt("columns"));
            gap.setText("" + chosen.optDouble("gap"));
            pt.setText("" + chosen.optDouble("pt"));
            line.setText("" + chosen.optDouble("lineHeight"));
            reserve.setText("" + chosen.optDouble("reserve"));
            titlePt.setText("" + chosen.optDouble("chapterPt"));
            headerY.setText("" + chosen.optDouble("headerY", 4));
            chapterY.setText("" + chosen.optDouble("chapterY", chosen.optDouble("margin")));
            footerBottom.setText("" + chosen.optDouble("footerBottom", 4));
            titleAlign.setSelection(
                chosen.optString("titleAlign", "left").equals("center")
                    ? 1
                    : chosen.optString("titleAlign", "left").equals("right") ? 2 : 0);
            font.setSelection(Math.max(0, fontIds.indexOf(chosen.optString("font"))));
            for (int i = 0; i < 3; i++)
              if (placement.getItemAtPosition(i).equals(chosen.optString("chapterPlacement")))
                placement.setSelection(i);
          }
        });
    ScrollView sc = new ScrollView(a);
    sc.addView(f);
    AlertDialog d =
        a.dialog()
            .setTitle("Publication template & reflow")
            .setView(sc)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply & lay out", null)
            .create();
    d.setOnShowListener(
        v ->
            d.getButton(-1)
                .setOnClickListener(
                    vv -> {
                      try {
                        JSONObject c = LayoutModel.copy(selectedPreset[0]),
                            print = LayoutModel.copy(p);
                        if (!reset.isChecked())
                          Model.put(
                              c, "overrides", LayoutModel.copy(current.optJSONObject("overrides")));
                        Model.put(print, "trimW", number(width));
                        Model.put(print, "trimH", number(height));
                        Model.put(c, "print", print);
                        Model.put(c, "template", template.getSelectedItem().toString());
                        Model.put(c, "margin", number(margin));
                        Model.put(c, "columns", (int) number(columns));
                        Model.put(c, "gap", number(gap));
                        Model.put(c, "pt", number(pt));
                        Model.put(c, "lineHeight", number(line));
                        Model.put(c, "reserve", number(reserve));
                        Model.put(c, "chapterPt", number(titlePt));
                        Model.put(c, "headerY", number(headerY));
                        Model.put(c, "chapterY", number(chapterY));
                        Model.put(c, "footerBottom", number(footerBottom));
                        Model.put(c, "titleAlign", titleAlign.getSelectedItem().toString());
                        Model.put(c, "align", bodyAlign.getSelectedItem().toString());
                        Model.put(c, "font", fontIds.get(font.getSelectedItemPosition()));
                        Model.put(c, "chapterPlacement", placement.getSelectedItem().toString());
                        Model.put(c, "wordWrap", wrap.isChecked());
                        Model.put(c, "autoFlow", flow.isChecked());
                        Model.put(c, "chapterTitles", titles.isChecked());
                        Model.put(c, "runningHeader", headers.isChecked());
                        Model.put(c, "header", header.getText().toString());
                        Model.put(c, "footer", footer.getText().toString());
                        Model.put(c, "enabled", sync.isChecked());
                        if (reset.isChecked()) Model.put(c, "overrides", new JSONObject());
                        Publication.validate(c);
                        String fontId = fontIds.get(font.getSelectedItemPosition());
                        JSONObject chosenFont = availableFonts.optJSONObject(fontId);
                        if (chosenFont != null)
                          Model.put(
                              LayoutModel.studio(a.book).optJSONObject("fonts"),
                              fontId,
                              chosenFont);
                        JSONObject defaultFonts = c.optJSONObject("defaultFonts");
                        if (defaultFonts != null) {
                          JSONObject fonts = LayoutModel.studio(a.book).optJSONObject("fonts");
                          Iterator<String> keys = defaultFonts.keys();
                          while (keys.hasNext()) {
                            String id = keys.next();
                            Model.put(fonts, id, defaultFonts.opt(id));
                          }
                          c.remove("defaultFonts");
                        }
                        Model.put(a.book, "publication", c);
                        Model.put(LayoutModel.studio(a.book), "settings", LayoutModel.copy(print));
                        a.persist();
                        d.dismiss();
                        request(true);
                      } catch (Exception e) {
                        a.msg(e.getMessage());
                      }
                    }));
    d.show();
  }

  EditText num(LinearLayout f, String label, double value) {
    a.add(f, a.text(label, 12, a.muted));
    EditText e = a.field(label, String.format(java.util.Locale.US, "%.2f", value), false);
    e.setInputType(
        android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
    a.add(f, e);
    return e;
  }

  double number(EditText e) {
    double v = Double.parseDouble(e.getText().toString());
    if (!Double.isFinite(v)) throw new IllegalArgumentException("Use finite numeric settings.");
    return v;
  }

  CheckBox check(LinearLayout f, String label, boolean on) {
    CheckBox c = new CheckBox(a);
    c.setText(label);
    c.setTextColor(a.ink);
    c.setChecked(on);
    a.add(f, c);
    return c;
  }
}
