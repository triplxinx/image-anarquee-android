package studio.ellis.archivedesk;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Base64InputStream;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public final class MainActivity extends Activity {
    private static final String HOST = "archive-launch-desk.internal";
    private static final String HOME = "https://" + HOST + "/index.html";
    private static final int SELECT = 15;
    private static final int SAVE = 16;
    private static final int TAKEOUT = 35, TAKEOUT_FOLDER = 36, PHOTO_FOLDER = 37;
    private static final int ORDER_CAPTURE = 38, ORDER_EXPORT = 39;
    private static final int CARD_CAPTURE = 31, CARD_IMPORT = 33, CARD_EXPORT = 34;
    private static final long MAX_CATALOG_BYTES = 3L * 1024 * 1024;
    private static final int BATCH = 500;
    private static final Map<String,String> ASSETS;
    static {
        Map<String,String> assets = new LinkedHashMap<>();
        assets.put("/cockpit.js", "text/javascript");
        assets.put("/cockpit.css", "text/css");
        assets.put("/orbital.css", "text/css");
        assets.put("/image-renderer.js", "text/javascript");
        assets.put("/image-editor.js", "text/javascript");
        assets.put("/index.html", "text/html");
        assets.put("/styles.css", "text/css");
        assets.put("/ocr/tesseract.min.js","text/javascript");
        assets.put("/ocr/worker.min.js","text/javascript");
        assets.put("/ocr/tesseract-core-lstm.wasm.js","text/javascript");
        assets.put("/ocr/eng.traineddata.gz","application/octet-stream");
        assets.put("/cards.js","text/javascript");
        assets.put("/cards-sources.json","application/json");
        assets.put("/help.js","text/javascript");
        assets.put("/foundry-lessons.js","text/javascript");
        assets.put("/onboarding.js","text/javascript");
        assets.put("/setup.js","text/javascript");
        assets.put("/curation-genome.js","text/javascript");
        assets.put("/deliverable-genome.js","text/javascript");
        assets.put("/curation-manufacture.js","text/javascript");
        assets.put("/merch.js","text/javascript");
        assets.put("/brand/reactor.jpg","image/jpeg");
        assets.put("/brand/archive.json","application/json");
        assets.put("/brand/Curvy_Fonts_19-01-2023_57.png","image/png");
        assets.put("/brand/Design_for_the_Summer_Smoking_Room_at_Cardiff_Castle_2.jpg","image/jpeg");
        assets.put("/brand/3f53f5591d3bfd3720b9c8c1b6d4c253.jpg","image/jpeg");
        assets.put("/brand/1697455383-1-Zf2jDq58Lf.jpg","image/jpeg");
        assets.put("/brand/1703d315930e15232e2b09e1d0e449c8_e2e0cfab-2736-4808-b2aa-834427c4f761.jpg","image/jpeg");
        assets.put("/brand/7fac7d86998398bb587a5e26dfb5d92f.jpg","image/jpeg");
        assets.put("/brand/Kool7.png","image/png");
        assets.put("/brand/pp-504x498-pad-600x600-f8f8f8--1.jpg","image/jpeg");
        assets.put("/brand/a3dc509932cebb38cfa630cc5badb038.jpg","image/jpeg");
        assets.put("/promoters.js","text/javascript");
        assets.put("/affiliate.js","text/javascript");
        assets.put("/catalog.json","application/json");
        assets.put("/app.js", "text/javascript");
        assets.put("/leads.js", "text/javascript");
        assets.put("/plan.js", "text/javascript");
        assets.put("/album-curator.js", "text/javascript");
        assets.put("/album-sources.js", "text/javascript");
        assets.put("/takeout.js", "text/javascript");
        assets.put("/intake.js", "text/javascript");
        assets.put("/media-catalog.js", "text/javascript");
        assets.put("/rights-ledger.js", "text/javascript");
        assets.put("/rights-foundry.js", "text/javascript");
        assets.put("/opentimestamps.min.js", "text/javascript");
        assets.put("/idle.js", "text/javascript");
        assets.put("/licensing.js", "text/javascript");
        assets.put("/work-order.js", "text/javascript");
        assets.put("/workdesk.js", "text/javascript");
        assets.put("/studio-render.js", "text/javascript");
        assets.put("/studio.js", "text/javascript");
        assets.put("/wide-net.js", "text/javascript");
        assets.put("/wide-sources.js", "text/javascript");
        assets.put("/wide-tools.js", "text/javascript");
        assets.put("/wide-net-feeds.json", "application/json");
        ASSETS = Collections.unmodifiableMap(assets);
    }

    private WebView browser;
    private TakeoutDocuments takeout;
    private PhotoFolder photoFolder;
    private final AtomicBoolean takeoutScanning = new AtomicBoolean();
    private ValueCallback<Uri[]> pendingSelection;
    private final AtomicBoolean wideScouting = new AtomicBoolean();
    private final AtomicBoolean scouting = new AtomicBoolean();
    private String pendingExport;
    private String captureJob, exportJob, exportVersion;
    private final AtomicBoolean orderExportWriting = new AtomicBoolean();
    private String pendingCard, pendingView, pendingBundle;
    private final AtomicBoolean cardScouting = new AtomicBoolean();

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved != null) {
            pendingCard = saved.getString("pendingCard");
            pendingView = saved.getString("pendingView");
            pendingBundle = saved.getString("pendingBundle");
            captureJob = saved.getString("workCaptureJob");
            exportJob = saved.getString("workExportJob");
            exportVersion = saved.getString("workExportVersion");
        }
        takeout = new TakeoutDocuments(this);
        photoFolder = new PhotoFolder(getContentResolver());
        if(saved!=null){
            String linked=saved.getString("photoFolder");
            if(linked!=null)try{photoFolder.link(Uri.parse(linked));}catch(IOException ignored){}
        }
        browser = new WebView(this);
        browser.setBackgroundColor(0xFF111018);
        browser.getSettings().setJavaScriptEnabled(true);
        browser.getSettings().setDomStorageEnabled(true);
        browser.getSettings().setAllowFileAccess(false);
        // The native pickers grant read access to each selected content URI.
        browser.getSettings().setAllowContentAccess(true);
        browser.getSettings().setJavaScriptCanOpenWindowsAutomatically(false);
        browser.getSettings().setSupportMultipleWindows(false);
        browser.setWebViewClient(new DashboardClient());
        browser.setWebChromeClient(new PickFilesClient());
        browser.addJavascriptInterface(new ExportBridge(), "ArchiveNative");
        SafeWindow.setContent(this, browser);
        if (saved == null || browser.restoreState(saved) == null) browser.loadUrl(HOME);
        if (saved == null) com.xxxink.bridge.HostControlActivity.startOnLaunch(this);
    }

    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);}
    @Override protected void onResume(){super.onResume();if(browser!=null)browser.evaluateJavascript("window.syncBackgroundScout?.();window.refreshFoundrySetup?.();window.TakeoutIntake?.onForeground();window.WorkOrder?.cameraResult();window.WorkOrder?.syncNativeReceipts()",null);}
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == 91 && browser != null) {
            browser.evaluateJavascript("window.refreshFoundrySetup?.()", null);
        }
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        browser.saveState(state);
        state.putString("photoFolder",photoFolder.linkedUri());
        state.putString("pendingCard",pendingCard);
        state.putString("pendingView",pendingView);
        state.putString("pendingBundle",pendingBundle);
        state.putString("workCaptureJob",captureJob);
        state.putString("workExportJob",exportJob);
        state.putString("workExportVersion",exportVersion);
        super.onSaveInstanceState(state);
    }

    private void photoFolderEvent(String method,String data){
        runOnUiThread(()->{
            if(!isDestroyed())browser.evaluateJavascript("window.ArchiveIntake?."+method+"("+data+")",null);
        });
    }

    private static boolean local(Uri uri) {
        return "https".equals(uri.getScheme()) && HOST.equals(uri.getHost())
            && uri.getPort() == -1 && ASSETS.containsKey(uri.getPath());
    }

    private final WideFeed wideFeed = new WideFeed();

    private final class DashboardClient extends WebViewClient {
        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            if (local(uri)) {
                try {
                    String path = uri.getPath();
                    return new WebResourceResponse(ASSETS.get(path), "UTF-8", getAssets().open("desk" + path));
                } catch (IOException ignored) {}
            }
            if (!request.isForMainFrame() && "https".equals(uri.getScheme())
                    && "xxxznx.3xink.com".equals(uri.getHost()) && uri.getPort()==-1
                    && "/".equals(uri.getPath()) && "action=upload".equals(uri.getEncodedQuery())) return null;
            String path = uri.getPath();
            if ("https".equals(uri.getScheme())&&HOST.equals(uri.getHost())&&uri.getPort()==-1
                    && "/photo-folder-file".equals(path)&&"GET".equals(request.getMethod())&&!request.isForMainFrame()){
                try{return photoFolder.read(uri.getQueryParameter("scan"),uri.getQueryParameter("index"));}
                catch(IOException|RuntimeException ignored){
                    return new WebResourceResponse("text/plain","UTF-8",410,"Photo unavailable",
                        Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
                }
            }
            if ("https".equals(uri.getScheme()) && HOST.equals(uri.getHost()) && uri.getPort() == -1
                    && "/takeout-bytes".equals(path) && "GET".equals(request.getMethod()) && !request.isForMainFrame()) {
                try {
                    return takeout.read(uri.getQueryParameter("id"), uri.getQueryParameter("offset"), uri.getQueryParameter("length"));
                } catch (Exception ignored) {
                    return new WebResourceResponse("text/plain", "UTF-8", 410, "ZIP unavailable",
                        Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
                }
            }
            if ("https".equals(uri.getScheme()) && HOST.equals(uri.getHost()) && uri.getPort()==-1
                && "/wide-feed.php".equals(path) && "GET".equals(request.getMethod()) && !request.isForMainFrame()) {
                return wideFeed.respond(getAssets(), uri);
            }
            if ("https".equals(uri.getScheme()) && HOST.equals(uri.getHost()) && uri.getPort()==-1
                && path != null && path.startsWith("/card-image/")) {
                String name=path.substring("/card-image/".length());
                java.io.File file=CardFiles.resolve(MainActivity.this,name);
                if(file!=null && file.isFile()) {
                    try {return new WebResourceResponse(CardFiles.mime(name),null,new java.io.FileInputStream(file));}
                    catch(IOException ignored){}
                }
            }
            return new WebResourceResponse("text/plain", "UTF-8", 404, "Not found",
                Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
        }

        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            if (local(uri)) return false;
            if (request.isForMainFrame() && request.hasGesture()
                    && ("tel".equals(uri.getScheme()) || "mailto".equals(uri.getScheme()))) {
                try { startActivity(new Intent("tel".equals(uri.getScheme()) ? Intent.ACTION_DIAL : Intent.ACTION_SENDTO, uri)); }
                catch (ActivityNotFoundException ignored) { notifyUser("No app is available for that contact route."); }
                return true;
            }
            if (request.isForMainFrame() && "https".equals(uri.getScheme())) {
                try {startActivity(new Intent(Intent.ACTION_VIEW, uri));}
                catch (ActivityNotFoundException ignored) {notifyUser("No browser is available for that link.");}
            }
            return true;
        }
    }

    private final class PickFilesClient extends WebChromeClient {
        @Override public boolean onShowFileChooser(WebView web, ValueCallback<Uri[]> callback, FileChooserParams params) {
            finishSelection(null);
            pendingSelection = callback;
            boolean images = false;
            boolean acceptsGeneric = false;
            boolean mixedMedia = false;
            for (String type : params.getAcceptTypes()) {
                if (type != null && (type.contains("ndjson") || type.contains("jsonl")
                    || type.contains("zip") || type.equals(".imag3") || type.equals("application/octet-stream"))) acceptsGeneric = true;
                if (type != null && type.contains("image/")) images = true;
                if (type != null && (type.contains("video/")||type.contains("audio/")||type.contains("text/plain")||type.contains("application/pdf"))) mixedMedia = true;
            }
            boolean multiple = params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE;
            if (images) {
                String fileMime = mixedMedia ? "*/*" : "image/*";
                new AlertDialog.Builder(MainActivity.this)
                    .setTitle("Choose image source")
                    .setItems(new String[]{"Photos (Google Photos if enabled)", "Files and Drive"}, (dialog, which) -> {
                        if (which == 0 && Build.VERSION.SDK_INT >= 33) openPhotoPicker(multiple);
                        else if (which == 0) {
                            Intent photos = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
                                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple);
                            try { startActivityForResult(Intent.createChooser(photos, "Choose album photos"), SELECT); }
                            catch (ActivityNotFoundException ignored) { openFiles("image/*", multiple); }
                        }
                        else openFiles(fileMime, multiple);
                    })
                    .setOnCancelListener(dialog -> finishSelection(null))
                    .show();
            } else {
                openFiles(images ? "image/*" : acceptsGeneric ? "*/*" : "application/json", multiple);
            }
            return true;
        }
    }

    private void openPhotoPicker(boolean multiple) {
        Intent intent = new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*");
        if (multiple) {
            int limit = Math.min(BATCH, MediaStore.getPickImagesMaxLimit());
            if (limit > 1) intent.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, limit);
        }
        try {startActivityForResult(intent, SELECT);}
        catch (ActivityNotFoundException ignored) {openFiles("image/*", multiple);}
    }

    private void openFiles(String mime, boolean multiple) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .setType(mime).addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {startActivityForResult(intent, SELECT);}
        catch (ActivityNotFoundException ignored) {
            finishSelection(null);
            notifyUser("Android Files was unavailable.");
        }
    }

    private void finishSelection(Uri[] result) {
        if (pendingSelection == null) return;
        ValueCallback<Uri[]> callback = pendingSelection;
        pendingSelection = null;
        callback.onReceiveValue(result);
    }

    @Override protected void onActivityResult(int code, int result, Intent intent) {
        super.onActivityResult(code, result, intent);
        if(code==PHOTO_FOLDER){
            String outcome="Folder selection canceled.";
            if(result==RESULT_OK&&intent!=null&&intent.getData()!=null){
                try {
                    photoFolder.link(intent.getData());
                    outcome="";
                } catch(IOException error){outcome=error.getMessage();}
            }
            photoFolderEvent("folderSelected",org.json.JSONObject.quote(outcome));
            return;
        }
        if (code == TAKEOUT_FOLDER) {
            if (result != RESULT_OK || intent == null || intent.getData() == null) return;
            new Thread(() -> {
                try {
                    takeout.setFolder(intent.getData());
                    runOnUiThread(() -> {
                        if (!isDestroyed()) browser.evaluateJavascript("window.TakeoutIntake?.watchFolderChanged();window.refreshFoundrySetup?.()", null);
                    });
                } catch (Exception ignored) {
                    runOnUiThread(() -> notifyUser("Could not keep access to that folder. Choose a folder under Documents."));
                }
            }, "takeout-folder").start();
            return;
        }
        if (code == TAKEOUT) {
            if (result != RESULT_OK || intent == null) return;
            LinkedHashSet<Uri> selected = new LinkedHashSet<>();
            ClipData clips = intent.getClipData();
            if (clips != null) {
                for (int i = 0; i < clips.getItemCount(); i++) addContent(selected, clips.getItemAt(i).getUri());
            }
            addContent(selected, intent.getData());
            new Thread(() -> {
                int linked = 0;
                org.json.JSONArray errors = new org.json.JSONArray();
                for (Uri uri : selected) {
                    try { takeout.link(uri); linked++; }
                    catch (Exception e) { errors.put(e instanceof SecurityException
                        ? "Android could not keep access to a ZIP. Download it to the phone and select it from Files."
                        : String.valueOf(e.getMessage())); }
                }
                final String info = errors.toString();
                final int count = linked;
                runOnUiThread(() -> {
                    if (!isDestroyed()) browser.evaluateJavascript("window.TakeoutIntake?.filesLinked(" + count + "," + info + ")", null);
                });
            }, "takeout-link").start();
            return;
        }
        if(code==ORDER_CAPTURE) {
            String job=captureJob;
            captureJob=null;
            if(result==RESULT_OK && intent!=null && job!=null){
                String name=intent.getStringExtra("image");
                if(CardFiles.resolve(this,name)!=null) {
                    getSharedPreferences("work-order-capture",MODE_PRIVATE).edit()
                        .putString("name",name).putString("job",job).commit();
                    browser.evaluateJavascript("window.WorkOrder?.cameraResult()",null);
                }
            }
            return;
        }
        if(code==ORDER_EXPORT){
            String job=exportJob,version=exportVersion;
            exportJob=null;exportVersion=null;
            if(!cardId(job)||!cardId(version))return;
            java.io.File file=orderExportFile(version);
            Uri target=intent==null?null:intent.getData();
            if(result!=RESULT_OK||target==null){
                file.delete();
                completeOrderExport(job,"Export canceled");
            }else{
                orderExportWriting.set(true);
                new Thread(()->{
                    String outcome="Approved ZIP saved";
                    try(InputStream source=new java.io.FileInputStream(file);
                        OutputStream sink=getContentResolver().openOutputStream(target)){
                        if(sink==null)throw new IOException("No export destination");
                        byte[] buffer=new byte[65536];
                        for(int length;(length=source.read(buffer))!=-1;)sink.write(buffer,0,length);
                    }catch(IOException|SecurityException e){outcome="Export failed. Retry from the approved package.";}
                    finally{file.delete();orderExportWriting.set(false);}
                    completeOrderExport(job,outcome);
                },"work-order-export").start();
            }
            return;
        }
        if (code == CARD_CAPTURE || code == CARD_IMPORT) {
            String card=pendingCard, view=pendingView;
            pendingCard=null;pendingView=null;
            if(result==RESULT_OK && intent!=null && cardId(card)){
                if(code==CARD_CAPTURE)keepCardImage(card,intent.getStringExtra("view"),intent.getStringExtra("image"),intent.getStringExtra("audit"));
                else if(intent.getData()!=null) importCard(intent.getData(),card,view);
            }
            return;
        }
        if(code==CARD_EXPORT){
            String bundle=pendingBundle;pendingBundle=null;
            if(bundle!=null && bundle.matches("card-bundle-[0-9]+\\.json")) {
                java.io.File staged=new java.io.File(getCacheDir(),bundle);
                if(result==RESULT_OK && intent!=null && intent.getData()!=null)exportCards(intent.getData(),staged);
                else staged.delete();
            }
            return;
        }
        if (code == 17 && result == RESULT_OK && intent != null) {
            String choice = intent.getStringExtra("campaign");
            if (choice != null && choice.length() < 16000) {
                getSharedPreferences("affiliate-handoff", MODE_PRIVATE).edit().putString("choice", choice).apply();
                browser.evaluateJavascript("window.receiveAffiliateChoice?.()", null);
            }
            return;
        }
        if (code == SELECT) {
            if (result != RESULT_OK || intent == null) {finishSelection(null);return;}
            LinkedHashSet<Uri> selected = new LinkedHashSet<>();
            ClipData clips = intent.getClipData();
            if (clips != null) {
                for (int i = 0; i < clips.getItemCount(); i++) addContent(selected, clips.getItemAt(i).getUri());
            }
            addContent(selected, intent.getData());
            finishSelection(selected.isEmpty() ? null : selected.toArray(new Uri[0]));
        } else if (code == SAVE) {
            String export = pendingExport;
            pendingExport = null;
            Uri target = intent == null ? null : intent.getData();
            if (result == RESULT_OK && target != null && export != null) {
                new Thread(() -> writeExport(target, export), "archive-export").start();
            }
        }
    }

    private static void addContent(LinkedHashSet<Uri> set, Uri candidate) {
        if (candidate != null && "content".equals(candidate.getScheme())) set.add(candidate);
    }

    private void writeExport(Uri uri, String export) {
        try (InputStream source = new Base64InputStream(
                new ByteArrayInputStream(export.getBytes(StandardCharsets.US_ASCII)), android.util.Base64.DEFAULT);
             OutputStream sink = getContentResolver().openOutputStream(uri)) {
            if (sink == null) throw new IOException("No destination");
            byte[] buffer = new byte[16384];
            for (int length; (length = source.read(buffer)) != -1;) sink.write(buffer, 0, length);
        } catch (IOException | IllegalArgumentException ignored) {
            runOnUiThread(() -> notifyUser("Could not save the export."));
            return;
        }
        runOnUiThread(() -> notifyUser("Export saved."));
    }

    private java.io.File orderExportFile(String version){
        return new java.io.File(getCacheDir(),"work-order-export-"+version+".zip");
    }

    private void completeOrderExport(String job,String outcome){
        WorkOrderReceipts.record(this,job,"Export",outcome);
        runOnUiThread(()->{
            if(!isDestroyed())browser.evaluateJavascript("window.WorkOrder?.syncNativeReceipts()",null);
        });
    }

    private static boolean cardId(String id) {
        return id != null && id.matches("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}");
    }

    private void cardEvent(String type, String json) {
        browser.evaluateJavascript("window.CardDesk?.receive("+org.json.JSONObject.quote(type)+","+json+")",null);
    }

    private void keepCardImage(String card, String view, String name, String audit) {
        java.io.File photo=CardFiles.resolve(this,name);
        if(!cardId(card) || photo==null || !photo.isFile())return;
        android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        android.graphics.BitmapFactory.decodeFile(photo.getPath(),bounds);
        int width=bounds.outWidth,height=bounds.outHeight;
        if(Build.VERSION.SDK_INT>=24) {
            try {
                int orientation=new android.media.ExifInterface(photo.getPath()).getAttributeInt("Orientation",1);
                if(orientation>=5 && orientation<=8){width=bounds.outHeight;height=bounds.outWidth;}
            } catch(IOException ignored){}
        }
        try {
            org.json.JSONObject payload=new org.json.JSONObject().put("id",card)
                .put("view",view).put("file",name).put("audit",audit)
                .put("width",width).put("height",height).put("bytes",photo.length());
            getSharedPreferences("card-delivery",MODE_PRIVATE).edit().putString(name,payload.toString()).apply();
            runOnUiThread(()->cardEvent("photo",payload.toString()));
        } catch(org.json.JSONException e){notifyUser("Could not store the image record.");}
    }

    private void importCard(Uri uri,String card,String view) {
        new Thread(()->{
            try {
                android.graphics.BitmapFactory.Options b=new android.graphics.BitmapFactory.Options();b.inJustDecodeBounds=true;
                try(InputStream input=getContentResolver().openInputStream(uri)){
                    if(input==null)throw new IOException("No image");
                    android.graphics.BitmapFactory.decodeStream(input,null,b);
                }
                if(b.outWidth<1 || b.outHeight<1)throw new IOException("Android could not read this image.");
                try(InputStream input=getContentResolver().openInputStream(uri)){
                    if(input==null)throw new IOException("No image");
                    String name=CardFiles.save(this,input,CardFiles.extension(b.outMimeType));
                    keepCardImage(card,view,name,"Imported original");
                }
            } catch(Exception e){notifyUser(e.getMessage()==null?"Image import failed.":e.getMessage());}
        },"card-import").start();
    }

    private void exportCards(Uri uri, java.io.File bundle) {
        new Thread(()->{
            try(OutputStream out=getContentResolver().openOutputStream(uri)) {
                if(out==null)throw new IOException("No output destination");
                byte[] bytes=new byte[(int)bundle.length()];
                try(java.io.DataInputStream in=new java.io.DataInputStream(new java.io.FileInputStream(bundle))){in.readFully(bytes);}
                org.json.JSONObject payload=new org.json.JSONObject(new String(bytes,StandardCharsets.UTF_8));
                org.json.JSONArray images=payload.getJSONArray("files");
                try(java.util.zip.ZipOutputStream zip=new java.util.zip.ZipOutputStream(out)) {
                    zip.putNextEntry(new java.util.zip.ZipEntry("catalog.json"));
                    zip.write(payload.get("metadata").toString().getBytes(StandardCharsets.UTF_8));
                    zip.closeEntry();
                    LinkedHashSet<String> seen=new LinkedHashSet<>();
                    byte[] buffer=new byte[65536];
                    for(int i=0;i<images.length();i++){
                        String id=images.getString(i);
                        if(!seen.add(id))continue;
                        java.io.File photo=CardFiles.resolve(this,id);
                        if(photo==null || !photo.isFile())throw new IOException("An original is unavailable");
                        zip.putNextEntry(new java.util.zip.ZipEntry("originals/"+id));
                        try(InputStream in=new java.io.FileInputStream(photo)){
                            int count;while((count=in.read(buffer))!=-1)zip.write(buffer,0,count);
                        }
                        zip.closeEntry();
                    }
                }
                notifyUser("Card portfolio exported.");
            } catch(Exception e) {
                try{android.provider.DocumentsContract.deleteDocument(getContentResolver(),uri);}catch(Exception ignored){}
                notifyUser("Portfolio export failed. Check that all originals are available.");
            } finally {bundle.delete();}
        },"card-export").start();
    }

    private final class ExportBridge {
        @JavascriptInterface public void openSuperpowers() { runOnUiThread(() -> startActivity(new Intent(MainActivity.this, com.xxxink.bridge.SuperpowerActivity.class))); }

        @JavascriptInterface public void openPhotosTakeout() {
            runOnUiThread(() -> {
                Intent site = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://takeout.google.com/settings/takeout/custom/photos"))
                    .addCategory(Intent.CATEGORY_BROWSABLE);
                try { startActivity(site); }
                catch (ActivityNotFoundException ignored) { notifyUser("No browser is available to open Google Takeout."); }
            });
        }

        @JavascriptInterface public void choosePhotoFolder(){
            runOnUiThread(()->{
                try{
                    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),PHOTO_FOLDER);
                }catch(ActivityNotFoundException ignored){
                    photoFolderEvent("folderSelected",org.json.JSONObject.quote("Android Files was unavailable."));
                }
            });
        }

        @JavascriptInterface public boolean photoFolderLinked(){return photoFolder.linked();}

        @JavascriptInterface public void scanPhotoFolder(boolean recursive,String request){
            if(request==null||!request.matches("[0-9a-f-]{36}"))return;
            new Thread(()->{
                org.json.JSONObject response;
                try{response=photoFolder.scan(recursive);}
                catch(Exception error){
                    response=new org.json.JSONObject();
                    try{response.put("error",error.getMessage());}catch(org.json.JSONException ignored){}
                }
                try{response.put("request",request);}catch(org.json.JSONException ignored){}
                photoFolderEvent("folderScanned",response.toString());
            },"photo-folder-scan").start();
        }

        @JavascriptInterface public String photoFolderPage(String scan,int start){
            try{return photoFolder.page(scan,start);}
            catch(Exception ignored){return "null";}
        }

        @JavascriptInterface public void chooseTakeoutFolder() {
            runOnUiThread(() -> {
                Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                try { startActivityForResult(picker, TAKEOUT_FOLDER); }
                catch (ActivityNotFoundException ignored) { notifyUser("Android Files was unavailable."); }
            });
        }

        @JavascriptInterface public String takeoutFolderName() { return takeout.folderName(); }

        @JavascriptInterface public boolean scanTakeoutFolder() {
            if (!takeoutScanning.compareAndSet(false, true)) return false;
            new Thread(() -> {
                org.json.JSONObject result;
                try {
                    result = takeout.scanFolder();
                } catch (Exception ignored) {
                    result = new org.json.JSONObject(java.util.Collections.singletonMap(
                        "error", "Could not read the linked folder. Choose it again in Android Files."));
                } finally {
                    takeoutScanning.set(false);
                }
                final String status = result.toString();
                runOnUiThread(() -> {
                    if (!isDestroyed()) browser.evaluateJavascript("window.TakeoutIntake?.folderScanned(" + status + ")", null);
                });
            }, "takeout-folder-scan").start();
            return true;
        }

        @JavascriptInterface public void chooseTakeoutZips() {
            runOnUiThread(() -> {
                Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                try { startActivityForResult(picker, TAKEOUT); }
                catch (ActivityNotFoundException ignored) { notifyUser("Android Files was unavailable."); }
            });
        }

        @JavascriptInterface public String linkedTakeoutZips() { return takeout.list(); }

        @JavascriptInterface public void unlinkTakeoutZip(String id) { takeout.unlink(id); }

        @JavascriptInterface public void open777Setup() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, com.xxxink.bridge.HostActivity.class)
                .putExtra(com.xxxink.bridge.HostActivity.SETUP_ONLY, true)));
        }

        @JavascriptInterface public void openFoundrySharedSetup() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, com.xxxink.bridge.FoundryShared.class)));
        }

        @JavascriptInterface public void openScoutNotificationSettings() {
            runOnUiThread(() -> startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName())));
        }

        @JavascriptInterface public void cockpitTick(){
            runOnUiThread(()->browser.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK));
        }

        @JavascriptInterface public String foundrySetupStatus() {
            try {
                String website = getSharedPreferences("host", MODE_PRIVATE).getString("root", "");
                String folder = getSharedPreferences("foundry-shared", MODE_PRIVATE).getString("tree", "");
                boolean folderGranted = false;
                for (android.content.UriPermission permission : getContentResolver().getPersistedUriPermissions()) {
                    if (permission.isReadPermission() && permission.isWritePermission()
                            && permission.getUri().toString().equals(folder)) {
                        folderGranted = true;
                        break;
                    }
                }
                android.app.NotificationManager notifications =
                    (android.app.NotificationManager)getSystemService(NOTIFICATION_SERVICE);
                android.app.NotificationChannel scoutChannel = notifications.getNotificationChannel("scout");
                boolean scoutNotifications = notifications.areNotificationsEnabled()
                    && (scoutChannel == null || scoutChannel.getImportance() != android.app.NotificationManager.IMPORTANCE_NONE);
                boolean termuxInstalled = getPackageManager().getLaunchIntentForPackage("com.termux") != null;
                return new org.json.JSONObject()
                    .put("siteReady", !website.isEmpty() && new java.io.File(website).isDirectory())
                    .put("localServerRunning", com.xxxink.bridge.HostService.isRunning())
                    .put("usePhoneForOffers", canStageStudioProof())
                    .put("termuxInstalled", termuxInstalled)
                    .put("termuxPermission", termuxInstalled && checkSelfPermission("com.termux.permission.RUN_COMMAND")
                        == android.content.pm.PackageManager.PERMISSION_GRANTED)
                    .put("folderLinked", folderGranted)
                    .put("scoutEnabled", backgroundScoutEnabled())
                    .put("scoutNotifications", scoutNotifications)
                    .toString();
            } catch (Exception ignored) {
                return "{}";
            }
        }

        @JavascriptInterface public void open777Studio() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, com.xxxink.bridge.HostActivity.class)));
        }
        @JavascriptInterface public void publish777Media() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, com.xxxink.bridge.HostActivity.class)
                .putExtra(com.xxxink.bridge.HostActivity.PICK_FOR_PUBLICATION, true)));
        }
        @JavascriptInterface public String timestampTransport(String target,String operation,String value) {
            try{return TimestampTransport.request(target,operation,value);}
            catch(Exception error){
                try{return new org.json.JSONObject().put("error",String.valueOf(error.getMessage())).toString();}
                catch(org.json.JSONException ignored){return "{}";}
            }
        }

        @JavascriptInterface public String managedGallery(String action,String input) {
            try {
                if(action==null||input==null||input.length()>2_000_000)throw new IOException("Invalid gallery command");
                return new com.xxxink.bridge.ManagedGalleries(MainActivity.this)
                    .admin(action,new org.json.JSONObject(input)).toString();
            } catch(Exception error) {
                try{return new org.json.JSONObject().put("error",String.valueOf(error.getMessage())).toString();}
                catch(org.json.JSONException ignored){return "{}";}
            }
        }

        @JavascriptInterface public void openWebsiteFoundry() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, com.xxxink.bridge.FoundryActivity.class)));
        }

        @JavascriptInterface public void reviewCatalogPublication() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, com.xxxink.bridge.HostActivity.class)
                .putExtra(com.xxxink.bridge.HostActivity.SETUP_ONLY,true)
                .putExtra(com.xxxink.bridge.HostActivity.REVIEW_PUBLICATION_QUEUE,true)));
        }

        @JavascriptInterface public String stageCatalogMedia(String hash,String name,String bytes) {
            try {
                String result=com.xxxink.bridge.PublishQueue.stageCatalogItem(MainActivity.this,hash,name,bytes);
                return new org.json.JSONObject().put("staged",true).put("message",result).toString();
            } catch(Exception error) {
                try {return new org.json.JSONObject().put("message",String.valueOf(error.getMessage())).toString();}
                catch(org.json.JSONException invalid) {return "{}";}
            }
        }

        @JavascriptInterface public boolean publish777Proof(String album,String title,String jpeg){
            try{return new org.json.JSONObject(publish777ProofReceipt(album,title,jpeg)).optBoolean("written");}catch(Exception e){return false;}
        }
        @JavascriptInterface public String publish777ProofReceipt(String album,String title,String jpeg){
            org.json.JSONObject receipt=new org.json.JSONObject();
            try {
                receipt.put("written",false).put("localVerified",false).put("publicVerified",false);
                String path=getSharedPreferences("host",MODE_PRIVATE).getString("root","");
                if(path.isEmpty())throw new IOException("GALLERY_ROOT: Import a website into experimental Studio first.");
                java.io.File root=new java.io.File(path).getCanonicalFile();
                if(!root.isDirectory()||!root.getPath().startsWith(getFilesDir().getCanonicalPath()+java.io.File.separator))throw new IOException("GALLERY_ROOT: Invalid website directory");
                if(album==null)album="General";
                album=album.replaceAll("[^a-zA-Z0-9 _-]","_").trim();
                if(album.isEmpty()||java.util.Arrays.asList("private","drafts","credentials","secrets","config","revisions","studio").contains(album.toLowerCase(java.util.Locale.ROOT)))album="General";
                if(album.length()>80)album=album.substring(0,80);
                String prefix="data:image/jpeg;base64,";
                if(jpeg==null||jpeg.length()>16000000||!jpeg.startsWith(prefix))throw new IOException("GALLERY_FORMAT: Expected bounded JPEG proof");
                byte[] bytes=android.util.Base64.decode(jpeg.substring(prefix.length()),android.util.Base64.DEFAULT);
                if(bytes.length<4||bytes.length>10000000||(bytes[0]&255)!=255||(bytes[1]&255)!=216)throw new IOException("GALLERY_FORMAT: Invalid JPEG");
                android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();bounds.inJustDecodeBounds=true;android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);
                if(bounds.outWidth<=0||bounds.outHeight<=0||((long)bounds.outWidth*bounds.outHeight)>4000000L)throw new IOException("GALLERY_FORMAT: Invalid proof dimensions");
                java.io.File dir=new java.io.File(root,"galleries/"+album).getCanonicalFile();
                if(!dir.getPath().startsWith(new java.io.File(root,"galleries").getAbsolutePath()+java.io.File.separator))throw new IOException("GALLERY_PATH: Unsafe gallery");
                if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("GALLERY_STORAGE: Cannot create gallery");
                byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
                String hash=android.util.Base64.encodeToString(digest,android.util.Base64.URL_SAFE|android.util.Base64.NO_WRAP|android.util.Base64.NO_PADDING);
                java.io.File target=new java.io.File(dir,hash+".jpg");
                if(!target.getCanonicalFile().equals(target))throw new IOException("GALLERY_PATH: Unsafe target");
                if(!target.isFile()){
                    java.io.File temp=java.io.File.createTempFile(".proof-",".tmp",dir);
                    try{try(java.io.FileOutputStream out=new java.io.FileOutputStream(temp)){out.write(bytes);out.getFD().sync();}if(!temp.renameTo(target)&&!target.isFile())throw new IOException("GALLERY_STORAGE: Cannot finalize proof");}finally{temp.delete();}
                }
                if(target.length()!=bytes.length||!java.security.MessageDigest.isEqual(digest,java.security.MessageDigest.getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(target.toPath()))))throw new IOException("GALLERY_CHECKSUM: Stored file differs");
                String route="/galleries/"+Uri.encode(album)+"/"+hash+".jpg";
                receipt.put("written",true).put("path",route).put("hash",hash).put("bytes",bytes.length).put("album",album);
                receipt.put("localVerified",verifyGalleryRoute("http://127.0.0.1:8087"+route,hash));
                receipt.put("status",receipt.optBoolean("localVerified")?"LOCAL_HTTP_VERIFIED":"LOCAL_WRITTEN_HOST_UNVERIFIED");
            }catch(Exception e){try{receipt.put("status","ERROR").put("error",String.valueOf(e.getMessage()));}catch(Exception ignored){}}
            return receipt.toString();
        }
        private boolean verifyGalleryRoute(String address,String expected){
            java.net.HttpURLConnection c=null;
            try{
                c=(java.net.HttpURLConnection)new java.net.URL(address).openConnection();c.setConnectTimeout(3500);c.setReadTimeout(3500);c.setInstanceFollowRedirects(false);
                if(c.getResponseCode()!=200||!String.valueOf(c.getContentType()).startsWith("image/"))return false;
                java.security.MessageDigest md=java.security.MessageDigest.getInstance("SHA-256");long n=0;byte[] b=new byte[16384];
                try(java.io.InputStream in=c.getInputStream()){for(int len;(len=in.read(b))!=-1;){n+=len;if(n>10000000)return false;md.update(b,0,len);}}
                return expected.equals(android.util.Base64.encodeToString(md.digest(),android.util.Base64.URL_SAFE|android.util.Base64.NO_WRAP|android.util.Base64.NO_PADDING));
            }catch(Exception e){return false;}finally{if(c!=null)c.disconnect();}
        }
        @JavascriptInterface public String verify777GalleryReceipt(String route,String hash){
            try{
                if(route==null||hash==null||!hash.matches("[A-Za-z0-9_-]{43}")||!route.matches("/galleries/[A-Za-z0-9_% -]{1,240}/"+hash+"\\.jpg")||route.contains(".."))return "{\"error\":\"Invalid receipt\"}";
                return new org.json.JSONObject().put("localVerified",verifyGalleryRoute("http://127.0.0.1:8087"+route,hash)).put("publicVerified",verifyGalleryRoute("https://777.xxxink.xyz"+route,hash)).toString();
            }catch(Exception e){return "{\"error\":\"Verification failed\"}";}
        }

        @JavascriptInterface public void openPhoneHost() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, PhoneHostActivity.class)));
        }

        @JavascriptInterface public boolean canStageStudioProof() {
            return getSharedPreferences(PhoneHostSettings.SETTINGS, MODE_PRIVATE)
                .getBoolean(PhoneHostSettings.USE_PHONE, true);
        }

        @JavascriptInterface public boolean openPhoneStudioOffer(String draft, String jpeg) {
            if (draft == null || draft.length() > 12000 || !canStageStudioProof()) return false;
            try {
                String proof = StudioProof.stage(MainActivity.this, jpeg);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    startActivity(new Intent(MainActivity.this, PhoneHostActivity.class)
                        .putExtra(PhoneHostActivity.BRIEF, draft).putExtra(StudioProof.EXTRA, proof));
                });
                return true;
            } catch (IOException | IllegalArgumentException ignored) {
                return false;
            }
        }

        @JavascriptInterface public boolean openPhoneLicenseOffer(String draft) {
            if (draft == null || draft.length() > 12000 || !getSharedPreferences(
                PhoneHostSettings.SETTINGS, MODE_PRIVATE).getBoolean(PhoneHostSettings.USE_PHONE, true)) return false;
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, PhoneHostActivity.class)
                .putExtra(PhoneHostActivity.BRIEF, draft)));
            return true;
        }

        @JavascriptInterface public void openLicensingDesk(String address) {
            if (address == null || address.length() > 11000) return;
            Uri uri = Uri.parse(address);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null ||
                uri.getUserInfo() != null || !"owner".equals(uri.getQueryParameter("license"))) return;
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE));
                } catch (ActivityNotFoundException ignored) {
                    notifyUser("No browser is available to open the licensing desk.");
                }
            });
        }

        @JavascriptInterface public void openCardCamera(String id, String view) {
            if(id==null || view==null || (!id.isEmpty() && !cardId(id)))return;
            runOnUiThread(()->{
                Intent intent=new Intent(MainActivity.this,CardCameraActivity.class).putExtra("view",view);
                if(id.isEmpty()){startActivity(intent);return;}
                pendingCard=id;
                startActivityForResult(intent.putExtra("returnPhoto",true),CARD_CAPTURE);
            });
        }

        @JavascriptInterface public void openAcidCamera() {
            runOnUiThread(()->{
                if(Build.VERSION.SDK_INT<29){notifyUser("ACID Camera effects require Android 10 or later.");return;}
                startActivity(new Intent(MainActivity.this,com.acid.camera.MainActivity.class));
            });
        }

        @JavascriptInterface public String acidAssets() {
            Map<String,?> all=getSharedPreferences("acid-asset-stack",MODE_PRIVATE).getAll();
            java.util.List<String> names=new java.util.ArrayList<>(all.keySet());
            names.sort((a,b)->Long.compare((Long)all.get(b),(Long)all.get(a)));
            org.json.JSONArray rows=new org.json.JSONArray();
            for(int i=0;i<Math.min(72,names.size());i++){
                String name=names.get(i);
                java.io.File original=CardFiles.resolve(MainActivity.this,name);
                if(original==null || !original.isFile())continue;
                try{rows.put(new org.json.JSONObject().put("file",name).put("date",all.get(name)));}
                catch(org.json.JSONException ignored){}
            }
            return rows.toString();
        }

        @JavascriptInterface public void attachAcidAsset(String id,String name,String view) {
            if(!cardId(id) || view==null || view.length()>32 || CardFiles.resolve(MainActivity.this,name)==null)return;
            if(!getSharedPreferences("acid-asset-stack",MODE_PRIVATE).contains(name))return;
            new Thread(()->keepCardImage(id,view,name,"Capture HUD original"),"card-attach").start();
        }

        @JavascriptInterface public void openCardRaster(String name) {
            java.io.File file=CardFiles.resolve(MainActivity.this,name);
            if(file!=null && file.isFile())runOnUiThread(()->startActivity(
                new Intent(MainActivity.this,RasterActivity.class).putExtra("image",name)));
        }

        @JavascriptInterface public void importCardPhoto(String id, String view) {
            if(!cardId(id) || view.length()>32)return;
            runOnUiThread(()->{
                pendingCard=id;pendingView=view;
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("image/*"),CARD_IMPORT);
            });
        }

        @JavascriptInterface public String cardPhotoInbox() {
            org.json.JSONArray rows=new org.json.JSONArray();
            for(Object item:getSharedPreferences("card-delivery",MODE_PRIVATE).getAll().values()){
                try{rows.put(new org.json.JSONObject(String.valueOf(item)));}catch(org.json.JSONException ignored){}
            }
            return rows.toString();
        }

        @JavascriptInterface public void acknowledgeCardPhoto(String name) {
            if(CardFiles.resolve(MainActivity.this,name)!=null)
                getSharedPreferences("card-delivery",MODE_PRIVATE).edit().remove(name).apply();
        }

        @JavascriptInterface public void scoutCards() {
            if(!cardScouting.compareAndSet(false,true))return;
            new Thread(()->{
                try{
                    String rows=CardScout.check(MainActivity.this).toString();
                    runOnUiThread(()->cardEvent("scout",rows));
                }catch(Exception e){runOnUiThread(()->cardEvent("scoutError","null"));}
                finally{cardScouting.set(false);}
            },"card-scout").start();
        }

        @JavascriptInterface public void exportCardPortfolio(String json) {
            if(json==null || json.length()>MAX_CATALOG_BYTES)return;
            runOnUiThread(()->{
                try {
                    java.io.File staged=java.io.File.createTempFile("card-bundle-", ".json", getCacheDir());
                    try(OutputStream out=new java.io.FileOutputStream(staged)){out.write(json.getBytes(StandardCharsets.UTF_8));}
                    pendingBundle=staged.getName();
                }catch(IOException e){notifyUser("Could not prepare the portfolio export.");return;}
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/zip").putExtra(Intent.EXTRA_TITLE,"Trading-card-portfolio.zip"),CARD_EXPORT);
            });
        }

        private final AtomicBoolean searchingCreators=new AtomicBoolean();
        @JavascriptInterface public boolean scoutCreators(String query) {
            if(query==null || query.trim().isEmpty() || query.length()>120 ||
               !searchingCreators.compareAndSet(false,true))return false;
            new Thread(()->{
                try{
                    String result=CreatorScout.search(query.trim());
                    runOnUiThread(()->{
                        if(!isDestroyed() && browser.getUrl()!=null && local(Uri.parse(browser.getUrl())))
                            browser.evaluateJavascript("window.CreatorDesk.receive("+result+")",null);
                    });
                }finally{searchingCreators.set(false);}
            },"creator-discovery").start();
            return true;
        }
        @JavascriptInterface public void openAffiliateDesk() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT < 28) {
                    notifyUser("The native owner desk requires Android 9 or later. Campaign drafting is available here.");
                    return;
                }
                startActivityForResult(new Intent(MainActivity.this, com.affiliateflow.launcher.MainActivity.class), 17);
            });
        }
        @JavascriptInterface public String pendingAffiliateChoice() {
            return getSharedPreferences("affiliate-handoff", MODE_PRIVATE).getString("choice", "");
        }
        @JavascriptInterface public void clearAffiliateChoice(String expected) {
            android.content.SharedPreferences prefs=getSharedPreferences("affiliate-handoff", MODE_PRIVATE);
            if(expected.equals(prefs.getString("choice",""))) prefs.edit().remove("choice").apply();
        }
        @JavascriptInterface public boolean backgroundScoutEnabled(){return BackgroundScout.prefs(MainActivity.this).getBoolean("enabled",false);}
        @JavascriptInterface public void configureBackgroundScout(boolean enabled){runOnUiThread(()->{if(enabled && Build.VERSION.SDK_INT>=33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=android.content.pm.PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},91);BackgroundScout.configure(MainActivity.this,enabled);if(browser!=null)browser.evaluateJavascript("window.refreshFoundrySetup?.()",null);});}
        @JavascriptInterface public String backgroundScoutResult(){return BackgroundScout.prefs(MainActivity.this).getString("result", "");}
        @JavascriptInterface public String takeScoutTarget(){Intent i=getIntent();if(i==null||!i.hasExtra("scoutSource"))return "null";String source=i.getStringExtra("scoutSource");i.removeExtra("scoutSource");return org.json.JSONObject.quote(source==null?"":source);}
        @JavascriptInterface public void openWideNetSearch(String address) {
            if (address == null || address.length() > 3500) return;
            Uri uri = Uri.parse(address);
            if (!"https".equals(uri.getScheme()) || !"www.google.com".equals(uri.getHost()) ||
                uri.getPort() != -1 || uri.getUserInfo() != null || !"/search".equals(uri.getPath())) return;
            runOnUiThread(() -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); }
                catch (ActivityNotFoundException ignored) { notifyUser("No browser is available to search."); }
            });
        }

        @JavascriptInterface public boolean refreshWideNet() {
            if (!wideScouting.compareAndSet(false, true)) return true;
            new Thread(() -> {
                String result;
                try { result = WideNetScout.fetch(); }
                catch (RuntimeException unavailable) { result = "{\"rows\":[],\"summary\":\"Sweep unavailable.\"}"; }
                final String payload = result;
                runOnUiThread(() -> {
                    wideScouting.set(false);
                    String page = browser.getUrl();
                    if (!isFinishing() && !isDestroyed() && page != null && local(Uri.parse(page))) {
                        browser.evaluateJavascript("window.WideNet?.receive("+payload+")",null);
                    }
                });
            },"wide-net-scout").start();
            return true;
        }

        @JavascriptInterface public void refreshPublicLeads() {
            if (!scouting.compareAndSet(false, true)) return;
            new Thread(() -> {
                String result;
                try { result = PublicLeadScout.fetch(); }
                finally { scouting.set(false); }
                runOnUiThread(() -> {
                    String page = browser.getUrl();
                    if (!isFinishing() && !isDestroyed() && page != null && local(Uri.parse(page))) {
                        browser.evaluateJavascript("window.acceptPublicLeadRefresh(" + result + ")", null);
                    }
                });
            }, "public-lead-scout").start();
        }
        @JavascriptInterface public void openWorkOrderCamera(String job){
            if(job==null||(!job.isEmpty()&&!"catalog".equals(job)&&!cardId(job)))return;
            runOnUiThread(()->{
                if(captureJob!=null||getSharedPreferences("work-order-capture",MODE_PRIVATE).contains("name"))return;
                captureJob=job;
                startActivityForResult(new Intent(MainActivity.this,CardCameraActivity.class)
                    .putExtra("view","General image").putExtra("returnPhoto",true),ORDER_CAPTURE);
            });
        }

        @JavascriptInterface public String workOrderCapture(){
            android.content.SharedPreferences saved=getSharedPreferences("work-order-capture",MODE_PRIVATE);
            try{return new org.json.JSONObject().put("job",saved.getString("job",""))
                .put("name",saved.getString("name","")).toString();}
            catch(org.json.JSONException e){return "{}";}
        }

        @JavascriptInterface public void finishWorkOrderCapture(String name){
            android.content.SharedPreferences saved=getSharedPreferences("work-order-capture",MODE_PRIVATE);
            if(name!=null && name.equals(saved.getString("name",""))) {
                saved.edit().clear().apply();
                java.io.File file=CardFiles.resolve(MainActivity.this,name);
                if(file!=null)file.delete();
            }
        }

        @JavascriptInterface public String workOrderReceipts(){
            return WorkOrderReceipts.pending(MainActivity.this);
        }

        @JavascriptInterface public void acknowledgeWorkOrderReceipt(String key){
            if(cardId(key))WorkOrderReceipts.acknowledge(MainActivity.this,key);
        }

        @JavascriptInterface public boolean openWorkOrderGallery(String job,String version,String html){
            try{
                Intent editor=com.xxxink.bridge.FoundryActivity.stageWorkOrder(MainActivity.this,job,version,html);
                runOnUiThread(()->startActivity(editor));
                return true;
            }catch(IOException e){return false;}
        }

        @JavascriptInterface public void saveWorkOrderFile(String job,String version,String name,String mime,String data){
            if(!cardId(job)||!cardId(version)||data==null||data.length()>56_000_000||
                !"application/zip".equals(mime)||name==null||!name.matches("[A-Za-z0-9_.-]{1,120}\\.zip"))return;
            if(!orderExportWriting.compareAndSet(false,true)){
                completeOrderExport(job,"Another export is in progress.");
                return;
            }
            runOnUiThread(()->{
                if(exportJob!=null||pendingExport!=null){
                    orderExportWriting.set(false);
                    completeOrderExport(job,"Finish the current export first.");
                    return;
                }
                exportJob=job;exportVersion=version;
                java.io.File file=orderExportFile(version);
                new Thread(()->{
                    try(InputStream source=new Base64InputStream(new ByteArrayInputStream(
                        data.getBytes(StandardCharsets.US_ASCII)),android.util.Base64.DEFAULT);
                        OutputStream sink=new java.io.FileOutputStream(file)){
                        byte[] buffer=new byte[65536];
                        for(int length;(length=source.read(buffer))!=-1;)sink.write(buffer,0,length);
                    }catch(IOException e){
                        file.delete();
                        runOnUiThread(()->{
                            exportJob=null;exportVersion=null;orderExportWriting.set(false);
                            completeOrderExport(job,"Could not stage the export. Retry after checking free space.");
                        });
                        return;
                    }
                    runOnUiThread(()->{
                        orderExportWriting.set(false);
                        Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType(mime).putExtra(Intent.EXTRA_TITLE,name);
                        try{startActivityForResult(save,ORDER_EXPORT);}
                        catch(ActivityNotFoundException e){
                            file.delete();exportJob=null;exportVersion=null;
                            completeOrderExport(job,"Android Files was unavailable. The approved ZIP is still saved in the work order.");
                        }
                    });
                },"work-order-stage-export").start();
            });
        }

        @JavascriptInterface public void saveFile(String name, String mime, String data) {
            runOnUiThread(() -> {
                if (pendingExport != null || exportJob != null || orderExportWriting.get()) {notifyUser("Finish the current export first.");return;}
                if (data == null || data.length() > 90_000_000) {
                    notifyUser("This file is too large for in-app export.");return;
                }
                pendingExport = data;
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(mime == null || mime.isEmpty() ? "application/octet-stream" : mime)
                    .putExtra(Intent.EXTRA_TITLE, name == null ? "archive-export" : name.replaceAll("[/\\\\]", "_"));
                try {startActivityForResult(intent, SAVE);}
                catch (ActivityNotFoundException ignored) {
                    pendingExport = null;
                    notifyUser("Android Files was unavailable.");
                }
            });
        }
    }

    private void notifyUser(String message) {
        runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_SHORT).show());
    }
}
