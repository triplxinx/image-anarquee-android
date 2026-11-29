package studio.bookloom;

import android.graphics.*;
import android.text.*;
import android.text.style.*;
import java.util.*;
import org.json.*;

/** Layout-only modifiers: never rewrite source characters. Shared measurement/drawing. */
public final class TypeSettings {
  public static final String[] KEYS = {
    "letterSpacing",
    "wordSpacePt",
    "lineExtraPt",
    "paragraphSpacePt",
    "firstIndentMm",
    "tabSpaces",
    "textScaleX",
    "textSkewX",
    "fontFeatures",
    "fontVariations",
    "language",
    "hyphenate",
    "maxCharsPerPage",
    "paragraphCharTarget",
    "paragraphWordTarget"
  };

  public static void copy(JSONObject from, JSONObject to) {
    for (String k : KEYS) if (from.has(k)) Model.put(to, k, from.opt(k));
  }

  public static void paint(TextPaint p, JSONObject o) {
    p.setLetterSpacing((float) o.optDouble("letterSpacing", 0));
    p.setTextScaleX((float) o.optDouble("textScaleX", 1));
    p.setTextSkewX((float) o.optDouble("textSkewX", 0));
    if (!o.optString("fontFeatures").isEmpty())
      p.setFontFeatureSettings(o.optString("fontFeatures"));
    if (!o.optString("fontVariations").isEmpty())
      p.setFontVariationSettings(o.optString("fontVariations"));
    if (!o.optString("language").isEmpty())
      p.setTextLocale(Locale.forLanguageTag(o.optString("language")));
  }

  public static CharSequence spans(CharSequence text, TextPaint p, JSONObject o) {
    SpannableStringBuilder s = new SpannableStringBuilder(text);
    int n = s.length();
    if (n == 0) return s;
    float space = (float) o.optDouble("wordSpacePt", 0) * 25.4f / 72 * 10;
    if (space != 0)
      for (int i = 0; i < n; i++)
        if (s.charAt(i) == ' ')
          s.setSpan(new Space(space), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    int tab = Math.max(1, Math.round(p.measureText(" ") * o.optInt("tabSpaces", 4)));
    if (o.has("tabSpaces"))
      for (int i = 1; i <= 128; i++)
        s.setSpan(new TabStopSpan.Standard(i * tab), 0, n, Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
    int indent = (int) Math.round(o.optDouble("firstIndentMm", 0) * 10);
    if (indent != 0)
      s.setSpan(new LeadingMarginSpan.Standard(indent, 0), 0, n, Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
    int gap = (int) Math.round(o.optDouble("paragraphSpacePt", 0) * 25.4 / 72 * 10);
    if (gap != 0) s.setSpan(new ParagraphGap(gap), 0, n, Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
    return s;
  }

  static final class Space extends ReplacementSpan {
    final float extra;

    Space(float x) {
      extra = x;
    }

    public int getSize(Paint p, CharSequence t, int s, int e, Paint.FontMetricsInt fm) {
      return Math.max(1, Math.round(p.measureText(t, s, e) + extra));
    }

    public void draw(
        Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, Paint p) {
      c.drawText(t, s, e, x, y, p);
    }
  }

  static final class ParagraphGap implements LineHeightSpan {
    final int gap;

    ParagraphGap(int n) {
      gap = n;
    }

    public void chooseHeight(
        CharSequence t, int s, int e, int startv, int v, Paint.FontMetricsInt fm) {
      if (e > 0 && t.charAt(e - 1) == '\n') {
        fm.descent += gap;
        fm.bottom += gap;
      }
    }
  }

  public static void validate(JSONObject o) {
    range(o, "letterSpacing", -.1, 1);
    range(o, "wordSpacePt", -2, 40);
    range(o, "lineExtraPt", 0, 72);
    range(o, "paragraphSpacePt", 0, 144);
    range(o, "firstIndentMm", 0, 80);
    range(o, "tabSpaces", 1, 32);
    range(o, "textScaleX", .5, 2);
    range(o, "textSkewX", -1, 1);
    range(o, "maxCharsPerPage", 0, 1000000);
    range(o, "paragraphCharTarget", 0, 1000000);
    range(o, "paragraphWordTarget", 0, 100000);
    new Paint().setFontVariationSettings(o.optString("fontVariations", ""));
  }

  static void range(JSONObject o, String k, double lo, double hi) {
    double x = o.optDouble(k, k.equals("textScaleX") ? 1 : k.equals("tabSpaces") ? 4 : 0);
    if (!Double.isFinite(x) || x < lo || x > hi)
      throw new IllegalArgumentException(k + " must be between " + lo + " and " + hi);
  }
}
