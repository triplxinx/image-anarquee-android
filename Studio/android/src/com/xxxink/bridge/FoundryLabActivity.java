package com.xxxink.bridge;
import android.app.*;
import android.os.*;
import android.content.*;
import android.widget.*;
import java.util.*;
import org.json.*;

public final class FoundryLabActivity extends Activity {
 static final String PREF="foundry-lab";
 static final String[] LABELS={"Check PHP","Check Node.js","Check FFmpeg","Check ImageMagick","Check Git","Check SQLite","Create backend workspace","PHP syntax check","Node syntax check"};
 static final String WORK="$HOME/.local/share/777-foundry-backend";
 static final String[] COMMANDS={"php -v","node --version","ffmpeg -version","magick -version","git --version","sqlite3 --version","mkdir -p \""+WORK+"\"","php -l \""+WORK+"/index.php\"","node --check \""+WORK+"/server.js\""};
 final Handler h=new Handler(Looper.getMainLooper()); final ArrayList<Integer> steps=new ArrayList<>();
 TextView output; LinearLayout list; Button run; boolean backend; EditText code; Spinner language;
 final Runnable refresh=new Runnable(){public void run(){renderStatus();h.postDelayed(this,700);}};
 android.content.SharedPreferences prefs(){return getSharedPreferences(PREF,0);}
 @Override public void onCreate(Bundle b){super.onCreate(b);backend="backend".equals(getIntent().getStringExtra("mode"));ScrollView sc=new ScrollView(this);LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(16,16,16,16);sc.addView(l);setContentView(sc);
 TextView title=new TextView(this);title.setText(backend?"777 // Backend Forge":"777 // Automation Circuit Lab");title.setTextSize(24);l.addView(title);
 if(backend){TextView tip=new TextView(this);tip.setText("Private Termux workspace. Only loopback preview ports 8091 and 8092. Never link these ports to Cloudflare. PHP and Node code runs with your Termux permissions; only run code you trust.");l.addView(tip);
 language=new Spinner(this);language.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"PHP","Node.js"}));l.addView(language);code=new EditText(this);code.setGravity(48);code.setTypeface(android.graphics.Typeface.MONOSPACE);code.setMinLines(8);l.addView(code);language.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onNothingSelected(android.widget.AdapterView<?> p){}public void onItemSelected(android.widget.AdapterView<?> p,android.view.View v,int i,long id){code.setText(prefs().getString("code"+i,i==0?"<?php echo '777 PHP preview';":"require('http').createServer((q,r)=>r.end('777 Node preview')).listen(8092,'127.0.0.1');"));}});
 button(l,"Save source privately",()->saveCode());button(l,"Stage & syntax check in Termux",()->stage(false));button(l,"Stage & start preview",()->stage(true));button(l,"Stop dedicated preview sessions",()->submit("tmux kill-session -t '=777-foundry-php' 2>/dev/null || true; tmux kill-session -t '=777-foundry-node' 2>/dev/null || true"));button(l,"Read preview logs",()->submit("tmux capture-pane -pt '=777-foundry-php' 2>/dev/null; tmux capture-pane -pt '=777-foundry-node' 2>/dev/null; true"));button(l,"Open preview in browser",()->startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("http://127.0.0.1:"+(language.getSelectedItemPosition()==0?8091:8092)+"/"))));
 }else{TextView tip=new TextView(this);tip.setText("Build a persistent sequence of predefined local jobs. Runs stop on the first failed step. No automatic publication or arbitrary shell blocks.");l.addView(tip);try{JSONArray a=new JSONArray(prefs().getString("steps","[]"));for(int i=0;i<a.length();i++){int n=a.getInt(i);if(n>=0&&n<LABELS.length)steps.add(n);}}catch(Exception ignored){}
 button(l,"Add operation",()->new AlertDialog.Builder(this).setTitle("Choose operation").setItems(LABELS,(d,i)->{steps.add(i);saveSteps();draw();}).show());list=new LinearLayout(this);list.setOrientation(1);l.addView(list);draw();run=button(l,"Run saved sequence",()->{if(steps.isEmpty())return;StringBuilder s=new StringBuilder("set -e; ");for(int n:steps)s.append("printf '%s\\n' ").append(quote("STEP: "+LABELS[n])).append("; ").append(COMMANDS[n]).append("; ");s.append("echo 'Sequence complete'");submit(s.toString());});}
 button(l,"Superpower Manager",()->startActivity(new Intent(this,SuperpowerActivity.class)));button(l,"Open Termux console",()->startActivity(new Intent(this,TerminalActivity.class)));output=new TextView(this);output.setTypeface(android.graphics.Typeface.MONOSPACE);output.setTextIsSelectable(true);l.addView(output);renderStatus();}
 Button button(LinearLayout l,String s,Runnable r){Button b=new Button(this);b.setText(s);b.setOnClickListener(v->r.run());l.addView(b);return b;}
 static String quote(String s){return "'"+s.replace("'","'\"'\"'")+"'";}
 void saveCode(){prefs().edit().putString("code"+language.getSelectedItemPosition(),code.getText().toString()).apply();}
 void stage(boolean start){saveCode();int n=language.getSelectedItemPosition();String s=code.getText().toString();if(s.length()>64000){Toast.makeText(this,"Source exceeds 64K editor limit",Toast.LENGTH_LONG).show();return;}String encoded=android.util.Base64.encodeToString(s.getBytes(java.nio.charset.StandardCharsets.UTF_8),android.util.Base64.NO_WRAP);String file=n==0?"index.php":"server.js",session=n==0?"777-foundry-php":"777-foundry-node";
 String cmd="set -e; umask 077; mkdir -p \""+WORK+"\"; cd \""+WORK+"\"; printf %s "+quote(encoded)+" | base64 -d > "+file+".tmp; "+(n==0?"php -l "+file+".tmp":"node --check < "+file+".tmp")+"; mv "+file+".tmp "+file+"; ";
 if(start)cmd+="tmux kill-session -t '="+session+"' 2>/dev/null || true; tmux new-session -d -s "+session+" "+quote(n==0?"cd \"$HOME/.local/share/777-foundry-backend\" && php -S 127.0.0.1:8091":"cd \"$HOME/.local/share/777-foundry-backend\" && node server.js")+"; echo 'Preview start requested; inspect logs'; ";
 final String c=cmd;new AlertDialog.Builder(this).setTitle(start?"Execute trusted backend code?":"Stage source and check syntax?").setMessage("This uses Termux under your user permissions. Production hosting is not intentionally changed.").setNegativeButton("Cancel",null).setPositiveButton("Continue",(d,w)->submit(c)).show();}
 void saveSteps(){JSONArray a=new JSONArray();for(int n:steps)a.put(n);prefs().edit().putString("steps",a.toString()).apply();}
 void draw(){list.removeAllViews();for(int i=0;i<steps.size();i++){final int n=i;LinearLayout row=new LinearLayout(this);TextView t=new TextView(this);t.setText((i+1)+". "+LABELS[steps.get(i)]);row.addView(t,new LinearLayout.LayoutParams(0,-2,1));button(row,"↑",()->{if(n>0){Collections.swap(steps,n,n-1);saveSteps();draw();}});button(row,"↓",()->{if(n+1<steps.size()){Collections.swap(steps,n,n+1);saveSteps();draw();}});button(row,"×",()->{steps.remove(n);saveSteps();draw();});list.addView(row);}}
 void submit(String cmd){if(!TermuxBridge.permitted(this)){Toast.makeText(this,"Grant permission then retry",Toast.LENGTH_LONG).show();return;}TermuxBridge.run(this,cmd);}
 void renderStatus(){output.setText(getSharedPreferences("terminal",0).getString("last","No command results yet"));}
 @Override protected void onResume(){super.onResume();h.post(refresh);}
 @Override protected void onPause(){h.removeCallbacks(refresh);super.onPause();}
}
