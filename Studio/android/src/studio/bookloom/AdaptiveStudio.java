package studio.bookloom;

import android.app.AlertDialog;
import android.content.res.Configuration;
import android.view.*;
import android.widget.*;
import org.json.*;

/** Adaptive native workspace. No book geometry or publication settings are changed. */
public final class AdaptiveStudio {
  public static final class Tokens {
    public final int sizeClass,gutter,cardPadding,radius,heading,controlText,columns;
    Tokens(int width,float fontScale){
      // Large system text gets the compact arrangement until panes have enough room.
      int effective=(int)(width/Math.max(1f,fontScale/1.15f));
      sizeClass=effective<600?0:effective<840?1:2;
      gutter=sizeClass==0?12:sizeClass==1?20:24;
      cardPadding=sizeClass==0?16:sizeClass==1?20:24;
      radius=sizeClass==0?12:sizeClass==1?18:24;
      heading=sizeClass==0?27:sizeClass==1?29:32;
      controlText=sizeClass==0?14:15;
      columns=effective>=1100?3:effective>=600?2:1;
    }
  }
  public static Tokens tokens(Configuration c){return new Tokens(c.screenWidthDp,c.fontScale);}

  static int columns(MainActivity a){
    int width=a.getResources().getConfiguration().screenWidthDp-a.ui.gutter*2;
    if(a.book!=null)width-=a.ui.sizeClass==2?452:a.ui.sizeClass==1?(a.railExpanded?196:96):0;
    float scale=Math.max(1,a.getResources().getConfiguration().fontScale);
    return Math.max(1,Math.min(3,(int)(width/(300*scale))));
  }

  static void mount(MainActivity a){
    Tokens t=a.ui;
    a.root.removeView(a.scroll);
    LinearLayout shell=a.row();shell.setGravity(Gravity.TOP);shell.setTag("adaptive-workspace");
    a.root.addView(shell,new LinearLayout.LayoutParams(-1,0,1));
    if(t.sizeClass>0){
      LinearLayout navigation=a.col();navigation.setPadding(0,0,a.dp(8),0);navigation.setTag("navigation-rail");
      boolean open=t.sizeClass==2||a.railExpanded;
      ScrollView left=new ScrollView(a);left.setFillViewport(true);left.addView(navigation);
      int width=a.dp(open?(t.sizeClass==2?212:196):96);
      shell.addView(left,new LinearLayout.LayoutParams(width,-1));
      if(t.sizeClass==1)a.add(navigation,a.button(open?"Collapse outline":"Show outline",()->{a.railExpanded=!a.railExpanded;a.rebuildWindow();}));
      navigation(a,navigation,false);
      a.add(navigation,a.button("‹ Books",()->a.shelf()));
      if(open)outline(a,navigation);
    }
    // Center short prose lines on wide displays; actual book pages keep their own dimensions.
    LinearLayout center=new LinearLayout(a){
      @Override protected void onMeasure(int w,int h){
        int cap=a.dp(a.tab.equals("Write")?760:1040);
        if(View.MeasureSpec.getSize(w)>cap)w=View.MeasureSpec.makeMeasureSpec(cap,View.MeasureSpec.EXACTLY);
        super.onMeasure(w,h);
      }
    };center.setOrientation(LinearLayout.VERTICAL);center.setTag("workspace-center");
    LinearLayout centerFrame=a.row();centerFrame.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
    shell.addView(centerFrame,new LinearLayout.LayoutParams(0,-1,1));
    centerFrame.addView(center,new LinearLayout.LayoutParams(-1,-1));
    a.root.removeView(a.quickActions);
    if(t.sizeClass<2)a.quickActions.addView(a.button("Tools",()->tools(a)),new LinearLayout.LayoutParams(0,-2,1));
    a.add(center,a.quickActions);
    center.addView(a.scroll,new LinearLayout.LayoutParams(-1,0,1));
    if(t.sizeClass==2){
      ScrollView right=new ScrollView(a);right.setTag("context-inspector");
      LinearLayout tools=a.col();tools.setPadding(a.dp(12),0,0,0);right.addView(tools);populateTools(a,tools);
      int width=a.prefs.getInt("inspectorWidth",200);width=Math.max(160,Math.min(240,width));
      LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(a.dp(width),-1);shell.addView(right,rp);
      a.add(tools,a.text("Panel width",13,a.muted));
      SeekBar resize=new SeekBar(a);resize.setMax(80);resize.setProgress(width-160);resize.setContentDescription("Context panel width");resize.setMinimumHeight(a.dp(48));resize.setProgressTintList(android.content.res.ColorStateList.valueOf(a.accent));
      resize.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar b){}public void onProgressChanged(SeekBar b,int value,boolean user){if(user){rp.width=a.dp(value+160);right.setLayoutParams(rp);}}public void onStopTrackingTouch(SeekBar b){a.prefs.edit().putInt("inspectorWidth",b.getProgress()+160).apply();}});
      a.add(tools,resize);
    }
    if(t.sizeClass==0){LinearLayout bottom=a.row();bottom.setTag("bottom-navigation");navigation(a,bottom,true);a.add(a.root,bottom);}
  }

  static void navigation(MainActivity a,LinearLayout parent,boolean horizontal){
    a.bar=parent;
    for(String tab:new String[]{"Outline","Write","Notes","Read"}){
      Button b=a.button(tab,()->{a.flush();a.stopSpeech();a.tab=tab;a.showBook();});
      b.setSelected(tab.equals(a.tab));b.setContentDescription(tab+(tab.equals(a.tab)?", selected":""));
      b.setBackground(a.shape(tab.equals(a.tab)?(StudioSkin.active(a)?a.accent:a.line):a.card,12));
      b.setTextColor(tab.equals(a.tab)&&StudioSkin.active(a)?a.bg:a.accent);
      parent.addView(b,horizontal?new LinearLayout.LayoutParams(0,-2,1):new LinearLayout.LayoutParams(-1,-2));
    }
  }

  static void outline(MainActivity a,LinearLayout into){
    a.add(into,a.text("Pages",17,a.ink));
    JSONArray pages=BookStructure.active(a.book)?BookStructure.ordered(a.book):a.pages();
    for(int i=0;i<pages.length();i++){
      JSONObject page=pages.optJSONObject(i);if(page==null)continue;
      String label=PageMetadata.number(a.book,page)+"  "+PageMetadata.title(a.book,page);
      Button b=a.button(label,()->{a.flush();a.page=page;a.readLeafKey=null;if(!a.tab.equals("Read"))a.tab=page.optBoolean("autoBlank")?"Read":"Write";a.showBook();});
      b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);b.setMaxLines(3);b.setSelected(page==a.page);if(page==a.page)b.setBackground(a.shape(a.line,12));a.add(into,b);
    }
  }

  static void populateTools(MainActivity a,LinearLayout into){
    a.add(into,a.text("Book tools",18,a.ink));
    a.add(into,a.button(a.advancedMode?"Advanced · switch to Basic":"Basic · switch to Advanced",()->a.toggleAdvanced()));
    a.add(into,a.button("Book structure & pagination",()->BookUi.menu(a)));
    a.add(into,a.button("Layout & reflow",()->a.flow.menu()));
    a.add(into,a.button("Import into reflow",()->ReflowImport.menu(a)));
    if(a.advancedMode)a.add(into,a.button("Cover & page layout studio",()->a.designer.open()));
    a.add(into,a.button("Export",()->a.exportMenu()));
    a.add(into,a.button("Book details",()->a.bookDialog(a.book)));
    a.add(into,a.button("‹ Books",()->a.shelf()));
  }

  static void tools(MainActivity a){
    LinearLayout content=a.col();content.setPadding(a.dp(a.ui.cardPadding),a.dp(12),a.dp(a.ui.cardPadding),a.dp(12));
    ScrollView sc=new ScrollView(a);sc.addView(content);
    AlertDialog d=a.dialog().setTitle("Workspace tools").setView(sc).setNegativeButton("Close",null).create();
    // Dismiss this surface before launching another screen/dialog.
    LinearLayout items=a.col();populateTools(a,items);
    while(items.getChildCount()>0){View child=items.getChildAt(0);items.removeView(child);if(child instanceof Button){Button original=(Button)child;Button proxy=a.button(original.getText().toString(),()->{d.dismiss();original.performClick();});a.add(content,proxy);}else a.add(content,child);}
    d.show();Window w=d.getWindow();
    if(w!=null){if(a.ui.sizeClass==0){w.setGravity(Gravity.BOTTOM);w.setLayout(-1,Math.min(a.dp(620),(int)(a.getResources().getDisplayMetrics().heightPixels*.85f)));}else{w.setGravity(Gravity.CENTER);w.setLayout(a.dp(480),-2);}}
  }
}
