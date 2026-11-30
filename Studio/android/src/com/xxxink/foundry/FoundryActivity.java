package com.xxxink.foundry;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.xxxink.bridge.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.json.*;

public final class FoundryActivity extends Activity {
    private static final int IMPORT=201,EXPORT=202;
    private static final int GREEN=0xffdbff9a, INK=0xff111825, WHITE=0xffedf5ff;
    private final ExecutorService disk=Executors.newSingleThreadExecutor();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private DraftStore store;
    private FoundryJobs jobs;
    private DraftStore.Revision revision,exporting;
    private String branch="main",page="index.html";
    private TextView heading,status,selection;
    private FoundryPreview preview,comparison;
    private FrameLayout viewport,extra;
    private LinearLayout previews;
    private JSONObject picked;
    private String source;
    private int width;
    private boolean busy,drag,nest,visible;
    private long generation;
    private interface Work<T>{T run()throws Exception;}

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        if(saved!=null){branch=saved.getString("branch","main");page=saved.getString("page","index.html");width=saved.getInt("width");}
        build();
        run(()->{
            store=new DraftStore(new File(getFilesDir(),"foundry"));
            jobs=new FoundryJobs(store);
            if(store.branches().isEmpty())store.seed(FoundrySeed.load(this));
            return store.head(branch);
        },value->{
            try{
                preview=new FoundryPreview(this,store);
                viewport.addView(preview);
                viewport.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fit());
                display(value);
            }catch(IOException ex){notice(ex.getMessage());}
        });
    }
    @Override protected void onSaveInstanceState(Bundle saved){
        saved.putString("branch",branch);saved.putString("page",page);saved.putInt("width",width);
        super.onSaveInstanceState(saved);
    }
    private int dp(int amount){return Math.round(amount*getResources().getDisplayMetrics().density);}
    private LinearLayout col(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private TextView text(String value,int size,int color){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);
        t.setPadding(dp(7),dp(4),dp(7),dp(4));return t;
    }
    private Button button(String label,Runnable action){
        Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setTextColor(WHITE);
        b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setOnClickListener(v->action.run());return b;
    }
    private LinearLayout bar(LinearLayout parent){
        HorizontalScrollView scroll=new HorizontalScrollView(this);scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row=new LinearLayout(this);scroll.addView(row);parent.addView(scroll);return row;
    }
    private void build(){
        LinearLayout root=col();root.setBackgroundColor(INK);
        root.setOnApplyWindowInsetsListener((view,insets)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                view.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            }else view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout top=new LinearLayout(this);
        heading=text("777 Digital Foundry",20,GREEN);top.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        top.addView(button("?",this::help));
        top.addView(button("Close",this::finish));root.addView(top);
        LinearLayout first=bar(root);
        first.addView(button("Pages",this::pages));first.addView(button("Source",this::sourcePicker));
        first.addView(button("Branches",this::branches));first.addView(button("Undo",()->step(false)));
        first.addView(button("Redo",()->step(true)));first.addView(button("Width",this::width));
        first.addView(button("Compare",this::compare));
        LinearLayout second=bar(root);
        second.addView(button("X-Ray",this::inspect));second.addView(button("Edit text",this::textEdit));second.addView(button("Style / resize",this::style));
        second.addView(button("Move / nest",this::movement));second.addView(button("Widgets",this::widgets));
        second.addView(button("Tools",this::tools));second.addView(button("Publish / roll back",this::publication));
        previews=new LinearLayout(this);previews.setOrientation(LinearLayout.VERTICAL);
        viewport=new FrameLayout(this);viewport.setBackgroundColor(0xff202b38);
        previews.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));
        root.addView(previews,new LinearLayout.LayoutParams(-1,0,1));
        selection=text("Tap an element to inspect or edit it",12,WHITE);root.addView(selection);
        status=text("Opening private drafts…",12,GREEN);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(status);setContentView(root);
    }
    private void help(){
        new AlertDialog.Builder(this).setTitle("Working in Foundry")
            .setMessage("Tap an element, then use X-Ray, Edit text or Style. Move / nest enables drag-and-drop in the preview. Source edits preserve original scripts. The isolated draft preview disables those scripts and network access.\\n\\nUse Tools to import a static ZIP or inspect site links. Compare another branch or your last release. Publish promotes one validated revision to the experimental loopback server.")
            .setPositiveButton("Done",null).show();
    }
    private void notice(String status){this.status.setText(status==null?"Operation failed":status);}
    private <T> void run(Work<T> task,Consumer<T> finish){
        if(busy){notice("Wait for the current operation");return;}
        busy=true;
        disk.execute(()->{
            try{
                T value=task.run();handler.post(()->{busy=false;if(!isDestroyed())finish.accept(value);});
            }catch(Exception|OutOfMemoryError error){
                handler.post(()->{busy=false;if(!isDestroyed())notice(error.getMessage());});
            }
        });
    }
    private boolean ready(){if(revision!=null&&!busy)return true;notice("Draft is still loading");return false;}
    private void display(DraftStore.Revision rev){
        revision=rev;
        if(!rev.files.containsKey(page))page="index.html";
        final String selectedPage=page;
        run(()->store.source(rev,selectedPage),html->{
            try{
                source=html;picked=null;drag=false;generation++;
                preview.show(rev,selectedPage,html);fit();
                heading.setText("Foundry  ·  "+branch);
                selection.setText("Tap an element · "+page);
                notice("Private draft · "+rev.id.substring(0,9));
            }catch(IOException e){notice(e.getMessage());}
        });
    }
    private void fit(){
        if(preview==null||viewport.getWidth()<1||viewport.getHeight()<1)return;
        int chosen=width==0?viewport.getWidth():dp(width);
        float scale=Math.min(1,viewport.getWidth()/(float)chosen);
        FrameLayout.LayoutParams layout=new FrameLayout.LayoutParams(chosen,Math.round(viewport.getHeight()/scale));
        preview.setPivotX(0);preview.setPivotY(0);preview.setScaleX(scale);preview.setScaleY(scale);
        preview.setTranslationX((viewport.getWidth()-chosen*scale)/2);
        preview.setLayoutParams(layout);
    }
    private void menu(String title,List<String> labels,java.util.function.IntConsumer choice){
        new AlertDialog.Builder(this).setTitle(title).setItems(labels.toArray(new String[0]),(d,i)->choice.accept(i))
            .setNegativeButton("Close",null).show();
    }
    private void input(String title,String hint,String initial,boolean multi,Consumer<String> finish){
        EditText field=new EditText(this);field.setHint(hint);field.setText(initial);field.setSingleLine(!multi);
        if(multi){field.setMinLines(5);field.setMaxLines(14);field.setGravity(Gravity.TOP);}
        new AlertDialog.Builder(this).setTitle(title).setView(field).setNegativeButton("Cancel",null)
            .setPositiveButton("Apply",(d,i)->finish.accept(field.getText().toString())).show();
    }
    private void confirm(String title,String details,Runnable action){
        new AlertDialog.Builder(this).setTitle(title).setMessage(details).setNegativeButton("Cancel",null)
            .setPositiveButton("Confirm",(d,i)->action.run()).show();
    }
    private void pages(){
        if(!ready())return;
        List<String> pages=new ArrayList<>();
        for(String path:revision.files.keySet())if(DraftStore.isHtml(path))pages.add(path);
        menu("HTML pages",pages,i->{page=pages.get(i);display(revision);});
    }
    private void width(){
        List<String> items=Arrays.asList("Fit phone","390 px","768 px","1024 px");
        menu("Responsive viewport",items,i->{width=new int[]{0,390,768,1024}[i];fit();});
    }
    private void branches(){
        if(!ready())return;
        run(()->store.branches(),names->{
            names.add("Create branch from this draft");
            menu("Draft branches",names,i->{
                if(i==names.size()-1)input("New draft branch","name", "",false,name->
                    run(()->{store.fork(name,revision.id);return store.head(name);},rev->{branch=name;display(rev);}));
                else {String next=names.get(i);run(()->store.head(next),rev->{branch=next;display(rev);});}
            });
        });
    }
    private void step(boolean redo){
        if(!ready())return;
        final String expected=revision.id, selectedBranch=branch;
        run(()->store.step(selectedBranch,expected,redo),this::display);
    }
    private void compare(){
        if(!ready())return;
        if(comparison!=null){previews.removeView(extra);comparison.destroy();comparison=null;extra=null;return;}
        run(()->store.branches(),options->{
            options.add(0,"Last released revision");
            menu("Compare the current page with",options,index->{
                String file=page;DraftStore.Revision current=revision;
                run(()->{
                    String ref=index==0?store.published():store.head(options.get(index)).id;
                    if(ref==null)throw new IOException("Publish a release first");
                    DraftStore.Revision alt=store.revision(ref);
                    return new Object[]{alt,store.source(alt,file),delta(current,alt)};
                },result->{
                    try{
                        comparison=new FoundryPreview(this,store);
                        extra=new FrameLayout(this);extra.addView(comparison,new FrameLayout.LayoutParams(-1,-1));
                        previews.addView(extra,new LinearLayout.LayoutParams(-1,0,1));
                        comparison.show((DraftStore.Revision)result[0],file,(String)result[1]);
                        notice((String)result[2]);
                    }catch(IOException e){notice(e.getMessage());}
                });
            });
        });
    }
    private static String delta(DraftStore.Revision a,DraftStore.Revision b){
        int changed=0,only=0;
        for(String name:a.files.keySet())if(!Objects.equals(a.files.get(name),b.files.get(name)))changed++;
        for(String name:b.files.keySet())if(!a.files.containsKey(name))only++;
        return changed+" files differ in this draft · "+only+" only in comparison";
    }
    private void sourcePicker(){
        if(!ready())return;
        List<String> names=new ArrayList<>();
        for(String file:revision.files.keySet())if(DraftStore.text(file))names.add(file);
        names.add(0,"New source file");
        menu("Source files",names,index->{
            if(index==0){
                input("New source file","page.html", "",false,name->{
                    if(!DraftStore.text(name)){notice("Choose HTML, CSS, JS or text");return;}
                    input("Source · "+name,name,"",true,data->save(name,data,revision.id));
                });
            }else{
                String name=names.get(index),expected=revision.id;
                run(()->store.source(revision,name),html->input("Source · "+name,name,html,true,value->save(name,value,expected)));
            }
        });
    }
    private void save(String file,String html,String expected){
        final String selectedBranch=branch;
        run(()->store.edit(selectedBranch,expected,file,DraftStore.bytes(html)),this::display);
    }
    private void mutate(Work<String> operation){
        if(!ready())return;
        final String draft=revision.id, file=page, target=branch;
        run(()->store.edit(target,draft,file,DraftStore.bytes(operation.run())),this::display);
    }
    private int selected(){
        int id=picked==null?-1:picked.optInt("id",-1);
        if(id<0)notice("Tap an element first");
        return id;
    }
    private void inspect(){
        int id=selected();if(id<0)return;
        try{
            SiteMarkup.Node node=new SiteMarkup(source).nodes.get(id);
            JSONObject item=picked;
            String details=page+":"+node.line+"  <"+node.tag+">\n\nAccessible name or text: "+item.optString("name")+
                "\nRole: "+item.optString("role")+"\nHierarchy: "+item.optJSONArray("tree")+
                "\nBounds (x, y, width, height): "+item.optJSONArray("bounds")+"\nViewport: "+item.optInt("viewport")+" px"+
                "\n\nAttributes\n"+item.optJSONArray("attrs")+
                "\n\nComputed display, position, font size, foreground, background, margin, padding, gap, width and height\n"+item.optJSONArray("styles");
            new AlertDialog.Builder(this).setTitle("X-Ray component inspection").setMessage(details).setPositiveButton("Done",null).show();
        }catch(Exception error){notice("Element changed. Select it again.");}
    }
    private void textEdit(){
        int id=selected();if(id<0||!ready())return;
        String original=source;
        input("Edit visible text","Text",picked.optString("text"),true,value->mutate(()->new SiteMarkup(original).text(id,value)));
    }
    private void style(){
        int id=selected();if(id<0||!ready())return;
        String original=source;
        List<String> properties=Arrays.asList("color","background-color","font-size","padding","margin","gap","width","height","max-width","text-align","border-radius","display");
        menu("CSS property",properties,i->{
            String property=properties.get(i);
            menu("Apply style at",Arrays.asList("All widths","390 px and below","768 px and below","1024 px and below"),index->
                input("Style · "+property,"e.g. 16px or #daff94","",false,
                    value->mutate(()->new SiteMarkup(original).style(id,property,value,new int[]{0,390,768,1024}[index]))));
        });
    }
    private void movement(){
        if(!ready())return;
        menu("Element movement",Arrays.asList("Drag before another element","Drag inside a container","Return to selection"),i->{
            drag=i<2;nest=i==1;
            preview.evaluateJavascript("window.foundryMode?.("+JSONObject.quote(drag?"drag":"select")+")",null);
            notice(!drag?"Selection mode":nest?"Drag an element into a container":"Drag an element before another");
        });
    }
    private void widgets(){
        int id=selected();if(id<0||!ready())return;
        String original=source;
        menu("Insert a versioned component",Arrays.asList(ComponentLibrary.LABELS),index->
            input(ComponentLibrary.LABELS[index],"Public text binding","",true,value->
                mutate(()->new SiteMarkup(original).insert(id,ComponentLibrary.component(index,value)))));
    }
    private void tools(){
        if(!ready())return;
        menu("Foundry tools",Arrays.asList("Import static website ZIP","Export draft ZIP","Blueprint and link diagnostics",
            "Persistent publication jobs","Termux Workbench","Open experimental release","Stop experimental release"),i->{
            switch(i){
                case 0:confirm("Import into "+branch,"Creates a new revision. Undo restores the previous files.",()->
                    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/zip").addCategory(Intent.CATEGORY_OPENABLE),IMPORT));break;
                case 1:
                    exporting=revision;
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip")
                        .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"777-"+branch+"-"+revision.id.substring(0,8)+".zip"),EXPORT);break;
                case 2:diagnostics();break;
                case 3:jobs();break;
                case 4:startActivity(new Intent(this,TerminalActivity.class).putExtra("foundry-revision",revision.id)
                    .putExtra("foundry-branch",branch));break;
                case 5:release();break;
                case 6:stopService(new Intent(this,FoundryReleaseService.class));notice("Experimental release stopped");break;
            }
        });
    }
    private void diagnostics(){
        DraftStore.Revision rev=revision;
        run(()->{
            StringBuilder result=new StringBuilder();
            Set<String> referenced=new HashSet<>();
            long bytes=0;
            int checks=0;
            for(String name:rev.files.keySet()){
                bytes+=store.file(rev,name).length();
                if(!DraftStore.isHtml(name))continue;
                for(String link:new SiteMarkup(store.source(rev,name)).localLinks(name)){
                    referenced.add(link);
                    if(!rev.files.containsKey(link)&&checks++<45)result.append(name).append(" → missing ").append(link).append('\n');
                }
            }
            for(String name:rev.files.keySet())if(DraftStore.isHtml(name)&&!name.equals("index.html")&&!referenced.contains(name)&&checks++<50)
                result.append("Unlinked page: ").append(name).append('\n');
            return rev.files.size()+" files · "+(bytes/1024)+" KiB\n\n"+(result.length()==0?"Local links resolved.":result.toString());
        },report->new AlertDialog.Builder(this).setTitle("Site blueprint").setMessage(report).setPositiveButton("Done",null).show());
    }
    private void publication(){
        if(!ready())return;
        menu("Experimental publication",Arrays.asList("Queue staged revision","Roll back a release","Open local released site"),index->{
            if(index==0){
                String draft=revision.id, input=branch;
                run(()->jobs.create(input,draft),job->run(()->jobs.dryRun(job.id),this::job));
            }else if(index==1){
                run(()->store.releaseHistory(),history->{
                    if(history.size()<2){notice("There is no earlier release");return;}
                    String current=history.remove(0);
                    menu("Previous releases",history,index2->confirm("Roll back release?",history.get(index2),()->
                        run(()->store.rollback(history.get(index2),current),id->notice("Rolled back · receipt "+id))));
                });
            }else release();
        });
    }
    private void release(){
        run(()->store.published(),id->{
            if(id==null){notice("Publish a revision first");return;}
            startForegroundService(new Intent(this,FoundryReleaseService.class));
            handler.postDelayed(()->{
                try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(FoundryReleaseService.URL)));}
                catch(ActivityNotFoundException e){notice(FoundryReleaseService.URL);}
            },550);
        });
    }
    private void jobs(){
        run(()->jobs.list(),entries->{
            if(entries.isEmpty()){notice("No queued publication jobs");return;}
            List<String> labels=new ArrayList<>();
            for(FoundryJobs.Job job:entries)labels.add(job.branch+" · "+job.revision.substring(0,8)+" · "+job.stage);
            menu("Saved jobs",labels,i->job(entries.get(i)));
        });
    }
    private void job(FoundryJobs.Job job){
        String details="Ingest → Hash → Validate → Approve → Publish\n\nRevision "+job.revision+"\n"+job.stage+
            (job.receipt.equals("-")?"":"\nReceipt "+job.receipt);
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("Publication workflow").setMessage(details)
            .setNegativeButton("Close",null);
        if(job.stage==FoundryJobs.Stage.APPROVE)
            dialog.setPositiveButton("Approve & publish",(d,i)->confirm("Publish to experimental loopback?",
                "The inspected revision will be promoted. You can roll back to an earlier release.",()->
                    run(()->{jobs.approve(job.id);return jobs.execute(job.id);},saved->notice("Published · receipt "+saved.receipt))));
        else if(job.stage==FoundryJobs.Stage.PUBLISH)
            dialog.setPositiveButton("Resume approved publication",(d,i)->run(()->jobs.execute(job.id),this::job));
        else if(job.stage!=FoundryJobs.Stage.DONE&&job.stage!=FoundryJobs.Stage.CANCELED){
            dialog.setPositiveButton("Retry dry run",(d,i)->run(()->jobs.dryRun(job.id),this::job));
            dialog.setNeutralButton("Cancel job",(d,i)->run(()->jobs.cancel(job.id),this::job));
        }
        dialog.show();
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        if(code==IMPORT&&revision!=null){
            String expected=revision.id, target=branch;
            run(()->{
                try(InputStream input=getContentResolver().openInputStream(uri)){
                    if(input==null)throw new IOException("Cannot read ZIP");return store.importZip(target,expected,input);
                }
            },this::display);
        }else if(code==EXPORT&&exporting!=null){
            DraftStore.Revision draft=exporting;
            run(()->{
                try(OutputStream out=getContentResolver().openOutputStream(uri,"w")){
                    if(out==null)throw new IOException("Cannot write ZIP");store.export(draft,out);
                    return true;
                }
            },done->notice("Draft ZIP exported"));
        }
    }
    private final Runnable monitor=new Runnable(){
        @Override public void run(){
            if(!visible)return;
            if(preview!=null&&!busy){
                long epoch=generation;
                preview.evaluateJavascript("window.foundryRead?.()",answer->{
                    if(epoch!=generation||answer==null||"null".equals(answer)||answer.length()>40000)return;
                    try{
                        Object text=new JSONTokener(answer).nextValue();
                        if(!(text instanceof String))return;
                        JSONObject data=new JSONObject((String)text);
                        if(data.optInt("id",-1)>=0){
                            picked=data;selection.setText(page+" · "+data.optString("tag")+" · "+data.optInt("viewport")+" px");
                        }
                        JSONObject move=data.optJSONObject("move");
                        if(drag&&move!=null){
                            String original=source;boolean inside=nest;
                            mutate(()->new SiteMarkup(original).move(move.getInt("from"),move.getInt("to"),inside));
                        }
                    }catch(JSONException ignored){}
                });
            }
            handler.postDelayed(this,350);
        }
    };
    @Override protected void onResume(){super.onResume();visible=true;handler.post(monitor);}
    @Override protected void onPause(){visible=false;handler.removeCallbacks(monitor);super.onPause();}
    @Override protected void onDestroy(){
        if(preview!=null){viewport.removeView(preview);preview.destroy();}
        if(comparison!=null){extra.removeView(comparison);comparison.destroy();}
        disk.shutdown();super.onDestroy();
    }
}
