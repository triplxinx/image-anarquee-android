package com.xxxink.bridge;
import java.io.*;
import java.util.*;
import org.json.*;
import fi.iki.elonen.NanoHTTPD;
import static fi.iki.elonen.NanoHTTPD.*;
final class PhpCompat {
 static Response json(Object value){Response r=newFixedLengthResponse(Response.Status.OK,"application/json",value.toString());r.addHeader("Cache-Control","no-store");return r;}
 static String esc(String s){return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");}
 static String id(String path)throws Exception{byte[] b=java.security.MessageDigest.getInstance("SHA-256").digest(path.getBytes(java.nio.charset.StandardCharsets.UTF_8));StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
 static JSONArray catalog(JSONArray assets)throws Exception{JSONArray out=new JSONArray();for(int i=0;i<assets.length();i++){JSONObject a=assets.getJSONObject(i);String n=a.getString("name"),u=a.getString("url"),low=n.toLowerCase(Locale.ROOT);String kind=low.endsWith(".pdf")?"pdf":low.endsWith(".txt")?"text":low.matches(".*\\.(mp4|webm)$")?"video":low.matches(".*\\.(jpg|jpeg|png|gif|webp|avif)$")?"image":"";if(kind.isEmpty()||kind.equals("text"))continue;JSONObject row=new JSONObject();row.put("id",id(u));row.put("title",n);row.put("gallery",android.net.Uri.decode(u.substring(1,u.lastIndexOf('/'))));row.put("kind",kind);row.put("mime",getMimeTypeForFile(n));row.put("cover",false);row.put("public",true);row.put("url",u);out.put(row);}return out;}
 static Response page(File root,String page,JSONArray assets,boolean filesEnabled)throws Exception{
 StringBuilder h=new StringBuilder("<!doctype html><html lang=en><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><title>XXX!NK</title><link rel=stylesheet href='/_pocket/mobile.css'><a class=skip href='#main'>Skip to content</a><header><a class=action href='/'>XXX!NK</a></header><nav aria-label='Site navigation'>");
 String[] primary={"home","gallery","archive","cinema","text","tools"};
 for(String item:primary) h.append("<a href='/?page="+item+"'"+(page.equals(item)?" aria-current=page":"")+">"+Character.toUpperCase(item.charAt(0))+item.substring(1)+"</a>");
 if(filesEnabled)h.append("<a href='/files/'>Files</a>");
 h.append("</nav><main id=main tabindex=-1>");
 if(!page.equals("home"))h.append("<h1>"+esc(Character.toUpperCase(page.charAt(0))+page.substring(1))+"</h1><div class=page-tools><button type=button data-reader aria-pressed=false>Reader mode</button><button type=button data-share>Share page</button><input data-share-link aria-label='Page link' readonly hidden></div>");
 if(page.equals("home")){h.append("<section class='hero original-header'><video data-header-animation data-src='/_pocket/header.mp4' muted loop playsinline preload=none aria-hidden=true hidden></video><div><h1><a href='https://fuckyeah.3xink.com/'>Do Not Enter</a></h1><p>(unless you like cool shit)</p><button type=button data-header-motion hidden>Play animation</button></div></section>");File legacy=new File(root,"legacy.json");if(legacy.isFile()&&legacy.length()<4000000){JSONObject l=new JSONObject(new String(java.nio.file.Files.readAllBytes(legacy.toPath()),java.nio.charset.StandardCharsets.UTF_8));JSONObject home=l.optJSONObject("home");if(home!=null){JSONArray videos=home.optJSONArray("videos");if(videos!=null){h.append("<h2>Original cinema archive</h2><div class=grid>");for(int i=0;i<videos.length();i++){String v=videos.optString(i);if(v.matches("[A-Za-z0-9_-]{11}"))h.append("<article><a href='https://www.youtube.com/watch?v="+v+"' rel='noreferrer'>Watch original film "+(i+1)+"</a></article>");}h.append("</div>");}h.append("<details><summary>Recovered original website text</summary><pre>"+esc(home.optString("text"))+"</pre></details>");}}}
 if(page.equals("gallery"))h.append("<p><a href=/collections/>Curated collections</a></p>");
 if(page.equals("gallery")||page.equals("archive")||page.equals("cinema")){String kind=page.equals("gallery")?"image":page.equals("archive")?"pdf":"video";h.append("<label for=q>Search this collection</label><input id=q data-collection-search type=search placeholder='Title or gallery'><p data-search-status role=status></p><div class=grid>");JSONArray rows=catalog(assets);for(int i=0;i<rows.length();i++){JSONObject a=rows.getJSONObject(i);if(!kind.equals(a.getString("kind")))continue;String u=esc(a.getString("url")),title=esc(a.getString("title"));h.append("<article class=media-card data-filter>");if(kind.equals("image"))h.append("<img loading=lazy src='"+u+"' alt='"+title+"'>");else if(kind.equals("video"))h.append("<video controls playsinline preload=none src='"+u+"'></video>");else h.append("<a href='"+u+"' download onclick=\"return confirm('Unknown PDFs may contain unsafe links or attachments. Download only if you trust the source.')\">Download PDF</a>");h.append("<h3>"+title+"</h3><p>"+esc(a.optString("gallery"))+"</p></article>");}h.append("</div>");}
 if(page.equals("text")){
  long remaining=512000;
  java.nio.file.Path base=root.getCanonicalFile().toPath();
  for(int i=0;i<assets.length();i++){
   JSONObject a=assets.getJSONObject(i);
   String name=a.getString("name");
   if(!name.toLowerCase(Locale.ROOT).endsWith(".txt"))continue;
   String url=a.getString("url");
   java.nio.file.Path text=base.resolve(android.net.Uri.decode(url.substring(1))).normalize();
   h.append("<article><h2>").append(esc(name)).append("</h2>");
   if(text.startsWith(base)&&java.nio.file.Files.isRegularFile(text)){
    long bytes=java.nio.file.Files.size(text);
    if(bytes<=200000&&bytes<=remaining) {
     try(InputStream input=java.nio.file.Files.newInputStream(text)){
      byte[] preview=new byte[(int)bytes];int read=0,n;
      while(read<preview.length&&(n=input.read(preview,read,preview.length-read))>0)read+=n;
      h.append("<pre>").append(esc(new String(preview,0,read,java.nio.charset.StandardCharsets.UTF_8))).append("</pre>");
      remaining-=read;
     }
    }
   }
   h.append("<a class=action href='").append(esc(url)).append("'>Read text file</a></article>");
  }
 }
 if(page.equals("tools"))h.append("<p>Creative authoring tools are available in the owner Android application.</p>");
 h.append("</main><nav class=bottomnav aria-label='Quick navigation'>");for(String p:new String[]{"home","gallery","archive","cinema",filesEnabled?"files":"text"})h.append("<a href='"+(p.equals("files")?"/files/":"/?page="+p)+"'"+(page.equals(p)?" aria-current='page'":"")+">"+p+"</a>");h.append("</nav><script src='/_pocket/mobile.js' defer></script><script src='/_pocket/widgets.js' defer></script></html>");return newFixedLengthResponse(Response.Status.OK,"text/html; charset=utf-8",h.toString());}
}
