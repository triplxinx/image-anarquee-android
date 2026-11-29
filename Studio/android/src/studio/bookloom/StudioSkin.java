package studio.bookloom;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;

/** Original native vector styling; no reference-image pixels, logos, or render/export effects. */
public final class StudioSkin {
  public static final String[] STYLES={"Signal · lime","Signal · monochrome","Classic studio"};
  public static boolean active(MainActivity a){return !a.prefs.getString("studioStyle",STYLES[0]).equals(STYLES[2]);}
  public static Drawable panel(MainActivity a,int fill){return new Frame(fill,a.line,a.accent,a.getResources().getDisplayMetrics().density,a.dp(a.ui==null?8:a.ui.radius*2f/3f));}
  public static Drawable button(MainActivity a,int fill){return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf((a.accent&0x00ffffff)|0x33000000),panel(a,fill),new android.graphics.drawable.ColorDrawable(Color.WHITE));}
  public static Drawable backdrop(MainActivity a){return new Grid(a.bg,a.line,a.getResources().getDisplayMetrics().density);}
  static final class Frame extends Drawable{
    final int fill,border,accent;final float density,corner;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    Frame(int f,int b,int a,float d,float cut){fill=f;border=b;accent=a;density=d;corner=cut;}
    @Override public void draw(Canvas c){Rect r=getBounds();float inset=density*.6f,x=r.left+inset,y=r.top+inset,w=r.width()-2*inset,h=r.height()-2*inset,cut=Math.min(corner,h/5);Path p=new Path();p.moveTo(x,y);p.lineTo(x+w-cut,y);p.lineTo(x+w,y+cut);p.lineTo(x+w,y+h);p.lineTo(x+cut,y+h);p.lineTo(x,y+h-cut);p.close();paint.setStyle(Paint.Style.FILL);paint.setColor(fill);c.drawPath(p,paint);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(density);paint.setColor(border);c.drawPath(p,paint);paint.setColor(accent);paint.setStrokeWidth(density*1.5f);c.drawLine(x,y,x+Math.min(18*density,w/5),y,paint);paint.setStyle(Paint.Style.FILL);}
    public void setAlpha(int alpha){}public void setColorFilter(ColorFilter filter){}public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
  static final class Grid extends Drawable{
    final int bg,line;final float d;final Paint p=new Paint();Grid(int b,int l,float density){bg=b;line=l;d=density;}
    public void draw(Canvas c){Rect b=getBounds();c.drawColor(bg);p.setColor(line);p.setAlpha(34);p.setStrokeWidth(d*.5f);float step=d*48;for(float x=b.left;x<b.right;x+=step)c.drawLine(x,b.top,x,b.bottom,p);for(float y=b.top;y<b.bottom;y+=step)c.drawLine(b.left,y,b.right,y,p);}
    public void setAlpha(int alpha){}public void setColorFilter(ColorFilter filter){}public int getOpacity(){return PixelFormat.OPAQUE;}
  }
  public static View emblem(MainActivity a){View v=new View(a){final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);protected void onDraw(Canvas c){float cx=getWidth()/2f,cy=getHeight()/2f,r=Math.min(cx,cy)*.72f;p.setColor(a.accent);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(a.dp(1));c.drawCircle(cx,cy,r,p);c.save();c.rotate(-35,cx,cy);c.drawOval(cx-r*1.25f,cy-r*.4f,cx+r*1.25f,cy+r*.4f,p);c.restore();p.setStyle(Paint.Style.FILL);c.drawCircle(cx,cy,a.dp(2),p);}};v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return v;}
  public static View rail(MainActivity a){View v=new View(a){final Paint p=new Paint();protected void onDraw(Canvas c){p.setColor(a.line);c.drawRect(0,getHeight()/2f,getWidth(),getHeight()/2f+a.dp(1),p);p.setColor(a.accent);for(int i=0;i<6;i++){float x=i*a.dp(6);Path slash=new Path();slash.moveTo(x,0);slash.lineTo(x+a.dp(3),0);slash.lineTo(x+a.dp(8),getHeight());slash.lineTo(x+a.dp(5),getHeight());slash.close();c.drawPath(slash,p);}}};v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return v;}
  public static View progress(MainActivity a,int words,int goal){final float ratio=Math.min(1,Math.max(0,words/(float)Math.max(1,goal)));View v=new View(a){final Paint p=new Paint();protected void onDraw(Canvas c){p.setColor(a.line);c.drawRect(0,0,getWidth(),getHeight(),p);p.setColor(a.accent);c.drawRect(0,0,getWidth()*ratio,getHeight(),p);}};v.setContentDescription("Word goal progress "+Math.round(ratio*100)+" percent");return v;}
}
