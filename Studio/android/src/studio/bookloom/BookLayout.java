package studio.bookloom;

import android.text.*;
import java.util.*;
import org.json.*;

/** A physical-page plan shared by navigation, contents, references, PDF and raster layouts. */
public final class BookLayout {
  final MainActivity a;
  final JSONObject input, c;
  LayoutRenderer renderer;

  public BookLayout(MainActivity a, JSONObject input) {
    this.a = a;
    this.input = LayoutModel.copy(input);
    this.c = this.input.optJSONObject("publication");
    renderer = new LayoutRenderer(a, this.input.optJSONObject("designStudio"));
  }

  public JSONArray build() {
    Map<String, String> generated = new HashMap<>();
    JSONArray sources = input.optJSONArray("pages");
    for (int i = 0; i < sources.length(); i++) {
      JSONObject p = sources.optJSONObject(i);
      if (p.optBoolean("generated"))
        generated.put(p.optString("role"), p.optString("generatedText"));
    }
    JSONArray plan = null;
    String previous = "";
    for (int pass = 0; pass < 12; pass++) {
      plan = buildOnce(generated);
      Map<String, String> next = BookStructure.generated(input, plan);
      String signature = plan.length() + "|" + next.toString();
      if (signature.equals(previous)) return plan;
      previous = signature;
      generated = next;
    }
    throw new IllegalArgumentException(
        "Contents pagination did not settle. Check the contents text-box settings.");
  }

  JSONArray buildOnce(Map<String, String> generated) {
    JSONArray out = new JSONArray(), sources = input.optJSONArray("pages");
    String chapter = "";
    for (int i = 0; i < sources.length(); i++) {
      if (Thread.currentThread().isInterrupted())
        throw new IllegalStateException("Pagination interrupted.");
      JSONObject p = LayoutModel.copy(sources.optJSONObject(i));
      if (p.optBoolean("autoBlank")) continue;
      String role = p.optString("role"), part = p.optString("section");
      if (role.equals("chapter-title")) chapter = BookStructure.title(p);
      if ((BookStructure.recto(input, p) || (!part.equals(BookStructure.FRONT) && !hasBody(out)))
          && (out.length() + 1) % 2 == 0) {
        String blankPart = part;
        if (!part.equals(BookStructure.FRONT) && !hasBody(out)) blankPart = BookStructure.FRONT;
        JSONObject blank = BookStructure.blankBefore(p, blankPart);
        JSONObject d = single(blank, false);
        Model.put(d, "autoBlank", true);
        out.put(d);
      }
      JSONArray pages;
      if (role.equals("title")
          || role.equals("copyright")
          || role.equals("dedication")
          || role.equals("chapter-title")
          || p.optString("kind").equals("Blank"))
        pages = new JSONArray().put(single(p, role.equals("chapter-title")));
      else {
        String text =
            p.optBoolean("generated") ? generated.getOrDefault(role, "") : p.optString("text");
        Model.put(p, "text", text);
        if (p.optBoolean("generated")) Model.put(p, "rich", new JSONArray());
        JSONObject config = LayoutModel.copy(c);
        Model.put(config, "chapterPlacement", "New page");
        Model.put(config, "runningHeader", false);
        Model.put(config, "footer", "");
        boolean matter = !part.equals(BookStructure.BODY);
        Model.put(config, "chapterTitles", matter);
        if (matter) {
          Model.put(config, "maxCharsPerPage", 0);
          Model.put(config, "columns", 1);
          Model.put(config, "reserve", 0);
          Model.put(config, "pt", 10.5);
          Model.put(config, "align", "left");
          config.remove("customFrames");
        }
        JSONObject source =
            Model.object(
                "id",
                input.optString("id"),
                "title",
                input.optString("title"),
                "author",
                input.optString("author"),
                "pages",
                new JSONArray().put(p),
                "publication",
                config,
                "designStudio",
                input.optJSONObject("designStudio"));
        pages = new FlowEngine(a, source).build();
      }
      for (int j = 0; j < pages.length(); j++) {
        JSONObject d = pages.optJSONObject(j);
        Model.put(d, "sourceId", p.optString("id"));
        Model.put(d, "sourceRole", role);
        Model.put(d, "sourcePart", part);
        Model.put(d, "sourceName", BookStructure.title(p));
        Model.put(d, "chapterName", chapter);
        Model.put(d, "sourceHideFolio", p.optBoolean("hideFolio"));
        Model.put(d, "sourceOpening", j == 0);
        Model.put(d, "name", BookStructure.title(p) + (pages.length() > 1 ? " · " + (j + 1) : ""));
        if (j == 0 && p.optBoolean("generated"))
          Model.put(d, "sourceGeneratedText", p.optString("text"));
        out.put(d);
      }
      if (out.length() > 3000)
        throw new IllegalArgumentException("Book exceeds 3000 physical pages.");
    }
    int front = 0, body = 0;
    for (int i = 0; i < out.length(); i++) {
      JSONObject d = out.optJSONObject(i);
      boolean prelim = d.optString("sourcePart").equals(BookStructure.FRONT),
          blank = d.optBoolean("flowBlank");
      String folio = prelim ? Model.roman(++front) : "" + (++body);
      boolean show = !blank && !(d.optBoolean("sourceOpening") && d.optBoolean("sourceHideFolio"));
      if (d.optString("sourceRole").equals("chapter-title"))
        show = input.optJSONObject("paginationOptions").optBoolean("showChapterFolio", false);
      Model.put(d, "physical", i + 1);
      Model.put(d, "folio", folio);
      Model.put(d, "recto", i % 2 == 0);
      Model.put(d, "showFolio", show);
      if (!blank) decorate(d, folio, show, i % 2 == 0);
      Model.put(
          d,
          "name",
          folio + " · " + d.optString("name") + " · " + (i % 2 == 0 ? "recto" : "verso"));
    }
    return out;
  }

  boolean hasBody(JSONArray pages) {
    for (int i = 0; i < pages.length(); i++)
      if (!pages.optJSONObject(i).optString("sourcePart").equals(BookStructure.FRONT)) return true;
    return false;
  }

  JSONObject single(JSONObject p, boolean chapter) {
    JSONObject print = c.optJSONObject("print"),
        d = LayoutModel.doc("page", BookStructure.title(p), print);
    Model.put(d, "flowManaged", true);
    Model.put(d, "flowKey", p.optString("id") + ":0");
    Model.put(d, "sourceId", p.optString("id"));
    Model.put(d, "sourceRole", p.optString("role"));
    Model.put(d, "sourcePart", p.optString("section"));
    Model.put(d, "sourceHideFolio", true);
    Model.put(d, "sourceOpening", true);
    if (p.optString("kind").equals("Blank") || p.optBoolean("autoBlank")) {
      Model.put(d, "flowBlank", true);
      return d;
    }
    double b = print.optDouble("bleed"),
        m = c.optDouble("margin"),
        w = print.optDouble("trimW"),
        h = print.optDouble("trimH");
    JSONObject text = LayoutModel.text(p.optString("text"), b + m, b + h * .28, w - 2 * m, h * .45);
    Model.put(text, "pt", chapter ? c.optDouble("chapterPt", 24) : 28);
    Model.put(text, "align", "center");
    Model.put(text, "font", c.optString("font", "serif"));
    Model.put(
        text, "rich", p.optJSONArray("rich") == null ? new JSONArray() : p.optJSONArray("rich"));
    Model.put(text, "flowRole", "display-title");
    Model.put(text, "flowFrom", 0);
    Model.put(text, "flowTo", p.optString("text").length());
    d.optJSONArray("layers").put(text);
    return d;
  }

  void decorate(JSONObject d, String folio, boolean show, boolean recto) {
    JSONObject print = d.optJSONObject("settings");
    double b = print.optDouble("bleed"),
        m = c.optDouble("margin"),
        w = print.optDouble("trimW"),
        h = print.optDouble("trimH");
    String role = d.optString("sourceRole");
    boolean display =
        role.equals("title")
            || role.equals("chapter-title")
            || d.optBoolean("sourceOpening")
                && !d.optString("sourcePart").equals(BookStructure.BODY);
    JSONArray layers = d.optJSONArray("layers");
    if (!display && c.optBoolean("runningHeader", true)) {
      String name = d.optString("chapterName");
      if (name.isEmpty()) name = d.optString("sourceName");
      String text = expand(c.optString("header", "{book} · {chapter}"), name, folio);
      JSONObject header =
          LayoutModel.text(text, b + m, b + c.optDouble("headerY", 4), w - 2 * m, 8);
      Model.put(header, "pt", 8);
      Model.put(header, "maxLines", 1);
      Model.put(header, "flowRole", "header");
      layers.put(header);
    }
    if (show) {
      String text = expand(c.optString("footer", "{page}"), d.optString("chapterName"), folio);
      if (!c.optString("footer", "{page}").contains("{page}")) text = folio;
      JSONObject footer =
          LayoutModel.text(text, b + m, b + h - c.optDouble("footerBottom", 4) - 7, w - 2 * m, 7);
      Model.put(footer, "pt", 8);
      Model.put(footer, "maxLines", 1);
      Model.put(footer, "align", recto ? "right" : "left");
      Model.put(footer, "flowRole", "footer");
      layers.put(footer);
    }
  }

  String expand(String text, String chapter, String page) {
    return text.replace("{book}", input.optString("title"))
        .replace("{author}", input.optString("author"))
        .replace("{chapter}", chapter)
        .replace("{page}", page);
  }
}
