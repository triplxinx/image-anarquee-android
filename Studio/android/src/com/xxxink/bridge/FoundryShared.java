package com.xxxink.bridge;
import android.app.*;
import android.content.*;
import android.os.*;
import android.widget.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.*;
public final class FoundryShared extends Activity {
 static final String PREF="foundry-shared";
 TextView status;
 public void onCreate(Bundle b){super.onCreate(b);LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(20,20,20,20);setContentView(l);status=new TextView(this);l.addView(status);showState();
 button(l,"Link shared folder",()->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,101);});
 button(l,"Queue file into shared folder",()->{if(tree()==null){status.setText("Link folder first");return;}Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,102);});
 button(l,"Retry / resume queued transfers",()->FoundryTransfer.schedule(this));
 button(l,"Refresh queue status",()->showState());
 button(l,"Check Termux shared storage",()->TermuxBridge.run(this,"ls -ld \"$HOME/storage/shared\"; ls -ld \"$HOME/storage/shared/Documents\"; echo 'Use termux-setup-storage if unavailable'"));
 button(l,"Open Termux console",()->startActivity(new Intent(this,TerminalActivity.class)));
 }
 Uri tree(){String s=getSharedPreferences(PREF,0).getString("tree","");return s.isEmpty()?null:Uri.parse(s);}
 void showState(){status.setText("Choose a dedicated folder under shared Documents, for example Documents/777-Workspace. In Termux run termux-setup-storage and access it through ~/storage/shared/Documents/777-Workspace. Shared storage is not private to Termux. Never place secrets here.\nFolder: "+tree()+"\n"+FoundryTransfer.summary(this));}
 void button(LinearLayout l,String s,Runnable r){Button b=new Button(this);b.setText(s);l.addView(b);b.setOnClickListener(v->r.run());}
 @Override protected void onActivityResult(int req,int res,Intent i){super.onActivityResult(req,res,i);if(res!=RESULT_OK||i==null||i.getData()==null)return;try{Uri u=i.getData();if(req==101){if(!"com.android.externalstorage.documents".equals(u.getAuthority())||!DocumentsContract.getTreeDocumentId(u).startsWith("primary:Documents/"))throw new IOException("Select a dedicated subfolder of internal shared Documents");getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);getSharedPreferences(PREF,0).edit().putString("tree",u.toString()).commit();showState();}else if(req==102){getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);FoundryTransfer.enqueue(this,u,tree());showState();}}catch(Exception e){status.setText(e.toString());}}
}
