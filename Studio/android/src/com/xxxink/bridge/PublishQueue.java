package com.xxxink.bridge;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
final class PublishQueue {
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
 static String folder(String n){n=n.toLowerCase(Locale.ROOT);return n.endsWith(".pdf")?"documents":n.endsWith(".txt")?"writings":n.matches(".*\\.(mp4|webm)$")?"videos":n.matches(".*\\.(mp3|wav)$")?"audio":"images";}
 static void publish(HostActivity a){if(a.root()==null||a.busy)return;File[] jobs=dir(a).listFiles();if(jobs==null)return;int ready=0;for(File f:jobs)if(new File(f,"ready.json").isFile())ready++;final int count=ready;new AlertDialog.Builder(a).setTitle("Publish queued files?").setMessage(count+" staged files will become public. Confirm publication rights. Completed jobs are retained as receipts; unfinished jobs can be retried.").setNegativeButton("Cancel",null).setPositiveButton("Publish",(d,w)->{a.busy=true;File root=a.root();new Thread(()->{int done=0;try{for(File j:jobs){File meta=new File(j,"ready.json");if(!meta.isFile())continue;JSONObject o=new JSONObject(new String(Files.readAllBytes(meta.toPath()),java.nio.charset.StandardCharsets.UTF_8));String name=o.getString("name");if(!allowed(name))continue;File dest=new File(root,folder(name));dest.mkdirs();File target=new File(dest,j.getName()+"-"+name);File payload=new File(j,"payload");if(!target.isFile()){File tmp=new File(dest,"."+j.getName()+".tmp");Files.copy(payload.toPath(),tmp.toPath(),StandardCopyOption.REPLACE_EXISTING);Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING);}Files.move(meta.toPath(),new File(j,"done.json").toPath(),StandardCopyOption.REPLACE_EXISTING);payload.delete();done++;}final int n=done;a.runOnUiThread(()->{a.busy=false;a.status.setText(n+" queued files published");a.refresh();});}catch(Exception e){a.runOnUiThread(()->{a.busy=false;a.status.setText("Queue paused; retry Publish queue: "+e.getMessage());});}}).start();}).show();}
}
