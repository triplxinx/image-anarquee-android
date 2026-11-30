package com.xxxink.bridge;
import android.app.*;
import android.content.*;
import android.os.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import org.json.*;

public final class FoundryActivity extends Activity {
 File root, draft, target, revisions; String baseline; EditText source; WebView preview; TextView info; boolean ready;
 String hash(byte[] b)throws Exception{return android.util.Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(b),android.util.Base64.NO_WRAP);}
 byte[] read(File f)throws IOException{if(!f.isFile()||f.length()>4194304)throw new IOException("Missing file or exceeds 4 MiB editor limit");return Files.readAllBytes(f.toPath());}
 void atomic(File f,byte[] b)throws IOException{File tmp=File.createTempFile(".foundry-",".tmp",f.getParentFile());try{try(FileOutputStream o=new FileOutputStream(tmp)){o.write(b);o.getFD().sync();}Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}finally{tmp.delete();}}
 @Override public void onCreate(Bundle state){super.onCreate(state);
 LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(12,12,12,12);setContentView(l);info=new TextView(this);l.addView(info);
 try{String p=getSharedPreferences("host",0).getString("root","");if(p.isEmpty())throw new IOException("Open Website Studio and initialize a site first");root=new File(p).getCanonicalFile();if(!root.getPath().startsWith(getFilesDir().getCanonicalPath()+File.separator))throw new IOException("Unsafe website root");
 target=new File(root,"index.html");File privateDir=new File(getFilesDir(),"foundry/"+hash(root.getPath().getBytes(StandardCharsets.UTF_8)).replace('/','_').replace('+','-'));privateDir.mkdirs();draft=new File(privateDir,"draft.html");revisions=new File(privateDir,"revisions");revisions.mkdirs();
 baseline=target.isFile()?hash(read(target)):"absent";File base=new File(privateDir,"base.txt");if(draft.isFile()&&base.isFile())baseline=new String(read(base),StandardCharsets.UTF_8);else{byte[] initial=target.isFile()?read(target):"<!doctype html><html><meta name=viewport content='width=device-width, initial-scale=1'><body><h1>XXX!NK.</h1><a href='/?page=cinema'>Do Not Enter</a></body></html>".getBytes(StandardCharsets.UTF_8);atomic(base,baseline.getBytes(StandardCharsets.UTF_8));atomic(draft,initial);}
 source=new EditText(this);source.setTypeface(android.graphics.Typeface.MONOSPACE);source.setGravity(48);source.setText(new String(read(draft),StandardCharsets.UTF_8));l.addView(source,new LinearLayout.LayoutParams(-1,0,1));
 preview=new WebView(this);preview.getSettings().setJavaScriptEnabled(true);preview.getSettings().setAllowFileAccess(false);preview.getSettings().setAllowContentAccess(false);preview.getSettings().setBlockNetworkLoads(true);preview.getSettings().setDomStorageEnabled(false);preview.setWebViewClient(new WebViewClient(){public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));}});l.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
 HorizontalScrollView sc=new HorizontalScrollView(this);LinearLayout bar=new LinearLayout(this);sc.addView(bar);l.addView(sc);
 button(bar,"Preview / save",()->save());button(bar,"X-Ray",()->inspect());button(bar,"Publish",()->confirm());button(bar,"Restore revision",()->restore());button(bar,"Termux packs",()->startActivity(new Intent(this,SuperpowerActivity.class)));button(bar,"Close",()->finish());save();
 }catch(Exception e){info.setText("Foundry: "+e.getMessage());}}
 void button(LinearLayout l,String label,Runnable r){Button b=new Button(this);b.setText(label);l.addView(b);b.setOnClickListener(v->r.run());}
 File baseFile(){return new File(draft.getParentFile(),"base.txt");}
 void save(){try{byte[] b=source.getText().toString().getBytes(StandardCharsets.UTF_8);if(b.length>4194304)throw new IOException("Draft too large");atomic(draft,b);String html=new String(b,StandardCharsets.UTF_8);String policy="<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'; img-src data:; script-src 'none'; form-action 'none'; base-uri 'none'\">";preview.loadDataWithBaseURL("https://foundry-preview.invalid/",policy+html,"text/html","UTF-8",null);info.setText("Private draft saved. Preview blocks scripts, external resources and navigation.");}catch(Exception e){info.setText(e.toString());}}
 void inspect(){preview.evaluateJavascript("(function(){return JSON.stringify(Array.from(document.querySelectorAll('body *')).slice(0,200).map(e=>({tag:e.tagName,id:e.id,classes:String(e.className),width:Math.round(e.getBoundingClientRect().width),height:Math.round(e.getBoundingClientRect().height),display:getComputedStyle(e).display,color:getComputedStyle(e).color})))})()",r->{new AlertDialog.Builder(this).setTitle("X-Ray: DOM and computed properties").setMessage(r).setPositiveButton("Close",null).show();});}
 void confirm(){new AlertDialog.Builder(this).setTitle("Publish to experimental site?").setMessage("Replaces the experimental homepage only. A previous static homepage will be backed up. Original production app data is not touched.").setNegativeButton("Cancel",null).setPositiveButton("Publish",(d,w)->publish()).show();}
 void publish(){try{String current=target.isFile()?hash(read(target)):"absent";if(!current.equals(baseline))throw new IOException("Homepage changed since draft began; publication refused");byte[] b=source.getText().toString().getBytes(StandardCharsets.UTF_8);if(b.length>4194304||b.length==0)throw new IOException("Invalid draft size");if(target.isFile())atomic(new File(revisions,System.currentTimeMillis()+"-"+java.util.UUID.randomUUID()+".html"),read(target));atomic(draft,b);atomic(target,b);baseline=hash(b);atomic(baseFile(),baseline.getBytes(StandardCharsets.UTF_8));info.setText("Experimental homepage published.");}catch(Exception e){info.setText("Publish refused: "+e.getMessage());}}
 void restore(){File[] files=revisions.listFiles((d,n)->n.endsWith(".html"));if(files==null||files.length==0){info.setText("No static homepage revisions yet");return;}java.util.Arrays.sort(files,(a,b)->b.getName().compareTo(a.getName()));String[] names=new String[files.length];for(int i=0;i<files.length;i++)names[i]=files[i].getName();new AlertDialog.Builder(this).setTitle("Load revision into draft").setItems(names,(d,i)->{try{source.setText(new String(read(files[i]),StandardCharsets.UTF_8));save();}catch(Exception e){info.setText(e.toString());}}).show();}
 @Override protected void onDestroy(){if(preview!=null)preview.destroy();super.onDestroy();}
}
