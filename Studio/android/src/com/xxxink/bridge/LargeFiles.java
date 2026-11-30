package com.xxxink.bridge;
import java.io.*;
import java.util.*;
import fi.iki.elonen.NanoHTTPD;
import static fi.iki.elonen.NanoHTTPD.*;
final class LargeFiles {
 static boolean allowed(String name){return name!=null&&!name.startsWith(".")&&!name.contains("/")&&name.indexOf(92)<0&&name.toLowerCase(Locale.ROOT).matches(".*\\.(mp4|webm|mp3|wav|pdf|zip|iso|7z|tar|gz|mkv|mov)$");}
 static Response serve(File root,String uri,IHTTPSession s)throws Exception{
 File dir=new File(root,"files").getCanonicalFile();
 if(!dir.getPath().startsWith(root.getCanonicalPath()+File.separator))return fail(Response.Status.FORBIDDEN);
 if(uri.equals("/files")||uri.equals("/files/")){
 StringBuilder h=new StringBuilder("<!doctype html><html lang=en><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><title>777 File Library</title><link rel=stylesheet href='/_pocket/mobile.css'><header><a href='/'>XXX!NK / Home</a><h1>File library</h1><p>Browse published downloads. Media playback begins only when requested.</p></header><main><label for=q>Find a file</label><input id=q type=search placeholder='Search files'><div id=files class=grid>");
 File[] list=dir.listFiles();if(list!=null){Arrays.sort(list,Comparator.comparing(File::getName,String.CASE_INSENSITIVE_ORDER));int count=0;for(File f:list){if(count>=1000)break;if(!allowed(f.getName())||!f.isFile()||!f.getCanonicalFile().getParentFile().equals(dir))continue;count++;String n=PhpCompat.esc(f.getName()),u="/files/"+android.net.Uri.encode(f.getName());h.append("<article data-filter><h2>"+n+"</h2><p>"+String.format(Locale.ROOT,"%,d bytes",f.length())+"</p>");String ext=f.getName().toLowerCase(Locale.ROOT);if(ext.endsWith(".mp4")||ext.endsWith(".webm"))h.append("<video controls playsinline preload=none src='"+u+"'></video>");else if(ext.endsWith(".mp3")||ext.endsWith(".wav"))h.append("<audio controls preload=none src='"+u+"'></audio>");h.append("<a href='"+u+"?download=1' download>Download</a></article>");}}
 h.append("</div></main><script src='/_pocket/mobile.js' defer></script></html>");Response r=newFixedLengthResponse(Response.Status.OK,"text/html; charset=utf-8",h.toString());r.addHeader("Cache-Control","no-store");return r;}
 String name=uri.substring("/files/".length());if(!allowed(name))return fail(Response.Status.NOT_FOUND);File f=new File(dir,name).getCanonicalFile();if(!f.isFile()||!dir.equals(f.getParentFile()))return fail(Response.Status.NOT_FOUND);
 // Large-file delivery is explicitly opt-in, and disabled by default for the public tunnel.
 return stream(f,s);
 }
 static Response fail(Response.Status st){return newFixedLengthResponse(st,"text/plain",st.getDescription());}
 static Response stream(File f,IHTTPSession s)throws Exception{
 long size=f.length(),start=0,end=size-1;String range=s.getHeaders().get("range");boolean partial=range!=null;
 if(partial){try{if(size==0||!range.matches("bytes=(?:[0-9]+-[0-9]*|-[0-9]+)"))throw new IOException();String[] p=range.substring(6).split("-",-1);if(p[0].isEmpty()){long tail=Long.parseLong(p[1]);if(tail<=0)throw new IOException();start=Math.max(0,size-tail);}else{start=Long.parseLong(p[0]);if(!p[1].isEmpty())end=Math.min(end,Long.parseLong(p[1]));}if(start>=size||end<start)throw new IOException();}catch(Exception e){Response r=fail(Response.Status.RANGE_NOT_SATISFIABLE);r.addHeader("Content-Range","bytes */"+size);return r;}}
 String n=f.getName().toLowerCase(Locale.ROOT);String mime=n.endsWith(".mp4")?"video/mp4":n.endsWith(".webm")?"video/webm":n.endsWith(".mp3")?"audio/mpeg":n.endsWith(".wav")?"audio/wav":"application/octet-stream";
 FileInputStream in=new FileInputStream(f);try{in.getChannel().position(start);Response r=newFixedLengthResponse(partial?Response.Status.PARTIAL_CONTENT:Response.Status.OK,mime,in,Math.max(0,end-start+1));if(partial)r.addHeader("Content-Range","bytes "+start+"-"+end+"/"+size);r.addHeader("Accept-Ranges","bytes");r.addHeader("Cache-Control","private, no-store");r.addHeader("X-Content-Type-Options","nosniff");if("1".equals(s.getParms().get("download"))||mime.equals("application/octet-stream"))r.addHeader("Content-Disposition","attachment; filename=\""+f.getName().replaceAll("[^A-Za-z0-9._-]","_")+"\"");return r;}catch(Exception e){in.close();throw e;}
 }
}
