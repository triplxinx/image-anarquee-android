package studio.bookloom;

import java.util.*;
import org.json.*;

/** Millimetres are the shared coordinate system for screen, revisions and raster export. */
public final class LayoutModel {
  public static JSONObject settings() {
    return Model.object(
        "trimW",
        152.4,
        "trimH",
        228.6,
        "bleed",
        3.0,
        "safe",
        8.0,
        "pageCount",
        200,
        "caliper",
        0.10,
        "allowance",
        0.0,
        "spineOverride",
        0.0,
        "dpi",
        300);
  }

  public static double spine(JSONObject s) {
    double override = s.optDouble("spineOverride", 0);
    return override > 0
        ? override
        : Math.ceil(s.optInt("pageCount", 200) / 2.0) * s.optDouble("caliper", .1)
            + s.optDouble("allowance", 0);
  }

  public static double width(JSONObject d) {
    JSONObject s = d.optJSONObject("settings");
    return ("cover".equals(d.optString("kind"))
            ? 2 * s.optDouble("trimW") + spine(s)
            : s.optDouble("trimW"))
        + 2 * s.optDouble("bleed");
  }

  public static double height(JSONObject d) {
    JSONObject s = d.optJSONObject("settings");
    return s.optDouble("trimH") + 2 * s.optDouble("bleed");
  }

  public static int pixels(double mm, int dpi) {
    return (int) Math.round(mm * dpi / 25.4);
  }

  public static JSONObject copy(JSONObject o) {
    try {
      return new JSONObject(o.toString());
    } catch (JSONException e) {
      throw new IllegalArgumentException(e);
    }
  }

  public static JSONObject studio(JSONObject book) {
    JSONObject s = book.optJSONObject("designStudio");
    if (s == null) {
      s =
          Model.object(
              "settings",
              settings(),
              "documents",
              new JSONArray(),
              "assets",
              new JSONObject(),
              "fonts",
              new JSONObject());
      Model.put(book, "designStudio", s);
    }
    return s;
  }

  public static JSONObject doc(String kind, String name, JSONObject settings) {
    return Model.object(
        "id",
        Model.id(),
        "kind",
        kind,
        "name",
        name,
        "settings",
        copy(settings),
        "background",
        "#FFFDF7",
        "layers",
        new JSONArray(),
        "revisions",
        new JSONArray());
  }

  public static JSONObject text(String value, double x, double y, double w, double h) {
    return Model.object(
        "id",
        Model.id(),
        "type",
        "text",
        "text",
        value,
        "x",
        x,
        "y",
        y,
        "w",
        w,
        "h",
        h,
        "pt",
        18.0,
        "font",
        "serif",
        "color",
        "#203B30",
        "rotation",
        0.0,
        "align",
        "left",
        "locked",
        false);
  }

  public static JSONObject snapshot(JSONObject d, String label, String thumbnail) {
    JSONObject content = copy(d);
    content.remove("revisions");
    return Model.object(
        "id",
        Model.id(),
        "label",
        label,
        "at",
        System.currentTimeMillis(),
        "document",
        content,
        "thumbnail",
        thumbnail);
  }

  public static void restore(JSONObject d, JSONObject revision) {
    JSONArray history = d.optJSONArray("revisions");
    JSONObject content = revision.optJSONObject("document");
    ArrayList<String> keys = new ArrayList<>();
    Iterator<String> it = d.keys();
    while (it.hasNext()) keys.add(it.next());
    for (String k : keys) d.remove(k);
    it = content.keys();
    while (it.hasNext()) {
      String k = it.next();
      Model.put(d, k, content.opt(k));
    }
    Model.put(d, "revisions", history);
  }

  public static void validateSettings(JSONObject s) {
    for (String key :
        new String[] {"trimW", "trimH", "bleed", "safe", "caliper", "allowance", "spineOverride"})
      if (!Double.isFinite(s.optDouble(key, Double.NaN)))
        throw new IllegalArgumentException("All print measurements must be finite numbers.");
    int dpi = s.optInt("dpi", 300);
    if (dpi != 150 && dpi != 300 && dpi != 450 && dpi != 600)
      throw new IllegalArgumentException("Choose 150, 300, 450 or 600 DPI.");
    double w = s.optDouble("trimW"),
        h = s.optDouble("trimH"),
        b = s.optDouble("bleed"),
        safe = s.optDouble("safe");
    if (!Double.isFinite(w)
        || !Double.isFinite(h)
        || w < 50
        || w > 500
        || h < 50
        || h > 600
        || b < 0
        || b > 25
        || safe < 0
        || safe >= Math.min(w, h) / 2
        || s.optInt("pageCount") < 1
        || s.optInt("pageCount") > 20000
        || s.optDouble("caliper") <= 0
        || s.optDouble("caliper") > 1
        || s.optDouble("allowance") < 0
        || s.optDouble("allowance") > 30
        || s.optDouble("spineOverride") < 0
        || s.optDouble("spineOverride") > 300)
      throw new IllegalArgumentException(
          "Check trim (50–500 × 50–600 mm), bleed (0–25 mm), safe margin, page count, and paper"
              + " thickness (0–1 mm).");
  }

  public static void validateDocument(JSONObject d) throws JSONException {
    String kind = d.getString("kind");
    if (!kind.equals("page") && !kind.equals("cover"))
      throw new JSONException("Unknown layout kind.");
    try {
      validateSettings(d.getJSONObject("settings"));
    } catch (IllegalArgumentException e) {
      throw new JSONException(e.getMessage());
    }
    JSONArray layers = d.getJSONArray("layers");
    for (int i = 0; i < layers.length(); i++) {
      JSONObject l = layers.getJSONObject(i);
      String type = l.getString("type");
      if (!type.equals("text") && !type.equals("image"))
        throw new JSONException("Unknown layer type.");
      for (String key : new String[] {"x", "y", "w", "h", "rotation"})
        if (!Double.isFinite(l.getDouble(key))) throw new JSONException("Invalid layer geometry.");
      if (l.getDouble("w") < 1
          || l.getDouble("h") < 1
          || l.getDouble("w") > 2000
          || l.getDouble("h") > 2000) throw new JSONException("Invalid layer size.");
      if (type.equals("text")) {
        l.getString("text");
        double pt = l.getDouble("pt");
        if (!Double.isFinite(pt) || pt < 4 || pt > 300)
          throw new JSONException("Invalid font size.");
      }
    }
  }

  public static void validateStudio(JSONObject s) throws JSONException {
    try {
      validateSettings(s.getJSONObject("settings"));
    } catch (IllegalArgumentException e) {
      throw new JSONException(e.getMessage());
    }
    s.getJSONObject("fonts");
    s.getJSONObject("assets");
    JSONArray docs = s.getJSONArray("documents");
    for (int i = 0; i < docs.length(); i++) {
      JSONObject d = docs.getJSONObject(i);
      validateDocument(d);
      JSONArray revisions = d.getJSONArray("revisions");
      for (int j = 0; j < revisions.length(); j++)
        validateDocument(revisions.getJSONObject(j).getJSONObject("document"));
    }
  }
}
