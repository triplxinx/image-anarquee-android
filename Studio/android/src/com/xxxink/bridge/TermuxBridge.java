package com.xxxink.bridge;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

final class TermuxBridge {
    static final String PERMISSION="com.termux.permission.RUN_COMMAND";
    static final String DOMAIN="777.xxxink.xyz";
    private static final String BIN="/data/data/com.termux/files/usr/bin/";
    private static final AtomicInteger IDS=new AtomicInteger((int)System.currentTimeMillis());

    static boolean isInstalled(Activity activity) {
        try {activity.getPackageManager().getPackageInfo("com.termux",0);return true;}
        catch(PackageManager.NameNotFoundException ignored){return false;}
    }
    static boolean hasPermission(Activity activity) {
        return activity.checkSelfPermission(PERMISSION)==PackageManager.PERMISSION_GRANTED;
    }
    static boolean permitted(Activity activity) {
        if(hasPermission(activity))return true;
        if(isInstalled(activity))activity.requestPermissions(new String[]{PERMISSION},77);
        else TerminalResult.save(activity,"Termux is not installed.");
        return false;
    }
    private static String read(Activity activity,String key) throws IOException {
        try(InputStream input=activity.getAssets().open("termux/"+key);
                ByteArrayOutputStream text=new ByteArrayOutputStream()){
            byte[] chunk=new byte[8192];
            for(int n;(n=input.read(chunk))!=-1;)text.write(chunk,0,n);
            return new String(text.toByteArray(),StandardCharsets.UTF_8);
        }
    }
    // Script path and command are fixed. Owner/job values travel as separate argv entries.
    static int task(Activity activity,String action,String... values){
        if(!permitted(activity))return -1;
        try {
            String bootstrap="set -eu; umask 077; d=\"$HOME/.local/share/acid-anarquee\"; mkdir -p \"$d\"; "
                +"script=$(mktemp \"$d/install.XXXXXXXX\"); router=$(mktemp \"$d/router.XXXXXXXX\"); "
                +"trap 'rm -f \"$script\" \"$router\"' EXIT; "
                +"printf '%s' \"$1\" > \"$script\"; printf '%s' \"$2\" > \"$router\"; "
                +"mv -f \"$script\" \"$d/workbench.sh\"; mv -f \"$router\" \"$d/php-router.php\"; "
                +"shift 2; exec bash \"$d/workbench.sh\" \"$@\"";
            String[] args=new String[6+values.length];
            args[0]="-c";args[1]=bootstrap;args[2]="acid-anarquee";
            args[3]=read(activity,"workbench.sh");args[4]=read(activity,"php-router.php");args[5]=action;
            System.arraycopy(values,0,args,6,values.length);
            return send(activity,"Workbench · "+action,args);
        } catch(IOException e){TerminalResult.save(activity,"Cannot load workbench scripts: "+e.getMessage());return -1;}
    }
 static void runPack(Activity a,String cmd,String request){
 Intent i=new Intent("com.termux.RUN_COMMAND").setClassName("com.termux","com.termux.app.RunCommandService");
 i.putExtra("com.termux.RUN_COMMAND_PATH",BIN+"bash");
 i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS",new String[]{"-lc",cmd});
 i.putExtra("com.termux.RUN_COMMAND_BACKGROUND",true);
 Intent result=new Intent(a,SuperpowerResult.class).setData(android.net.Uri.parse("777pack:"+request));
 i.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT",PendingIntent.getBroadcast(a,IDS.incrementAndGet(),result,PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_MUTABLE));
 try{a.startService(i);}catch(Exception e){SuperpowerResult.finish(a,request,null,"Termux request failed: "+e.getMessage());}
 }
    static int run(Activity activity,String command){
        if(!permitted(activity))return -1;
        if(command.length()>8192){TerminalResult.save(activity,"Shell command exceeds 8192 characters.");return -1;}
        return send(activity,"Owner shell",new String[]{"-lc",command});
    }
    private static int send(Activity activity,String label,String[] args){
        int id=IDS.incrementAndGet();
        Intent i=new Intent("com.termux.RUN_COMMAND").setClassName("com.termux","com.termux.app.RunCommandService");
        i.putExtra("com.termux.RUN_COMMAND_PATH",BIN+"bash");
        i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS",args);
        i.putExtra("com.termux.RUN_COMMAND_BACKGROUND",true);
        i.putExtra("com.termux.RUN_COMMAND_COMMAND_LABEL",label);
        Intent callback=new Intent(activity,TerminalResult.class).putExtra("request",id).putExtra("label",label);
        i.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT",PendingIntent.getBroadcast(activity,id,callback,
            PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_MUTABLE));
        try {
            activity.startService(i);
            return id;
        } catch(Exception error){
            TerminalResult.save(activity,"Termux request failed: "+error.getMessage());
            return -1;
        }
    }
}
