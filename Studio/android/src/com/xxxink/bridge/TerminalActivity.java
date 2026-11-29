package com.xxxink.bridge;
import android.app.*;
import android.os.*;
import android.content.*;
import android.widget.*;
public final class TerminalActivity extends Activity {
 EditText command; TextView output; Handler h=new Handler(); Runnable poll=new Runnable(){public void run(){output.setText(getSharedPreferences("terminal",0).getString("last","No command output yet"));h.postDelayed(this,750);}};
 public void onCreate(Bundle b){super.onCreate(b);getWindow().setLayout(-1,-2);LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(16,16,16,16);setContentView(l);TextView title=new TextView(this);title.setText("777 // Local Termux console");l.addView(title);output=new TextView(this);output.setTextIsSelectable(true);output.setTypeface(android.graphics.Typeface.MONOSPACE);ScrollView scroll=new ScrollView(this);scroll.addView(output);l.addView(scroll,new LinearLayout.LayoutParams(-1,Math.round(240*getResources().getDisplayMetrics().density)));command=new EditText(this);command.setSingleLine(true);command.setHint("Enter local shell command");l.addView(command);button(l,"Run",()->{String s=command.getText().toString();if(!s.trim().isEmpty()){command.setText("");TermuxBridge.run(this,s);}});button(l,"Diagnostics",()->TermuxBridge.run(this,TermuxBridge.CHECK));button(l,"Install hosting dependencies",()->new AlertDialog.Builder(this).setMessage("Install cloudflared, PHP and tmux in Termux?").setNegativeButton("Cancel",null).setPositiveButton("Install",(d,w)->TermuxBridge.run(this,"pkg install -y cloudflared php tmux")).show());button(l,"Open full Termux",()->{Intent i=getPackageManager().getLaunchIntentForPackage("com.termux");if(i!=null)startActivity(i);else Toast.makeText(this,"Install Termux first",Toast.LENGTH_LONG).show();});button(l,"Clear output",()->TerminalResult.save(this,""));button(l,"Close",()->finish());}
 void button(LinearLayout l,String label,Runnable r){Button b=new Button(this);b.setText(label);b.setOnClickListener(v->r.run());l.addView(b);}
 protected void onResume(){super.onResume();h.post(poll);}protected void onPause(){h.removeCallbacks(poll);super.onPause();}
}
