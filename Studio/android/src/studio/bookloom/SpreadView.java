package studio.bookloom;

import android.graphics.*;
import android.view.*;
import org.json.*;

/** Physical facing-page proof. One mm-to-pixel scale for both pages; no stretching. */
public final class SpreadView extends View {
  final MainActivity a;
  final JSONArray plan;
  final int focus;
  final boolean spread;
  final LayoutRenderer renderer;
  float down;
  public float fitScale;
  public RectF leftBounds = new RectF(), rightBounds = new RectF();

  public SpreadView(MainActivity a, JSONArray p, int at, boolean spread) {
    super(a);
    this.a = a;
    plan = p;
    focus = at;
    this.spread = spread;
    renderer = new LayoutRenderer(a, LayoutModel.studio(a.book));
    setContentDescription(
        spread
            ? "Facing pages, verso on left, recto on right. Swipe to turn spread."
            : "Single physical book page.");
  }

  public static int left(int at) {
    return at == 0 ? -1 : (at % 2 == 1 ? at : at - 1);
  }

  public static int next(int at) {
    return at == 0 ? 1 : left(at) + 2;
  }

  public static int previous(int at) {
    int l = left(at);
    return l <= 1 ? 0 : l - 2;
  }

  public static float fit(float width, float height, float bookWidth, float bookHeight) {
    return Math.max(.001f, Math.min((width - 16) / bookWidth, (height - 16) / bookHeight));
  }

  @Override
  protected void onDraw(Canvas c) {
    c.drawColor(Color.rgb(215, 220, 215));
    int l = spread ? left(focus) : focus, r = spread ? l + 1 : -1;
    JSONObject sample = plan.optJSONObject(focus),
        dl = plan.optJSONObject(l),
        dr = plan.optJSONObject(r);
    float lw = (float) LayoutModel.width(dl == null ? sample : dl),
        rw = spread ? (float) LayoutModel.width(dr == null ? sample : dr) : 0,
        gap = spread ? 3 : 0;
    float h =
        (float)
            Math.max(
                LayoutModel.height(dl == null ? sample : dl),
                dr == null ? 0 : LayoutModel.height(dr));
    fitScale = fit(getWidth(), getHeight(), lw + rw + gap, h);
    float x = (getWidth() - (lw + rw + gap) * fitScale) / 2, y = (getHeight() - h * fitScale) / 2;
    leftBounds.set(x, y, x + lw * fitScale, y + h * fitScale);
    drawPage(c, dl, x, y, fitScale);
    rightBounds.set(x + (lw + gap) * fitScale, y, x + (lw + gap + rw) * fitScale, y + h * fitScale);
    if (spread) drawPage(c, dr, rightBounds.left, y, fitScale);
  }

  void drawPage(Canvas c, JSONObject d, float x, float y, float s) {
    if (d == null) return;
    c.save();
    c.translate(x, y);
    c.scale(s, s);
    renderer.draw(c, d, false, null);
    c.restore();
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (e.getAction() == MotionEvent.ACTION_DOWN) {
      down = e.getX();
      return true;
    }
    if (e.getAction() == MotionEvent.ACTION_UP) {
      float delta = e.getX() - down;
      if (Math.abs(delta) > a.dp(40)) {
        int at =
            delta < 0 ? (spread ? next(focus) : focus + 1) : (spread ? previous(focus) : focus - 1);
        if (at >= 0 && at < plan.length()) BookUi.open(a, at);
      } else if (spread) {
        int at = e.getX() < getWidth() / 2 ? left(focus) : left(focus) + 1;
        if (at >= 0 && at < plan.length()) {
          a.readLeafKey = plan.optJSONObject(at).optString("flowKey");
          String id = plan.optJSONObject(at).optString("sourceId");
          for (int i = 0; i < a.pages().length(); i++)
            if (id.equals(a.pages().optJSONObject(i).optString("id")))
              a.page = a.pages().optJSONObject(i);
        }
      }
      performClick();
      return true;
    }
    return true;
  }

  @Override
  public boolean performClick() {
    super.performClick();
    return true;
  }
}
