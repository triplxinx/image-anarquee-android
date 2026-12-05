package com.xxxink.bridge;
import android.app.*;
import android.content.*;
import android.os.*;
import java.io.*;
import java.util.*;
import fi.iki.elonen.NanoHTTPD;
public class HostService extends Service {
 static final String START_SHARING = "com.xxxink.bridge.START_PRIVATE_SHARE";
 static final String RESTART = "com.xxxink.bridge.RESTART_HOST";
 static volatile boolean running=false;
 public static boolean isRunning(){return running;}
 NanoHTTPD server;
 final Handler shareCleanup = new Handler(Looper.getMainLooper());
 final Runnable pruneShares = new Runnable() {
  @Override public void run() {
   try { SecretShares.in(getFilesDir()).prune(); } catch (IOException ignored) {}
   shareCleanup.postDelayed(this, 30000);
  }
 };
 public IBinder onBind(Intent i){return null;}
 public int onStartCommand(Intent i,int f,int id){
 if(i==null||"stop".equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
 NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel("host","Website hosting",NotificationManager.IMPORTANCE_LOW));
 PendingIntent controls=HostControlActivity.action(this,HostControlActivity.CONTROLS,310);
 PendingIntent pause=HostControlActivity.action(this,HostControlActivity.PAUSE,311);
 PendingIntent stop=HostControlActivity.action(this,HostControlActivity.STOP,312);
 startForeground(8080,new Notification.Builder(this,"host")
     .setSmallIcon(android.R.drawable.ic_menu_share).setContentTitle("XXX!NK Pocket Host")
     .setContentText("Local website · port 8087").setContentIntent(controls).setOngoing(true)
     .addAction(0,"Controls",controls).addAction(0,"Pause public",pause).addAction(0,"Stop",stop).build());
 if(server!=null){
  if(!RESTART.equals(i.getAction()))return START_NOT_STICKY;
  running=false;
  server.stop();
  server=null;
 }
 String path=getSharedPreferences("host",0).getString("root","");
 if(path.isEmpty()&&!START_SHARING.equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
 server=new NanoHTTPD("127.0.0.1",8087){
 public Response serve(IHTTPSession s){
 try{
 String uri=s.getUri();
 if(uri==null||uri.indexOf(0)>=0||uri.indexOf(92)>=0)return denied();
 if (uri.startsWith(HostingConnection.PREFIX)) {
  String authority=s.getHeaders().get("host");
  boolean local="127.0.0.1:8087".equals(authority);
  boolean publicActive="777.xxxink.xyz".equalsIgnoreCase(authority)
      && !getSharedPreferences("host",0).getBoolean("public_paused",false);
  if (s.getMethod()==Method.GET && (local || publicActive) && HostingConnection.accepts(uri)) {
   Response proof=newFixedLengthResponse(Response.Status.NO_CONTENT,"text/plain","");
   proof.addHeader("Cache-Control","private, no-store");
   return proof;
  }
  return SecretShareHttp.unavailable();
 }
 if (SecretShareHttp.handles(uri)) {
  if (getSharedPreferences("host",0).getBoolean("public_paused",false)) return SecretShareHttp.unavailable();
  return SecretShareHttp.serve(SecretShares.in(getFilesDir()), s);
 }
 if(s.getMethod()!=Method.GET&&s.getMethod()!=Method.HEAD)return newFixedLengthResponse(Response.Status.METHOD_NOT_ALLOWED,"text/plain","Read only");
 if(ManagedGalleries.handles(uri)){
  String authority=s.getHeaders().get("host");
  if(!"127.0.0.1:8087".equals(authority)&&getSharedPreferences("host",0).getBoolean("public_paused",false))
   return newFixedLengthResponse(Response.Status.NOT_FOUND,"text/plain","Not found");
  return new ManagedGalleries(HostService.this).serve(uri);
 }
 String siteRoot=getSharedPreferences("host",0).getString("root","");
 if(siteRoot.isEmpty())return newFixedLengthResponse(Response.Status.NOT_FOUND,"text/plain","Website unavailable");
 File root=new File(siteRoot);
 String normalized=uri.toLowerCase(Locale.ROOT);
 if(Arrays.asList("/_pocket/mobile.css","/_pocket/mobile.js","/_pocket/header.mp4","/_pocket/header.webp").contains(uri)){
 String asset=uri.substring("/_pocket/".length());
 try(InputStream in=getAssets().open(asset)){
   byte[] bytes=readStream(in);
   String mime=asset.endsWith(".css")?"text/css":asset.endsWith(".js")?"application/javascript":asset.endsWith(".mp4")?"video/mp4":"image/webp";
   return LargeFiles.asset(bytes,s,mime);
 }}
 if(uri.equals("/files")||uri.startsWith("/files/")){if(!getSharedPreferences("host",0).getBoolean("public_large_files",false))return newFixedLengthResponse(Response.Status.FORBIDDEN,"text/plain","Large-file delivery disabled by owner");return LargeFiles.serve(root,uri,s);}
 
 if(normalized.equals("/studio")||normalized.startsWith("/studio/")||normalized.equals("/legacy.json")||normalized.startsWith("/license")||normalized.startsWith("/api/"))return denied();
 
 if("/".equals(uri)||"/index.php".equals(uri)){
 Map<String,String> q=s.getParms();String action=q.get("action");String page=q.get("page");
 if(q.containsKey("license")||"admin".equals(page)||"studio-session".equals(action))return newFixedLengthResponse(Response.Status.FORBIDDEN,"text/plain","Use native administration. Private licensing is not configured.");
 if(action!=null||page!=null||!new File(root,"index.html").isFile()){
 org.json.JSONArray assets=new org.json.JSONArray();for(String dir:new String[]{"galleries","images","videos","documents","writings","audio"})index(new File(root,dir),root,assets,0);
 if("catalog".equals(action)){org.json.JSONArray all=PhpCompat.catalog(assets),out=new org.json.JSONArray();int offset=0;try{offset=Math.max(0,Integer.parseInt(q.get("offset")));}catch(Exception ignored){}for(int i=offset;i<all.length()&&i-offset<24;i++)out.put(all.get(i));return PhpCompat.json(out);}
 if("media".equals(action)){org.json.JSONArray all=PhpCompat.catalog(assets);String wanted=q.get("id");uri=null;for(int i=0;i<all.length();i++){org.json.JSONObject a=all.getJSONObject(i);if(a.getString("id").equals(wanted)){uri=android.net.Uri.decode(a.getString("url"));break;}}if(uri==null)return newFixedLengthResponse(Response.Status.NOT_FOUND,"text/plain","Media not found");}
 else if(action!=null&&!action.isEmpty())return newFixedLengthResponse(Response.Status.NOT_FOUND,"text/plain","Endpoint not implemented");
 else return PhpCompat.page(root,page==null||!Arrays.asList("home","gallery","archive","cinema","text","tools").contains(page)?"home":page,assets,getSharedPreferences("host",0).getBoolean("public_large_files",false));
 }}
 
 if("/_pocket/widgets.js".equals(uri)){try(InputStream in=getAssets().open("pocket-widgets.js")){return newFixedLengthResponse(Response.Status.OK,"application/javascript",new String(readStream(in),java.nio.charset.StandardCharsets.UTF_8));}}
 if("/_pocket/assets.json".equals(uri)){org.json.JSONArray a=new org.json.JSONArray();for(String dir:new String[]{"galleries","images","videos","documents","writings","audio"}) index(new File(root,dir),root,a,0);Response response=newFixedLengthResponse(Response.Status.OK,"application/json",a.toString());response.addHeader("Cache-Control","no-store");return response;}
 if("/_pocket/widgets.json".equals(uri)){Response config=newFixedLengthResponse(Response.Status.OK,"application/json",WidgetRegistry.config(HostService.this));config.addHeader("Cache-Control","no-store");return config;}if(uri==null||uri.contains("\\")||uri.contains("\u0000"))return denied();
 File file=new File(root,uri.replaceFirst("^/+","")).getCanonicalFile();
 if(file.isDirectory())file=new File(file,"index.html").getCanonicalFile();
 if(!file.getPath().startsWith(root.getCanonicalPath()+File.separator))return denied();
 String relative=file.getPath().substring(root.getCanonicalPath().length()+1);
 if(relative.toLowerCase(Locale.ROOT).startsWith("studio/")||relative.toLowerCase(Locale.ROOT).startsWith("files/"))return denied();
 for(String part:relative.split("/"))if(part.startsWith(".")||Arrays.asList("private","drafts","credentials","secrets","config","revisions").contains(part.toLowerCase(Locale.ROOT)))return denied();
 String name=file.getName().toLowerCase(Locale.ROOT);
 if(!name.matches(".*\\.(html|htm|css|js|png|jpg|jpeg|gif|webp|svg|ico|woff|woff2|ttf|pdf|mp4|webm|mp3|wav|txt|avif)$"))return denied();
 if(name.endsWith(".json")||name.endsWith(".ini")||name.endsWith(".php"))return denied();
 if(!file.isFile())return newFixedLengthResponse(Response.Status.NOT_FOUND,"text/plain","Not found");
 if((relative.equals("index.html")||relative.equals("studio/index.html"))&&file.length()<4194304){String html=new String(java.nio.file.Files.readAllBytes(file.toPath()),java.nio.charset.StandardCharsets.UTF_8);String tag="<script src=\"/_pocket/widgets.js\" defer></script>";int at=html.toLowerCase(Locale.ROOT).lastIndexOf("</body>");html=at<0?html+tag:html.substring(0,at)+tag+html.substring(at);return newFixedLengthResponse(Response.Status.OK,"text/html; charset=utf-8",html);}
 String mime=NanoHTTPD.getMimeTypeForFile(name);
 if(relative.matches("galleries/work-order-[a-f0-9-]{36}/index\\.html")){
  Response gallery=LargeFiles.stream(file,s,"text/html; charset=utf-8",null);
  gallery.addHeader("Content-Security-Policy","sandbox; default-src 'none'; img-src data:; style-src 'unsafe-inline'; form-action 'none'; base-uri 'none'");
  gallery.addHeader("Cache-Control","no-store");
  return gallery;
 }
 return LargeFiles.stream(file,s,mime,null);
 }catch(Exception e){return newFixedLengthResponse(Response.Status.INTERNAL_ERROR,"text/plain","Unable to serve file");}}
 void index(File f,File root,org.json.JSONArray a,int depth)throws Exception{if(depth>8||a.length()>=2000||f.getName().startsWith(".")||!f.getCanonicalPath().startsWith(root.getCanonicalPath()+File.separator))return;String n=f.getName().toLowerCase(Locale.ROOT);if(Arrays.asList("private","drafts","credentials","secrets","config","revisions").contains(n))return;if(f.isDirectory()){File[] children=f.listFiles();if(children!=null)for(File child:children){if(a.length()>=2000)break;index(child,root,a,depth+1);}return;}if(!n.matches(".*\\.(jpg|jpeg|png|webp|gif|avif|pdf|txt|mp4|webm|mp3|wav)$"))return;String rel=f.getCanonicalPath().substring(root.getCanonicalPath().length()+1);org.json.JSONObject o=new org.json.JSONObject();o.put("name",f.getName());o.put("url","/"+android.net.Uri.encode(rel,"/"));o.put("modified",f.lastModified());a.put(o);}
 Response denied(){return newFixedLengthResponse(Response.Status.FORBIDDEN,"text/plain","Not public");}
 };
 try{server.start(5000,false);running=true;shareCleanup.removeCallbacks(pruneShares);shareCleanup.post(pruneShares);HostWidget.refresh(this);android.service.quicksettings.TileService.requestListeningState(this,new ComponentName(this,HostingTile.class));}catch(IOException e){stopSelf();}
 return START_NOT_STICKY;
 }
 static byte[] readStream(InputStream in)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toByteArray();}
 public void onDestroy(){shareCleanup.removeCallbacks(pruneShares);running=false;HostWidget.refresh(this);android.service.quicksettings.TileService.requestListeningState(this,new ComponentName(this,HostingTile.class));if(server!=null)server.stop();super.onDestroy();}
}