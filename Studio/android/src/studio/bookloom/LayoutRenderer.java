package studio.bookloom;

import android.graphics.*;
import android.text.*;
import android.util.Base64;
import java.io.*;
import java.util.*;
import org.json.*;

/** One renderer drives both editable preview and exported pixels. No screen captures. */
public final class LayoutRenderer {
  final MainActivity a;
  final JSONObject studio;
  final Map<String, Typeface> fonts = new HashMap<>();
  final LinkedHashMap<String, Bitmap> images = new LinkedHashMap<>();

  public LayoutRenderer(MainActivity a, JSONObject studio) {
    this.a = a;
    this.studio = studio;
  }

  static float f(JSONObject o, String k) {
    return (float) o.optDouble(k);
  }

  static int color(String value) {
    try {
      return Color.parseColor(value);
    } catch (Exception e) {
      return Color.BLACK;
    }
  }

  Typeface font(String id) {
    if (fonts.containsKey(id)) return fonts.get(id);
    Typeface t;
    try {
      JSONObject entry = studio.optJSONObject("fonts").optJSONObject(id);
      if (entry != null) {
        File file =
            new File(a.getCacheDir(), "font-" + id.replaceAll("[^a-zA-Z0-9-]", "") + ".ttf");
        if (!file.exists()) {
          try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(Base64.decode(entry.optString("data"), Base64.DEFAULT));
          }
        }
        t = Typeface.createFromFile(file);
      } else t = Typeface.create(id, Typeface.NORMAL);
    } catch (Exception e) {
      t = Typeface.SERIF;
    }
    fonts.put(id, t);
    return t;
  }

  Bitmap image(String id) {
    if (images.containsKey(id)) return images.get(id);
    try {
      String s = studio.optJSONObject("assets").optString(id);
      byte[] bytes = Base64.decode(s, Base64.DEFAULT);
      Bitmap b = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
      if (b != null) {
        if (images.size() >= 4) {
          String first = images.keySet().iterator().next();
          images.remove(first);
        }
        images.put(id, b);
      }
      return b;
    } catch (Exception e) {
      return null;
    }
  }

  public StaticLayout textLayout(JSONObject layer) {
    TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    p.setTypeface(font(layer.optString("font", "serif")));
    p.setTextSize((float) layer.optDouble("pt", 18) * 25.4f / 72f * 10);
    p.setColor(color(layer.optString("color", "#203B30")));
    TypeSettings.paint(p, layer);
    Layout.Alignment align =
        "center".equals(layer.optString("align"))
            ? Layout.Alignment.ALIGN_CENTER
            : "right".equals(layer.optString("align"))
                ? Layout.Alignment.ALIGN_OPPOSITE
                : Layout.Alignment.ALIGN_NORMAL;
    CharSequence styled =
        RichText.styled(
            layer.optString("text"), layer.optJSONArray("rich"), 25.4f / 72f * 10, id -> font(id));
    styled = TypeSettings.spans(styled, p, layer);
    return StaticLayout.Builder.obtain(
            styled,
            0,
            styled.length(),
            p,
            layer.optBoolean("wordWrap", true)
                ? Math.max(1, Math.round(f(layer, "w") * 10))
                : 100000)
        .setAlignment(align)
        .setMaxLines(layer.optInt("maxLines", Integer.MAX_VALUE))
        .setEllipsize(layer.has("maxLines") ? TextUtils.TruncateAt.END : null)
        .setJustificationMode(
            "justify".equals(layer.optString("align"))
                ? Layout.JUSTIFICATION_MODE_INTER_WORD
                : Layout.JUSTIFICATION_MODE_NONE)
        .setLineSpacing(
            (float) layer.optDouble("lineExtraPt", 0) * 25.4f / 72 * 10,
            (float) layer.optDouble("lineHeight", 1.2))
        .setHyphenationFrequency(
            layer.optBoolean("hyphenate", false)
                ? Layout.HYPHENATION_FREQUENCY_NORMAL
                : Layout.HYPHENATION_FREQUENCY_NONE)
        .setIncludePad(false)
        .build();
  }

  public boolean overflow(JSONObject l) {
    if (!"text".equals(l.optString("type"))) return false;
    StaticLayout layout = textLayout(l);
    if (layout.getHeight() > l.optDouble("h") * 10 + .1) return true;
    for (int i = 0; i < layout.getLineCount(); i++)
      if (layout.getLineMax(i) > l.optDouble("w") * 10 + .5) return true;
    return false;
  }

  public ArrayList<String> problems(JSONObject d) {
    ArrayList<String> p = new ArrayList<>();
    JSONArray layers = d.optJSONArray("layers");
    for (int i = 0; i < layers.length(); i++) {
      JSONObject l = layers.optJSONObject(i);
      if ("text".equals(l.optString("type"))
          && !Arrays.asList("serif", "sans-serif", "monospace").contains(l.optString("font"))
          && !studio.optJSONObject("fonts").has(l.optString("font")))
        p.add(
            "Font for text box "
                + (i + 1)
                + " is missing. Import the font or choose a built-in font before export.");
      if ("text".equals(l.optString("type"))) {
        RectF bounds = new RectF(0, 0, f(l, "w"), f(l, "h"));
        Matrix matrix = new Matrix();
        matrix.setRotate(f(l, "rotation"), f(l, "w") / 2, f(l, "h") / 2);
        matrix.mapRect(bounds);
        bounds.offset(f(l, "x"), f(l, "y"));
        if (bounds.left < -.05
            || bounds.top < -.05
            || bounds.right > LayoutModel.width(d) + .05
            || bounds.bottom > LayoutModel.height(d) + .05)
          p.add(
              "Text box "
                  + (i + 1)
                  + " extends outside the canvas. Move or resize it before exporting.");
        JSONArray runs = l.optJSONArray("rich");
        if (runs != null)
          for (int j = 0; j < runs.length(); j++) {
            JSONObject run = runs.optJSONObject(j);
            if ("font".equals(run.optString("type"))
                && !Arrays.asList("serif", "sans-serif", "monospace")
                    .contains(run.optString("value"))
                && !studio.optJSONObject("fonts").has(run.optString("value")))
              p.add(
                  "An inline font is missing. Import it or choose an available font before export.");
          }
      }
      if (overflow(l))
        p.add(
            "Text box "
                + (i + 1)
                + " overflows. Enlarge it, reduce type, or split its text before export.");
      if ("image".equals(l.optString("type")) && image(l.optString("asset")) == null)
        p.add("Image " + (i + 1) + " is missing.");
    }
    return p;
  }

  public Bitmap bitmap(JSONObject d, int dpi) {
    int w = LayoutModel.pixels(LayoutModel.width(d), dpi),
        h = LayoutModel.pixels(LayoutModel.height(d), dpi);
    if ((long) w * h > 24000000L || w < 1 || h < 1)
      throw new IllegalArgumentException(
          "Export exceeds 24 megapixels. Choose a lower DPI or smaller page.");
    Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    c.scale(w / (float) LayoutModel.width(d), h / (float) LayoutModel.height(d));
    draw(c, d, false, null);
    return b;
  }

  public String thumbnail(JSONObject d) {
    int w = 180, h = Math.max(1, (int) (w * LayoutModel.height(d) / LayoutModel.width(d)));
    Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    c.scale(w / (float) LayoutModel.width(d), h / (float) LayoutModel.height(d));
    draw(c, d, false, null);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    b.compress(Bitmap.CompressFormat.PNG, 100, out);
    b.recycle();
    return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
  }

  public void draw(Canvas c, JSONObject d, boolean guides, String selected) {
    float w = (float) LayoutModel.width(d), h = (float) LayoutModel.height(d);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    p.setColor(color(d.optString("background", "#FFFDF7")));
    c.drawRect(0, 0, w, h, p);
    c.save();
    c.clipRect(0, 0, w, h);
    JSONArray layers = d.optJSONArray("layers");
    for (int i = 0; i < layers.length(); i++) {
      JSONObject l = layers.optJSONObject(i);
      float x = f(l, "x"), y = f(l, "y"), lw = f(l, "w"), lh = f(l, "h");
      c.save();
      c.translate(x + lw / 2, y + lh / 2);
      c.rotate(f(l, "rotation"));
      c.translate(-lw / 2, -lh / 2);
      c.clipRect(0, 0, lw, lh);
      if ("text".equals(l.optString("type"))) {
        c.save();
        c.scale(.1f, .1f);
        textLayout(l).draw(c);
        c.restore();
      } else {
        Bitmap image = image(l.optString("asset"));
        if (image != null) c.drawBitmap(image, null, new RectF(0, 0, lw, lh), p);
      }
      c.restore();
      if (guides && (l.optString("id").equals(selected) || overflow(l))) {
        c.save();
        c.translate(x + lw / 2, y + lh / 2);
        c.rotate(f(l, "rotation"));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(.5f);
        p.setColor(overflow(l) ? Color.RED : Color.rgb(35, 137, 196));
        c.drawRect(-lw / 2, -lh / 2, lw / 2, lh / 2, p);
        p.setStyle(Paint.Style.FILL);
        c.restore();
      }
    }
    c.restore();
    if (guides) guides(c, d);
  }

  void guides(Canvas c, JSONObject d) {
    JSONObject s = d.optJSONObject("settings");
    float b = f(s, "bleed"),
        w = f(s, "trimW"),
        h = f(s, "trimH"),
        safe = f(s, "safe"),
        sp = (float) LayoutModel.spine(s);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(.4f);
    p.setColor(Color.rgb(213, 118, 45));
    c.drawRect(b, b, (float) LayoutModel.width(d) - b, b + h, p);
    p.setColor(Color.rgb(55, 148, 153));
    p.setPathEffect(new DashPathEffect(new float[] {2, 2}, 0));
    c.drawRect(b + safe, b + safe, b + w - safe, b + h - safe, p);
    if ("cover".equals(d.optString("kind"))) {
      float front = b + w + sp;
      c.drawRect(front + safe, b + safe, front + w - safe, b + h - safe, p);
      p.setPathEffect(null);
      p.setColor(Color.rgb(213, 118, 45));
      c.drawLine(b + w, b, b + w, b + h, p);
      c.drawLine(front, b, front, b + h, p);
      p.setStyle(Paint.Style.FILL);
      p.setTextSize(3.8f);
      c.drawText("BACK", b + 2, Math.max(4, b - 1), p);
      c.drawText("FRONT", front + 2, Math.max(4, b - 1), p);
    }
    p.setPathEffect(null);
  }

  public ArrayList<String> paginate(String value, JSONObject box) {
    ArrayList<String> parts = new ArrayList<>();
    String remaining = value;
    while (!remaining.isEmpty()) {
      JSONObject l = LayoutModel.copy(box);
      Model.put(l, "text", remaining);
      Model.put(
          l,
          "rich",
          RichText.slice(
              box.optJSONArray("rich"), value.length() - remaining.length(), value.length()));
      StaticLayout layout = textLayout(l);
      int end = remaining.length();
      if (layout.getHeight() > l.optDouble("h") * 10) {
        int lines = 0;
        while (lines < layout.getLineCount()
            && layout.getLineBottom(lines) <= l.optDouble("h") * 10) lines++;
        if (lines == 0)
          throw new IllegalArgumentException("This text box is too short for one line.");
        end = layout.getLineEnd(lines - 1);
      }
      if (end <= 0) throw new IllegalArgumentException("Text cannot fit this page.");
      parts.add(remaining.substring(0, end));
      remaining = remaining.substring(end);
    }
    if (parts.isEmpty()) parts.add("");
    return parts;
  }
}
