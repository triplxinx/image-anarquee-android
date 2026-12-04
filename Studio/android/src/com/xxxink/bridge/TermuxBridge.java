package com.xxxink.bridge;
import android.app.*;
import android.content.*;
import android.os.*;
import java.util.concurrent.atomic.AtomicInteger;
final class TermuxBridge {
 static final String PERMISSION="com.termux.permission.RUN_COMMAND", DOMAIN="777.xxxink.xyz";
 static final String BIN="/data/data/com.termux/files/usr/bin/";
 static final AtomicInteger IDS=new AtomicInteger((int)System.currentTimeMillis());
 static boolean permitted(Activity a){if(a.checkSelfPermission(PERMISSION)==android.content.pm.PackageManager.PERMISSION_GRANTED)return true;a.requestPermissions(new String[]{PERMISSION},77);return false;}
 static void run(Activity a,String cmd){if(!permitted(a))return;Intent i=new Intent("com.termux.RUN_COMMAND").setClassName("com.termux","com.termux.app.RunCommandService");i.putExtra("com.termux.RUN_COMMAND_PATH",BIN+"bash");i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS",new String[]{"-lc",cmd});i.putExtra("com.termux.RUN_COMMAND_BACKGROUND",true);Intent result=new Intent(a,TerminalResult.class);i.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT",PendingIntent.getBroadcast(a,IDS.incrementAndGet(),result,PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_MUTABLE));try{a.startService(i);}catch(Exception e){TerminalResult.save(a,"Termux request failed: "+e.getMessage());}}
 static void runPack(Activity a,String cmd,String request){
 Intent i=new Intent("com.termux.RUN_COMMAND").setClassName("com.termux","com.termux.app.RunCommandService");
 i.putExtra("com.termux.RUN_COMMAND_PATH",BIN+"bash");
 i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS",new String[]{"-lc",cmd});
 i.putExtra("com.termux.RUN_COMMAND_BACKGROUND",true);
 Intent result=new Intent(a,SuperpowerResult.class).setData(android.net.Uri.parse("777pack:"+request));
 i.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT",PendingIntent.getBroadcast(a,IDS.incrementAndGet(),result,PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_MUTABLE));
 try{a.startService(i);}catch(Exception e){SuperpowerResult.finish(a,request,null,"Termux request failed: "+e.getMessage());}
 }
 static final String CHECK="command -v cloudflared; command -v php; command -v tmux; tmux has-session -t '=777-tunnel' 2>/dev/null && echo 'Tunnel session exists' || echo 'Tunnel session absent'";
 private static final String TUNNEL_READY="command -v cloudflared >/dev/null && command -v tmux >/dev/null && test -s \"$HOME/.config/777-host/tunnel.token\" || { echo 'Install the Hosting Engine and configure the tunnel token in Termux first'; exit 1; }; ";
 static final String START=TUNNEL_READY+"tmux has-session -t '=777-tunnel' 2>/dev/null || tmux new-session -d -s 777-tunnel 'cloudflared tunnel --no-autoupdate run --token-file \"$HOME/.config/777-host/tunnel.token\"'; tmux has-session -t '=777-tunnel'";
 static final String RESTART=TUNNEL_READY+"tmux kill-session -t '=777-tunnel' 2>/dev/null || true; "+START;
 static final String STOP="tmux kill-session -t '=777-tunnel' 2>/dev/null || true; echo 'Dedicated tunnel stopped'";
}
