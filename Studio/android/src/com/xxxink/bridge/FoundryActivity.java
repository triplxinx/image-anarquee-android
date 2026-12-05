package com.xxxink.bridge;

import studio.ellis.archivedesk.SafeWindow;
import studio.ellis.archivedesk.WorkOrderReceipts;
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
 private static final int DRAFT_LIMIT = 4194304;
 private static final String JOB = "workOrderId", VERSION = "workOrderVersion", ROOT = "workOrderRoot";
 private String jobId;
 private String galleryRoute;
 File root, draft, target, revisions; String baseline; EditText source; WebView preview; TextView info; boolean ready;
 static String hash(byte[] b)throws Exception{return android.util.Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(b),android.util.Base64.NO_WRAP);}
 byte[] read(File f)throws IOException{if(!f.isFile()||f.length()>4194304)throw new IOException("Missing file or exceeds 4 MiB editor limit");return Files.readAllBytes(f.toPath());}
 static void atomic(File f,byte[] b)throws IOException{File tmp=File.createTempFile(".foundry-",".tmp",f.getParentFile());try{try(FileOutputStream o=new FileOutputStream(tmp)){o.write(b);o.getFD().sync();}Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}finally{tmp.delete();}}
 private static boolean uuid(String value) {
  return value!=null&&value.matches("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}");
 }

 private static File siteRoot(Context context) throws IOException {
  String path=context.getSharedPreferences("host",0).getString("root","");
  if(path.isEmpty())throw new IOException("Initialize Website Studio first");
  File root=new File(path).getCanonicalFile();
  if(!root.isDirectory()||!root.getPath().startsWith(context.getFilesDir().getCanonicalPath()+File.separator))
   throw new IOException("Unsafe website root");
  return root;
 }

 private static String rootKey(File root) throws IOException {
  try{return hash(root.getPath().getBytes(StandardCharsets.UTF_8)).replace('/','_').replace('+','-');}
  catch(Exception e){throw new IOException("Could not identify website",e);}
 }

 private static File galleryTarget(File root,String job) throws IOException {
  File target=new File(root,"galleries/work-order-"+job+"/index.html");
  if(!target.equals(target.getCanonicalFile()))throw new IOException("Unsafe gallery path");
  return target;
 }

 public static synchronized Intent stageWorkOrder(Context context,String job,String version,String html) throws IOException {
  if(!uuid(job)||!uuid(version)||html==null||html.length()>DRAFT_LIMIT)throw new IOException("Invalid gallery draft");
  byte[] bytes=html.getBytes(StandardCharsets.UTF_8);
  if(bytes.length>DRAFT_LIMIT||bytes.length==0)throw new IOException("Gallery exceeds 4 MiB draft limit");
  File root=siteRoot(context);
  File target=galleryTarget(root,job);
  File dir=new File(context.getFilesDir(),"foundry/"+rootKey(root)+"/orders/"+job+"/"+version);
  if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Could not create private gallery draft");
  File draft=new File(dir,"draft.html"), base=new File(dir,"base.txt");
  if(!draft.isFile()){
   String baseline="absent";
   if(target.isFile()){
    if(target.length()>DRAFT_LIMIT)throw new IOException("Existing gallery exceeds editor limit");
    try{baseline=hash(Files.readAllBytes(target.toPath()));}
    catch(Exception e){throw new IOException("Could not fingerprint existing gallery",e);}
   }
   atomic(base,baseline.getBytes(StandardCharsets.UTF_8));
   atomic(draft,bytes);
  }
  return new Intent(context,FoundryActivity.class).putExtra(JOB,job).putExtra(VERSION,version).putExtra(ROOT,rootKey(root));
 }

 private void galleryFiles() throws IOException {
  String version=getIntent().getStringExtra(VERSION);
  if(!uuid(jobId)||!uuid(version)||!rootKey(root).equals(getIntent().getStringExtra(ROOT)))
   throw new IOException("Website changed; reopen the work order draft");
  File orderDir=new File(getFilesDir(),"foundry/"+rootKey(root)+"/orders/"+jobId);
  target=galleryTarget(root,jobId);
  galleryRoute="/galleries/work-order-"+jobId+"/";
  draft=new File(new File(orderDir,version),"draft.html");
  revisions=new File(orderDir,"revisions");
  if(!revisions.isDirectory()&&!revisions.mkdirs())throw new IOException("Could not create gallery history");
  baseline=new String(read(baseFile()),StandardCharsets.UTF_8);
 }
 @Override public void onCreate(Bundle state){super.onCreate(state);
 LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(12,12,12,12);SafeWindow.setContent(this, l);info=new TextView(this);l.addView(info);
 try{
 root=siteRoot(this);
 jobId=getIntent().getStringExtra(JOB);
 if(jobId!=null)galleryFiles();
 else{
 target=new File(root,"index.html");File privateDir=new File(getFilesDir(),"foundry/"+hash(root.getPath().getBytes(StandardCharsets.UTF_8)).replace('/','_').replace('+','-'));privateDir.mkdirs();draft=new File(privateDir,"draft.html");revisions=new File(privateDir,"revisions");revisions.mkdirs();
 baseline=target.isFile()?hash(read(target)):"absent";File base=new File(privateDir,"base.txt");if(draft.isFile()&&base.isFile())baseline=new String(read(base),StandardCharsets.UTF_8);else{byte[] initial=target.isFile()?read(target):"<!doctype html><html><meta name=viewport content='width=device-width, initial-scale=1'><body><h1>XXX!NK.</h1><a href='/?page=cinema'>Do Not Enter</a></body></html>".getBytes(StandardCharsets.UTF_8);atomic(base,baseline.getBytes(StandardCharsets.UTF_8));atomic(draft,initial);}
 }
 source=new EditText(this);source.setTypeface(android.graphics.Typeface.MONOSPACE);source.setGravity(48);source.setText(new String(read(draft),StandardCharsets.UTF_8));l.addView(source,new LinearLayout.LayoutParams(-1,0,1));
 preview=new WebView(this);preview.getSettings().setJavaScriptEnabled(true);preview.getSettings().setAllowFileAccess(false);preview.getSettings().setAllowContentAccess(false);preview.getSettings().setBlockNetworkLoads(true);preview.getSettings().setDomStorageEnabled(false);preview.setWebViewClient(new WebViewClient(){public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));}});l.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
 HorizontalScrollView sc=new HorizontalScrollView(this);LinearLayout bar=new LinearLayout(this);sc.addView(bar);l.addView(sc);
 button(bar,"Preview / save",()->save());button(bar,"X-Ray",()->inspect());button(bar,"Touch edit",()->touchEdit());button(bar,"Workspace",()->startActivity(new Intent(this,FoundryWorkspace.class)));button(bar,"Move / resize",()->geometry());button(bar,"Finger drag",()->drag(false));button(bar,"Finger resize",()->drag(true));button(bar,"Scroll preview",()->preview.setOnTouchListener(null));button(bar,"Components",()->components());button(bar,"Automation",()->startActivity(new Intent(this,FoundryLabActivity.class).putExtra("mode","automation")));button(bar,"Backend",()->startActivity(new Intent(this,FoundryLabActivity.class).putExtra("mode","backend")));button(bar,"Publish",()->confirm());button(bar,"Restore revision",()->restore());if(jobId!=null)button(bar,"Unpublish gallery",()->confirmUnpublish());button(bar,"Termux packs",()->startActivity(new Intent(this,SuperpowerActivity.class)));button(bar,"Close",()->finish());save();
 }catch(Exception e){info.setText("Foundry: "+e.getMessage());}}
 void button(LinearLayout l,String label,Runnable r){Button b=new Button(this);b.setText(label);l.addView(b);b.setOnClickListener(v->r.run());}
 File baseFile(){return new File(draft.getParentFile(),"base.txt");}
 void save(){try{byte[] b=source.getText().toString().getBytes(StandardCharsets.UTF_8);if(b.length>4194304)throw new IOException("Draft too large");atomic(draft,b);String html=new String(b,StandardCharsets.UTF_8);String policy="<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'; img-src data:; script-src 'none'; form-action 'none'; base-uri 'none'\">";preview.loadDataWithBaseURL("https://foundry-preview.invalid/",policy+html,"text/html","UTF-8",null);info.setText(jobId==null?"Private draft saved. Preview blocks scripts, external resources and navigation.":
  "Private gallery draft saved. "+(HostService.running?"Review the preview before publishing.":"Website hosting is offline. Start hosting before publishing."));}catch(Exception e){info.setText(e.toString());}}
 void touchEdit(){
 save();preview.setOnTouchListener((v,event)->{if(event.getAction()!=android.view.MotionEvent.ACTION_UP)return false;float density=getResources().getDisplayMetrics().density;float x=event.getX()/density,y=event.getY()/density;
 preview.evaluateJavascript("(function(){var e=document.elementFromPoint("+x+","+y+");if(!e||e===document.body||e===document.documentElement)return null;var p=[];for(var n=e;n&&n!==document.body;n=n.parentElement)p.unshift(Array.prototype.indexOf.call(n.parentElement.children,n));return JSON.stringify({path:p,tag:e.tagName,text:e.children.length?'':e.textContent,style:e.getAttribute('style')||''})})()",r->{try{Object raw=new JSONTokener(r).nextValue();if(!(raw instanceof String))return;JSONObject j=new JSONObject((String)raw);LinearLayout l=new LinearLayout(this);l.setOrientation(1);EditText txt=new EditText(this);txt.setHint("Text (leaf elements only)");txt.setText(j.getString("text"));EditText css=new EditText(this);css.setHint("Inline CSS");css.setText(j.getString("style"));l.addView(txt);l.addView(css);new AlertDialog.Builder(this).setTitle("Edit "+j.getString("tag")).setView(l).setNegativeButton("Cancel",null).setPositiveButton("Apply",(d,w)->{String code="(function(){var e=document.body;for(var i of "+j.optJSONArray("path")+")e=e.children[i];if(!e)return null;if(!e.children.length)e.textContent="+JSONObject.quote(txt.getText().toString())+";e.setAttribute('style',"+JSONObject.quote(css.getText().toString())+");var c=document.documentElement.cloneNode(true);c.querySelectorAll('meta[http-equiv]').forEach(m=>{if(m.httpEquiv.toLowerCase()==='content-security-policy')m.remove()});return '<!doctype html>'+c.outerHTML})()";preview.evaluateJavascript(code,out->{try{Object html=new JSONTokener(out).nextValue();if(html instanceof String){source.setText((String)html);save();}}catch(Exception e){info.setText("Edit failed");}});}).show();}catch(Exception e){info.setText("Selection unavailable");}});return true;});info.setText("Touch an element in the preview to edit its text and inline CSS. Reload preview if source changes.");
 }
 void components(){File dir=new File(getFilesDir(),"foundry-components");dir.mkdirs();String[] actions={"Save reusable HTML component","Insert saved component","Insert starter card","Insert starter gallery"};new AlertDialog.Builder(this).setTitle("Component manufacturing lab").setItems(actions,(d,i)->{if(i==0){LinearLayout l=new LinearLayout(this);l.setOrientation(1);EditText name=new EditText(this);name.setHint("Component name");EditText html=new EditText(this);html.setHint("Component HTML / inline CSS");l.addView(name);l.addView(html);new AlertDialog.Builder(this).setTitle("Manufacture component").setView(l).setNegativeButton("Cancel",null).setPositiveButton("Save",(x,y)->{try{String n=name.getText().toString().trim();if(!n.matches("[A-Za-z0-9_-]{1,64}"))throw new IOException("Use letters, numbers, underscore or dash");byte[] b=html.getText().toString().getBytes(StandardCharsets.UTF_8);if(b.length>262144)throw new IOException("Component too large");atomic(new File(dir,n+".html"),b);info.setText("Component saved privately");}catch(Exception e){info.setText(e.getMessage());}}).show();}else if(i==1){File[] files=dir.listFiles((f,n)->n.endsWith(".html"));if(files==null||files.length==0){info.setText("No saved components");return;}String[] names=new String[files.length];for(int k=0;k<files.length;k++)names[k]=files[k].getName();new AlertDialog.Builder(this).setItems(names,(x,y)->{try{insertComponent(new String(read(files[y]),StandardCharsets.UTF_8));}catch(Exception e){info.setText(e.getMessage());}}).show();}else insertComponent(i==2?"<section style='padding:1rem;border:1px solid #888'><h2>New card</h2><p>Edit me</p></section>":"<section><h2>Exhibition</h2><div style='display:grid;grid-template-columns:repeat(auto-fit,minmax(140px,1fr));gap:1rem'><article>Artwork one</article><article>Artwork two</article></div></section>");}).show();}
 void insertComponent(String html){String s=source.getText().toString();int i=s.toLowerCase(java.util.Locale.ROOT).lastIndexOf("</body>");source.setText(i<0?s+html:s.substring(0,i)+html+s.substring(i));save();}
 void geometry(){save();info.setText("Tap an element to adjust its geometry on an 8-pixel grid.");preview.setOnTouchListener((v,event)->{if(event.getAction()!=android.view.MotionEvent.ACTION_UP)return false;float d=getResources().getDisplayMetrics().density;preview.evaluateJavascript("(function(){var e=document.elementFromPoint("+event.getX()/d+","+event.getY()/d+");if(!e||e===document.body||e===document.documentElement)return null;var p=[];for(var n=e;n&&n!==document.body;n=n.parentElement)p.unshift(Array.prototype.indexOf.call(n.parentElement.children,n));var r=e.getBoundingClientRect();return JSON.stringify({path:p,width:Math.round(r.width),height:Math.round(r.height)})})()",r->{try{Object raw=new JSONTokener(r).nextValue();if(!(raw instanceof String))return;JSONObject j=new JSONObject((String)raw);LinearLayout l=new LinearLayout(this);l.setOrientation(1);String[] names={"Width (px)","Minimum height (px)","Horizontal offset (px)","Vertical offset (px)"};EditText[] fields=new EditText[4];for(int i=0;i<4;i++){fields[i]=new EditText(this);fields[i].setHint(names[i]);fields[i].setInputType(4098);fields[i].setText(""+(i==0?j.getInt("width"):i==1?j.getInt("height"):0));l.addView(fields[i]);}new AlertDialog.Builder(this).setTitle("Snap geometry to 8px grid").setView(l).setNegativeButton("Cancel",null).setPositiveButton("Apply",(dlg,w)->{try{int[] n=new int[4];for(int i=0;i<4;i++)n[i]=Math.round(Math.max(-4096,Math.min(4096,Integer.parseInt(fields[i].getText().toString())))/8f)*8;String js="(function(){var e=document.body;for(var i of "+j.getJSONArray("path")+")e=e.children[i];if(!e)return null;e.style.width='"+Math.max(8,n[0])+"px';e.style.maxWidth='100%';e.style.minHeight='"+Math.max(0,n[1])+"px';e.style.position='relative';e.style.left='"+n[2]+"px';e.style.top='"+n[3]+"px';var c=document.documentElement.cloneNode(true);c.querySelectorAll('meta[http-equiv]').forEach(m=>{if(m.httpEquiv.toLowerCase()==='content-security-policy')m.remove()});return '<!doctype html>'+c.outerHTML})()";preview.evaluateJavascript(js,out->{try{Object html=new JSONTokener(out).nextValue();if(html instanceof String){source.setText((String)html);save();}}catch(Exception ex){info.setText("Geometry edit failed");}});}catch(Exception ex){info.setText("Enter valid pixel values");}}).show();}catch(Exception ex){info.setText("Element selection failed");}});return true;});}
 void drag(boolean resize){save();info.setText(resize?"Touch and drag an element to resize it.":"Touch and drag an element to move it. Release to save the private draft.");preview.setOnTouchListener(new android.view.View.OnTouchListener(){float x,y;boolean down;long last;public boolean onTouch(android.view.View v,android.view.MotionEvent e){float scale=preview.getScale();if(scale<=0)scale=getResources().getDisplayMetrics().density;float a=e.getX()/scale,b=e.getY()/scale;switch(e.getActionMasked()){case android.view.MotionEvent.ACTION_DOWN:x=a;y=b;down=true;last=0;preview.evaluateJavascript("(function(){var e=document.elementFromPoint("+a+","+b+");if(!e||e===document.body||e===document.documentElement){window.__fd=null;return;}var r=e.getBoundingClientRect(),s=getComputedStyle(e);window.__fd={e:e,old:e.getAttribute('style'),w:r.width,h:r.height,l:parseFloat(s.left)||0,t:parseFloat(s.top)||0};})()",null);return true;case android.view.MotionEvent.ACTION_MOVE:if(down&&SystemClock.uptimeMillis()-last>35){last=SystemClock.uptimeMillis();preview.evaluateJavascript(move(a-x,b-y),null);}return true;case android.view.MotionEvent.ACTION_UP:if(down){down=false;preview.evaluateJavascript(move(a-x,b-y)+";(function(){if(!window.__fd)return null;var c=document.documentElement.cloneNode(true);c.querySelectorAll('meta[http-equiv]').forEach(m=>{if(m.httpEquiv.toLowerCase()==='content-security-policy')m.remove()});window.__fd=null;return '<!doctype html>'+c.outerHTML})()",out->{try{Object html=new JSONTokener(out).nextValue();if(html instanceof String){source.setText((String)html);save();}}catch(Exception ex){info.setText("Drag save failed");}});}return true;case android.view.MotionEvent.ACTION_CANCEL:down=false;preview.evaluateJavascript("(function(){var q=window.__fd;if(q){if(q.old===null)q.e.removeAttribute('style');else q.e.setAttribute('style',q.old);}window.__fd=null;})()",null);return true;default:return true;}}String move(float dx,float dy){int a=Math.round(dx/8)*8,b=Math.round(dy/8)*8;return "(function(){var q=window.__fd;if(!q)return;var e=q.e;"+(resize?"e.style.boxSizing='border-box';e.style.width=Math.max(8,q.w+"+a+")+'px';e.style.maxWidth='100%';e.style.minHeight=Math.max(8,q.h+"+b+")+'px';":"e.style.position='relative';e.style.left=(q.l+"+a+")+'px';e.style.top=(q.t+"+b+")+'px';")+"})()";}});}
 void inspect(){preview.evaluateJavascript("(function(){return JSON.stringify(Array.from(document.querySelectorAll('body *')).slice(0,200).map(e=>({tag:e.tagName,id:e.id,classes:String(e.className),width:Math.round(e.getBoundingClientRect().width),height:Math.round(e.getBoundingClientRect().height),display:getComputedStyle(e).display,color:getComputedStyle(e).color})))})()",r->{new AlertDialog.Builder(this).setTitle("X-Ray: DOM and computed properties").setMessage(r).setPositiveButton("Close",null).show();});}
 void confirm(){
  boolean gallery=jobId!=null;
  new AlertDialog.Builder(this).setTitle(gallery?"Publish this work order gallery?":"Publish to experimental site?")
   .setMessage(gallery?"The gallery page and its watermarked images can become public at "+galleryRoute+". Review everything shown in the preview.":"Replaces the experimental homepage only. A previous static homepage will be backed up. Original production app data is not touched.")
   .setNegativeButton("Cancel",null).setPositiveButton("Publish",(d,w)->publish()).show();
 }
 void publish(){
  synchronized(FoundryActivity.class){
   try{
    if(jobId!=null){
     if(!root.equals(siteRoot(this))||!target.equals(galleryTarget(root,jobId)))throw new IOException("Website changed; reopen the draft");
     if(!HostService.running)throw new IOException("Website hosting is offline. The draft is saved; start hosting and retry.");
    }
    String current=target.isFile()?hash(read(target)):"absent";
    if(!current.equals(baseline))throw new IOException("Live page changed since this draft began; reopen the latest published revision");
    byte[] bytes=source.getText().toString().getBytes(StandardCharsets.UTF_8);
    if(bytes.length>DRAFT_LIMIT||bytes.length==0)throw new IOException("Invalid draft size");
    if(target.isFile())backupRevision();
    File directory=target.getParentFile();
    if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("Could not create gallery directory");
    // Gallery HTML is isolated under its own route and served with a restrictive response policy.
    atomic(draft,bytes);
    atomic(target,bytes);
    baseline=hash(bytes);
    atomic(baseFile(),baseline.getBytes(StandardCharsets.UTF_8));
    if(jobId!=null){
     info.setText("Gallery written to the phone website. Open "+galleryRoute+" through 777 to check access.");
     WorkOrderReceipts.record(this,jobId,"Website gallery","Written on phone · public reachability unverified · "+galleryRoute);
    }else info.setText("Experimental homepage published.");
   }catch(Exception e){
    info.setText("Publish refused: "+e.getMessage());
    if(jobId!=null)WorkOrderReceipts.record(this,jobId,"Website gallery",String.valueOf(e.getMessage()));
   }
  }
 }

 private void backupRevision() throws IOException {
  atomic(new File(revisions,System.currentTimeMillis()+"-"+java.util.UUID.randomUUID()+".html"),read(target));
 }

 private void confirmUnpublish(){
  new AlertDialog.Builder(this).setTitle("Unpublish this gallery?").setMessage("Keep a private revision and remove the gallery's public page.")
   .setNegativeButton("Cancel",null).setPositiveButton("Unpublish",(d,w)->{
    synchronized(FoundryActivity.class){
     try{
      if(!root.equals(siteRoot(this))||!target.equals(galleryTarget(root,jobId)))throw new IOException("Website changed");
      if(target.isFile()){
       if(!hash(read(target)).equals(baseline))throw new IOException("Live gallery changed; reopen its published draft");
       backupRevision();
       Files.delete(target.toPath());
      }
      baseline="absent";
      atomic(baseFile(),baseline.getBytes(StandardCharsets.UTF_8));
      info.setText("Gallery unpublished on this phone. Its private draft and revisions are saved.");
      WorkOrderReceipts.record(this,jobId,"Website gallery","Unpublished on phone · "+galleryRoute);
     }catch(Exception e){info.setText("Could not unpublish: "+e.getMessage());}
    }
   }).show();
 }
 void restore(){File[] files=revisions.listFiles((d,n)->n.endsWith(".html"));if(files==null||files.length==0){info.setText("No static homepage revisions yet");return;}java.util.Arrays.sort(files,(a,b)->b.getName().compareTo(a.getName()));String[] names=new String[files.length];for(int i=0;i<files.length;i++)names[i]=files[i].getName();new AlertDialog.Builder(this).setTitle("Load revision into draft").setItems(names,(d,i)->{try{source.setText(new String(read(files[i]),StandardCharsets.UTF_8));save();}catch(Exception e){info.setText(e.toString());}}).show();}
 @Override protected void onDestroy(){if(preview!=null)preview.destroy();super.onDestroy();}
}
