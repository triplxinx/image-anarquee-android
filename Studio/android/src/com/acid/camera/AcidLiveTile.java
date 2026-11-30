package com.acid.camera;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import java.util.function.Supplier;

/** A small live return control for screens displayed above the viewfinder. */
public final class AcidLiveTile extends FrameLayout {
    private final ImageView image;
    private final TextView label;
    private final Supplier<Bitmap> source;
    private final Runnable refresh=new Runnable() {
        @Override public void run() {
            Bitmap frame=source.get();
            image.setImageBitmap(frame);
            label.setText(frame==null?"CAMERA":"● LIVE");
            postDelayed(this,170);
        }
    };

    public AcidLiveTile(Context context,Supplier<Bitmap> source,Runnable open) {
        super(context);
        this.source=source;
        setBackgroundColor(0xff0d1922);
        image=new ImageView(context);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(image,new LayoutParams(-1,-1));
        label=new TextView(context);
        label.setTextColor(0xffdcff9c);label.setBackgroundColor(0xd70b1320);
        label.setTextSize(10);label.setGravity(Gravity.CENTER);
        addView(label,new LayoutParams(-1,dp(18),Gravity.BOTTOM));
        setContentDescription("Return to camera");
        setOnClickListener(v->open.run());
        setFocusable(true);
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();post(refresh);}
    @Override protected void onDetachedFromWindow(){removeCallbacks(refresh);super.onDetachedFromWindow();}
    @Override public void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if(refresh==null)return;
        removeCallbacks(refresh);
        if(visibility==VISIBLE&&isAttachedToWindow())post(refresh);
        else if(image!=null)image.setImageDrawable(null);
    }
}
