package com.xxxink.bridge;

import studio.ellis.archivedesk.SafeWindow;
import android.app.*;
import android.content.*;
import android.os.*;
import android.widget.*;
import java.io.*;
import java.util.*;
public final class FoundryWorkspace extends Activity {
 TextView status;
 static final String HOME="$HOME/.local/share/777-foundry-workspace";
 static final int LIMIT=256*1024;
 public void onCreate(Bundle b){super.onCreate(b);LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(20,20,20,20);SafeWindow.setContent(this, l);status=new TextView(this);status.setText("Private Android ↔ Termux workspace. Small source and data files only. No public publication.");l.addView(status);
 button(l,"Large-file shared workspace",()->startActivity(new Intent(this,FoundryShared.class)));button(l,"Import file to workspace",()->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,91);});
 button(l,"List Termux workspace",()->TermuxBridge.run(this,"mkdir -p \""+HOME+"\"; ls -lah \""+HOME+"\""));
 button(l,"Export Termux file",()->{EditText e=new EditText(this);e.setHint("Filename");new AlertDialog.Builder(this).setTitle("Read workspace file").setView(e).setNegativeButton("Cancel",null).setPositiveButton("Read",(d,w)->{String n=e.getText().toString();if(valid(n))TermuxBridge.run(this,"cd \""+HOME+"\" && test -f "+n+" && test ! -L "+n+" && test $(wc -c < "+n+") -le 16384 && base64 -w0 "+n);else status.setText("Invalid filename");}).show();});
 button(l,"Save last exported Base64 as file",()->{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"workspace-export.bin");startActivityForResult(i,92);});
 button(l,"View command results",()->startActivity(new Intent(this,TerminalActivity.class)));
 }
 static boolean valid(String n){return n!=null&&n.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,79}");}
 void button(LinearLayout l,String s,Runnable r){Button b=new Button(this);b.setText(s);b.setOnClickListener(v->r.run());l.addView(b);}
 protected void onActivityResult(int req,int res,Intent i){super.onActivityResult(req,res,i);if(res!=RESULT_OK||i==null||i.getData()==null)return;
 try{if(req==91){String n=null;try(android.database.Cursor c=getContentResolver().query(i.getData(),new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst())n=c.getString(0);}if(!valid(n))throw new IOException("Unsupported filename");ByteArrayOutputStream o=new ByteArrayOutputStream();try(InputStream in=getContentResolver().openInputStream(i.getData())){byte[] b=new byte[8192];int k;while((k=in.read(b))!=-1){if(o.size()+k>48000)throw new IOException("Source transfer limited to 48 KB per request");o.write(b,0,k);}}String data=android.util.Base64.encodeToString(o.toByteArray(),android.util.Base64.NO_WRAP);String name=n;new AlertDialog.Builder(this).setMessage("Copy "+name+" to private Termux workspace? Existing files will not be overwritten.").setNegativeButton("Cancel",null).setPositiveButton("Copy",(d,w)->TermuxBridge.run(this,"set -e; umask 077; mkdir -p \""+HOME+"\"; cd \""+HOME+"\"; test ! -e "+name+"; t=$(mktemp); trap 'rm -f \"$t\"' EXIT; printf %s '"+data+"' | base64 -d > \"$t\"; ln \"$t\" "+name+"; echo 'Workspace file copied'")).show();}
 else if(req==92){String s=getSharedPreferences("terminal",0).getString("last","");String[] lines=s.split("\\n");if(lines.length<2||!s.endsWith("Exit: 0")||!lines[0].matches("[A-Za-z0-9+/=]*"))throw new IOException("No valid successful export result");byte[] data=android.util.Base64.decode(lines[0],android.util.Base64.DEFAULT);try(OutputStream out=getContentResolver().openOutputStream(i.getData())){out.write(data);}status.setText("Export saved");}}
 catch(Exception e){status.setText(e.getMessage());}}
}
