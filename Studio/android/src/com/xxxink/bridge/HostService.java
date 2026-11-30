package com.xxxink.bridge;
import android.app.*;
import android.content.*;
import android.os.*;
import java.io.*;
import java.util.*;
import fi.iki.elonen.NanoHTTPD;
public class HostService extends Service {
 static volatile boolean running=false;
 NanoHTTPD server;
 public IBinder onBind(Intent i){return null;}
 public int onStartCommand(Intent i,int f,int id){
 if(i==null||"stop".equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
 NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel("host","Website hosting",NotificationManager.IMPORTANCE_LOW));
 PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,HostService.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
 startForeground(8080,new Notification.Builder(this,"host").setSmallIcon(android.R.drawable.ic_menu_share).setContentTitle("XXX!NK Pocket Host").setContentText("Local web server on port 8080").setOngoing(true).addAction(0,"Stop",stop).build());
 if(server!=null)return START_NOT_STICKY;
 String path=getSharedPreferences("host",0).getString("root","");
 if(path.isEmpty()){stopSelf();return START_NOT_STICKY;}
 final File root=new File(path);
 server=new NanoHTTPD("127.0.0.1",8080){
 public Response serve(IHTTPSession s){
 try{
 if(s.getMethod()!=Method.GET&&s.getMethod()!=Method.HEAD)return newFixedLengthResponse(Response.Status.METHOD_NOT_ALLOWED,"text/plain","Read only");
 String uri=s.getUri();
 if(uri==null||uri.indexOf(0)>=0||uri.indexOf(92)>=0)return denied();
 String normalized=uri.toLowerCase(Locale.ROOT);
 if(uri.equals("/_pocket/mobile.css")||uri.equals("/_pocket/mobile.js")){String asset=uri.substring("/_pocket/".length());try(InputStream in=getAssets().open(asset)){Response r=newFixedLengthResponse(Response.Status.OK,asset.endsWith(".css")?"text/css":"application/javascript",new String(readStream(in),java.nio.charset.StandardCharsets.UTF_8));r.addHeader("X-Content-Type-Options","nosniff");return r;}}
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
 else return PhpCompat.page(root,page==null?"home":page,assets);
 }}
 
 if("/_pocket/widgets.js".equals(uri)){try(InputStream in=getAssets().open("pocket-widgets.js")){return newFixedLengthResponse(Response.Status.OK,"application/javascript",new String(readStream(in),java.nio.charset.StandardCharsets.UTF_8));}}
 if("/_pocket/assets.json".equals(uri)){org.json.JSONArray a=new org.json.JSONArray();for(String dir:new String[]{"galleries","images","videos","documents","writings","audio"}) index(new File(root,dir),root,a,0);Response response=newFixedLengthResponse(Response.Status.OK,"application/json",a.toString());response.addHeader("Cache-Control","no-store");return response;}
 if("/_pocket/widgets.json".equals(uri)){Response config=newFixedLengthResponse(Response.Status.OK,"application/json",WidgetRegistry.config(HostService.this));config.addHeader("Cache-Control","no-store");return config;}if(uri==null||uri.contains("\\")||uri.contains("\u0000"))return denied();
 File file=new File(root,uri.replaceFirst("^/+","")).getCanonicalFile();
 if(file.isDirectory()){file=new File(file,"index.html").getCanonicalFile();if(!file.isFile()&&uri.equals("/"))file=new File(root,"studio/index.html").getCanonicalFile();}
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
 long length=file.length();String range=s.getHeaders().get("range");Response response;if(range!=null&&range.matches("bytes=[0-9]+-[0-9]*")){String[] parts=range.substring(6).split("-",-1);long start=Long.parseLong(parts[0]),end=parts[1].isEmpty()?length-1:Math.min(length-1,Long.parseLong(parts[1]));if(start>=length||end<start){response=newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE,"text/plain","Range unavailable");response.addHeader("Content-Range","bytes */"+length);return response;}FileInputStream in=new FileInputStream(file);in.getChannel().position(start);response=newFixedLengthResponse(Response.Status.PARTIAL_CONTENT,mime,in,end-start+1);response.addHeader("Content-Range","bytes "+start+"-"+end+"/"+length);}else response=newFixedLengthResponse(Response.Status.OK,mime,new FileInputStream(file),length);response.addHeader("Accept-Ranges","bytes");response.addHeader("X-Content-Type-Options","nosniff");return response;
 }catch(Exception e){return newFixedLengthResponse(Response.Status.INTERNAL_ERROR,"text/plain","Unable to serve file");}}
 void index(File f,File root,org.json.JSONArray a,int depth)throws Exception{if(depth>8||a.length()>=2000||f.getName().startsWith(".")||!f.getCanonicalPath().startsWith(root.getCanonicalPath()+File.separator))return;String n=f.getName().toLowerCase(Locale.ROOT);if(Arrays.asList("private","drafts","credentials","secrets","config","revisions").contains(n))return;if(f.isDirectory()){File[] children=f.listFiles();if(children!=null)for(File child:children){if(a.length()>=2000)break;index(child,root,a,depth+1);}return;}if(!n.matches(".*\\.(jpg|jpeg|png|webp|gif|avif|pdf|txt|mp4|webm|mp3|wav)$"))return;String rel=f.getCanonicalPath().substring(root.getCanonicalPath().length()+1);org.json.JSONObject o=new org.json.JSONObject();o.put("name",f.getName());o.put("url","/"+android.net.Uri.encode(rel,"/"));o.put("modified",f.lastModified());a.put(o);}
 Response denied(){return newFixedLengthResponse(Response.Status.FORBIDDEN,"text/plain","Not public");}
 };
 try{server.start(5000,false);running=true;HostWidget.refresh(this);android.service.quicksettings.TileService.requestListeningState(this,new ComponentName(this,HostingTile.class));}catch(IOException e){stopSelf();}
 return START_NOT_STICKY;
 }
 static byte[] readStream(InputStream in)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toByteArray();}
 public void onDestroy(){running=false;HostWidget.refresh(this);android.service.quicksettings.TileService.requestListeningState(this,new ComponentName(this,HostingTile.class));if(server!=null)server.stop();super.onDestroy();}
}