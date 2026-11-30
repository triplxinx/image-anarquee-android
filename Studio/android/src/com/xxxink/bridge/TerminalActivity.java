package com.xxxink.bridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class TerminalActivity extends Activity {
    private static final int TREE=51, INPUT=52, OUTPUT=53;
    private static final int GREEN=0xffdaff94, WHITE=0xfff0f7ff;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService files=Executors.newSingleThreadExecutor();
    private final java.security.SecureRandom random=new java.security.SecureRandom();
    private LinearLayout panel;
    private TextView status,output;
    private EditText command;
    private Uri tree;
    private boolean staging,foreground,thermalHeld;
    private Runnable afterPermission;
    private final Map<Integer,Request> pending=new LinkedHashMap<>();
    private Recipe selected;
    private File cameraInput;
    private String foundryRevision,foundryBranch;
    private PowerManager power;
    private PowerManager.OnThermalStatusChangedListener thermal;
    private final ArrayList<String> queueLines=new ArrayList<>();
    private final Set<String> submitting=new HashSet<>();

    private enum Recipe {
        VIDEO("Video for streaming","Transcode to H.264/AAC → move MP4 index up front → extract poster","video","video/*",false),
        POSTER("Video poster","Read video locally → choose a representative frame → save JPEG","poster","video/*",false),
        IMAGES("Batch images","Rotate from metadata → normalize to sRGB → resize to 2400 px → save JPEGs","images","image/*",true),
        OCR("Document OCR","Read image or PDF pages → recognize English → save searchable PDF and text","ocr","*/*",false),
        SCAN("Cleanup + document OCR","Auto-rotate → normalize contrast → recognize text → save cleaned image and searchable PDF","scan","image/*",false);
        final String name,steps,key,type;
        final boolean multiple;
        Recipe(String name,String steps,String key,String type,boolean multiple){
            this.name=name;this.steps=steps;this.key=key;this.type=type;this.multiple=multiple;
        }
        boolean allows(String ext){
            if(this==VIDEO||this==POSTER)return ext.matches("mp4|mov|mkv|webm|m4v");
            return ext.matches("png|jpe?g|webp|tiff?")||this==OCR&&ext.equals("pdf");
        }
        long limit(){return this==VIDEO||this==POSTER?WorkspaceFiles.LARGE:WorkspaceFiles.REGULAR;}
    }
    private static final class Request {
        final Consumer<String> done;
        final long started=SystemClock.elapsedRealtime();
        Request(Consumer<String> done){this.done=done;}
    }

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        power=getSystemService(PowerManager.class);
        foundryRevision=getIntent().getStringExtra("foundry-revision");
        foundryBranch=getIntent().getStringExtra("foundry-branch");
        cameraInput=com.acid.camera.AcidProject.original(this,getIntent().getStringExtra("acid-capture"));
        String path=getSharedPreferences("termux-workbench",0).getString("tree",null);
        if(path!=null)tree=Uri.parse(path);
        if(saved!=null){
            String recipe=saved.getString("recipe");
            if(recipe!=null)selected=Recipe.valueOf(recipe);
        }
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        build();
        if(Build.VERSION.SDK_INT>=29)thermal=value->{
            if(!foreground||value<PowerManager.THERMAL_STATUS_SEVERE||thermalHeld)return;
            thermalHeld=true;
            status.setText("High temperature · queue protection requested");
            if(TermuxBridge.hasPermission(this))TermuxBridge.task(this,"thermal-hold");
        };
    }
    @Override protected void onSaveInstanceState(Bundle state){
        if(selected!=null)state.putString("recipe",selected.name());
        super.onSaveInstanceState(state);
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);return box;}
    private TextView text(String text,int size,int color){
        TextView v=new TextView(this);v.setText(text);v.setTextSize(size);v.setTextColor(color);
        v.setPadding(dp(7),dp(5),dp(7),dp(5));return v;
    }
    private Button button(String label,Runnable run){
        Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setMinHeight(dp(48));b.setTextColor(WHITE);
        b.setOnClickListener(v->run.run());return b;
    }
    private void line(String a,Runnable first,String b,Runnable second){
        LinearLayout row=new LinearLayout(this);
        row.addView(button(a,first),new LinearLayout.LayoutParams(0,-2,1));
        row.addView(button(b,second),new LinearLayout.LayoutParams(0,-2,1));panel.addView(row);
    }
    private void build(){
        LinearLayout screen=column();screen.setBackgroundColor(0xff101824);
        screen.setOnApplyWindowInsetsListener((view,insets)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets bar=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                android.graphics.Insets keyboard=insets.getInsets(WindowInsets.Type.ime());
                view.setPadding(bar.left,bar.top,bar.right,Math.max(bar.bottom,keyboard.bottom));
            } else view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(text("TERMUX WORKBENCH",20,GREEN),new LinearLayout.LayoutParams(0,-2,1));
        if(getIntent().getBooleanExtra("acid-dock",false)){
            com.acid.camera.AcidLiveTile tile=new com.acid.camera.AcidLiveTile(this,
                com.acid.camera.MainActivity::dashboardFrame,this::finish);
            top.addView(tile,new LinearLayout.LayoutParams(dp(98),dp(56)));
        }
        top.addView(button("Close",this::finish));screen.addView(top);
        status=text(tree==null?"Connect the shared workspace to stage files.":"Workspace connected",13,WHITE);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);screen.addView(status);
        ScrollView scroll=new ScrollView(this);panel=column();panel.setPadding(dp(9),dp(4),dp(9),dp(12));
        scroll.addView(panel);screen.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));

        panel.addView(text("Superpower Manager",17,GREEN));
        line("Dependency packs",()->startActivity(new Intent(this,SuperpowerActivity.class)),"Check readiness",()->task("check"));
        line("Open Termux",this::openTermux,"Setup guide",this::help);
        panel.addView(text("Workspace & recipes",17,GREEN));
        line("Create workspace",()->task("workspace"),"Connect folder",this::pickTree);
        line("Choose workflow",this::recipe,"Browse output",this::browseOutput);
        if(foundryRevision!=null)line("Git snapshot of draft",this::foundrySnapshot,
            "Foundry Git log",()->task("foundry-git-log",foundryBranch));
        if(cameraInput!=null)line("Batch this capture",()->stageCapture(Recipe.IMAGES),
            "Clean + OCR capture",()->stageCapture(Recipe.SCAN));
        line("Queue & cancellation",this::queue,"Cloud copy",this::cloud);
        panel.addView(text("777 hosting & PHP",17,GREEN));
        line("Tunnel controls",this::hosting,"PHP website",this::website);
        line("Website revisions",this::git,"Open 777 host",()->startActivity(new Intent(this,HostActivity.class)));
        panel.addView(text("Owner shell",17,GREEN));
        command=new EditText(this);command.setSingleLine(true);command.setHint("Command in your Termux home");
        command.setTextColor(WHITE);command.setHintTextColor(0xffb3c4dc);panel.addView(command);
        line("Run command",()->{
            String value=command.getText().toString().trim();
            if(!value.isEmpty())ensurePermission(()->track(TermuxBridge.run(this,value),null));
        },"Clear output",()->{TerminalResult.save(this,"");output.setText("");});
        output=text("",12,WHITE);output.setTypeface(android.graphics.Typeface.MONOSPACE);
        output.setTextIsSelectable(true);output.setBackgroundColor(0xff070d15);
        output.setText(getSharedPreferences("terminal",0).getString("last","Termux results appear here."));
        ScrollView terminal=new ScrollView(this);terminal.addView(output);
        screen.addView(terminal,new LinearLayout.LayoutParams(-1,dp(146)));setContentView(screen);
    }
    private final Runnable poll=new Runnable(){
        @Override public void run(){
            SharedPreferences prefs=getSharedPreferences("terminal",0);
            Iterator<Map.Entry<Integer,Request>> it=pending.entrySet().iterator();
            ArrayList<Runnable> finish=new ArrayList<>();
            while(it.hasNext()){
                Map.Entry<Integer,Request> entry=it.next();
                int id=entry.getKey();Request request=entry.getValue();
                String result=TerminalResult.read(TerminalActivity.this,id);
                if(result!=null){
                    it.remove();
                    if(request.done!=null)finish.add(()->request.done.accept(result));
                    finish.add(()->{if("Termux command sent".contentEquals(status.getText()))status.setText(
                        result.endsWith("Exit: 0")?"Termux task completed":"Termux returned a result · see output");});
                }else if(SystemClock.elapsedRealtime()-request.started>120000){
                    it.remove();
                    finish.add(()->{
                        if(request.done!=null)request.done.accept("");
                        status.setText("Termux result pending. Long-running commands can finish in Termux.");
                    });
                }
            }
            String latest=prefs.getString("last","");
            if(!latest.contentEquals(output.getText()))output.setText(latest);
            for(Runnable complete:finish)complete.run();
            handler.postDelayed(this,750);
        }
    };
    @Override protected void onResume(){
        super.onResume();foreground=true;handler.post(poll);
        if(Build.VERSION.SDK_INT>=29){
            power.addThermalStatusListener(getMainExecutor(),thermal);
            thermal.onThermalStatusChanged(power.getCurrentThermalStatus());
        }
    }
    @Override protected void onPause(){
        foreground=false;handler.removeCallbacks(poll);
        if(Build.VERSION.SDK_INT>=29)power.removeThermalStatusListener(thermal);
        super.onPause();
    }
    @Override protected void onDestroy(){files.shutdown();super.onDestroy();}
    private void ensurePermission(Runnable command){
        if(TermuxBridge.hasPermission(this)){command.run();return;}
        if(!TermuxBridge.isInstalled(this)){
            status.setText("Install Termux and return to the workbench.");return;
        }
        afterPermission=command;requestPermissions(new String[]{TermuxBridge.PERMISSION},77);
    }
    @Override public void onRequestPermissionsResult(int code,String[] requested,int[] grants){
        super.onRequestPermissionsResult(code,requested,grants);
        if(code!=77)return;
        Runnable action=afterPermission;afterPermission=null;
        if(action!=null&&grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)action.run();
        else status.setText("Termux command permission is required to run this task.");
    }
    private void track(int request,Consumer<String> callback){
        if(request!=-1){
            status.setText("Termux command sent");
            pending.put(request,new Request(callback));
        }
    }
    private void task(String name,String... args){taskResult(name,null,args);}
    private void taskResult(String name,Consumer<String> result,String... args){
        ensurePermission(()->track(TermuxBridge.task(this,name,args),result));
    }
    private void menu(String title,String[] labels,java.util.function.IntConsumer select){
        new AlertDialog.Builder(this).setTitle(title).setItems(labels,(dialog,index)->select.accept(index))
            .setNegativeButton("Close",null).show();
    }
    private void confirm(String text,Runnable action){
        new AlertDialog.Builder(this).setMessage(text).setNegativeButton("Cancel",null)
            .setPositiveButton("Continue",(dialog,which)->action.run()).show();
    }
    private void openTermux(){
        Intent intent=getPackageManager().getLaunchIntentForPackage("com.termux");
        if(intent!=null)startActivity(intent);else status.setText("Termux is not installed.");
    }
    private void help(){
        new AlertDialog.Builder(this).setTitle("Set up Termux")
            .setMessage("In Termux, enable allow-external-apps=true in ~/.termux/termux.properties and run termux-reload-settings. Then run termux-setup-storage and grant storage access.\n\nBack here, install a dependency pack. Tap Create workspace, then Connect folder and select Internal storage / Documents / DigitalFoundry.\n\nJobs run one at a time in Termux. Start 777 hosting separately. Tunnel tokens and cloud credentials stay inside Termux.")
            .setPositiveButton("Done",null).show();
    }
    private void dependencies(){
        String[] keys={"hosting","video","images","documents","website","cloud"};
        String[] labels={"777 hosting · Cloudflare and tmux","Video · FFmpeg","Images · ImageMagick","Documents · Tesseract and Poppler","Website · PHP and Git","Cloud · rclone"};
        menu("Install a Termux capability",labels,index->confirm("Install "+labels[index]+" in Termux?",()->task("install",keys[index])));
    }
    private void hosting(){
        String[] keys={"check","tunnel-dir","origin","start","public","tunnel-log","restart","stop"};
        String[] labels={"Check dependencies and sessions","Prepare token directory","Probe phone host · port 8788",
            "Start managed tunnel","Check public HTTPS","Read recent connector log","Restart dedicated tunnel","Stop dedicated tunnel"};
        menu("777 tunnel · "+TermuxBridge.DOMAIN,labels,index->{
            if(index==3||index==6)confirm("Connect the dedicated tunnel to the running 777 site using the token in Termux?",()->task(keys[index]));
            else task(keys[index]);
        });
    }
    private void website(){
        String[] actions={"Install bundled XXX!NK backend","Start loopback preview","Open preview in browser","Probe PHP preview","Read PHP log","Stop PHP preview"};
        menu("PHP website",actions,index->{
            switch(index){
                case 0: seedWebsite();break;
                case 1: task("php-start");break;
                case 2: view(Uri.parse("http://127.0.0.1:8789/"));break;
                case 3: task("php-probe");break;
                case 4: task("php-log");break;
                case 5: task("php-stop");break;
            }
        });
    }
    private void git(){
        String[] labels={"Initialize local repository","Show status","Show change summary","Commit public website files","Read recent revisions"};
        String[] keys={"git-init","git-status","git-diff","git-commit","git-log"};
        menu("XXX!NK Git revisions",labels,index->task(keys[index]));
    }
    private void pickTree(){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI,Uri.parse("content://"+WorkspaceFiles.AUTHORITY+"/document/primary%3ADocuments%2FDigitalFoundry"));
        startActivityForResult(intent,TREE);
    }
    private void browseOutput(){
        if(tree==null){pickTree();return;}
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(DocumentsContract.EXTRA_INITIAL_URI,new WorkspaceFiles(this,tree).directory(true));
        startActivityForResult(intent,OUTPUT);
    }
    private void view(Uri uri){
        Intent intent=new Intent(Intent.ACTION_VIEW,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{startActivity(intent);}catch(ActivityNotFoundException ignored){status.setText("No viewer installed for this item.");}
    }
    private boolean deviceReady(){
        if(Build.VERSION.SDK_INT>=29&&power.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_SEVERE){
            status.setText("Let the phone cool before starting a job.");return false;
        }
        BatteryManager battery=getSystemService(BatteryManager.class);
        int charge=battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        if(charge>=0&&charge<20){status.setText("Charge to at least 20% before starting a job.");return false;}
        return true;
    }
    private void recipe(){
        if(staging)return;
        if(tree==null){pickTree();return;}
        if(!deviceReady())return;
        Recipe[] recipes=Recipe.values();
        String[] labels=new String[recipes.length];
        for(int i=0;i<recipes.length;i++)labels[i]=recipes[i].name;
        menu("Build a processing workflow",labels,index->{
            selected=recipes[index];
            new AlertDialog.Builder(this).setTitle(selected.name).setMessage(selected.steps)
                .setNegativeButton("Back",null).setPositiveButton("Choose input",(dialog,which)->{
                    Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(selected.type)
                        .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,selected.multiple);
                    if(selected==Recipe.OCR)pick.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/pdf","image/*"});
                    startActivityForResult(pick,INPUT);
                }).show();
        });
    }
    private void cloud(){
        menu("Cloud output copy",new String[]{"List configured rclone remotes","Copy finished outputs to a remote"},index->{
            if(index==0){task("remotes");return;}
            if(!deviceReady())return;
            EditText name=new EditText(this);name.setSingleLine(true);name.setHint("Configured rclone remote name");
            new AlertDialog.Builder(this).setTitle("Copy all finished outputs")
                .setMessage("Upload workspace outputs to the remote's DigitalFoundry/output folder.")
                .setView(name).setNegativeButton("Cancel",null).setPositiveButton("Queue copy",(dialog,which)->{
                    String remote=name.getText().toString().trim();
                    if(!remote.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,39}")){status.setText("Enter a configured remote name.");return;}
                    task("submit",nextId(),"backup",remote);
                }).show();
        });
    }
    private void queue(){
        menu("Persistent processing queue",new String[]{"Inspect jobs","Pause after current job","Resume queue",
            "Submit staged jobs","Eco CPU throttle","Balanced CPU mode"},index->{
            if(index==0){taskResult("queue",this::showQueue);return;}
            if(index==1){task("pause");return;}
            if(index==3){submitStaged();return;}
            if(index==4){task("eco");return;}
            if(index==5){task("balanced");return;}
            if(deviceReady()){thermalHeld=false;task("resume");}
        });
    }
    private void showQueue(String result){
        if(!foreground||!result.endsWith("Exit: 0"))return;
        queueLines.clear();
        for(String line:result.split("\n"))if(line.matches("[a-f0-9]{16} +[a-z]+ +[a-z_]+"))queueLines.add(line);
        if(queueLines.isEmpty()){status.setText("No jobs recorded yet.");return;}
        String[] entries=queueLines.toArray(new String[0]);
        menu("Processing jobs",entries,index->{
            String id=entries[index].substring(0,16);
            menu(entries[index],new String[]{"Read job log","Cancel job","Retry job"},action->{
                if(action==0)task("job-log",id);
                else if(action==1)task("cancel",id);
                else if(deviceReady())task("retry",id);
            });
        });
    }
    private String nextId(){
        byte[] salt=new byte[2];random.nextBytes(salt);
        return String.format(Locale.ROOT,"%012x",System.currentTimeMillis())+WorkspaceFiles.hex(salt);
    }
    @Override protected void onActivityResult(int request,int result,Intent intent){
        super.onActivityResult(request,result,intent);
        if(result!=RESULT_OK||intent==null)return;
        if(request==TREE){
            Uri chosen=intent.getData();
            if(!WorkspaceFiles.accepted(chosen)){status.setText("Select Internal storage / Documents / DigitalFoundry.");return;}
            try {
                getContentResolver().takePersistableUriPermission(chosen,Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                tree=chosen;getSharedPreferences("termux-workbench",0).edit().putString("tree",tree.toString()).apply();
                status.setText("Shared workspace connected");
            }catch(SecurityException error){status.setText("The folder picker did not grant write access.");}
            return;
        }
        if(request==OUTPUT&&intent.getData()!=null){view(intent.getData());return;}
        if(request!=INPUT||selected==null||staging||!deviceReady())return;
        ArrayList<Uri> chosen=new ArrayList<>();
        if(intent.getClipData()!=null)for(int i=0;i<intent.getClipData().getItemCount();i++)chosen.add(intent.getClipData().getItemAt(i).getUri());
        else if(intent.getData()!=null)chosen.add(intent.getData());
        if(chosen.isEmpty()||chosen.size()>(selected.multiple?20:1)){status.setText("Select "+(selected.multiple?"up to 20 images.":"one input."));return;}
        Recipe recipe=selected;
        ensurePermission(()->stageFiles(recipe,chosen));
    }

    private void stageFiles(Recipe recipe,List<Uri> chosen){
        if(staging)return;
        staging=true;status.setText("Copying input to Android–Termux workspace");
        WorkspaceFiles workspace=new WorkspaceFiles(this,tree);
        files.execute(()->{
            ArrayList<Uri> written=new ArrayList<>();
            ArrayList<String> names=new ArrayList<>();
            long[] remaining={recipe.limit()};
            try {
                for(Uri input:chosen){
                    String ext=WorkspaceFiles.extension(getContentResolver(),input);
                    if(!recipe.allows(ext))throw new IOException("This workflow does not accept "+ext+" files.");
                    String name=nextId()+"."+ext;
                    try(InputStream in=getContentResolver().openInputStream(input)){
                        if(in==null)throw new IOException("Could not open selected input.");
                        long[] copied={0};
                        written.add(workspace.stage(in,name,"application/octet-stream",remaining[0],n->{copied[0]=n;progress(n);}));
                        remaining[0]-=copied[0];
                    }
                    names.add(name);
                }
                String id=recordStaged(recipe,String.join(",",names));
                handler.post(()->{
                    staging=false;
                    if(!isDestroyed()&&foreground)submitStaged(id);
                });
            }catch(Exception error){
                for(Uri file:written)try{DocumentsContract.deleteDocument(getContentResolver(),file);}catch(Exception ignored){}
                handler.post(()->{staging=false;if(!isDestroyed())status.setText("Workspace copy failed: "+error.getMessage());});
            }
        });
    }
    private void stageCapture(Recipe recipe){
        if(staging||cameraInput==null||!deviceReady())return;
        if(tree==null){pickTree();return;}
        ensurePermission(()->{
            staging=true;status.setText("Copying original capture to the Termux workspace");
            WorkspaceFiles workspace=new WorkspaceFiles(this,tree);
            files.execute(()->{
                try{
                    String mime=com.acid.camera.AcidProject.mime(cameraInput);
                    String ext="image/jpeg".equals(mime)?"jpg":"image/png".equals(mime)?"png":"image/webp".equals(mime)?"webp":null;
                    if(ext==null)throw new IOException("Export this capture as JPEG or PNG first.");
                    String name=nextId()+"."+ext;
                    try(InputStream input=new FileInputStream(cameraInput)){
                        workspace.stage(input,name,mime,recipe.limit(),this::progress);
                    }
                    String id=recordStaged(recipe,name);
                    handler.post(()->{
                        staging=false;if(!isDestroyed()&&foreground)submitStaged(id);
                    });
                }catch(Exception error){
                    handler.post(()->{staging=false;if(!isDestroyed())status.setText("Capture copy failed: "+error.getMessage());});
                }
            });
        });
    }
    private String recordStaged(Recipe recipe,String names) throws IOException {
        String id=nextId();
        if(!getSharedPreferences("termux-staged",0).edit().putString(id,recipe.key+":"+names).commit())
            throw new IOException("Could not record this staged job.");
        return id;
    }
    private void submitStaged() {
        if(!deviceReady())return;
        Set<String> ids=getSharedPreferences("termux-staged",0).getAll().keySet();
        if(ids.isEmpty()){status.setText("No staged jobs need submitting.");return;}
        ensurePermission(()->{for(String id:new TreeSet<>(ids))submitStaged(id);});
    }
    private void submitStaged(String id) {
        if(!deviceReady()||submitting.contains(id))return;
        SharedPreferences staged=getSharedPreferences("termux-staged",0);
        String record=staged.getString(id,"");
        int split=record.indexOf(':');
        if(split<1)return;
        ensurePermission(()->{
            int request=TermuxBridge.task(this,"submit",id,record.substring(0,split),record.substring(split+1));
            if(request==-1)return;
            submitting.add(id);
            track(request,result->{
                submitting.remove(id);
                if(result.contains("QUEUED "+id)&&result.endsWith("Exit: 0"))staged.edit().remove(id).apply();
            });
        });
    }
    private void progress(long size){
        if(Build.VERSION.SDK_INT>=29&&power.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_SEVERE)
            throw new IllegalStateException("The phone needs to cool.");
        File external=getExternalFilesDir(null);
        if(new StatFs((external==null?getFilesDir():external).getPath()).getAvailableBytes()<768L*1024*1024)
            throw new IllegalStateException("Keep at least 768 MiB of storage free.");
        handler.post(()->{if(!isDestroyed())status.setText("Staging · "+size/(1024*1024)+" MiB copied");});
    }
    private void foundrySnapshot(){
        if(staging||!deviceReady())return;
        if(tree==null){pickTree();return;}
        confirm("Stage this draft through the shared workspace and commit it in private Termux Git?",()->
            ensurePermission(()->{
                staging=true;
                WorkspaceFiles workspace=new WorkspaceFiles(this,tree);
                files.execute(()->{
                    File temp=null;
                    try{
                        com.xxxink.foundry.DraftStore source=new com.xxxink.foundry.DraftStore(new File(getFilesDir(),"foundry"));
                        com.xxxink.foundry.DraftStore.Revision revision=source.revision(foundryRevision);
                        source.validate(revision);
                        temp=File.createTempFile("foundry-",".zip",getCacheDir());
                        try(OutputStream output=new FileOutputStream(temp)){source.export(revision,output);}
                        String hash;
                        try(InputStream input=new FileInputStream(temp)){hash=WorkspaceFiles.checksum(input);}
                        String filename=nextId()+".zip";
                        try(InputStream input=new FileInputStream(temp)){
                            workspace.stage(input,filename,"application/zip",96L*1024*1024,this::progress);
                        }
                        handler.post(()->{
                            staging=false;
                            if(!isDestroyed())task("foundry-snapshot",filename,hash,foundryBranch,foundryRevision);
                        });
                    }catch(Exception error){
                        handler.post(()->{staging=false;if(!isDestroyed())status.setText("Git staging failed: "+error.getMessage());});
                    }finally{if(temp!=null)temp.delete();}
                });
            }));
    }
    private void seedWebsite(){
        if(staging)return;
        if(tree==null){pickTree();return;}
        ensurePermission(()->{
            staging=true;
            WorkspaceFiles workspace=new WorkspaceFiles(this,tree);
            files.execute(()->{
                try{
                    String checksum;
                    try(InputStream source=getAssets().open("termux/xxxink.zip")){checksum=WorkspaceFiles.checksum(source);}
                    Uri old=DocumentsContract.buildDocumentUriUsingTree(tree,WorkspaceFiles.ROOT+"/input/xxxink-bundled.zip");
                    try{DocumentsContract.deleteDocument(getContentResolver(),old);}catch(Exception ignored){}
                    try(InputStream source=getAssets().open("termux/xxxink.zip")){
                        workspace.stage(source,"xxxink-bundled.zip","application/zip",50L*1024*1024,this::progress);
                    }
                    handler.post(()->{staging=false;if(!isDestroyed())task("php-install",checksum);});
                }catch(Exception error){
                    handler.post(()->{staging=false;if(!isDestroyed())status.setText("Could not stage site: "+error.getMessage());});
                }
            });
        });
    }
}
