package com.acid.camera;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import com.xxxink.bridge.TerminalActivity;
import studio.ellis.archivedesk.CardCameraActivity;
import studio.ellis.archivedesk.WebspaceActivity;
import java.io.*;
import java.util.*;
import java.util.function.Consumer;

final class AcidHud {
    static final int IMPORT=101, EXPORT=102, CARD=103;
    private static final int GREEN=0xffdaff94, WHITE=0xfff3f8ff, BLUE=0xff9af5ff, NIGHT=0xff0b1320;
    private static final String[] PAGES={"Effects","Lenses","Tune","Export"};
    private final MainActivity camera;
    private FrameLayout hud, editor;
    private LinearLayout drawer, bottom, panel;
    private Button[] tabs;
    private Button workspace, shutter, gallery;
    private TextView editingStatus;
    private ImageView proof;
    private AcidProject project;
    private AcidProject.Format format;
    private int page=-1,slot, browseFrom, revision;
    private boolean drawerOpen, openDraft, exporting;
    private Runnable pendingRender;
    private FxView auditionView;
    private AcidProject.Edit pendingExport;
    private AcidProject exportProject;

    AcidHud(MainActivity camera) {
        this.camera=camera;
        try {format=AcidProject.Format.valueOf(camera.prefs.getString("hud-format","PHOTO"));}
        catch(IllegalArgumentException ignored) {format=AcidProject.Format.PHOTO;}
        openDraft=camera.prefs.getBoolean("hud-open-photo",false);
    }

    void build() {
        camera.root=new FrameLayout(camera);
        camera.root.setBackgroundColor(NIGHT);
        camera.setContentView(camera.root);
        camera.root.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30) {
                Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            } else v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        camera.stage=new FrameLayout(camera);
        camera.root.addView(camera.stage,new FrameLayout.LayoutParams(-1,-1));
        hud=new FrameLayout(camera);
        camera.root.addView(hud,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout top=column();
        LinearLayout heading=row();
        LinearLayout identity=column();
        TextView title=label("ACID ANARQUEE",19,GREEN);
        title.setTypeface(Typeface.create("sans-serif-condensed",Typeface.BOLD));
        identity.addView(title);
        camera.status=label("Allow camera to start",12,WHITE);
        camera.status.setMaxLines(2);
        camera.status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        identity.addView(camera.status);
        heading.addView(identity,new LinearLayout.LayoutParams(0,-2,1));
        workspace=chip("Workspace ↓",this::toggleWorkspace);
        heading.addView(workspace,new LinearLayout.LayoutParams(-2,dp(48)));
        gesture(workspace,(dx,dy)->{if(Math.abs(dy)>Math.abs(dx)) showWorkspace(dy>0);});
        heading.addView(chip("?",this::help),new LinearLayout.LayoutParams(dp(50),dp(48)));
        top.addView(heading);
        drawer=column();
        drawer.setVisibility(View.GONE);
        top.addView(drawer);
        top.setPadding(dp(9),dp(5),dp(7),dp(5));
        top.setBackground(glass());
        FrameLayout.LayoutParams topParams=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);
        topParams.setMargins(dp(9),dp(8),dp(9),0);
        hud.addView(top,topParams);

        bottom=column();
        bottom.setPadding(dp(7),dp(4),dp(7),dp(5));
        bottom.setBackground(glass());
        FrameLayout.LayoutParams bottomParams=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);
        bottomParams.setMargins(dp(9),0,dp(9),dp(8));
        hud.addView(bottom,bottomParams);
        panel=column();
        bottom.addView(panel);
        LinearLayout tabRow=row();
        tabs=new Button[PAGES.length];
        for(int index=0;index<PAGES.length;index++){
            final int dest=index;
            Button tab=chip(PAGES[index],()->showPage(page==dest?-1:dest));
            add(tabRow,tab);
            gesture(tab,(dx,dy)->{
                if(Math.abs(dx)>Math.abs(dy)) {
                    if(page!=4)showPage(Math.max(0,Math.min(PAGES.length-1,(page<0?dest:page)+(dx<0?1:-1))));
                } else if(dy>0)showPage(-1);else showPage(dest);
            });
            tabs[index]=tab;
        }
        bottom.addView(tabRow);
        LinearLayout actions=row();
        gallery=chip("Gallery ↑",()->showPage(page==4?-1:4));
        gallery.setContentDescription("Capture gallery");
        gesture(gallery,(dx,dy)->{if(Math.abs(dy)>Math.abs(dx))showPage(dy<0?4:-1);});
        add(actions,gallery);
        shutter=chip("Capture",this::capture);
        shutter.setTextColor(NIGHT);
        shutter.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xffefffc5,0xffb6fc66}));
        ((GradientDrawable)shutter.getBackground()).setCornerRadius(dp(19));
        actions.addView(shutter,new LinearLayout.LayoutParams(0,dp(56),1.35f));
        add(actions,chip("Import",()->camera.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .setType("image/*").addCategory(Intent.CATEGORY_OPENABLE),IMPORT)));
        bottom.addView(actions);
        camera.torch=chip("Torch",this::torch);
        camera.record=chip("Screen record",camera::recordScreen);
        camera.quick=column();
        showPage(-1);
    }

    void saveState(Bundle state) {
        state.putString("acid-edit",project==null?null:project.dir.getName());
        if(exportProject!=null&&pendingExport!=null) {
            state.putString("acid-export",exportProject.dir.getName());
            try{state.putString("acid-edit-data",pendingExport.json().toString());}
            catch(org.json.JSONException ignored){}
            state.putBoolean("acid-export-png",png);
        }
    }
    void restoreState(Bundle state) {
        if(state==null)return;
        File editing=AcidProject.original(camera,state.getString("acid-edit"));
        if(editing!=null)open(editing.getParentFile());
        File destination=AcidProject.original(camera,state.getString("acid-export"));
        if(destination!=null){
            try{
                exportProject=AcidProject.open(destination.getParentFile());
                pendingExport=AcidProject.Edit.parse(new org.json.JSONObject(state.getString("acid-edit-data")));
                png=state.getBoolean("acid-export-png");
            } catch(Exception ignored){exportProject=null;}
        }
    }

    private int dp(float value) {return camera.dp(value);}
    private LinearLayout column() {return camera.column();}
    private LinearLayout row() {return camera.row();}
    private GradientDrawable glass() {
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{0xec172333,0xe00b1420,0xed1d2434});
        d.setCornerRadius(dp(21));d.setStroke(dp(1),0x9eabc9dd);
        return d;
    }
    private TextView label(String text,int size,int color) {
        TextView v=new TextView(camera);v.setText(text);v.setTextSize(size);v.setTextColor(color);
        return v;
    }
    private Button chip(String text,Runnable action) {
        Button b=new Button(camera);b.setText(text);b.setAllCaps(false);b.setTextSize(12);b.setTextColor(WHITE);
        b.setGravity(Gravity.CENTER);b.setPadding(dp(3),0,dp(3),0);
        b.setMinWidth(0);b.setMinimumWidth(0);
        b.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x659ec8db),glass(),null));
        b.setOnClickListener(v->action.run());
        return b;
    }
    private void add(LinearLayout row,View view) {
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,dp(48),1);
        params.setMargins(dp(2),dp(2),dp(2),dp(2));
        row.addView(view,params);
    }
    private void text(LinearLayout parent,String text) {
        TextView v=label(text,13,WHITE);v.setPadding(dp(5),dp(5),dp(5),dp(3));parent.addView(v);
    }
    interface Swipe {void run(float dx,float dy);}
    private void gesture(View v,Swipe swipe) {
        v.setOnTouchListener(new View.OnTouchListener(){
            float x,y;
            public boolean onTouch(View target,android.view.MotionEvent event) {
                if(event.getActionMasked()==android.view.MotionEvent.ACTION_DOWN){x=event.getRawX();y=event.getRawY();}
                if(event.getActionMasked()==android.view.MotionEvent.ACTION_UP) {
                    float dx=event.getRawX()-x,dy=event.getRawY()-y;
                    if(Math.max(Math.abs(dx),Math.abs(dy))>dp(36)){
                        target.setPressed(false);swipe.run(dx,dy);return true;
                    }
                }
                return false;
            }
        });
    }

    void refresh() {
        if(shutter==null)return;
        shutter.setText(format==AcidProject.Format.CARD?"Scan card":"Capture");
        shutter.setContentDescription(format==AcidProject.Format.CARD?"Open calibrated card scanner":"Capture to "+format.label);
        if(page>=0&&page!=4)showPage(page);
    }
    private void toggleWorkspace(){showWorkspace(!drawerOpen);}
    private void showWorkspace(boolean open) {
        drawerOpen=open;workspace.setText(open?"Workspace ↑":"Workspace ↓");
        drawer.setVisibility(open?View.VISIBLE:View.GONE);
        drawer.removeAllViews();
        if(!open)return;
        showPage(-1);
        ScrollView scroll=new ScrollView(camera);
        drawer.addView(scroll,new LinearLayout.LayoutParams(-1,dp(254)));
        LinearLayout links=column();
        scroll.addView(links);
        linkRow(links,"Opportunity desk",()->dashboard("wide"),"Lead desk",()->dashboard("leads"));
        linkRow(links,"Image editing",this::latest,"Ingestion",()->dashboard("albums"));
        linkRow(links,"Authoring Studio",()->dashboard("studio"),"Workdesk",()->dashboard("workdesk"));
        linkRow(links,"Trading cards",()->dashboard("cards"),"Card scanner",this::scanCard);
        linkRow(links,"Merch",()->dashboard("merch"),"Affiliates",()->dashboard("affiliates"));
        linkRow(links,"777 Digital Foundry",()->nativeModule(com.xxxink.foundry.FoundryActivity.class),
            "Termux packs",()->nativeModule(com.xxxink.bridge.SuperpowerActivity.class));
        linkRow(links,"777 Hosting",()->nativeModule(WebspaceActivity.class),"Termux tools",()->nativeModule(TerminalActivity.class));
        linkRow(links,"Systems",()->dashboard("systems"),"Launch plan",()->dashboard("launch"));
        linkRow(links,"Bookloom",()->nativeModule(studio.bookloom.MainActivity.class),"Sensor lab",()->nativeModule(SensorLabActivity.class));
    }
    private void linkRow(LinearLayout links,String a,Runnable first,String b,Runnable next) {
        LinearLayout line=row();add(line,chip(a,first));add(line,chip(b,next));links.addView(line);
    }
    private void dashboard(String route){showWorkspace(false);camera.openDashboard(route);}
    private void nativeModule(Class<?> type) {
        showWorkspace(false);
        Intent intent=new Intent(camera,type);
        if(type==TerminalActivity.class||type==WebspaceActivity.class)camera.openDocked(intent);
        else camera.startActivity(intent);
    }
    private void help(){
        new AlertDialog.Builder(camera).setTitle("ACID HUD gestures").setMessage(
            "Pull down Workspace to find Studio tools. Swipe across the bottom handles to change panels. Swipe up on Gallery to review captures.\n\nTap the viewfinder to focus, pinch to zoom, and double-tap for lens effects. Swipe along the effects strip to preview looks. Tap a name to keep it in the selected slot.\n\nChoose Export to set what happens when you capture. Project edits and undo history are saved with the photo.")
            .setPositiveButton("Got it",null).show();
    }

    private void showPage(int dest) {
        clearAudition();
        page=dest;
        if(page>=0&&drawerOpen)showWorkspace(false);
        panel.removeAllViews();
        for(int i=0;i<tabs.length;i++){
            tabs[i].setSelected(i==page);tabs[i].setTextColor(i==page?GREEN:WHITE);
        }
        gallery.setSelected(page==4);gallery.setTextColor(page==4?GREEN:WHITE);
        if(page==4){gallery();return;}
        if(page<0)return;
        MainActivity.Feed feed=camera.active;
        switch(page) {
            case 0:
                if(feed==null){text(panel,"Select a camera to preview effects.");break;}
                effectControls(panel,feed.fx.state,slot,next->{slot=next;showPage(0);},updated->{
                    feed.fx.state=updated;feed.fx.resetHistory();feed.save();showPage(0);
                },candidate->{
                    auditionView=feed.fx;
                    FxState preview=feed.fx.state.copy();
                    camera.fxCatalog.assign(preview.slots[slot],candidate);
                    preview.bypass=false;
                    feed.fx.audition(preview);
                });
                LinearLayout extra=row();
                add(extra,chip("Advanced FX",()->{clearAudition();camera.fxToolkit(feed,feed.fx);}));
                add(extra,chip(feed.compare==null?"Compare A/B":"Close B",()->{camera.toggleCompare(feed);showPage(0);}));
                panel.addView(extra);
                break;
            case 1:
                if(feed==null||camera.lenses.isEmpty()){text(panel,"Camera unavailable. Check Android camera permission.");break;}
                LinearLayout lensStrip=strip(panel);
                for(Lens lens:camera.lenses) wideChip(lensStrip,lens.label(),lens==feed.lens,()->camera.setMain(lens));
                linkRow(panel,"Second window",()->camera.chooseLens(true),"Device report",camera::showReport);
                break;
            case 2:
                if(feed==null){text(panel,"Select a camera to tune.");break;}
                if(camera.quick.getParent()!=null)((android.view.ViewGroup)camera.quick.getParent()).removeView(camera.quick);
                panel.addView(camera.quick);
                LinearLayout controls=row();
                if(camera.torch.getParent()!=null)((android.view.ViewGroup)camera.torch.getParent()).removeView(camera.torch);
                add(controls,camera.torch);add(controls,chip("Advanced",camera::toolkit));
                if(camera.record.getParent()!=null)((android.view.ViewGroup)camera.record.getParent()).removeView(camera.record);
                add(controls,camera.record);panel.addView(controls);
                break;
            case 3: exports();break;
        }
    }
    private LinearLayout strip(LinearLayout target) {
        HorizontalScrollView scroll=new HorizontalScrollView(camera);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout content=row();scroll.addView(content);target.addView(scroll);
        return content;
    }
    private void wideChip(LinearLayout row,String name,boolean selected,Runnable action) {
        Button b=chip(name,action);
        b.setSelected(selected);
        b.setPadding(dp(12),0,dp(12),0);
        if(selected)b.setTextColor(GREEN);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,dp(48));
        p.setMargins(dp(2),dp(2),dp(2),dp(2));row.addView(b,p);
    }
    private void effectControls(LinearLayout container,FxState state,int selected,
            Consumer<Integer> chooseSlot,Consumer<FxState> change,Consumer<Integer> audition) {
        LinearLayout slots=row();
        for(int index=0;index<state.slots.length;index++){
            final int s=index;
            Button b=chip((index+1)+" · "+camera.fxCatalog.name(state.slots[index].id),()->chooseSlot.accept(s));
            b.setMaxLines(2);b.setSelected(index==selected);
            if(index==selected)b.setTextColor(GREEN);
            add(slots,b);
        }
        container.addView(slots);
        HorizontalScrollView scroller=audition==null?new HorizontalScrollView(camera):new AuditionStrip();
        scroller.setHorizontalScrollBarEnabled(false);
        LinearLayout effects=row();
        scroller.addView(effects);container.addView(scroller);
        for(int id=0;id<FxState.COUNT;id++){
            final int choice=id;
            wideChip(effects,camera.fxCatalog.name(id),state.slots[selected].id==id,()->{
                int horizontal=((HorizontalScrollView)effects.getParent()).getScrollX();
                FxState copy=state.copy();
                camera.fxCatalog.assign(copy.slots[selected],choice);copy.bypass=false;change.accept(copy);
                LinearLayout updated=container==panel?panel:editorControls;
                if(updated!=null&&updated.getChildCount()>1&&updated.getChildAt(1) instanceof HorizontalScrollView){
                    HorizontalScrollView scroll=(HorizontalScrollView)updated.getChildAt(1);
                    scroll.post(()->scroll.scrollTo(horizontal,0));
                }
            });
        }
        HorizontalScrollView scroll=(HorizontalScrollView)effects.getParent();
        if(audition!=null) {
            TextView feedback=label("Swipe to preview · tap to keep",12,BLUE);
            feedback.setPadding(dp(5),dp(3),0,0);
            container.addView(feedback);
            ((AuditionStrip)scroll).preview=id->{
                audition.accept(id);
                feedback.setText("Preview: "+camera.fxCatalog.name(id)+" · tap to keep");
            };
        }
        int selectedId=state.slots[selected].id;
        scroll.post(()->{View item=effects.getChildAt(selectedId);if(item!=null)scroll.scrollTo(item.getLeft(),0);});
    }
    private void clearAudition() {
        if(auditionView!=null){auditionView.audition(null);auditionView=null;}
    }
    private final class AuditionStrip extends HorizontalScrollView {
        Consumer<Integer> preview;
        boolean swiping,scheduled;
        int last=-1;
        final Runnable candidate=()->{
            scheduled=false;
            if(!isAttachedToWindow()||page!=0||preview==null||getChildCount()==0)return;
            LinearLayout effects=(LinearLayout)getChildAt(0);
            int target=getScrollX()+getWidth()/2;
            for(int i=0;i<effects.getChildCount();i++){
                View item=effects.getChildAt(i);
                if(item.getRight()>target){
                    if(i!=last){last=i;preview.accept(i);}
                    return;
                }
            }
        };
        AuditionStrip(){super(camera);}
        @Override public boolean onInterceptTouchEvent(android.view.MotionEvent event){
            boolean intercepted=super.onInterceptTouchEvent(event);
            if(intercepted&&event.getActionMasked()==android.view.MotionEvent.ACTION_MOVE)swiping=true;
            return intercepted;
        }
        @Override public boolean onTouchEvent(android.view.MotionEvent event){
            if(event.getActionMasked()==android.view.MotionEvent.ACTION_MOVE)swiping=true;
            return super.onTouchEvent(event);
        }
        @Override protected void onScrollChanged(int x,int y,int before,int previous){
            super.onScrollChanged(x,y,before,previous);
            if(x==before||!swiping||scheduled)return;
            scheduled=true;postDelayed(candidate,65);
        }
        @Override protected void onDetachedFromWindow(){removeCallbacks(candidate);super.onDetachedFromWindow();}
    }
    private void torch() {
        MainActivity.Feed feed=camera.active;
        if(feed==null)return;
        if(!feed.lens.flash()){camera.message("This lens does not expose a torch");return;}
        feed.torchOn=!feed.torchOn;feed.repeat();camera.refreshQuick();
    }
    private void exports() {
        LinearLayout choices=strip(panel);
        for(AcidProject.Format item:AcidProject.Format.values())wideChip(choices,item.label,item==format,()->{
            format=item;
            camera.prefs.edit().putString("hud-format",format.name()).apply();refresh();
            LinearLayout selected=(LinearLayout)((HorizontalScrollView)panel.getChildAt(0)).getChildAt(0);
            selected.post(()->{if(selected.getParent() instanceof HorizontalScrollView)((HorizontalScrollView)selected.getParent()).scrollTo(selected.getChildAt(item.ordinal()).getLeft(),0);});
        });
        int selectedFormat=format.ordinal();
        choices.post(()->{if(choices.getParent() instanceof HorizontalScrollView)((HorizontalScrollView)choices.getParent()).scrollTo(choices.getChildAt(selectedFormat).getLeft(),0);});
        text(panel,format==AcidProject.Format.CARD?"Shutter opens the calibrated card scanner.":"Capture keeps an original and a revisable draft.");
        if(format==AcidProject.Format.PHOTO)
            panel.addView(chip(openDraft?"Open editor after photo: On":"Open editor after photo: Off",()->{
                openDraft=!openDraft;camera.prefs.edit().putBoolean("hud-open-photo",openDraft).apply();showPage(3);
            }),new LinearLayout.LayoutParams(-1,dp(48)));
    }
    private void capture() {
        if(format==AcidProject.Format.CARD){scanCard();return;}
        if(camera.active==null){camera.message("Camera unavailable. Gallery and Workspace are open.");return;}
        if(auditionView!=null)showPage(0);
        camera.active.snap();
    }
    private void scanCard() {
        showWorkspace(false);showPage(-1);
        camera.startActivityForResult(new Intent(camera,CardCameraActivity.class).putExtra("returnPhoto",true),CARD);
    }
    AcidProject.Format captureFormat(){return format;}
    boolean autoEdit(AcidProject.Format captured){return captured!=AcidProject.Format.PHOTO||openDraft;}
    void captured(AcidProject value,boolean auto){
        if(!camera.resumed||camera.dashboardOpen||camera.isFinishing()||camera.isDestroyed()){
            return;
        }
        if(auto&&editor==null)openEditor(value);
        else if(page==4)showPage(4);
    }
    private File[] folders(){
        File[] files=AcidProject.library(camera).listFiles(f->f.isDirectory()&&f.getName().matches("[0-9]{13}-[a-f0-9-]{36}")&&new File(f,"draft.json").isFile());
        if(files==null)return new File[0];
        Arrays.sort(files,Comparator.comparing(File::getName).reversed());
        return files;
    }
    private void gallery() {
        File[] files=folders();
        if(files.length==0){text(panel,"New captures and imported images appear here.");return;}
        int start=Math.min(browseFrom,Math.max(0,files.length-1));
        int end=Math.min(start+30,files.length);
        LinearLayout pictures=strip(panel);
        for(int i=start;i<end;i++){
            File file=files[i];
            ImageButton button=new ImageButton(camera);
            button.setBackground(glass());button.setScaleType(ImageView.ScaleType.CENTER_CROP);
            button.setPadding(dp(2),dp(2),dp(2),dp(2));
            Bitmap thumb=BitmapFactory.decodeFile(new File(file,"thumbnail.jpg").getPath());
            if(thumb!=null)button.setImageBitmap(thumb);
            long when=Long.parseLong(file.getName().substring(0,file.getName().indexOf('-')));
            button.setContentDescription("Edit "+new java.text.SimpleDateFormat("MMM d, HH:mm:ss",Locale.getDefault()).format(new Date(when)));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(78),dp(78));p.setMargins(dp(2),0,dp(2),0);
            pictures.addView(button,p);button.setOnClickListener(v->open(file));
        }
        LinearLayout navigation=row();
        if(start>0)add(navigation,chip("Newer",()->{browseFrom=Math.max(0,start-30);showPage(4);}));
        if(end<files.length)add(navigation,chip("Older",()->{browseFrom=end;showPage(4);}));
        if(navigation.getChildCount()>0)panel.addView(navigation);
    }
    private void open(File file) {
        try{openEditor(AcidProject.open(file));}
        catch(Exception error){camera.message("Cannot open draft: "+error.getMessage());}
    }
    private void latest() {
        showWorkspace(false);
        File[] files=folders();
        if(files.length==0){showPage(4);return;}
        open(files[0]);
    }

    private LinearLayout editorControls;
    private int editSlot;
    private boolean parameters;
    private void openEditor(AcidProject value) {
        showWorkspace(false);showPage(-1);camera.dismissToolkit();closeEditor();
        project=value;editSlot=0;parameters=false;
        editor=new FrameLayout(camera);
        editor.setBackgroundColor(0xe90a111c);
        FrameLayout.LayoutParams layer=new FrameLayout.LayoutParams(-1,-1);
        camera.root.addView(editor,layer);
        LinearLayout content=column();
        content.setPadding(dp(9),dp(7),dp(9),dp(7));
        editor.addView(content,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout heading=row();
        add(heading,chip("Camera",this::closeEditor));
        add(heading,chip("Undo",()->history(-1)));add(heading,chip("Redo",()->history(1)));
        add(heading,chip("Export",this::chooseDestination));content.addView(heading);
        proof=new ImageView(camera);proof.setScaleType(ImageView.ScaleType.FIT_CENTER);
        proof.setContentDescription("Edited image preview");proof.setImageURI(Uri.fromFile(project.thumb()));
        FrameLayout canvas=new FrameLayout(camera);
        canvas.addView(proof,new FrameLayout.LayoutParams(-1,-1));
        AcidLiveTile live=new AcidLiveTile(camera,camera::dockFrame,this::closeEditor);
        FrameLayout.LayoutParams tile=new FrameLayout.LayoutParams(dp(92),dp(57),Gravity.TOP|Gravity.END);
        tile.setMargins(0,dp(3),dp(3),0);
        canvas.addView(live,tile);
        content.addView(canvas,new LinearLayout.LayoutParams(-1,0,1));
        editingStatus=label("Preparing preview",12,BLUE);editingStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(editingStatus);
        ScrollView scroll=new ScrollView(camera);scroll.setFillViewport(true);
        content.addView(scroll,new LinearLayout.LayoutParams(-1,dp(228)));
        editorControls=column();editorControls.setBackground(glass());scroll.addView(editorControls);
        updateEditor();
    }
    private void updateEditor() {
        if(editor==null)return;
        AcidProject.Edit edit=project.current();
        editorControls.removeAllViews();
        effectControls(editorControls,edit.fx,editSlot,index->{editSlot=index;parameters=true;updateEditor();},
            updated->{edit.fx=updated;commit(edit);},null);
        linkRow(editorControls,edit.format.label,this::formatEdit,"Text & crop",this::layoutEdit);
        linkRow(editorControls,parameters?"Hide FX sliders":"FX sliders",()->{parameters=!parameters;updateEditor();},
            edit.scale==1?"Output size: standard":"Output size: enhanced",()->{
                edit.scale=edit.scale==1?2:1;
                commit(edit);
            });
        Runnable showOriginal=()->{
            revision++;
            proof.setImageURI(Uri.fromFile(project.thumb()));
            editingStatus.setText("Original preview · Tap Review draft to restore edits");
        };
        linkRow(editorControls,"View original",showOriginal,"Review draft",this::renderPreview);
        linkRow(editorControls,"Use in Studio",()->handoff("studio"),"Queue in Ingestion",()->handoff("albums"));
        editorControls.addView(chip("Process in Termux",()->camera.openDocked(
            new Intent(camera,TerminalActivity.class).putExtra("acid-capture",project.dir.getName()))),
            new LinearLayout.LayoutParams(-1,dp(48)));
        if(parameters) {
            FxState.Slot fx=edit.fx.slots[editSlot];
            slider(editorControls,"Mix",100,Math.round(fx.mix*100),p->{fx.mix=p/100f;commit(edit);});
            for(int i=0;i<3;i++){
                final int index=i;
                String parameter=camera.fxCatalog.effect(fx.id).optJSONArray("parameters").optString(i,"Reserved");
                if(!parameter.equals("Reserved"))slider(editorControls,parameter,100,Math.round(fx.p[i]*100),
                    p->{fx.p[index]=p/100f;commit(edit);});
            }
        }
        renderPreview();
    }
    private void handoff(String route) {
        String id=project.dir.getName();
        camera.openDashboard(route,id);
    }
    private void slider(LinearLayout group,String label,int max,int progress,Consumer<Integer> released) {
        text(group,label);
        SeekBar bar=new SeekBar(camera);bar.setContentDescription(label);bar.setMax(max);bar.setProgress(progress);
        group.addView(bar,new LinearLayout.LayoutParams(-1,dp(48)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar value){}
            public void onStopTrackingTouch(SeekBar value){released.accept(value.getProgress());}
            public void onProgressChanged(SeekBar value,int progress,boolean byUser){
                if(byUser&&!value.isPressed())released.accept(progress);
            }
        });
    }
    private void commit(AcidProject.Edit edit) {
        try{project.commit(edit);updateEditor();}
        catch(Exception error){camera.message("Cannot save draft: "+error.getMessage());}
    }
    private void history(int by) {
        try{if(project.step(by))updateEditor();else editingStatus.setText(by<0?"No earlier edit":"No later edit");}
        catch(Exception error){camera.message("Cannot save draft history: "+error.getMessage());}
    }
    private void formatEdit(){
        AcidProject.Format[] formats=AcidProject.Format.values();
        String[] labels=new String[formats.length-1];
        for(int i=0;i<labels.length;i++)labels[i]=formats[i].label;
        AcidProject.Edit edit=project.current();
        new AlertDialog.Builder(camera).setTitle("Deliverable format").setItems(labels,(dialog,index)->{
            edit.format=formats[index];commit(edit);
        }).setNegativeButton("Cancel",null).show();
    }
    private void layoutEdit(){
        AcidProject.Edit edit=project.current();
        LinearLayout fields=column();fields.setPadding(dp(14),0,dp(14),0);
        EditText title=entry(fields,"Title",edit.title,95),subtitle=entry(fields,"Subtitle",edit.subtitle,120);
        SeekBar horizontal=crop(fields,"Horizontal crop",edit.x),vertical=crop(fields,"Vertical crop",edit.y);
        new AlertDialog.Builder(camera).setTitle("Composition").setView(fields).setNegativeButton("Cancel",null)
            .setPositiveButton("Apply",(dialog,which)->{
                edit.title=title.getText().toString();edit.subtitle=subtitle.getText().toString();
                edit.x=horizontal.getProgress();edit.y=vertical.getProgress();commit(edit);
            }).show();
    }
    private EditText entry(LinearLayout target,String hint,String value,int length) {
        EditText edit=new EditText(camera);edit.setHint(hint);edit.setText(value);edit.setSingleLine(true);
        edit.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(length)});
        target.addView(edit);return edit;
    }
    private SeekBar crop(LinearLayout target,String hint,int value) {
        text(target,hint);
        SeekBar bar=new SeekBar(camera);bar.setContentDescription(hint);bar.setMax(100);bar.setProgress(value);target.addView(bar);
        return bar;
    }
    private void renderPreview() {
        if(editor==null)return;
        if(pendingRender!=null)camera.io.removeCallbacks(pendingRender);
        int request=++revision;
        AcidProject source=project;AcidProject.Edit edit=source.current();
        editingStatus.setText("Rendering "+edit.format.label);
        pendingRender=()->{
            try{
                Bitmap bitmap=source.render(camera,edit,false);
                camera.handler.post(()->{
                    if(editor==null||request!=revision){bitmap.recycle();return;}
                    proof.setImageBitmap(bitmap);
                    editingStatus.setText(edit.fx.temporal()?"Draft saved · motion FX use a still frame":"Draft saved");
                });
            }catch(Exception|OutOfMemoryError error){
                camera.handler.post(()->{
                    if(editor!=null&&request==revision)editingStatus.setText("Preview failed: "+error.getMessage());
                });
            }
        };
        camera.io.postDelayed(pendingRender,45);
    }
    private void chooseDestination() {
        if(exporting)return;
        AcidProject.Edit edit=project.current();
        new AlertDialog.Builder(camera).setTitle("Export "+edit.format.label).setItems(new String[]{"JPEG","PNG"},(dialog,choice)->{
            pendingExport=edit;exportProject=project;
            String extension=choice==0?"jpg":"png";
            camera.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .setType(choice==0?"image/jpeg":"image/png")
                .addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_TITLE,"ACID-"+edit.format.name().toLowerCase(Locale.ROOT)+"-"+System.currentTimeMillis()+"."+extension)
                ,EXPORT);
            png=choice==1;
        }).setNegativeButton("Cancel",null).show();
    }
    private boolean png;
    boolean handleResult(int request,int result,Intent intent) {
        if(request!=IMPORT&&request!=EXPORT&&request!=CARD)return false;
        if(result!=android.app.Activity.RESULT_OK||intent==null){
            if(request==EXPORT){pendingExport=null;exportProject=null;}
            return true;
        }
        if(request==EXPORT){
            if(pendingExport==null||exportProject==null||intent.getData()==null){
                camera.message("Open the saved draft and retry export.");return true;
            }
            AcidProject source=exportProject;AcidProject.Edit edit=pendingExport;boolean asPng=png;
            Uri destination=intent.getData();
            pendingExport=null;exportProject=null;exporting=true;
            camera.io.post(()->{
                try {
                    Bitmap bitmap=source.render(camera,edit,true);
                    int w=bitmap.getWidth(),h=bitmap.getHeight();
                    try(OutputStream out=camera.getContentResolver().openOutputStream(destination,"w")){
                        if(out==null||!bitmap.compress(asPng?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.JPEG,97,out))
                            throw new IOException("Cannot write image");
                    } finally {bitmap.recycle();}
                    camera.handler.post(()->{exporting=false;camera.message("Exported "+w+" × "+h);});
                } catch(Exception|OutOfMemoryError error){
                    camera.handler.post(()->{exporting=false;camera.message("Export failed: "+error.getMessage());});
                }
            });
            return true;
        }
        if(request==CARD) {
            String image=intent.getStringExtra("image");
            if(image!=null){
                File card=new File(new File(camera.getFilesDir(),"card-originals"),image);
                if(image.matches("[a-f0-9-]{36}\\.jpg"))camera.io.post(()->{
                    try(InputStream in=new FileInputStream(card)){
                        AcidProject.create(camera,in,new AcidProject.Edit());
                    }catch(Exception|OutOfMemoryError error){camera.message("Card accepted, but the HUD gallery copy failed");}
                });
                camera.startActivity(new Intent(camera,studio.ellis.archivedesk.RasterActivity.class).putExtra("image",image));
            }
            return true;
        }
        Uri source=intent.getData();if(source==null)return true;
        AcidProject.Edit edit=new AcidProject.Edit();
        edit.format=format==AcidProject.Format.CARD?AcidProject.Format.PHOTO:format;
        if(camera.active!=null)edit.fx=camera.active.fx.state.copy();
        camera.io.post(()->{
            try(InputStream in=camera.getContentResolver().openInputStream(source)) {
                if(in==null)throw new IOException("Image could not be read");
                AcidProject imported=AcidProject.create(camera,in,edit);
                camera.handler.post(()->captured(imported,true));
            }catch(Exception|OutOfMemoryError error){camera.message("Import failed: "+error.getMessage());}
        });
        return true;
    }
    private void closeEditor() {
        if(editor==null)return;
        revision++;
        if(pendingRender!=null)camera.io.removeCallbacks(pendingRender);
        camera.root.removeView(editor);editor=null;project=null;proof=null;
    }
    boolean back() {
        if(editor!=null){closeEditor();return true;}
        if(drawerOpen){showWorkspace(false);return true;}
        if(page>=0){showPage(-1);return true;}
        return false;
    }
}
