package studio.bookloom;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.json.*;

public final class Publication {
  public static final String[] NAMES = {
    "Children’s book", "Novel", "Magazine", "Newsprint", "Newsletter", "Custom default"
  };

  public static JSONObject preset(String name) {
    JSONObject print = LayoutModel.settings();
    double w = 152.4, h = 228.6, pt = 11.5, margin = 18, gap = 6, line = 1.3;
    int columns = 1;
    String font = "serif", placement = "Right-hand page";
    double reserve = 0;
    if (name.equals(NAMES[0])) {
      w = 203.2;
      h = 203.2;
      pt = 22;
      margin = 15;
      reserve = 100;
      font = "sans-serif";
      placement = "New page";
      line = 1.3;
    }
    if (name.equals(NAMES[2])) {
      w = 210;
      h = 297;
      pt = 10.5;
      margin = 14;
      columns = 2;
      font = "sans-serif";
      placement = "Continuous";
      line = 1.2;
    }
    if (name.equals(NAMES[3])) {
      w = 297;
      h = 420;
      pt = 9.5;
      margin = 12;
      columns = 4;
      placement = "Continuous";
      line = 1.15;
      gap = 5;
    }
    if (name.equals(NAMES[4])) {
      w = 210;
      h = 297;
      pt = 11;
      margin = 15;
      columns = 2;
      font = "sans-serif";
      placement = "Continuous";
      line = 1.25;
      gap = 8;
    }
    Model.put(print, "trimW", w);
    Model.put(print, "trimH", h);
    return Model.object(
        "template",
        name,
        "print",
        print,
        "pt",
        pt,
        "font",
        font,
        "align",
        name.equals(NAMES[0])
            ? "center"
            : (name.equals("Novel") || name.equals(NAMES[2]) || name.equals(NAMES[3]))
                ? "justify"
                : "left",
        "lineHeight",
        line,
        "margin",
        margin,
        "gap",
        gap,
        "columns",
        columns,
        "reserve",
        reserve,
        "wordWrap",
        true,
        "autoFlow",
        true,
        "enabled",
        false,
        "chapterPlacement",
        placement,
        "chapterTitles",
        true,
        "runningHeader",
        true,
        "header",
        "{book} · {chapter}",
        "footer",
        "{page}",
        "chapterPt",
        name.equals(NAMES[0]) ? 28 : 24,
        "headerY",
        4.0,
        "chapterY",
        margin,
        "footerBottom",
        4.0,
        "titleAlign",
        (name.equals(NAMES[0]) || name.equals("Novel")) ? "center" : "left",
        "overrides",
        new JSONObject());
  }

  public static JSONObject config(JSONObject book) {
    JSONObject config = book.optJSONObject("publication");
    if (config == null) {
      config = preset("Novel");
      Model.put(book, "publication", config);
    }
    return config;
  }

  public static String signature(JSONObject book) {
    JSONObject c = book.optJSONObject("publication");
    if (c == null) return "";
    StringBuilder value =
        new StringBuilder(c.toString())
            .append(book.optString("title"))
            .append(book.optString("author"));
    if (BookStructure.active(book))
      value
          .append(book.optInt("bookStructure"))
          .append(book.optJSONObject("paginationOptions"))
          .append(book.optJSONArray("glossary"));
    JSONArray pages = book.optJSONArray("pages");
    for (int i = 0; i < pages.length(); i++) {
      JSONObject p = pages.optJSONObject(i);
      if (p.optBoolean("autoBlank")) continue;
      value
          .append(p.optString("role"))
          .append(p.optBoolean("rectoStart"))
          .append(p.optBoolean("hideFolio"))
          .append(p.optInt("minimumPages"))
          .append(':').append(p.optInt("targetPages"));
      value
          .append(p.optString("id"))
          .append(p.optString("title"))
          .append(p.optString("kind"))
          .append(p.optString("section"))
          .append(p.optString("text"))
          .append(p.optJSONArray("rich"));
    }
    try {
      byte[] hash =
          MessageDigest.getInstance("SHA-256")
              .digest(value.toString().getBytes(StandardCharsets.UTF_8));
      StringBuilder s = new StringBuilder();
      for (byte b : hash) s.append(String.format(Locale.ROOT, "%02x", b));
      return s.toString();
    } catch (Exception e) {
      return value.toString();
    }
  }

  public static JSONArray frames(JSONObject c, JSONObject print, boolean opening) {
    JSONArray out = new JSONArray();
    JSONArray custom = c.optJSONArray("customFrames");
    if (custom != null && custom.length() > 0) {
      for (int i = 0; i < custom.length(); i++) {
        JSONObject box = LayoutModel.copy(custom.optJSONObject(i));
        Model.put(box, "id", Model.id());
        Model.put(box, "text", "");
        box.remove("rich");
        Model.put(box, "pt", c.optDouble("pt"));
        Model.put(box, "font", c.optString("font", "serif"));
        Model.put(box, "lineHeight", c.optDouble("lineHeight", 1.3));
        Model.put(box, "wordWrap", c.optBoolean("wordWrap", true));
        Model.put(box, "align", c.optString("align", "left"));
        TypeSettings.copy(c, box);
        Model.put(box, "flowRole", "body");
        out.put(box);
      }
      return out;
    }
    double b = print.optDouble("bleed"),
        m = c.optDouble("margin"),
        w = print.optDouble("trimW"),
        h = print.optDouble("trimH"),
        gap = c.optDouble("gap"),
        reserve = c.optDouble("reserve"),
        top =
            b
                + (opening && c.optBoolean("chapterTitles")
                    ? Math.max(m, c.optDouble("chapterY", m) + 20)
                    : m)
                + reserve;
    int cols = c.optInt("columns", 1);
    double width = (w - 2 * m - (cols - 1) * gap) / cols, height = b + h - m - top;
    if (width < 8 || height < 10)
      throw new IllegalArgumentException(
          "Margins, columns, title and artwork reserve leave no usable text area.");
    for (int i = 0; i < cols; i++) {
      JSONObject l = LayoutModel.text("", b + m + i * (width + gap), top, width, height);
      Model.put(l, "pt", c.optDouble("pt"));
      Model.put(l, "font", c.optString("font", "serif"));
      Model.put(l, "lineHeight", c.optDouble("lineHeight", 1.3));
      Model.put(l, "wordWrap", c.optBoolean("wordWrap", true));
      Model.put(l, "align", c.optString("align", "left"));
      TypeSettings.copy(c, l);
      Model.put(l, "flowRole", "body");
      out.put(l);
    }
    return out;
  }

  public static void validate(JSONObject c) {
    TypeSettings.validate(c);
    LayoutModel.validateSettings(c.optJSONObject("print"));
    for (String k : new String[] {"pt", "lineHeight", "margin", "gap", "reserve", "chapterPt"})
      if (!Double.isFinite(c.optDouble(k, Double.NaN)))
        throw new IllegalArgumentException("Complete all layout measurements.");
    if (c.optDouble("pt") < 4
        || c.optDouble("pt") > 100
        || c.optDouble("chapterPt") < 4
        || c.optDouble("chapterPt") > 100
        || c.optDouble("lineHeight") < .8
        || c.optDouble("lineHeight") > 3
        || c.optDouble("margin") < 5
        || c.optDouble("gap") < 0
        || c.optDouble("reserve") < 0
        || c.optInt("columns") < 1
        || c.optInt("columns") > 6)
      throw new IllegalArgumentException(
          "Check type size (4–100 pt), line spacing (0.8–3), margins (5+ mm), and columns (1–6).");
    for (String key : new String[] {"headerY", "chapterY", "footerBottom"})
      if (c.has(key)
          && (!Double.isFinite(c.optDouble(key))
              || c.optDouble(key) < 0
              || c.optDouble(key) > c.optJSONObject("print").optDouble("trimH") - 10))
        throw new IllegalArgumentException(
            "Header/title/footer placement must stay within the page height.");
    JSONArray defaultFrames = frames(c, c.optJSONObject("print"), true);
    for (int i = 0; i < defaultFrames.length(); i++) {
      JSONObject f = defaultFrames.optJSONObject(i);
      for (String key : new String[] {"x", "y", "w", "h"})
        if (!Double.isFinite(f.optDouble(key, Double.NaN)))
          throw new IllegalArgumentException(
              "Custom frames need finite coordinates and dimensions.");
      if (f.optDouble("w") < 8 || f.optDouble("h") < 5)
        throw new IllegalArgumentException("Custom frames must be at least 8 × 5 mm.");
    }
  }

  public static void remember(JSONObject book, JSONObject doc) {
    if (!doc.optBoolean("flowManaged")) return;
    JSONObject c = config(book), overrides = c.optJSONObject("overrides");
    JSONArray frames = new JSONArray(), layers = doc.optJSONArray("layers");
    for (int i = 0; i < layers.length(); i++) {
      JSONObject l = layers.optJSONObject(i);
      if ("body".equals(l.optString("flowRole"))) {
        JSONObject copy = LayoutModel.copy(l);
        copy.remove("text");
        copy.remove("rich");
        frames.put(copy);
      }
    }
    Model.put(
        overrides,
        doc.optString("flowKey"),
        Model.object(
            "frames", frames, "settings", LayoutModel.copy(doc.optJSONObject("settings"))));
  }

  public static JSONObject input(JSONObject book) {
    JSONObject source =
        Model.object(
            "id",
            book.optString("id"),
            "title",
            book.optString("title"),
            "author",
            book.optString("author"),
            "pages",
            new JSONArray(),
            "publication",
            LayoutModel.copy(config(book)));
    if (BookStructure.active(book)) {
      Model.put(source, "bookStructure", 1);
      Model.put(
          source, "paginationOptions", LayoutModel.copy(book.optJSONObject("paginationOptions")));
      Model.put(source, "glossary", RichText.copy(book.optJSONArray("glossary")));
    }
    JSONArray pages = book.optJSONArray("pages");
    String chapter = "";
    for (int i = 0; i < pages.length(); i++) {
      JSONObject p = pages.optJSONObject(i);
      if (p.optBoolean("autoBlank")) continue;
      if ("Chapter".equals(p.optString("kind"))) chapter = BookStructure.title(p);
      source
          .optJSONArray("pages")
          .put(
              Model.object(
                  "id",
                  p.optString("id"),
                  "title",
                  BookStructure.title(p),
                  "minimumPages",
                  p.optInt("minimumPages"),
                  "targetPages",
                  p.optInt("targetPages"),
                  "role",
                  p.optString("role"),
                  "rectoStart",
                  p.optBoolean("rectoStart"),
                  "hideFolio",
                  p.optBoolean("hideFolio"),
                  "generated",
                  p.optBoolean("generated"),
                  "generatedText",
                  p.optString("generatedText"),
                  "chapterTitle",
                  "Page".equals(p.optString("kind")) && !chapter.isEmpty()
                      ? chapter
                      : p.optString("title"),
                  "kind",
                  p.optString("kind"),
                  "section",
                  p.optString("section"),
                  "text",
                  p.optString("text"),
                  "rich",
                  p.optJSONArray("rich") == null
                      ? new JSONArray()
                      : RichText.copy(p.optJSONArray("rich"))));
    }
    JSONObject s = LayoutModel.studio(book);
    Model.put(
        source,
        "designStudio",
        Model.object("fonts", s.optJSONObject("fonts"), "assets", new JSONObject()));
    return source;
  }
}
