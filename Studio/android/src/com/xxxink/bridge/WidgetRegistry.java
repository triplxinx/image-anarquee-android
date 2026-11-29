package com.xxxink.bridge;
import android.app.*;
import android.content.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
public final class WidgetRegistry {
 static final String[] IDS={"living","rabbit","time","curator","license","vault","zine","commission","wall","text","pdf","pitch","psy","mockup","map","radio","compare","dice","status","remix"};
 static final String[] NAMES={"Living Gallery","Rabbit Hole","Archive Time Machine","Build Your Own Exhibition","Instant Licensing Desk","Secret Exhibition","Living Zine","Commission Workbench","Digital Wheatpaste Wall","Continuous Manuscript","Underground Reading Room","Personalized Pitch Portal","Psychedelic Shuffle","Merchandise Simulator","Geographic Memory Map","Underground Broadcast","Reality Layers","Creative Oracle","Living Server","Remix Playground"};
 static void show(Activity a){android.content.SharedPreferences p=a.getSharedPreferences("widgets",0);boolean[] checked=new boolean[IDS.length];for(int i=0;i<IDS.length;i++)checked[i]=p.getBoolean(IDS[i],i<12);
 new AlertDialog.Builder(a).setTitle("Website widgets").setMultiChoiceItems(NAMES,checked,(d,i,v)->checked[i]=v).setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{android.content.SharedPreferences.Editor e=p.edit();for(int i=0;i<IDS.length;i++)e.putBoolean(IDS[i],checked[i]);e.apply();}).show();}
 static String config(Context c){JSONArray arr=new JSONArray();for(int i=0;i<IDS.length;i++){try{JSONObject o=new JSONObject();o.put("id",IDS[i]);o.put("name",NAMES[i]);o.put("enabled",c.getSharedPreferences("widgets",0).getBoolean(IDS[i],i<12));arr.put(o);}catch(JSONException ignored){}}return arr.toString();}
}
