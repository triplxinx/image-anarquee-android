package com.xxxink.bridge;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.*;
public final class PublishedProvider extends ContentProvider {
 public boolean onCreate(){return true;}
 private File resolve(Uri uri)throws FileNotFoundException{
 try{String p=getContext().getSharedPreferences("host",0).getString("root","");if(p.isEmpty())throw new IOException();File root=new File(p).getCanonicalFile();java.util.List<String> parts=uri.getPathSegments();if(parts.size()<2||!Arrays.asList("galleries","images","videos","documents","writings","audio").contains(parts.get(0)))throw new IOException();File f=root;for(String part:parts){if(part.startsWith(".")||part.contains("/")||part.indexOf(92)>=0||Arrays.asList("private","drafts","credentials","secrets","config","revisions").contains(part.toLowerCase(Locale.ROOT)))throw new IOException();f=new File(f,part);}f=f.getCanonicalFile();if(!f.getPath().startsWith(root.getPath()+File.separator)||!f.isFile()||!f.getName().toLowerCase(Locale.ROOT).matches(".*\\.(jpg|jpeg|png|webp|gif|avif|pdf|txt|mp4|webm|mp3|wav)$"))throw new IOException();return f;}catch(Exception e){throw new FileNotFoundException("Not a published media file");}}
 public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{if(!"r".equals(mode))throw new FileNotFoundException("Read only");return ParcelFileDescriptor.open(resolve(uri),ParcelFileDescriptor.MODE_READ_ONLY);}
 public String getType(Uri uri){try{return fi.iki.elonen.NanoHTTPD.getMimeTypeForFile(resolve(uri).getName());}catch(Exception e){return null;}}
 public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){try{File f=resolve(uri);String[] cols=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;MatrixCursor c=new MatrixCursor(cols);Object[] row=new Object[cols.length];for(int i=0;i<cols.length;i++){if(OpenableColumns.DISPLAY_NAME.equals(cols[i]))row[i]=f.getName();else if(OpenableColumns.SIZE.equals(cols[i]))row[i]=f.length();}c.addRow(row);return c;}catch(Exception e){return null;}}
 public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
 static Uri uri(Context context,File root,File file)throws IOException{String path=file.getCanonicalPath(),base=root.getCanonicalPath()+File.separator;if(!path.startsWith(base))throw new IOException("Outside site");Uri.Builder b=new Uri.Builder().scheme("content").authority(context.getPackageName()+".published");for(String part:path.substring(base.length()).split("/"))b.appendPath(part);return b.build();}
}