package com.xxxink.bridge;
import android.content.*;
import android.os.Bundle;
public final class SuperpowerResult extends BroadcastReceiver {
 @Override public void onReceive(Context c,Intent i){if(i.getData()==null||!"777pack".equals(i.getData().getScheme()))return;finish(c,i.getData().getSchemeSpecificPart(),i.getBundleExtra("result"),"No Termux result. Check external commands and permissions.");}
 static void finish(Context c,String request,Bundle b,String fallback){
 SharedPreferences p=c.getSharedPreferences(SuperpowerActivity.PREF,0);if(!request.equals(p.getString("request","")))return;
 SharedPreferences.Editor e=p.edit().putBoolean("busy",false).remove("request");
 String out=b==null?"":b.getString("stdout","");String err=b==null?"":b.getString("stderr","");String msg=b==null?fallback:b.getString("errmsg","");int code=b==null?-1:b.getInt("exitCode",-1);
 for(int j=0;j<SuperpowerActivity.PACKS.length;j++)e.putString("state"+j,"Not verified in latest check");
 for(String line:out.split("\n")){if(!line.startsWith("777PACK|"))continue;String[] parts=line.split("\\|",3);if(parts.length!=3)continue;try{int n=Integer.parseInt(parts[1]);if(n>=0&&n<SuperpowerActivity.PACKS.length)e.putString("state"+n,parts[2].trim().isEmpty()?"All required commands found":"Missing:"+parts[2]);}catch(NumberFormatException ignored){}}
 String log=out+"\n"+err+"\n"+msg+"\nExit: "+code;if(log.length()>32000)log=log.substring(log.length()-32000);e.putString("output",log).apply();
 }
}