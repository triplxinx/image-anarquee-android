package studio.bookloom;

import studio.ellis.archivedesk.SafeWindow;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.util.Base64;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Optional native layout workspace; Basic manuscript text is never changed here. */
public final class Designer {
  final MainActivity a;
  JSONObject studio, doc;
  LayoutRenderer renderer;
  DesignCanvas canvas;
  TextView selectionInfo;
  String selected;
  boolean active = false, guides = true, snap = false, busy = false, editingLayer = false;
  final ArrayDeque<JSONObject> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
  static final int FONT = 71, IMAGE = 72, PNG = 73, BATCH = 74;
  static final int FULL_GALLERY_AT = 12;
  JSONObject pendingRevision;
  String pendingDocId;
  final ExecutorService worker = Executors.newSingleThreadExecutor();

  public Designer(MainActivity a) {
    this.a = a;
  }

  void post(Runnable action) {
    a.handler.post(
        () -> {
          if (!a.isDestroyed()) action.run();
        });
  }

  JSONArray docs() {
    return studio.optJSONArray("documents");
  }

  void open() {
    a.flush();
    studio = LayoutModel.studio(a.book);
    renderer = new LayoutRenderer(a, studio);
    active = true;
    if (doc == null || findDoc(doc.optString("id")) == null) {
      if (docs().length() == 0) makeCover();
      doc = docs().optJSONObject(0);
    }
    show();
  }

  JSONObject findDoc(String id) {
    if (studio == null) return null;
    for (int i = 0; i < docs().length(); i++)
      if (docs().optJSONObject(i).optString("id").equals(id)) return docs().optJSONObject(i);
    return null;
  }

  void save() {
    if (a.book != null && doc != null) Publication.remember(a.book, doc);
    a.persist();
    if (canvas != null) canvas.invalidate();
  }

  void checkpoint() {
    JSONObject state = LayoutModel.copy(doc);
    state.remove("revisions");
    undo.push(state);
    if (undo.size() > 40) undo.removeLast();
    redo.clear();
  }

  void apply(JSONObject content) {
    JSONArray revisions = doc.optJSONArray("revisions");
    JSONObject c = LayoutModel.copy(content);
    c.remove("revisions");
    LayoutModel.restore(doc, Model.object("document", c));
    Model.put(doc, "revisions", revisions);
    selected = null;
    save();
  }

  void undo(boolean forward) {
    ArrayDeque<JSONObject> from = forward ? redo : undo, to = forward ? undo : redo;
    if (from.isEmpty()) {
      a.msg(forward ? "Nothing to redo." : "Nothing to undo.");
      return;
    }
    JSONObject state = LayoutModel.copy(doc);
    state.remove("revisions");
    to.push(state);
    apply(from.pop());
    show();
  }

  void makeCover() {
    JSONObject d = LayoutModel.doc("cover", "Full cover wrap", studio.optJSONObject("settings"));
    JSONObject s = d.optJSONObject("settings");
    double b = s.optDouble("bleed"),
        w = s.optDouble("trimW"),
        h = s.optDouble("trimH"),
        sp = LayoutModel.spine(s);
    JSONObject front =
        LayoutModel.text(a.book.optString("title"), b + w + sp + 12, b + 25, w - 24, 55);
    Model.put(front, "pt", 30);
    Model.put(front, "align", "center");
    d.optJSONArray("layers").put(front);
    JSONObject by =
        LayoutModel.text(a.book.optString("author"), b + w + sp + 12, b + h - 35, w - 24, 20);
    Model.put(by, "pt", 18);
    Model.put(by, "align", "center");
    d.optJSONArray("layers").put(by);
    JSONObject back = LayoutModel.text("Back-cover description", b + 12, b + 25, w - 24, h - 50);
    Model.put(back, "pt", 14);
    d.optJSONArray("layers").put(back);
    if (sp > 3) {
      double tw = h - 30, th = sp - 2;
      JSONObject spine =
          LayoutModel.text(
              a.book.optString("title"), b + w + sp / 2 - tw / 2, b + h / 2 - th / 2, tw, th);
      Model.put(spine, "rotation", 90);
      Model.put(spine, "pt", Math.min(14, th * 72 / 25.4 / 1.4));
      Model.put(spine, "align", "center");
      d.optJSONArray("layers").put(spine);
    }
    docs().put(d);
    doc = d;
    save();
  }

  void close() {
    active = false;
    selected = null;
    undo.clear();
    redo.clear();
    a.showBook();
  }

  public void show() {
    active = true;
    a.screen("Layout studio", "ADVANCED · BASIC MANUSCRIPT STAYS SEPARATE");
    a.buttons(
        a.body,
        new String[] {"‹ Basic mode", "Choose canvas", "Help"},
        new Runnable[] {
          () -> {
            a.advancedMode = false;
            close();
          },
          () -> targets(),
          () -> tour(0)
        });
    a.add(a.body, a.heading(doc.optString("name")));
    a.add(a.body, a.button("Layout & reflow", () -> a.flow.menu()));
    if (BookStructure.active(a.book))
      a.add(
          a.body,
          a.button(
              "Book page / spread proof",
              () -> {
                a.tab = "Read";
                a.showBook();
              }));
    a.buttons(
        a.body,
        new String[] {"Print setup", "＋ Add", "Edit selected"},
        new Runnable[] {() -> printSetup(), () -> addMenu(), () -> properties()});
    canvas = new DesignCanvas(this);
    a.body.addView(
        canvas,
        new LinearLayout.LayoutParams(-1, a.dp("cover".equals(doc.optString("kind")) ? 260 : 400)));
    selectionInfo = a.text("Tap a box, then drag it. Pinch to zoom.", 13, a.muted);
    a.add(a.body, selectionInfo);
    a.buttons(
        a.body,
        new String[] {"Layers", "Undo", "Redo"},
        new Runnable[] {() -> layers(), () -> undo(false), () -> undo(true)});
    a.buttons(
        a.body,
        new String[] {
          guides ? "Guides: on" : "Guides: off", snap ? "Snap: 1 mm" : "Snap: off", "Fit canvas"
        },
        new Runnable[] {
          () -> {
            guides = !guides;
            canvas.invalidate();
            show();
          },
          () -> {
            snap = !snap;
            show();
          },
          () -> canvas.reset()
        });
    a.buttons(
        a.body,
        new String[] {"Save revision", "Rasterize / export", "More"},
        new Runnable[] {() -> saveRevision(), () -> exportMenu(), () -> more()});
    a.add(a.body, a.text("REVISIONS · SWIPE THE THUMBNAIL ROW", 12, a.muted));
    gallery(false, null);
    a.add(
        a.body,
        a.text(
            "Orange: trim & folds · Teal: text safety · Red: overflowing text. Guides and selection"
                + " boxes never appear in exported images.",
            12,
            a.muted));
    selectionChanged();
  }

  void selectionChanged() {
    JSONObject l = selectedLayer();
    if (selectionInfo == null) return;
    selectionInfo.setText(
        l == null
            ? "Tap a box, then drag it. Pinch to zoom."
            : (l.optBoolean("locked") ? "Locked · " : "")
                + ("text".equals(l.optString("type"))
                    ? l.optString("text").replace('\n', ' ')
                    : "Image")
                + "\n"
                + String.format(
                    Locale.US,
                    "x %.1f · y %.1f · %.1f × %.1f mm",
                    l.optDouble("x"),
                    l.optDouble("y"),
                    l.optDouble("w"),
                    l.optDouble("h")));
  }

  JSONObject selectedLayer() {
    if (selected == null) return null;
    JSONArray l = doc.optJSONArray("layers");
    for (int i = 0; i < l.length(); i++)
      if (l.optJSONObject(i).optString("id").equals(selected)) return l.optJSONObject(i);
    return null;
  }

  void targets() {
    ArrayList<String> labels = new ArrayList<>();
    for (int i = 0; i < docs().length(); i++) labels.add(docs().optJSONObject(i).optString("name"));
    labels.add(
        BookStructure.active(a.book) ? "＋ Independent layout draft" : "＋ Blank interior page");
    labels.add("＋ Typeset a manuscript section");
    labels.add("＋ Cover wrap");
    a.dialog()
        .setTitle("Choose a canvas")
        .setItems(
            labels.toArray(new String[0]),
            (d, n) -> {
              if (n < docs().length()) {
                doc = docs().optJSONObject(n);
                selected = null;
                undo.clear();
                redo.clear();
                show();
              } else if (n == docs().length()) blank();
              else if (n == docs().length() + 1) typeset();
              else {
                makeCover();
                selected = null;
                undo.clear();
                redo.clear();
                show();
              }
            })
        .setNegativeButton("Close", null)
        .show();
  }

  void attachBookPage(JSONObject page) {
    JSONObject config = Publication.config(a.book);
    JSONObject d =
        LayoutModel.doc("page", "Pagination updating · Story page", config.optJSONObject("print"));
    Model.put(d, "flowManaged", true);
    Model.put(d, "flowKey", page.optString("id") + ":0");
    Model.put(d, "sourceId", page.optString("id"));
    Model.put(d, "sourceRole", "story");
    Model.put(d, "sourcePart", BookStructure.BODY);
    Model.put(d, "layers", Publication.frames(config, config.optJSONObject("print"), false));
    docs().put(d);
    doc = d;
    selected = null;
    undo.clear();
    redo.clear();
    save();
    show();
  }

  void addBlankPageNow() {
    int n = 1;
    for (int i = 0; i < docs().length(); i++)
      if ("page".equals(docs().optJSONObject(i).optString("kind"))) n++;
    String name = "Page " + n;
    boolean unique = false;
    while (!unique) {
      unique = true;
      for (int i = 0; i < docs().length(); i++)
        if (name.equalsIgnoreCase(docs().optJSONObject(i).optString("name"))) {
          name = "Page " + (++n);
          unique = false;
          break;
        }
    }
    JSONObject next =
        LayoutModel.doc(
            "page",
            name,
            doc == null ? studio.optJSONObject("settings") : doc.optJSONObject("settings"));
    docs().put(next);
    doc = next;
    selected = null;
    undo.clear();
    redo.clear();
    save();
    show();
  }

  void blank() {
    EditText name =
        a.field(
            "Page name",
            (BookStructure.active(a.book) ? "Layout draft " : "Page ") + (docs().length() + 1),
            false);
    a.dialog()
        .setTitle("Blank interior page")
        .setView(name)
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Create",
            (d, w) -> {
              doc =
                  LayoutModel.doc(
                      "page", name.getText().toString(), studio.optJSONObject("settings"));
              docs().put(doc);
              selected = null;
              undo.clear();
              redo.clear();
              save();
              show();
            })
        .show();
  }

  void typeset() {
    if (a.pages().length() == 0) {
      a.msg("Write a manuscript section first, or create a blank page.");
      return;
    }
    String[] names = new String[a.pages().length()];
    for (int i = 0; i < names.length; i++) names[i] = a.pages().optJSONObject(i).optString("title");
    a.dialog()
        .setTitle("Make layout pages from a section")
        .setItems(
            names,
            (di, n) -> {
              JSONObject source = a.pages().optJSONObject(n), s = studio.optJSONObject("settings");
              double margin = Math.max(12, s.optDouble("safe")), bleed = s.optDouble("bleed");
              JSONObject box =
                  LayoutModel.text(
                      source.optString("text"),
                      bleed + margin,
                      bleed + margin,
                      s.optDouble("trimW") - 2 * margin,
                      s.optDouble("trimH") - 2 * margin);
              Model.put(box, "pt", 12);
              Model.put(
                  box,
                  "rich",
                  source.optJSONArray("rich") == null
                      ? new JSONArray()
                      : source.optJSONArray("rich"));
              try {
                ArrayList<String> chunks = renderer.paginate(source.optString("text"), box);
                a.dialog()
                    .setTitle("Create " + chunks.size() + " layout page(s)?")
                    .setMessage(
                        "This makes an editable visual copy. Your manuscript remains unchanged."
                            + " Later manuscript edits do not replace these layouts.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Create pages",
                        (dd, w) -> {
                          for (int j = 0; j < chunks.size(); j++) {
                            JSONObject
                                d =
                                    LayoutModel.doc(
                                        "page", source.optString("title") + " · " + (j + 1), s),
                                l = LayoutModel.copy(box);
                            Model.put(l, "id", Model.id());
                            Model.put(l, "text", chunks.get(j));
                            int from = 0;
                            for (int k = 0; k < j; k++) from += chunks.get(k).length();
                            Model.put(
                                l,
                                "rich",
                                RichText.slice(
                                    source.optJSONArray("rich"),
                                    from,
                                    from + chunks.get(j).length()));
                            d.optJSONArray("layers").put(l);
                            Model.put(d, "sourceId", source.optString("id"));
                            docs().put(d);
                            if (j == 0) doc = d;
                          }
                          undo.clear();
                          redo.clear();
                          selected = null;
                          save();
                          show();
                        })
                    .show();
              } catch (Exception e) {
                a.msg(e.getMessage());
              }
            })
        .setNegativeButton("Cancel", null)
        .show();
  }

  void addMenu() {
    a.dialog()
        .setTitle("Add to this canvas")
        .setItems(
            new String[] {"Text box", "Image from device", "Import a custom font (.ttf / .otf)"},
            (d, n) -> {
              if (n == 0) {
                checkpoint();
                double w = LayoutModel.width(doc), h = LayoutModel.height(doc);
                JSONObject l =
                    LayoutModel.text("Your text", w * .15, h * .15, Math.min(100, w * .7), 35);
                doc.optJSONArray("layers").put(l);
                selected = l.optString("id");
                save();
                show();
                properties();
              }
              if (n == 1 || n == 2) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType(n == 1 ? "image/*" : "*/*");
                pendingDocId = doc.optString("id");
                a.startActivityForResult(i, n == 1 ? IMAGE : FONT);
              }
            })
        .show();
  }

  void layers() {
    JSONArray l = doc.optJSONArray("layers");
    if (l.length() == 0) {
      a.msg("Add a text box or an image first.");
      return;
    }
    String[] names = new String[l.length()];
    for (int i = 0; i < l.length(); i++) {
      JSONObject o = l.optJSONObject(i);
      String v = "text".equals(o.optString("type")) ? o.optString("text") : "Image";
      names[i] =
          (i + 1)
              + ". "
              + (o.optBoolean("locked") ? "🔒 " : "")
              + v.substring(0, Math.min(55, v.length()));
    }
    a.dialog()
        .setTitle("Layers · last item is on top")
        .setItems(
            names,
            (d, n) -> {
              selected = l.optJSONObject(n).optString("id");
              selectionChanged();
              canvas.invalidate();
              properties();
            })
        .show();
  }

  EditText number(LinearLayout form, String title, double value) {
    a.add(form, a.text(title, 12, a.muted));
    EditText e = a.field(title, String.format(Locale.US, "%.3f", value), false);
    e.setInputType(
        android.text.InputType.TYPE_CLASS_NUMBER
            | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
    a.add(form, e);
    return e;
  }

  double num(EditText e) {
    double v = Double.parseDouble(e.getText().toString().trim());
    if (!Double.isFinite(v)) throw new IllegalArgumentException("Use finite numeric values.");
    return v;
  }

  void properties() {
    JSONObject l = selectedLayer();
    if (l == null) {
      a.msg("Tap a box on the canvas, or choose one in Layers.");
      return;
    }
    LinearLayout f = a.col();
    f.setPadding(a.dp(18), a.dp(8), a.dp(18), a.dp(16));
    boolean text = "text".equals(l.optString("type"));
    EditText content = null, pt = null;
    Spinner font = null, align = null;
    ArrayList<String> fontIds = new ArrayList<>(Arrays.asList("serif", "sans-serif", "monospace")),
        fontNames = new ArrayList<>(Arrays.asList("Serif", "Sans serif", "Monospace"));
    Iterator<String> it = studio.optJSONObject("fonts").keys();
    while (it.hasNext()) {
      String id = it.next();
      fontIds.add(id);
      fontNames.add(studio.optJSONObject("fonts").optJSONObject(id).optString("name"));
    }
    if (text) {
      content = a.field("Text", l.optString("text"), true);
      RichEditor.load(a, content, l);
      RichEditor.toolbar(a, f, content, () -> {});
      if (doc.optBoolean("flowManaged")
          && "body".equals(l.optString("flowRole"))
          && Publication.config(a.book).optBoolean("enabled")) {
        content.setEnabled(false);
        a.add(
            f,
            a.text(
                "Linked text: edit the manuscript in Write, or turn sync off to edit this copy."
                    + " Geometry and box typography remain editable.",
                13,
                a.muted));
      }
      a.add(f, content);
      pt = number(f, "Font size (points)", l.optDouble("pt"));
      font =
          a.spinner(
              fontNames.toArray(new String[0]),
              fontNames.get(Math.max(0, fontIds.indexOf(l.optString("font")))));
      a.add(f, a.text("Font · use Add → Import font for your own", 12, a.muted));
      a.add(f, font);
      align =
          a.spinner(
              new String[] {"left", "center", "right", "justify"}, l.optString("align", "left"));
      a.add(f, align);
    }
    CheckBox wrapText = new CheckBox(a);
    wrapText.setText("Wrap words inside this text box");
    wrapText.setTextColor(a.ink);
    wrapText.setChecked(l.optBoolean("wordWrap", true));
    if (text) a.add(f, wrapText);
    EditText x = number(f, "X from left (mm)", l.optDouble("x")),
        y = number(f, "Y from top (mm)", l.optDouble("y")),
        w = number(f, "Box width (mm)", l.optDouble("w")),
        h = number(f, "Box height (mm)", l.optDouble("h")),
        rotation = number(f, "Rotation (degrees)", l.optDouble("rotation"));
    EditText color = a.field("Text color (#RRGGBB)", l.optString("color", "#203B30"), false);
    if (text) a.add(f, color);
    CheckBox lock = new CheckBox(a);
    lock.setText("Lock placement and text");
    lock.setChecked(l.optBoolean("locked"));
    lock.setTextColor(a.ink);
    a.add(f, lock);
    a.add(
        f,
        a.text(
            "Coordinates use the full canvas including bleed. For spine lettering, rotate 90°; its"
                + " box width becomes its vertical length.",
            13,
            a.muted));
    EditText textField = content, size = pt;
    Spinner fontField = font, alignField = align;
    ScrollView sc = new ScrollView(a);
    sc.addView(f);
    AlertDialog dialog =
        a.dialog()
            .setTitle("Edit selected layer")
            .setView(sc)
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Layer actions", (d, n) -> layerActions(l))
            .setPositiveButton("Apply", null)
            .create();
    dialog.setOnShowListener(
        v ->
            dialog
                .getButton(-1)
                .setOnClickListener(
                    vv -> {
                      try {
                        double nx = num(x),
                            ny = num(y),
                            nw = num(w),
                            nh = num(h),
                            nr = num(rotation);
                        if (nw < 1
                            || nh < 1
                            || nw > 2000
                            || nh > 2000
                            || Math.abs(nx) > 2000
                            || Math.abs(ny) > 2000)
                          throw new IllegalArgumentException(
                              "Box dimensions must be 1–2000 mm; coordinates within ±2000 mm.");
                        double np = text ? num(size) : 12;
                        if (text && (np < 4 || np > 300))
                          throw new IllegalArgumentException("Font size must be 4–300 points.");
                        if (text) Color.parseColor(color.getText().toString());
                        if (l.optBoolean("locked") && lock.isChecked()) {
                          a.msg("Uncheck Lock before changing this layer.");
                          return;
                        }
                        checkpoint();
                        Model.put(l, "x", nx);
                        Model.put(l, "y", ny);
                        Model.put(l, "w", nw);
                        Model.put(l, "h", nh);
                        Model.put(l, "rotation", nr % 360);
                        Model.put(l, "locked", lock.isChecked());
                        if (text) {
                          Model.put(l, "text", textField.getText().toString());
                          Model.put(l, "rich", RichText.runs(textField.getText()));
                          Model.put(l, "wordWrap", wrapText.isChecked());
                          Model.put(l, "pt", np);
                          Model.put(l, "font", fontIds.get(fontField.getSelectedItemPosition()));
                          Model.put(l, "align", alignField.getSelectedItem().toString());
                          Model.put(l, "color", color.getText().toString());
                        }
                        save();
                        dialog.dismiss();
                        show();
                      } catch (Exception e) {
                        a.msg(e.getMessage());
                      }
                    }));
    editingLayer = true;
    dialog.setOnDismissListener(
        dismissed -> {
          editingLayer = false;
        });
    dialog.show();
  }

  void layerActions(JSONObject l) {
    a.dialog()
        .setTitle("Layer actions")
        .setItems(
            new String[] {
              "Bring to front",
              "Send to back",
              "Center horizontally",
              "Center vertically",
              "Duplicate",
              "Delete layer"
            },
            (d, n) -> {
              if (l.optBoolean("locked")) {
                a.msg("Unlock this layer first.");
                return;
              }
              checkpoint();
              JSONArray layers = doc.optJSONArray("layers");
              int at = 0;
              for (int i = 0; i < layers.length(); i++) if (layers.optJSONObject(i) == l) at = i;
              if (n == 0 || n == 1)
                Model.put(doc, "layers", Model.moved(layers, at, n == 0 ? layers.length() - 1 : 0));
              if (n == 2) Model.put(l, "x", (LayoutModel.width(doc) - l.optDouble("w")) / 2);
              if (n == 3) Model.put(l, "y", (LayoutModel.height(doc) - l.optDouble("h")) / 2);
              if (n == 4) {
                JSONObject copy = LayoutModel.copy(l);
                Model.put(copy, "id", Model.id());
                Model.put(copy, "x", l.optDouble("x") + 3);
                Model.put(copy, "y", l.optDouble("y") + 3);
                layers.put(copy);
                selected = copy.optString("id");
              }
              if (n == 5) {
                layers.remove(at);
                selected = null;
              }
              save();
              show();
            })
        .show();
  }

  void printSetup() {
    JSONObject s = doc.optJSONObject("settings");
    LinearLayout f = a.col();
    f.setPadding(a.dp(18), a.dp(8), a.dp(18), a.dp(16));
    a.add(
        f,
        a.text(
            "All measurements are millimetres. These settings apply to this canvas and become"
                + " defaults for newly created pages.",
            14,
            a.muted));
    EditText w = number(f, "Trim width", s.optDouble("trimW")),
        h = number(f, "Trim height", s.optDouble("trimH"));
    a.buttons(
        f,
        new String[] {"6 × 9 in", "5 × 8 in", "A5"},
        new Runnable[] {
          () -> {
            w.setText("152.4");
            h.setText("228.6");
          },
          () -> {
            w.setText("127");
            h.setText("203.2");
          },
          () -> {
            w.setText("148");
            h.setText("210");
          }
        });
    EditText bleed = number(f, "Bleed on outer edges", s.optDouble("bleed")),
        safe = number(f, "Text safety margin inside trim", s.optDouble("safe")),
        count = number(f, "Final printed interior page count", s.optInt("pageCount")),
        caliper = number(f, "One physical sheet thickness / caliper (mm)", s.optDouble("caliper")),
        allowance = number(f, "Binding allowance (mm)", s.optDouble("allowance")),
        override =
            number(f, "Printer-supplied spine width (0 = calculate)", s.optDouble("spineOverride"));
    a.add(
        f,
        a.text(
            "Estimated spine = rounded-up page count ÷ 2 × sheet thickness + binding allowance."
                + " This is an estimate for a glued paperback. Enter your printer’s actual caliper"
                + " or exact spine width; hardcover hinges, flaps and case binding need a printer"
                + " template. The page count is a production input, not the number of manuscript"
                + " sections.",
            14,
            a.muted));
    Spinner dpi =
        a.spinner(new String[] {"150", "300", "450", "600"}, String.valueOf(s.optInt("dpi", 300)));
    a.add(f, a.text("Raster export DPI · maximum 24 megapixels per image", 12, a.muted));
    a.add(f, dpi);
    TextView calc = a.text("", 14, a.ink);
    a.add(f, calc);
    Runnable update =
        () -> {
          try {
            JSONObject next =
                Model.object(
                    "trimW",
                    num(w),
                    "trimH",
                    num(h),
                    "bleed",
                    num(bleed),
                    "safe",
                    num(safe),
                    "pageCount",
                    (int) Math.ceil(num(count)),
                    "caliper",
                    num(caliper),
                    "allowance",
                    num(allowance),
                    "spineOverride",
                    num(override),
                    "dpi",
                    Integer.parseInt(dpi.getSelectedItem().toString()));
            LayoutModel.validateSettings(next);
            JSONObject example = LayoutModel.doc(doc.optString("kind"), "", next);
            calc.setText(
                String.format(
                    Locale.US,
                    "Spine: %.3f mm (%s)\nCanvas: %.2f × %.2f mm\nRaster: %d × %d pixels at %d DPI",
                    LayoutModel.spine(next),
                    next.optDouble("spineOverride") > 0 ? "printer override" : "estimate",
                    LayoutModel.width(example),
                    LayoutModel.height(example),
                    LayoutModel.pixels(LayoutModel.width(example), next.optInt("dpi")),
                    LayoutModel.pixels(LayoutModel.height(example), next.optInt("dpi")),
                    next.optInt("dpi")));
          } catch (Exception e) {
            calc.setText("Complete the measurements to see the calculation.");
          }
        };
    android.text.TextWatcher watch =
        new android.text.TextWatcher() {
          public void beforeTextChanged(CharSequence s, int st, int c, int af) {}

          public void onTextChanged(CharSequence v, int st, int before, int count) {
            update.run();
          }

          public void afterTextChanged(android.text.Editable e) {}
        };
    for (EditText e : new EditText[] {w, h, bleed, safe, count, caliper, allowance, override})
      e.addTextChangedListener(watch);
    dpi.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          public void onNothingSelected(AdapterView<?> p) {}

          public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
            update.run();
          }
        });
    update.run();
    ScrollView sc = new ScrollView(a);
    sc.addView(f);
    AlertDialog d =
        a.dialog()
            .setTitle("Cover & page calculations")
            .setView(sc)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply", null)
            .create();
    d.setOnShowListener(
        v ->
            d.getButton(-1)
                .setOnClickListener(
                    vv -> {
                      try {
                        JSONObject next =
                            Model.object(
                                "trimW",
                                num(w),
                                "trimH",
                                num(h),
                                "bleed",
                                num(bleed),
                                "safe",
                                num(safe),
                                "pageCount",
                                (int) Math.ceil(num(count)),
                                "caliper",
                                num(caliper),
                                "allowance",
                                num(allowance),
                                "spineOverride",
                                num(override),
                                "dpi",
                                Integer.parseInt(dpi.getSelectedItem().toString()));
                        LayoutModel.validateSettings(next);
                        checkpoint();
                        Model.put(doc, "settings", next);
                        Model.put(studio, "settings", LayoutModel.copy(next));
                        save();
                        d.dismiss();
                        show();
                        a.msg(
                            "Dimensions updated. Layers retain their millimetre positions; check"
                                + " their placement against the new guides.");
                      } catch (Exception e) {
                        a.msg(e.getMessage());
                      }
                    }));
    d.show();
  }

  void more() {
    a.dialog()
        .setTitle("Canvas options")
        .setItems(
            new String[] {
              "Change background color",
              "Rename canvas",
              "Duplicate canvas",
              "Full revision gallery",
              "Delete this canvas"
            },
            (d, n) -> {
              if (n == 0) {
                EditText color = a.field("#RRGGBB", doc.optString("background"), false);
                a.dialog()
                    .setTitle("Background color")
                    .setView(color)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Apply",
                        (dd, w) -> {
                          try {
                            Color.parseColor(color.getText().toString());
                            checkpoint();
                            Model.put(doc, "background", color.getText().toString());
                            save();
                            show();
                          } catch (Exception e) {
                            a.msg("Enter a color such as #FFFDF7.");
                          }
                        })
                    .show();
              }
              if (n == 1) {
                EditText name = a.field("Canvas name", doc.optString("name"), false);
                a.dialog()
                    .setTitle("Rename canvas")
                    .setView(name)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Rename",
                        (dd, w) -> {
                          Model.put(doc, "name", name.getText().toString());
                          save();
                          show();
                        })
                    .show();
              }
              if (n == 2) {
                JSONObject copy = LayoutModel.copy(doc);
                Model.put(copy, "id", Model.id());
                Model.put(copy, "name", doc.optString("name") + " copy");
                Model.put(copy, "revisions", new JSONArray());
                Model.put(copy, "flowManaged", false);
                copy.remove("flowKey");
                JSONArray copiedLayers = copy.optJSONArray("layers");
                for (int j = 0; j < copiedLayers.length(); j++)
                  copiedLayers.optJSONObject(j).remove("flowRole");
                docs().put(copy);
                doc = copy;
                selected = null;
                undo.clear();
                redo.clear();
                save();
                show();
              }
              if (n == 3) fullGallery();
              if (n == 4
                  && doc.optBoolean("flowManaged")
                  && Publication.config(a.book).optBoolean("enabled")) {
                a.msg(
                    "Turn off Keep layout in sync before deleting a linked canvas, or remove its source section in Outline.");
                return;
              }
              if (n == 4)
                a.dialog()
                    .setTitle("Delete this layout canvas?")
                    .setMessage(
                        "This removes its editable layout and revision list from the book. Your"
                            + " basic manuscript and exported images remain. Export a backup first"
                            + " if you want to keep this layout.")
                    .setNegativeButton("Keep", null)
                    .setPositiveButton(
                        "Delete canvas",
                        (dd, w) -> {
                          for (int i = 0; i < docs().length(); i++)
                            if (docs().optJSONObject(i) == doc) {
                              docs().remove(i);
                              break;
                            }
                          doc = null;
                          if (docs().length() == 0) makeCover();
                          else doc = docs().optJSONObject(0);
                          selected = null;
                          undo.clear();
                          redo.clear();
                          save();
                          show();
                        })
                    .show();
            })
        .show();
  }

  boolean ready(JSONObject d) {
    ArrayList<String> p = renderer.problems(d);
    if (!p.isEmpty()) {
      a.dialog()
          .setTitle("Check the layout before rasterizing")
          .setMessage(android.text.TextUtils.join("\n\n", p))
          .setPositiveButton("Back to layout", null)
          .show();
      return false;
    }
    return true;
  }

  void saveRevision() {
    if (busy) {
      a.msg("An image job is still running.");
      return;
    }
    if (!ready(doc)) return;
    EditText label =
        a.field("Revision name", "Revision " + (doc.optJSONArray("revisions").length() + 1), false);
    a.dialog()
        .setTitle("Save a visual revision")
        .setView(label)
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Save", (d, w) -> rasterRevision(label.getText().toString()))
        .show();
  }

  File renderFile(String id) {
    File dir = new File(a.getFilesDir(), "layout-renders");
    dir.mkdirs();
    return new File(dir, id.replaceAll("[^a-zA-Z0-9-]", "") + ".png");
  }

  void rasterRevision(String label) {
    busy = true;
    JSONObject original = doc, frozen = LayoutModel.copy(doc), book = a.book;
    JSONObject revision = LayoutModel.snapshot(frozen, label, "");
    JSONObject assetSnapshot =
        Model.object(
            "fonts",
            LayoutModel.copy(studio.optJSONObject("fonts")),
            "assets",
            LayoutModel.copy(studio.optJSONObject("assets")));
    a.msg("Rasterizing revision…");
    worker.execute(
        () -> {
          try {
            LayoutRenderer r = new LayoutRenderer(a, assetSnapshot);
            Bitmap bmp = r.bitmap(frozen, frozen.optJSONObject("settings").optInt("dpi", 300));
            File file = renderFile(revision.optString("id"));
            try (FileOutputStream out = new FileOutputStream(file)) {
              if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
                throw new IOException("PNG encoding failed.");
            }
            bmp.recycle();
            Model.put(revision, "thumbnail", r.thumbnail(frozen));
            post(
                () -> {
                  original.optJSONArray("revisions").put(revision);
                  busy = false;
                  a.persist();
                  if (active && a.book == book) show();
                  a.msg(
                      "Visual revision saved as a local PNG. Use Export to save a copy outside the"
                          + " app.");
                });
          } catch (Exception | OutOfMemoryError e) {
            post(
                () -> {
                  busy = false;
                  a.msg("Rasterizing failed: " + e.getMessage() + " Try a lower DPI.");
                });
          }
        });
  }

  Bitmap thumb(JSONObject revision) {
    try {
      byte[] bytes = Base64.decode(revision.optString("thumbnail"), Base64.DEFAULT);
      return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
    } catch (Exception e) {
      return null;
    }
  }

  View thumbnail(JSONObject revision, int width, Runnable click) {
    LinearLayout tile = a.col();
    tile.setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(4));
    ImageView image = new ImageView(a);
    Bitmap b = thumb(revision);
    if (b != null) image.setImageBitmap(b);
    else image.setImageResource(android.R.drawable.ic_menu_recent_history);
    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
    image.setContentDescription(revision.optString("label"));
    tile.addView(image, new LinearLayout.LayoutParams(a.dp(width), a.dp(95)));
    TextView label = a.text(revision.optString("label"), 12, a.ink);
    label.setMaxLines(2);
    label.setWidth(a.dp(width));
    tile.addView(label);
    tile.setOnClickListener(v -> click.run());
    return tile;
  }

  void gallery(boolean full, LinearLayout container) {
    JSONArray revisions = doc.optJSONArray("revisions");
    if (revisions.length() == 0) {
      a.add(
          a.body,
          a.text(
              "Saved visual revisions will appear here. The current editable draft autosaves"
                  + " separately.",
              14,
              a.muted));
      return;
    }
    if (!full) {
      HorizontalScrollView swipe = new HorizontalScrollView(a);
      swipe.setHorizontalScrollBarEnabled(true);
      LinearLayout row = a.row();
      int start = Math.max(0, revisions.length() - FULL_GALLERY_AT);
      for (int i = start; i < revisions.length(); i++) {
        JSONObject rev = revisions.optJSONObject(i);
        row.addView(thumbnail(rev, 82, () -> preview(rev)));
      }
      swipe.addView(row);
      a.add(a.body, swipe);
      post(() -> swipe.fullScroll(View.FOCUS_RIGHT));
      if (revisions.length() >= FULL_GALLERY_AT)
        a.add(
            a.body,
            a.button(
                "Open full gallery · " + revisions.length() + " revisions", () -> fullGallery()));
    } else {
      for (int i = 0; i < revisions.length(); i += 3) {
        LinearLayout row = a.row();
        for (int j = i; j < Math.min(i + 3, revisions.length()); j++) {
          JSONObject rev = revisions.optJSONObject(j);
          row.addView(
              thumbnail(rev, 76, () -> preview(rev)), new LinearLayout.LayoutParams(0, -2, 1));
        }
        a.add(container, row);
      }
    }
  }

  void fullGallery() {
    if (doc.optJSONArray("revisions").length() == 0) {
      a.msg("No saved revisions yet.");
      return;
    }
    Dialog full =
        new Dialog(
            a,
            a.prefs.getBoolean("dark", false)
                ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
    LinearLayout frame = a.col();
    frame.setBackgroundColor(a.bg);
    frame.setPadding(a.dp(16), a.dp(20), a.dp(16), a.dp(12));
    LinearLayout header = a.row();
    TextView title = a.text("All visual revisions", 23, a.ink);
    header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
    header.addView(a.button("Close", () -> full.dismiss()));
    a.add(frame, header);
    a.add(
        frame,
        a.text(doc.optString("name") + " · tap a thumbnail to inspect or restore", 13, a.muted));
    JSONArray revisions = doc.optJSONArray("revisions");
    GridView grid = new GridView(a);
    grid.setNumColumns(3);
    grid.setVerticalSpacing(a.dp(8));
    grid.setAdapter(
        new BaseAdapter() {
          public int getCount() {
            return revisions.length();
          }

          public Object getItem(int position) {
            return revisions.optJSONObject(position);
          }

          public long getItemId(int position) {
            return position;
          }

          public View getView(int position, View convert, ViewGroup parent) {
            JSONObject revision = revisions.optJSONObject(position);
            return thumbnail(revision, 76, () -> preview(revision));
          }
        });
    frame.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
    full.setContentView(SafeWindow.frame(full.getWindow(), frame));
    full.show();
    full.getWindow().setLayout(-1, -1);
  }

  void preview(JSONObject revision) {
    final int[] at = {0};
    JSONArray all = doc.optJSONArray("revisions");
    for (int i = 0; i < all.length(); i++) if (all.optJSONObject(i) == revision) at[0] = i;
    LinearLayout f = a.col();
    TextView label = a.text("", 14, a.ink);
    a.add(f, label);
    ImageView image = new ImageView(a);
    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
    f.addView(image, new LinearLayout.LayoutParams(-1, a.dp(330)));
    final Bitmap[] current = {null};
    Runnable paint =
        () -> {
          JSONObject r = all.optJSONObject(at[0]);
          label.setText((at[0] + 1) + " / " + all.length() + " · " + r.optString("label"));
          Bitmap bitmap = null;
          File cached = renderFile(r.optString("id"));
          if (cached.exists()) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 4;
            bitmap = BitmapFactory.decodeFile(cached.getAbsolutePath(), options);
          }
          if (bitmap == null) bitmap = thumb(r);
          if (bitmap == null)
            try {
              bitmap = renderer.bitmap(r.optJSONObject("document"), 150);
            } catch (Exception | OutOfMemoryError ignored) {
            }
          image.setImageBitmap(bitmap);
          if (current[0] != null && !current[0].isRecycled()) current[0].recycle();
          current[0] = bitmap;
        };
    a.buttons(
        f,
        new String[] {"‹ Previous", "Next ›"},
        new Runnable[] {
          () -> {
            if (at[0] > 0) {
              at[0]--;
              paint.run();
            }
          },
          () -> {
            if (at[0] + 1 < all.length()) {
              at[0]++;
              paint.run();
            }
          }
        });
    final float[] down = {0};
    image.setOnTouchListener(
        (v, e) -> {
          if (e.getAction() == MotionEvent.ACTION_DOWN) {
            down[0] = e.getX();
            return true;
          }
          if (e.getAction() == MotionEvent.ACTION_UP) {
            float dx = e.getX() - down[0];
            if (Math.abs(dx) > a.dp(40)) {
              at[0] = Math.max(0, Math.min(all.length() - 1, at[0] + (dx < 0 ? 1 : -1)));
              paint.run();
            }
            return true;
          }
          return true;
        });
    paint.run();
    AlertDialog dialog =
        a.dialog()
            .setTitle("Visual revision · swipe to compare")
            .setView(f)
            .setNegativeButton("Close", null)
            .setNeutralButton("Export PNG", (d, w) -> exportRevision(all.optJSONObject(at[0])))
            .setPositiveButton(
                "Restore layout",
                (d, w) -> {
                  JSONObject chosen = all.optJSONObject(at[0]);
                  a.dialog()
                      .setTitle("Restore this editable layout?")
                      .setMessage(
                          "The current draft will be kept as a recovery snapshot. Basic manuscript"
                              + " text is unaffected.")
                      .setNegativeButton("Cancel", null)
                      .setPositiveButton(
                          "Restore",
                          (dd, ww) -> {
                            checkpoint();
                            JSONObject recovery =
                                LayoutModel.snapshot(
                                    doc, "Before restore", renderer.thumbnail(doc));
                            doc.optJSONArray("revisions").put(recovery);
                            apply(chosen.optJSONObject("document"));
                            save();
                            show();
                          })
                      .show();
                })
            .create();
    dialog.setOnDismissListener(
        d -> {
          if (current[0] != null && !current[0].isRecycled()) current[0].recycle();
        });
    dialog.show();
  }

  void exportMenu() {
    a.dialog()
        .setTitle("Rasterize and save PNG images")
        .setItems(
            new String[] {
              "Current canvas → one PNG",
              "All interior layout pages → folder",
              "Every layout, including cover → folder"
            },
            (d, n) -> {
              if (busy) {
                a.msg("An image job is still running.");
                return;
              }
              if (n == 0) {
                if (!ready(doc)) return;
                pendingRevision = LayoutModel.snapshot(doc, "Current canvas", "");
                pendingDocId = doc.optString("id");
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("image/png");
                i.putExtra(Intent.EXTRA_TITLE, fileName(doc.optString("name")) + ".png");
                a.startActivityForResult(i, PNG);
              } else {
                pendingDocId = n == 1 ? "pages" : "all";
                a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), BATCH);
              }
            })
        .setNegativeButton("Cancel", null)
        .show();
  }

  void exportRevision(JSONObject revision) {
    pendingRevision = LayoutModel.copy(revision);
    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
    i.addCategory(Intent.CATEGORY_OPENABLE);
    i.setType("image/png");
    i.putExtra(
        Intent.EXTRA_TITLE,
        fileName(doc.optString("name") + "-" + revision.optString("label")) + ".png");
    a.startActivityForResult(i, PNG);
  }

  String fileName(String name) {
    String s = name.replaceAll("[^\\p{L}\\p{N} ._-]", "_");
    return s.isEmpty() ? "Bookloom-layout" : s;
  }

  byte[] bytes(Uri uri, int max) throws IOException {
    try (InputStream in = a.getContentResolver().openInputStream(uri);
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      if (in == null) throw new IOException("Cannot open this file.");
      byte[] buffer = new byte[8192];
      int n;
      while ((n = in.read(buffer)) != -1) {
        if (out.size() + n > max)
          throw new IOException("File is too large. Maximum " + (max / 1024 / 1024) + " MB.");
        out.write(buffer, 0, n);
      }
      return out.toByteArray();
    }
  }

  String displayName(Uri uri) {
    try (Cursor c =
        a.getContentResolver()
            .query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
      if (c != null && c.moveToFirst()) return c.getString(0);
    } catch (Exception ignored) {
    }
    return "Custom font";
  }

  public boolean result(int request, int result, Intent intent) {
    if (request < FONT || request > BATCH) return false;
    if (result != Activity.RESULT_OK || intent == null) return true;
    Uri uri = intent.getData();
    if (studio == null) {
      a.msg("Reopen the layout studio and retry the file action after Android restarted the app.");
      return true;
    }
    try {
      if (request == FONT) {
        String name = displayName(uri);
        if (!name.toLowerCase(Locale.ROOT).endsWith(".ttf")
            && !name.toLowerCase(Locale.ROOT).endsWith(".otf"))
          throw new IOException("Choose a .ttf or .otf font file.");
        byte[] bytes = bytes(uri, 5 * 1024 * 1024);
        File file = File.createTempFile("font-check-", ".ttf", a.getCacheDir());
        try (FileOutputStream out = new FileOutputStream(file)) {
          out.write(bytes);
        }
        try {
          Typeface.createFromFile(file);
        } finally {
          file.delete();
        }
        String id = Model.id();
        Model.put(
            studio.optJSONObject("fonts"),
            id,
            Model.object("name", name, "data", Base64.encodeToString(bytes, Base64.NO_WRAP)));
        save();
        a.msg("Font imported. Select a text box → Edit selected → Font.");
      } else if (request == IMAGE) {
        JSONObject target = findDoc(pendingDocId);
        if (target == null) throw new IOException("The target canvas no longer exists.");
        byte[] bytes = bytes(uri, 20 * 1024 * 1024);
        BitmapFactory.Options size = new BitmapFactory.Options();
        size.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, size);
        if (size.outWidth < 1 || size.outHeight < 1)
          throw new IOException("This image could not be decoded.");
        int sample = 1;
        while (Math.max(size.outWidth, size.outHeight) / sample > 2400) sample *= 2;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        String id = Model.id();
        Model.put(
            studio.optJSONObject("assets"),
            id,
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP));
        checkpoint();
        double w = LayoutModel.width(target) * .6, h = w * bitmap.getHeight() / bitmap.getWidth();
        if (h > LayoutModel.height(target) * .7) {
          h = LayoutModel.height(target) * .7;
          w = h * bitmap.getWidth() / bitmap.getHeight();
        }
        JSONObject layer =
            Model.object(
                "id",
                Model.id(),
                "type",
                "image",
                "asset",
                id,
                "x",
                (LayoutModel.width(target) - w) / 2,
                "y",
                (LayoutModel.height(target) - h) / 2,
                "w",
                w,
                "h",
                h,
                "rotation",
                0,
                "locked",
                false);
        target.optJSONArray("layers").put(layer);
        bitmap.recycle();
        selected = layer.optString("id");
        save();
        show();
      } else if (request == PNG) writeSingle(uri);
      else if (request == BATCH) writeBatch(uri);
    } catch (Exception | OutOfMemoryError e) {
      a.msg("Layout file action failed: " + e.getMessage());
    }
    return true;
  }

  void writeSingle(Uri uri) {
    if (pendingRevision == null) {
      a.msg("Please choose Export again after the app restarted.");
      return;
    }
    JSONObject frozen = LayoutModel.copy(pendingRevision.optJSONObject("document")),
        assets =
            Model.object(
                "fonts",
                LayoutModel.copy(studio.optJSONObject("fonts")),
                "assets",
                LayoutModel.copy(studio.optJSONObject("assets")));
    pendingRevision = null;
    busy = true;
    a.msg("Writing PNG…");
    worker.execute(
        () -> {
          try {
            LayoutRenderer r = new LayoutRenderer(a, assets);
            if (!r.problems(frozen).isEmpty())
              throw new IOException(
                  "The layout has overflowing text or a missing image. Fix it before export.");
            Bitmap bmp = r.bitmap(frozen, frozen.optJSONObject("settings").optInt("dpi", 300));
            try (OutputStream out = a.getContentResolver().openOutputStream(uri, "wt")) {
              if (out == null || !bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
                throw new IOException("Cannot write the PNG.");
            }
            bmp.recycle();
            post(
                () -> {
                  busy = false;
                  a.msg("PNG saved. Guides are excluded.");
                });
          } catch (Exception | OutOfMemoryError e) {
            post(
                () -> {
                  busy = false;
                  a.msg("PNG export failed: " + e.getMessage());
                });
          }
        });
  }

  void writeBatch(Uri tree) {
    ArrayList<JSONObject> batch = new ArrayList<>();
    for (int i = 0; i < docs().length(); i++) {
      JSONObject d = docs().optJSONObject(i);
      if ("all".equals(pendingDocId) || "page".equals(d.optString("kind")))
        batch.add(LayoutModel.copy(d));
    }
    if (BookStructure.active(a.book) && "pages".equals(pendingDocId)) {
      if (a.book.optBoolean("paginationPending") || a.book.optJSONArray("printPlan") == null) {
        a.msg("Wait for book pagination to finish before exporting.");
        return;
      }
      batch.clear();
      JSONArray plan = a.book.optJSONArray("printPlan");
      for (int i = 0; i < plan.length(); i++) batch.add(LayoutModel.copy(plan.optJSONObject(i)));
    }
    if (batch.isEmpty()) {
      a.msg("Create some interior layout pages first.");
      return;
    }
    for (JSONObject d : batch) if (!ready(d)) return;
    JSONObject assets =
        Model.object(
            "fonts",
            LayoutModel.copy(studio.optJSONObject("fonts")),
            "assets",
            LayoutModel.copy(studio.optJSONObject("assets")));
    busy = true;
    a.msg("Exporting " + batch.size() + " image(s), one at a time…");
    worker.execute(
        () -> {
          int written = 0;
          try {
            LayoutRenderer r = new LayoutRenderer(a, assets);
            Uri parent =
                DocumentsContract.buildDocumentUriUsingTree(
                    tree, DocumentsContract.getTreeDocumentId(tree));
            String stamp = String.valueOf(System.currentTimeMillis());
            for (int i = 0; i < batch.size(); i++) {
              JSONObject d = batch.get(i);
              Bitmap bmp = r.bitmap(d, d.optJSONObject("settings").optInt("dpi", 300));
              Uri uri =
                  DocumentsContract.createDocument(
                      a.getContentResolver(),
                      parent,
                      "image/png",
                      String.format(Locale.US, "%03d-", i + 1)
                          + fileName(d.optString("name"))
                          + "-"
                          + stamp
                          + ".png");
              if (uri == null) throw new IOException("Folder rejected a new image.");
              try (OutputStream out = a.getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null || !bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
                  throw new IOException("Cannot write image " + (i + 1));
              }
              bmp.recycle();
              written++;
            }
            final int done = written;
            post(
                () -> {
                  busy = false;
                  a.msg(done + " PNG image(s) saved to your chosen folder.");
                });
          } catch (Exception | OutOfMemoryError e) {
            final int done = written;
            post(
                () -> {
                  busy = false;
                  a.msg("Export stopped after " + done + " image(s): " + e.getMessage());
                });
          }
        });
  }

  void tour(int step) {
    String[] titles = {
      "A separate space for layout",
      "Cover dimensions first",
      "Place text and pictures",
      "Fonts and precise controls",
      "Pages from your manuscript",
      "Optional live reflow",
      "Swipe through visual revisions",
      "Back to Basic whenever you like"
    };
    String[] text = {
      "Advanced mode adds a visual workspace. It stays on only for this session; a fresh app launch"
          + " starts in Basic. Your plain manuscript stays separate.",
      "Print setup calculates a back–spine–front wrap from trim, bleed, final printed page count"
          + " and sheet thickness. Enter your printer’s exact spine width when available. This"
          + " template is for a glued paperback.",
      "Use Add for text or images. Tap a box and drag it. Pinch to inspect details, or Fit canvas"
          + " to reset. Layers lets you select any item even when boxes overlap.",
      "Edit selected gives exact millimetre placement, box size, point size, rotation, alignment"
          + " and color. Add → Import font accepts .ttf and .otf files. A locked layer cannot be"
          + " moved until you unlock it.",
      "Layout & reflow offers children’s book, novel, magazine, newsprint and newsletter templates, with chapter starts, headers and page numbers. You can also make independent blank pages or typeset an independent section copy.",
      "Keep layout in sync is optional. When enabled, edits in Write quietly reflow linked body text. Move or resize a linked page’s boxes for per-page overrides, or capture boxes as reusable defaults. Explicit revisions, artwork and archived surplus pages remain recoverable.",
      "Save revision keeps an editable snapshot, a thumbnail and a local PNG. Swipe the single-row"
          + " thumbnail gallery; at 12 revisions, a full gallery becomes available. Tap a revision"
          + " for a larger preview, swipe comparison, restore or PNG export.",
      "Rasterize exports the current page or batches of pages as PNGs at your chosen DPI. Red boxes"
          + " mean text overflows; fix them before exporting. Basic mode hides this workspace"
          + " without deleting it. Replay this tour from Settings or Help."
    };
    LinearLayout f = a.col();
    f.setPadding(a.dp(20), a.dp(12), a.dp(20), a.dp(12));
    a.add(f, a.text((step + 1) + " / " + titles.length, 12, a.muted));
    a.add(f, a.heading(titles[step]));
    a.add(f, a.text(text[step], 17, a.ink));
    ScrollView sc = new ScrollView(a);
    sc.addView(f);
    AlertDialog.Builder d =
        a.dialog()
            .setView(sc)
            .setCancelable(false)
            .setNegativeButton(
                "Skip", (di, w) -> a.prefs.edit().putBoolean("advancedOnboarded", true).apply())
            .setPositiveButton(
                step == titles.length - 1 ? "Start designing" : "Next",
                (di, w) -> {
                  if (step + 1 == titles.length)
                    a.prefs.edit().putBoolean("advancedOnboarded", true).apply();
                  else tour(step + 1);
                });
    if (step > 0) d.setNeutralButton("Back", (di, w) -> tour(step - 1));
    d.show();
  }
}
