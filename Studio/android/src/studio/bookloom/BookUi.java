package studio.bookloom;

import android.app.*;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.view.*;
import android.widget.*;
import java.io.*;
import org.json.*;

public final class BookUi {
  public static void menu(MainActivity a) {
    a.dialog()
        .setTitle("Book structure & pagination")
        .setItems(
            new String[] {
              "Create front-matter placeholders",
              "Create back-matter placeholders",
              "Pagination defaults",
              "Refresh contents & page numbers",
              "View physical page sequence"
            },
            (d, n) -> {
              if (!BookStructure.active(a.book)) BookStructure.initialize(a.book, false);
              if (n == 0) {
                BookStructure.frontMatter(a.book);
                a.persist();
                a.showBook();
                a.flow.request(false);
              }
              if (n == 1) {
                BookStructure.backMatter(a.book);
                a.persist();
                a.showBook();
                a.flow.request(false);
              }
              if (n == 2) settings(a);
              if (n == 3) a.flow.request(false);
              if (n == 4) physicalPicker(a);
            })
        .setNegativeButton("Close", null)
        .show();
  }

  static void settings(MainActivity a) {
    JSONObject o = a.book.optJSONObject("paginationOptions");
    LinearLayout f = a.col();
    f.setPadding(a.dp(18), a.dp(8), a.dp(18), a.dp(16));
    CheckBox
        chapters =
            check(
                a,
                f,
                "Start chapter-title pages on recto (right)",
                o.optBoolean("chapterRecto", true)),
        matter =
            check(a, f, "Start front/back sections on recto", o.optBoolean("matterRecto", true)),
        numbers =
            check(a, f, "Print chapter-opener page numbers", o.optBoolean("showChapterFolio"));
    a.add(
        f,
        a.text(
            "Every physical page counts. Front matter uses i, ii, iii…; the first chapter opener begins Arabic 1, and back matter continues that Arabic sequence. Hidden title/blank/opener folios still count. Page numbers are recalculated from actual rendered pages, including overflow and Contents pages.",
            15,
            a.muted));
    a.dialog()
        .setTitle("Professional book pagination")
        .setView(f)
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Apply",
            (d, w) -> {
              Model.put(o, "chapterRecto", chapters.isChecked());
              Model.put(o, "matterRecto", matter.isChecked());
              Model.put(o, "showChapterFolio", numbers.isChecked());
              a.persist();
              a.showBook();
              a.flow.request(false);
            })
        .show();
  }

  static CheckBox check(MainActivity a, LinearLayout f, String text, boolean on) {
    CheckBox c = new CheckBox(a);
    c.setText(text);
    c.setTextColor(a.ink);
    c.setChecked(on);
    a.add(f, c);
    return c;
  }

  public static void physicalPicker(MainActivity a) {
    JSONArray plan = a.book.optJSONArray("printPlan");
    if (plan == null || a.book.optBoolean("paginationPending")) {
      a.flow.request(false);
      a.msg("Calculating the physical page sequence. Open it again when pagination finishes.");
      return;
    }
    String[] labels = new String[plan.length()];
    for (int i = 0; i < plan.length(); i++) {
      JSONObject p = plan.optJSONObject(i);
      labels[i] =
          p.optString("folio")
              + " · "
              + p.optString("sourceName", p.optString("name"))
              + " · "
              + (p.optBoolean("recto") ? "recto" : "verso")
              + " · physical page "
              + (i + 1)
              + (p.optBoolean("showFolio") ? "" : " (printed numeral hidden)");
    }
    a.dialog()
        .setTitle("Physical pages · folio and physical-page number")
        .setItems(labels, (d, n) -> open(a, n))
        .setNegativeButton("Close", null)
        .show();
  }

  static int leaf(MainActivity a, JSONArray plan) {
    if (a.readLeafKey != null)
      for (int i = 0; i < plan.length(); i++)
        if (a.readLeafKey.equals(plan.optJSONObject(i).optString("flowKey"))) return i;
    if (a.page != null)
      for (int i = 0; i < plan.length(); i++)
        if (a.page.optString("id").equals(plan.optJSONObject(i).optString("sourceId"))) return i;
    return 0;
  }

  public static void open(MainActivity a, int index) {
    JSONArray plan = a.book.optJSONArray("printPlan");
    if (plan == null || index < 0 || index >= plan.length()) return;
    JSONObject d = plan.optJSONObject(index);
    a.readLeafKey = d.optString("flowKey");
    for (int i = 0; i < a.pages().length(); i++)
      if (d.optString("sourceId").equals(a.pages().optJSONObject(i).optString("id")))
        a.page = a.pages().optJSONObject(i);
    a.tab = "Read";
    a.focus = false;
    a.showBook();
  }

  public static void landscape(MainActivity a) {
    a.flush();
    a.editor = null;
    a.jumpSourceButton = null;
    a.paginationInfo = null;
    a.saveState = null;
    a.wordState = null;
    a.root = a.col();
    a.root.setBackgroundColor(a.bg);
    a.setContentView(a.root);
    a.root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          v.setPadding(
              insets.getSystemWindowInsetLeft(),
              insets.getSystemWindowInsetTop(),
              insets.getSystemWindowInsetRight(),
              insets.getSystemWindowInsetBottom());
          return insets;
        });
    a.buttons(
        a.root,
        new String[] {"Back to writing", "Jump", "Settings"},
        new Runnable[] {
          () -> {
            a.tab = "Write";
            a.showBook();
          },
          () -> physicalPicker(a),
          () -> a.settings()
        });
    JSONArray plan = a.book.optJSONArray("printPlan");
    if (plan == null || plan.length() == 0 || a.book.optBoolean("paginationPending")) {
      a.add(a.root, a.text("Calculating facing pages…", 16, a.ink));
      a.flow.schedule();
      return;
    }
    int at = leaf(a, plan), l = SpreadView.left(at), right = l + 1;
    JSONObject d = plan.optJSONObject(at), print = d.optJSONObject("settings");
    a.add(
        a.root,
        a.text(
            (l < 0 ? "—" : plan.optJSONObject(l).optString("folio"))
                + "  |  "
                + (right < plan.length() ? plan.optJSONObject(right).optString("folio") : "—")
                + " · "
                + print.optDouble("trimW")
                + " × "
                + print.optDouble("trimH")
                + " mm · proportional fit",
            12,
            a.muted));
    a.root.addView(new SpreadView(a, plan, at, true), new LinearLayout.LayoutParams(-1, 0, 1));
    a.buttons(
        a.root,
        new String[] {"‹ Previous spread", "Edit selected page", "Next spread ›"},
        new Runnable[] {
          () -> open(a, SpreadView.previous(at)),
          () -> {
            a.tab = "Write";
            a.showBook();
          },
          () -> {
            int next = SpreadView.next(at);
            if (next < plan.length()) open(a, next);
            else a.quickAdd("Page");
          }
        });
  }

  public static void read(MainActivity a) {
    JSONArray plan = a.book.optJSONArray("printPlan");
    a.add(a.body, a.heading("Physical page proof"));
    if (plan == null || a.book.optBoolean("paginationPending")) {
      a.add(
          a.body,
          a.text(
              "Pagination is being calculated from the current text, page frames and print settings. Page labels and Contents refresh together.",
              16,
              a.muted));
      a.add(a.body, a.button("Refresh pagination", () -> a.flow.request(false)));
      return;
    }
    int at = leaf(a, plan);
    JSONObject d = plan.optJSONObject(at);
    a.add(
        a.body,
        a.text(
            d.optString("folio")
                + " · "
                + (d.optBoolean("recto") ? "recto / right" : "verso / left")
                + " · physical page "
                + (at + 1)
                + " of "
                + plan.length()
                + (d.optBoolean("showFolio") ? "" : " · printed number hidden"),
            14,
            a.ink));
    a.add(a.body, a.button("Jump to physical page", () -> physicalPicker(a)));
    LayoutRenderer renderer = new LayoutRenderer(a, LayoutModel.studio(a.book));
    View proof = new SpreadView(a, plan, at, false);
    a.body.addView(
        proof,
        new LinearLayout.LayoutParams(
            -1, a.dp(AdaptiveUi.proofHeight(a.getResources().getConfiguration()))));
    a.buttons(
        a.body,
        new String[] {"‹ Previous page", "Next page ›"},
        new Runnable[] {
          () -> {
            if (at > 0) open(a, at - 1);
            else a.msg("This is the first physical page.");
          },
          () -> {
            if (at + 1 < plan.length()) open(a, at + 1);
            else a.quickAdd("Page");
          }
        });
    a.buttons(
        a.body,
        new String[] {"Edit source text", "Read aloud"},
        new Runnable[] {
          () -> {
            a.tab = "Write";
            a.readLeafKey = null;
            a.showBook();
          },
          () -> a.readAloud()
        });
    a.add(
        a.body,
        a.text(
            "This proof, Contents references and the PDF use the same physical-page plan. A writing block may span more than one printed page; its range appears in Write and navigation.",
            13,
            a.muted));
  }

  public static byte[] pdf(MainActivity a, JSONObject book) throws IOException {
    if (book.optBoolean("paginationPending") || book.optJSONArray("printPlan") == null)
      throw new IOException(
          "Pagination is updating. Wait for the physical-page proof before exporting.");
    JSONArray plan = book.optJSONArray("printPlan");
    LayoutRenderer renderer = new LayoutRenderer(a, LayoutModel.studio(book));
    PdfDocument pdf = new PdfDocument();
    try {
      for (int i = 0; i < plan.length(); i++) {
        JSONObject d = plan.optJSONObject(i);
        if (!renderer.problems(d).isEmpty())
          throw new IOException(
              "Page " + d.optString("folio") + ": " + renderer.problems(d).get(0));
        int w = (int) Math.round(LayoutModel.width(d) * 72 / 25.4),
            h = (int) Math.round(LayoutModel.height(d) * 72 / 25.4);
        PdfDocument.Page p = pdf.startPage(new PdfDocument.PageInfo.Builder(w, h, i + 1).create());
        Canvas canvas = p.getCanvas();
        canvas.scale(w / (float) LayoutModel.width(d), h / (float) LayoutModel.height(d));
        renderer.draw(canvas, d, false, null);
        pdf.finishPage(p);
      }
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      pdf.writeTo(out);
      return out.toByteArray();
    } finally {
      pdf.close();
    }
  }
}
