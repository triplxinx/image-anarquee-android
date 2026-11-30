package com.xxxink.bridge;
import android.app.job.*;
import android.content.*;
public final class FoundryMediaWatch extends JobService {
 static final int ID=77733;
 static final String PREF="foundry-media-watch";
 static void configure(Context c,String cmd){
 JobScheduler j=c.getSystemService(JobScheduler.class);
 if(cmd==null){c.getSharedPreferences(PREF,0).edit().clear().commit();j.cancel(ID);return;}
 c.getSharedPreferences(PREF,0).edit().putString("command",cmd).putString("status","Recovery requested").commit();
 int result=j.schedule(new JobInfo.Builder(ID,new ComponentName(c,FoundryMediaWatch.class)).setPeriodic(15*60000L).setPersisted(true).setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build());
 c.getSharedPreferences(PREF,0).edit().putString("status",result==JobScheduler.RESULT_SUCCESS?"Recovery scheduled":"Scheduling failed").apply();
 }
 public boolean onStartJob(JobParameters p){
 android.content.SharedPreferences pref=getSharedPreferences(PREF,0);
 String cmd=pref.getString("command","");
 if(cmd.isEmpty())return false;
 if(checkSelfPermission(TermuxBridge.PERMISSION)!=android.content.pm.PackageManager.PERMISSION_GRANTED){pref.edit().putString("status","Termux permission unavailable").apply();return false;}
 Intent i=new Intent("com.termux.RUN_COMMAND").setClassName("com.termux","com.termux.app.RunCommandService");
 i.putExtra("com.termux.RUN_COMMAND_PATH",TermuxBridge.BIN+"bash");i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS",new String[]{"-lc",cmd});i.putExtra("com.termux.RUN_COMMAND_BACKGROUND",true);
 try{startService(i);pref.edit().putString("status","Recovery check dispatched; worker status not confirmed").apply();}catch(Exception e){pref.edit().putString("status","Recovery dispatch rejected: "+e.getMessage()).apply();}
 return false;
 }
 public boolean onStopJob(JobParameters p){return false;}
}