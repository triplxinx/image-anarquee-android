package com.xxxink.bridge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

public final class TerminalResult extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent) {
        int request=intent.getIntExtra("request",-1);
        if(request==-1)return;
        Bundle result=intent.getBundleExtra("result");
        String text;
        if(result==null)text="No Termux result received.";
        else {
            String stdout=result.getString("stdout","");
            String stderr=result.getString("stderr","");
            String error=result.getString("errmsg","");
            text=stdout+(stderr.isEmpty()?"":"\n"+stderr)+(error.isEmpty()?"":"\n"+error)
                +"\nExit: "+result.getInt("exitCode",-1);
        }
        String label=intent.getStringExtra("label");
        String pretty=trim((label==null?"Termux":label)+"\n"+text);
        String slot="reply-"+Math.floorMod(request,48);
        context.getSharedPreferences("terminal",0).edit().putString(slot,trim(text))
            .putInt(slot+"-id",request).putString("last",pretty).apply();
    }
    static String read(Context context,int request){
        String slot="reply-"+Math.floorMod(request,48);
        android.content.SharedPreferences prefs=context.getSharedPreferences("terminal",0);
        return prefs.getInt(slot+"-id",-1)==request?prefs.getString(slot,null):null;
    }
    private static String trim(String value){return value.length()>16000?value.substring(value.length()-16000):value;}
    static void save(Context context,String value) {
        context.getSharedPreferences("terminal",0).edit().putString("last",trim(value)).apply();
    }
}
