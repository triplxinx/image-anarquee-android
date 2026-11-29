package studio.bookloom;

import android.graphics.*;
import android.view.*;
import org.json.*;

public final class DesignCanvas extends View {
  final Designer owner;
  final ScaleGestureDetector pinch;
  float zoom = 1, panX = 0, panY = 0, lastX, lastY;
  boolean moved = false, changing = false;
  JSONObject dragged;

  public DesignCanvas(Designer d) {
    super(d.a);
    owner = d;
    setContentDescription(
        "Page layout canvas. Select a text or image box, then drag to move it. Use Edit selected"
            + " for precise placement.");
    setFocusable(true);
    pinch =
        new ScaleGestureDetector(
            d.a,
            new ScaleGestureDetector.SimpleOnScaleGestureListener() {
              @Override
              public boolean onScale(ScaleGestureDetector s) {
                zoom = Math.max(1, Math.min(6, zoom * s.getScaleFactor()));
                invalidate();
                return true;
              }
            });
  }

  float factor() {
    return Math.min(
            (getWidth() - 20) / (float) LayoutModel.width(owner.doc),
            (getHeight() - 20) / (float) LayoutModel.height(owner.doc))
        * zoom;
  }

  float ox() {
    return (getWidth() - (float) LayoutModel.width(owner.doc) * factor()) / 2 + panX;
  }

  float oy() {
    return (getHeight() - (float) LayoutModel.height(owner.doc) * factor()) / 2 + panY;
  }

  @Override
  protected void onDraw(Canvas c) {
    super.onDraw(c);
    c.drawColor(Color.rgb(220, 224, 218));
    c.save();
    c.translate(ox(), oy());
    c.scale(factor(), factor());
    owner.renderer.draw(c, owner.doc, owner.guides, owner.selected);
    c.restore();
  }

  JSONObject hit(float x, float y) {
    JSONArray l = owner.doc.optJSONArray("layers");
    for (int i = l.length() - 1; i >= 0; i--) {
      JSONObject o = l.optJSONObject(i);
      float w = LayoutRenderer.f(o, "w"),
          h = LayoutRenderer.f(o, "h"),
          cx = LayoutRenderer.f(o, "x") + w / 2,
          cy = LayoutRenderer.f(o, "y") + h / 2;
      double r = -Math.toRadians(o.optDouble("rotation"));
      float dx = x - cx,
          dy = y - cy,
          rx = (float) (dx * Math.cos(r) - dy * Math.sin(r)),
          ry = (float) (dx * Math.sin(r) + dy * Math.cos(r));
      if (Math.abs(rx) <= w / 2 && Math.abs(ry) <= h / 2) return o;
    }
    return null;
  }

  @Override
  public boolean onTouchEvent(android.view.MotionEvent e) {
    pinch.onTouchEvent(e);
    float x = e.getX(), y = e.getY();
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        getParent().requestDisallowInterceptTouchEvent(true);
        lastX = x;
        lastY = y;
        moved = false;
        changing = false;
        dragged = hit((x - ox()) / factor(), (y - oy()) / factor());
        owner.selected = dragged == null ? null : dragged.optString("id");
        owner.selectionChanged();
        invalidate();
        return true;
      case MotionEvent.ACTION_POINTER_DOWN:
        dragged = null;
        return true;
      case MotionEvent.ACTION_MOVE:
        if (e.getPointerCount() == 1 && !pinch.isInProgress()) {
          float dx = x - lastX, dy = y - lastY;
          if (dragged != null && !dragged.optBoolean("locked")) {
            if (!changing) {
              owner.checkpoint();
              changing = true;
            }
            double nx = dragged.optDouble("x") + dx / factor(),
                ny = dragged.optDouble("y") + dy / factor();
            Model.put(
                dragged,
                "x",
                Math.max(
                    -dragged.optDouble("w") / 2,
                    Math.min(LayoutModel.width(owner.doc) - dragged.optDouble("w") / 2, nx)));
            Model.put(
                dragged,
                "y",
                Math.max(
                    -dragged.optDouble("h") / 2,
                    Math.min(LayoutModel.height(owner.doc) - dragged.optDouble("h") / 2, ny)));
            moved = true;
          } else if (zoom > 1) {
            panX += dx;
            panY += dy;
          }
          invalidate();
        }
        lastX = x;
        lastY = y;
        return true;
      case MotionEvent.ACTION_UP:
      case MotionEvent.ACTION_CANCEL:
        if (moved && dragged != null) {
          if (owner.snap) {
            Model.put(dragged, "x", Math.rint(dragged.optDouble("x")));
            Model.put(dragged, "y", Math.rint(dragged.optDouble("y")));
          }
          owner.save();
          owner.selectionChanged();
        }
        changing = false;
        getParent().requestDisallowInterceptTouchEvent(false);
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

  void reset() {
    zoom = 1;
    panX = panY = 0;
    invalidate();
  }
}
