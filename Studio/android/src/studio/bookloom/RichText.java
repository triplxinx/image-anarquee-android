package studio.bookloom;

import android.graphics.*;
import android.text.*;
import android.text.style.*;
import java.util.*;
import org.json.*;

/** Text remains verbatim; formatting is stored as UTF-16 ranges beside it. */
public final class RichText {
  public interface Fonts {
    Typeface get(String id);
  }

  public static class Size extends MetricAffectingSpan {
    final float pt, scale;

    public Size(float pt, float scale) {
      this.pt = pt;
      this.scale = scale;
    }

    public void updateDrawState(TextPaint p) {
      p.setTextSize(pt * scale);
    }

    public void updateMeasureState(TextPaint p) {
      p.setTextSize(pt * scale);
    }
  }

  public static class Face extends MetricAffectingSpan {
    final String id;
    final Typeface face;

    Face(String id, Typeface face) {
      this.id = id;
      this.face = face;
    }

    public void updateDrawState(TextPaint p) {
      p.setTypeface(
          Typeface.create(face, p.getTypeface() == null ? 0 : p.getTypeface().getStyle()));
    }

    public void updateMeasureState(TextPaint p) {
      updateDrawState(p);
    }
  }

  public static class Role extends MetricAffectingSpan {
    final String role;

    Role(String role) {
      this.role = role;
    }

    void style(TextPaint p) {
      if (role.equals("h1")) {
        p.setTextSize(p.getTextSize() * 1.65f);
        p.setFakeBoldText(true);
      } else if (role.equals("h2")) {
        p.setTextSize(p.getTextSize() * 1.3f);
        p.setFakeBoldText(true);
      }
    }

    public void updateDrawState(TextPaint p) {
      style(p);
    }

    public void updateMeasureState(TextPaint p) {
      style(p);
    }
  }

  public static SpannableStringBuilder styled(
      String text, JSONArray runs, float pointScale, Fonts fonts) {
    SpannableStringBuilder out = new SpannableStringBuilder(text);
    if (runs == null) return out;
    for (int i = 0; i < runs.length(); i++) {
      JSONObject r = runs.optJSONObject(i);
      int start = Math.max(0, r.optInt("start")), end = Math.min(text.length(), r.optInt("end"));
      if (end <= start) continue;
      Object span = null;
      switch (r.optString("type")) {
        case "bold":
          span = new StyleSpan(Typeface.BOLD);
          break;
        case "italic":
          span = new StyleSpan(Typeface.ITALIC);
          break;
        case "underline":
          span = new UnderlineSpan();
          break;
        case "strike":
          span = new StrikethroughSpan();
          break;
        case "color":
          try {
            span = new ForegroundColorSpan(Color.parseColor(r.optString("value")));
          } catch (Exception ignored) {
          }
          break;
        case "size":
          span = new Size((float) r.optDouble("value", 12), pointScale);
          break;
        case "font":
          span = new Face(r.optString("value", "serif"), fonts.get(r.optString("value", "serif")));
          break;
        case "role":
          span = new Role(r.optString("value"));
          break;
      }
      if (span != null) out.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    return out;
  }

  public static JSONArray runs(CharSequence value) {
    JSONArray out = new JSONArray();
    if (!(value instanceof Spanned)) return out;
    Spanned s = (Spanned) value;
    for (Object span : s.getSpans(0, s.length(), Object.class)) {
      int start = s.getSpanStart(span), end = s.getSpanEnd(span);
      if (end <= start) continue;
      String type = null;
      Object v = "";
      if (span instanceof StyleSpan) {
        int style = ((StyleSpan) span).getStyle();
        if ((style & Typeface.BOLD) != 0)
          out.put(Model.object("start", start, "end", end, "type", "bold"));
        if ((style & Typeface.ITALIC) != 0)
          out.put(Model.object("start", start, "end", end, "type", "italic"));
        continue;
      }
      if (span instanceof UnderlineSpan) type = "underline";
      else if (span instanceof StrikethroughSpan) type = "strike";
      else if (span instanceof ForegroundColorSpan) {
        type = "color";
        v = String.format(Locale.US, "#%08X", ((ForegroundColorSpan) span).getForegroundColor());
      } else if (span instanceof Size) {
        type = "size";
        v = ((Size) span).pt;
      } else if (span instanceof Face) {
        type = "font";
        v = ((Face) span).id;
      } else if (span instanceof TypefaceSpan) {
        type = "font";
        String family = ((TypefaceSpan) span).getFamily();
        family = family == null ? "serif" : family.toLowerCase(Locale.ROOT);
        v =
            family.contains("mono") || family.contains("courier")
                ? "monospace"
                : (family.contains("times") || family.contains("georgia") || family.equals("serif"))
                    ? "serif"
                    : "sans-serif";
      } else if (span instanceof Role) {
        type = "role";
        v = ((Role) span).role;
      } else if (span instanceof RelativeSizeSpan) {
        type = "size";
        v = ((RelativeSizeSpan) span).getSizeChange() * 12;
      }
      if (type != null) out.put(Model.object("start", start, "end", end, "type", type, "value", v));
    }
    return out;
  }

  public static JSONArray slice(JSONArray runs, int from, int to) {
    JSONArray out = new JSONArray();
    if (runs == null) return out;
    for (int i = 0; i < runs.length(); i++) {
      JSONObject r = runs.optJSONObject(i);
      int a = Math.max(from, r.optInt("start")), b = Math.min(to, r.optInt("end"));
      if (b > a) {
        JSONObject copy = LayoutModel.copy(r);
        Model.put(copy, "start", a - from);
        Model.put(copy, "end", b - from);
        out.put(copy);
      }
    }
    return out;
  }

  public static JSONArray shifted(JSONArray runs, int by) {
    JSONArray out = new JSONArray();
    if (runs == null) return out;
    for (int i = 0; i < runs.length(); i++) {
      JSONObject r = LayoutModel.copy(runs.optJSONObject(i));
      Model.put(r, "start", r.optInt("start") + by);
      Model.put(r, "end", r.optInt("end") + by);
      out.put(r);
    }
    return out;
  }

  public static void append(JSONArray into, JSONArray items) {
    if (items != null) for (int i = 0; i < items.length(); i++) into.put(items.opt(i));
  }

  public static JSONObject version(JSONObject page, String label) {
    JSONObject v = Model.version(page.optString("text"), label);
    Model.put(
        v,
        "rich",
        page.optJSONArray("rich") == null ? new JSONArray() : copy(page.optJSONArray("rich")));
    return v;
  }

  public static JSONArray copy(JSONArray a) {
    try {
      return new JSONArray(a.toString());
    } catch (Exception e) {
      return new JSONArray();
    }
  }

  public static JSONObject replacement(JSONObject page, String needle, String replacement) {
    SpannableStringBuilder text =
        styled(page.optString("text"), page.optJSONArray("rich"), 1, id -> Typeface.DEFAULT);
    int at = 0;
    while ((at = text.toString().indexOf(needle, at)) >= 0) {
      text.replace(at, at + needle.length(), replacement);
      at += replacement.length();
    }
    return Model.object("text", text.toString(), "rich", runs(text));
  }
}
