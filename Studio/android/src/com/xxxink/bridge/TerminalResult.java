package com.xxxink.bridge;
import android.content.*;
import android.os.Bundle;
public final class TerminalResult extends BroadcastReceiver {
 public void onReceive(Context c,Intent i){Bundle b=i.getBundleExtra("result");if(b==null){save(c,"No Termux result received");return;}save(c,b.getString("stdout","")+"\n"+b.getString("stderr","")+"\n"+b.getString("errmsg","")+"\nExit: "+b.getInt("exitCode",-1));}
 static void save(Context c,String s){if(s.length()>32000)s=s.substring(s.length()-32000);c.getSharedPreferences("terminal",0).edit().putString("last",s).apply();}
}