package com.xxxink.bridge;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
public final class PublishQueue {
 static final String PREF="folder-source";
 static void choose(HostActivity a){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);a.startActivityForResult(i,41);}
 static void accept(HostActivity a,Intent data){try{Uri u=data.getData();a.getContentResolver().takePersistableUriPermission(u,data.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION);a.getSharedPreferences(PREF,0).edit().putString("uri",u.toString()).apply();a.status.setText("Folder linked. Use Queue folder to stage its files.");}catch(Exception e){a.status.setText("Folder link failed: "+e.getMessage());}}
 static File dir(Context c){File f=new File(c.getFilesDir(),"publish-queue");f.mkdirs();return f;}
 static boolean allowed(String n){return n!=null&&!n.startsWith(".")&&!n.contains("/")&&n.indexOf(92)<0&&n.toLowerCase(Locale.ROOT).matches(".*\\.(jpg|jpeg|png|webp|gif|avif|pdf|txt|mp4|webm|mp3|wav)$");}
 private static final int MAX_ITEMS = 500;
 private static final int MAX_DIRECTORIES = 1500;
 private static final String[] COLUMNS = {
  DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
  DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
  DocumentsContract.Document.COLUMN_LAST_MODIFIED
 };
 static void stage(HostActivity activity) {
  String saved = activity.getSharedPreferences(PREF, 0).getString("uri", "");
  if (saved.isEmpty()) { choose(activity); return; }
  if (activity.busy) return;
  new AlertDialog.Builder(activity).setTitle("Stage linked folder")
   .setMessage("Scan this folder and its subfolders. Files stay in the private publishing queue until you approve them.")
   .setNegativeButton("Cancel", null).setPositiveButton("Stage", (dialog, button) -> {
    activity.busy = true;
    activity.status.setText("Scanning linked folders…");
    new Thread(() -> {
     String result;
     try {
      Uri tree = Uri.parse(saved);
      Scan scan = new Scan(activity.getContentResolver(), tree, dir(activity));
      scan.visit(DocumentsContract.getTreeDocumentId(tree));
      result = scan.staged + " files staged privately" +
       (scan.failures > 0 ? " • " + scan.failures + " could not be read" : "") +
       (scan.limitReached ? " • scan limit reached, repeat for more files" : "");
     } catch (Exception e) {
      result = "Staging stopped: " + e.getMessage();
     }
     final String message = result;
     activity.runOnUiThread(() -> { activity.busy = false; activity.status.setText(message); });
    }).start();
   }).show();
 }
 private static final class Scan {
  final ContentResolver resolver;
  final Uri tree;
  final File output;
  int staged, failures;
  boolean limitReached;
  Scan(ContentResolver resolver, Uri tree, File output) {
   this.resolver = resolver;
   this.tree = tree;
   this.output = output;
  }
  void visit(String root) throws IOException {
   Deque<String> pending = new ArrayDeque<>();
   Set<String> visited = new HashSet<>();
   pending.add(root);
   while (!pending.isEmpty() && staged < MAX_ITEMS && visited.size() < MAX_DIRECTORIES) {
    String parent = pending.removeFirst();
    if (!visited.add(parent)) continue;
    Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent);
    try (android.database.Cursor cursor = resolver.query(children, COLUMNS, null, null, null)) {
     if (cursor == null) { failures++; continue; }
     while (staged < MAX_ITEMS && cursor.moveToNext()) {
      String id = cursor.getString(0);
      if (id == null) continue;
      if (DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(2))) {
       if (pending.size() < MAX_DIRECTORIES) pending.addLast(id);
       else limitReached = true;
       continue;
      }
      String name = cursor.getString(1);
      if (!allowed(name)) continue;
      long size = cursor.isNull(3) ? -1 : cursor.getLong(3);
      long modified = cursor.isNull(4) ? 0 : cursor.getLong(4);
      try { copy(id, name, size, modified); }
      catch (IOException | SecurityException | JSONException e) { failures++; }
     }
    } catch (SecurityException e) {
     if (parent.equals(root)) throw e;
     failures++;
    }
   }
   limitReached |= !pending.isEmpty() || staged >= MAX_ITEMS;
  }
  void copy(String id, String name, long size, long modified) throws IOException, JSONException {
   String version = tree + "\n" + id + "\n" + name + "\n" + size + "\n" + modified;
   UUID key = modified > 0 ? UUID.nameUUIDFromBytes(version.getBytes(java.nio.charset.StandardCharsets.UTF_8))
    : UUID.randomUUID();
   File job = new File(output, key.toString());
   File ready = new File(job, "ready.json");
   if (ready.isFile() || new File(job, "done.json").isFile()) return;
   Files.createDirectories(job.toPath());
   File payload = new File(job, "payload");
   File metadata = new File(job, "staging.json");
   boolean complete = false;
   try (InputStream in = resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id))) {
    if (in == null) throw new IOException("File is unavailable");
    long bytes = Files.copy(in, payload.toPath(), StandardCopyOption.REPLACE_EXISTING);
    if (size >= 0 && bytes != size) throw new IOException("File changed during staging");
    JSONObject information = new JSONObject();
    information.put("name", name);
    information.put("folder", folder(name));
    Files.write(metadata.toPath(), information.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    Files.move(metadata.toPath(), ready.toPath(), StandardCopyOption.ATOMIC_MOVE);
    complete = true;
    staged++;
   } finally {
    if (!complete) { metadata.delete(); payload.delete(); job.delete(); }
   }
  }
 }
 /** Accept a verified original into the same private queue used for approved folder imports. */
 public static synchronized String stageCatalogItem(Context context,String hash,String name,String data) throws Exception {
  final int maxBytes=32*1024*1024;
  if(hash==null||!hash.matches("[0-9a-f]{64}")||data==null||data.length()>45_000_000)
   throw new IOException("The site queue accepts catalog files up to 32 MiB");
  name=name==null?"":name.replaceAll("[^A-Za-z0-9 ._-]","_").trim();
  if(name.length()>160||!allowed(name)||!name.toLowerCase(Locale.ROOT).matches(".*\\.(pdf|txt|mp4|webm|mp3|wav)$"))
   throw new IOException("Use PDF, TXT, MP4, WebM, MP3 or WAV for this queue");
  String id=UUID.nameUUIDFromBytes(("catalog:"+hash).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
  File job=new File(dir(context),id);
  File ready=new File(job,"ready.json"),done=new File(job,"done.json");
  if(done.isFile())return "This original was previously published from the site queue.";
  if(ready.isFile())return "Already staged in the private website queue.";
  Files.createDirectories(job.toPath());
  File staging=File.createTempFile("catalog-",".tmp",job), payload=new File(job,"payload"),
   metadata=new File(job,"catalog-metadata.tmp");
  boolean complete=false;
  try{
   java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
   try(InputStream source=new android.util.Base64InputStream(new ByteArrayInputStream(
       data.getBytes(java.nio.charset.StandardCharsets.US_ASCII)),android.util.Base64.DEFAULT);
       OutputStream sink=new FileOutputStream(staging)){
    byte[] buffer=new byte[65536];long length=0;
    for(int n;(n=source.read(buffer))!=-1;){
     length+=n;if(length>maxBytes)throw new IOException("This file exceeds the 32 MiB site queue limit");
     digest.update(buffer,0,n);sink.write(buffer,0,n);
    }
    if(length==0)throw new IOException("The file is empty");
   }
   byte[] expected=new byte[32];
   for(int i=0;i<expected.length;i++)expected[i]=(byte)Integer.parseInt(hash.substring(i*2,i*2+2),16);
   if(!java.security.MessageDigest.isEqual(expected,digest.digest()))throw new IOException("Catalog file checksum differs");
   Files.move(staging.toPath(),payload.toPath(),StandardCopyOption.REPLACE_EXISTING);
   JSONObject information=new JSONObject().put("name",name).put("folder",folder(name));
   Files.write(metadata.toPath(),information.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
   Files.move(metadata.toPath(),ready.toPath(),StandardCopyOption.ATOMIC_MOVE);
   complete=true;
   return "Staged in the private website queue. Review and approve it from Website Studio.";
  }finally{
   staging.delete();metadata.delete();
   if(!complete){payload.delete();job.delete();}
  }
 }
 static String folder(String n){n=n.toLowerCase(Locale.ROOT);return n.endsWith(".pdf")?"documents":n.endsWith(".txt")?"writings":n.matches(".*\\.(mp4|webm)$")?"videos":n.matches(".*\\.(mp3|wav)$")?"audio":"images";}
 static void publish(HostActivity activity){
  if(activity.root()==null||activity.busy)return;
  File[] roots=dir(activity).listFiles();
  if(roots==null)return;
  Map<File,String> ready=new LinkedHashMap<>();
  Arrays.sort(roots,Comparator.comparing(File::getName));
  for(File job:roots){
   File metadata=new File(job,"ready.json");
   if(!metadata.isFile()||metadata.length()>16384)continue;
   try{
    JSONObject record=new JSONObject(new String(Files.readAllBytes(metadata.toPath()),java.nio.charset.StandardCharsets.UTF_8));
    String name=record.getString("name");
    if(allowed(name))ready.put(job,name);
   }catch(IOException|JSONException ignored){}
  }
  if(ready.isEmpty()){activity.status.setText("No files are staged for publication.");return;}
  String[] labels=ready.values().stream().map(name->folder(name)+" / "+name).toArray(String[]::new);
  new AlertDialog.Builder(activity).setTitle("Publish "+ready.size()+" queued files?")
   .setMessage("Review these paths and confirm publication rights:\n\n"+String.join("\n",labels))
   .setNegativeButton("Cancel",null).setPositiveButton("Publish",(dialog,button)->publishApproved(activity,ready)).show();
 }

 private static void publishApproved(HostActivity activity,Map<File,String> jobs){
  if(activity.busy)return;
  activity.busy=true;
  File root=activity.root();
  new Thread(()->{
   int done=0;
   try{
    if(root==null)throw new IOException("Website root unavailable");
    for(Map.Entry<File,String> entry:jobs.entrySet()){
     File job=entry.getKey(), meta=new File(job,"ready.json");
     if(!meta.isFile())continue;
     String name=entry.getValue();
     File destination=new File(root,folder(name)).getCanonicalFile();
     if(!destination.getPath().startsWith(root.getCanonicalPath()+File.separator))
      throw new IOException("Invalid publication folder");
     Files.createDirectories(destination.toPath());
     File target=new File(destination,job.getName()+"-"+name);
     File payload=new File(job,"payload");
     if(!target.isFile()){
      File staging=File.createTempFile(".publish-",".tmp",destination);
      try{
       Files.copy(payload.toPath(),staging.toPath(),StandardCopyOption.REPLACE_EXISTING);
       Files.move(staging.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);
      }finally{staging.delete();}
     }
     Files.move(meta.toPath(),new File(job,"done.json").toPath(),StandardCopyOption.REPLACE_EXISTING);
     payload.delete();done++;
    }
    final int published=done;
    activity.runOnUiThread(()->{
     activity.busy=false;activity.status.setText(published+" queued files published");activity.refresh();
    });
   }catch(Exception e){
    activity.runOnUiThread(()->{
     activity.busy=false;activity.status.setText("Queue paused; retry Publish queue: "+e.getMessage());
    });
   }
  },"publish-approved-media").start();
 }
}
