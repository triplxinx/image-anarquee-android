package com.xxxink.bridge;

import studio.ellis.archivedesk.SafeWindow;

import android.app.*;
import android.content.*;
import android.os.*;
import android.graphics.Typeface;
import android.widget.*;
import java.util.*;

public final class SuperpowerActivity extends Activity {
 static final String PREF="superpowers";
 static final String[][] PACKS={
 {"Hosting Engine","PHP, HTTPS tunnel and persistent sessions","php cloudflared tmux","php cloudflared tmux"},
 {"Cinema & Audio Engine","Video conversion, audio and media analysis","ffmpeg","ffmpeg ffprobe"},
 {"Image Foundry","Image conversion and metadata","imagemagick exiftool","magick exiftool"},
 {"Document Intelligence","OCR and PDF extraction/rendering","tesseract poppler","tesseract pdftotext pdftoppm pdfinfo"},
 {"Cloud & Backup Engine","Authorized cloud and incremental copies","rclone rsync","rclone rsync"},
 {"Research & Automation","Scripting, local databases and JSON","python sqlite jq","python sqlite3 jq"},
 {"Advanced Web Development","JavaScript runtime and version control","nodejs git","node git"},
 {"Linux Distribution Environment","Optional Linux userspace","proot-distro","proot-distro"},
 {"Software Compilation","Optional native compiler toolchain","clang make cmake","clang make cmake"}
 };
 final Handler handler=new Handler(Looper.getMainLooper());
 CheckBox[] picks=new CheckBox[PACKS.length]; TextView[] states=new TextView[PACKS.length];
 TextView output; Button install,check;
 final Runnable refresh=new Runnable(){public void run(){render();handler.postDelayed(this,800);}};
 @Override public void onCreate(Bundle b){super.onCreate(b);
 ScrollView sc=new ScrollView(this);LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(20,20,20,20);sc.addView(l);SafeWindow.setContent(this, sc);
 TextView title=new TextView(this);title.setText("777 // Termux Superpower Manager");title.setTextSize(24);title.setTypeface(null,Typeface.BOLD);l.addView(title);
 TextView intro=new TextView(this);intro.setText("Choose capability packs, check actual executables, then install selected dependencies. No automatic upgrades or removal. Tools stay in Termux; selecting a pack does not grant cloud account access.");l.addView(intro);
 for(int i=0;i<PACKS.length;i++){final int n=i;CheckBox c=new CheckBox(this);picks[i]=c;c.setText(PACKS[i][0]);c.setChecked(getSharedPreferences(PREF,0).getBoolean("selected"+i,i<7));c.setOnCheckedChangeListener((v,on)->getSharedPreferences(PREF,0).edit().putBoolean("selected"+n,on).apply());l.addView(c);
 TextView t=new TextView(this);t.setText(PACKS[i][1]+"\nPackages: "+PACKS[i][2]);t.setPadding(36,0,0,0);l.addView(t);
 states[i]=new TextView(this);states[i].setPadding(36,0,0,12);l.addView(states[i]);}
 check=button(l,"Check installed tools",()->submit(false));
 install=button(l,"Install selected packs",()->confirm());
 button(l,"Open Termux",()->{Intent i=getPackageManager().getLaunchIntentForPackage("com.termux");if(i==null)Toast.makeText(this,"Install Termux from its official distribution first.",Toast.LENGTH_LONG).show();else startActivity(i);});
 button(l,"Clear stale request / retry",()->new AlertDialog.Builder(this).setMessage("Only reset if the previous command has finished or failed in Termux. This does not cancel a running installation.").setNegativeButton("Cancel",null).setPositiveButton("Reset",(d,w)->{getSharedPreferences(PREF,0).edit().putBoolean("busy",false).remove("request").apply();render();}).show());
 output=new TextView(this);output.setTypeface(Typeface.MONOSPACE);output.setTextIsSelectable(true);l.addView(output);render();
 }
 Button button(LinearLayout l,String s,Runnable r){Button b=new Button(this);b.setText(s);b.setOnClickListener(v->r.run());l.addView(b);return b;}
 Set<String> packages(){Set<String> p=new LinkedHashSet<>();for(int i=0;i<PACKS.length;i++)if(picks[i].isChecked())Collections.addAll(p,PACKS[i][2].split(" "));return p;}
 void confirm(){Set<String> p=packages();if(p.isEmpty()){Toast.makeText(this,"Select at least one pack",Toast.LENGTH_SHORT).show();return;}new AlertDialog.Builder(this).setTitle("Install selected dependencies?").setMessage(String.join(", ",p)+"\n\nDownloads may use mobile data and substantial storage. Existing hosting sessions are not intentionally stopped.").setNegativeButton("Cancel",null).setPositiveButton("Install",(d,w)->submit(true)).show();}
 static String probe(){StringBuilder s=new StringBuilder();for(int i=0;i<PACKS.length;i++){s.append("missing=''; ");for(String bin:PACKS[i][3].split(" "))s.append("command -v ").append(bin).append(" >/dev/null 2>&1 || missing=\"$missing ").append(bin).append("\"; ");s.append("printf '777PACK|").append(i).append("|%s\\n' \"$missing\"; ");}return s.toString();}
 void submit(boolean installing){if(getSharedPreferences(PREF,0).getBoolean("busy",false))return;if(!TermuxBridge.permitted(this)){Toast.makeText(this,"Grant Termux permission, then retry.",Toast.LENGTH_LONG).show();return;}
 String cmd=probe();if(installing){Set<String> p=packages();if(p.isEmpty())return;cmd="pkg install -y "+String.join(" ",p)+"; rc=$?; "+cmd+" exit \"$rc\"";}
 String request=UUID.randomUUID().toString();getSharedPreferences(PREF,0).edit().putBoolean("busy",true).putString("request",request).putString("output","Waiting for Termux result…").apply();TermuxBridge.runPack(this,cmd,request);render();}
 void render(){android.content.SharedPreferences p=getSharedPreferences(PREF,0);boolean busy=p.getBoolean("busy",false);check.setEnabled(!busy);install.setEnabled(!busy);for(int i=0;i<states.length;i++)states[i].setText(p.getString("state"+i,"Not checked"));output.setText(p.getString("output","Enable external commands in Termux, grant permission, then check tools."));}
 @Override protected void onResume(){super.onResume();handler.post(refresh);}
 @Override protected void onPause(){handler.removeCallbacks(refresh);super.onPause();}
}
