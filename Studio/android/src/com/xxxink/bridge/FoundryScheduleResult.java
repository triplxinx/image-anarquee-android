package com.xxxink.bridge;
import android.content.*;
import android.os.Bundle;
public final class FoundryScheduleResult extends BroadcastReceiver {
 public void onReceive(Context c,Intent i){if(i.getData()==null)return;SharedPreferences p=c.getSharedPreferences(FoundrySchedule.PREF,0);if(!i.getData().getSchemeSpecificPart().equals(p.getString("request","")))return;Bundle b=i.getBundleExtra("result");int code=b==null?-1:b.getInt("exitCode",-1);String log=b==null?"No result":b.getString("stdout","")+"\n"+b.getString("stderr","")+"\n"+b.getString("errmsg","");if(log.length()>32000)log=log.substring(log.length()-32000);p.edit().putBoolean("running",false).remove("request").putLong("finished",System.currentTimeMillis()).putString("status","Completed; exit "+code).putString("log",log).apply();}
}