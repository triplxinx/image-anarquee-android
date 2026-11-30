package com.xxxink.bridge;
import android.app.job.*;
import android.app.*;
import android.content.*;
import android.os.*;
import org.json.*;
public final class FoundrySchedule extends JobService {
 static final int ID=77731;
 static final String PREF="foundry-schedule";
 public static boolean configure(Context c,int minutes,boolean charging){
 JobScheduler scheduler=c.getSystemService(JobScheduler.class);
 if(minutes==0){scheduler.cancel(ID);c.getSharedPreferences(PREF,0).edit().putBoolean("enabled",false).apply();return true;}
 JobInfo info=new JobInfo.Builder(ID,new ComponentName(c,FoundrySchedule.class)).setPeriodic(Math.max(15,minutes)*60000L).setPersisted(true).setRequiresCharging(charging).setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build();
 boolean ok=scheduler.schedule(info)==JobScheduler.RESULT_SUCCESS;
 c.getSharedPreferences(PREF,0).edit().putBoolean("enabled",ok).putInt("minutes",minutes).putBoolean("charging",charging).apply();return ok;
 }
 @Override public boolean onStartJob(JobParameters params){
 android.content.SharedPreferences p=getSharedPreferences(PREF,0);
 if(!p.getBoolean("enabled",false))return false;
 if(checkSelfPermission(TermuxBridge.PERMISSION)!=android.content.pm.PackageManager.PERMISSION_GRANTED){p.edit().putString("status","Termux permission required").apply();return false;}
 if(p.getBoolean("running",false)){long age=System.currentTimeMillis()-p.getLong("started",0);if(age<3600000L)return false;}
 StringBuilder cmd=new StringBuilder("set -e; ");
 try{JSONArray a=new JSONArray(getSharedPreferences("foundry-lab",0).getString("steps","[]"));if(a.length()==0){p.edit().putString("status","No saved workflow").apply();return false;}for(int i=0;i<a.length();i++){int n=a.getInt(i);if(n<0||n>=FoundryLabActivity.COMMANDS.length)throw new IllegalArgumentException();cmd.append(FoundryLabActivity.COMMANDS[n]).append("; ");}}
 catch(Exception e){p.edit().putString("status","Invalid saved sequence").apply();return false;}
 String request=java.util.UUID.randomUUID().toString();
 p.edit().putString("request",request).putBoolean("running",true).putLong("started",System.currentTimeMillis()).putString("status","Dispatching scheduled workflow").apply();
 Intent i=new Intent("com.termux.RUN_COMMAND").setClassName("com.termux","com.termux.app.RunCommandService");
 i.putExtra("com.termux.RUN_COMMAND_PATH",TermuxBridge.BIN+"bash");i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS",new String[]{"-lc",cmd.toString()});i.putExtra("com.termux.RUN_COMMAND_BACKGROUND",true);
 Intent result=new Intent(this,FoundryScheduleResult.class).setData(android.net.Uri.parse("foundryjob:"+request));i.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT",PendingIntent.getBroadcast(this,0,result,PendingIntent.FLAG_MUTABLE|PendingIntent.FLAG_ONE_SHOT));
 try{startService(i);p.edit().putString("status","Dispatched; awaiting Termux result").apply();}catch(Exception e){p.edit().putBoolean("running",false).putString("status","Android rejected background dispatch: "+e.getMessage()).apply();}
 return false;
 }
 @Override public boolean onStopJob(JobParameters p){return false;}
}
