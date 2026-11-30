package com.xxxink.bridge;
import android.app.*;
import android.content.*;
import android.os.*;
import android.widget.*;
import java.io.*;
import java.util.zip.*;

public class HostActivity extends Activity {
 static final String TOGGLE_HOSTING = "com.xxxink.bridge.TOGGLE_HOSTING";
 private static final int REQUEST_TUNNEL = 78;
 public static final String PICK_FOR_PUBLICATION = "com.xxxink.bridge.PICK_FOR_PUBLICATION";
 TextView status; android.webkit.WebView preview; String uploadFolder="galleries"; boolean busy=false;
 public void onCreate(Bundle b){super.onCreate(b);if(b!=null)uploadFolder=b.getString("upload_folder"); LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(24,24,24,24);setContentView(l);
 l.setBackgroundColor(0xff111115); status=new TextView(this);status.setTextColor(0xffeeeeee);status.setText("XXX!NK Pocket Host\nUse the built-in site or import a Webspace ZIP. Local origin: http://127.0.0.1:8788. Public HTTPS requires a separate tunnel.");l.addView(status);
 preview=new android.webkit.WebView(this);preview.setWebViewClient(new android.webkit.WebViewClient(){public boolean shouldOverrideUrlLoading(android.webkit.WebView v,android.webkit.WebResourceRequest q){android.net.Uri u=q.getUrl();return !"http".equals(u.getScheme())||!"127.0.0.1".equals(u.getHost())||u.getPort()!=8788;}});preview.getSettings().setJavaScriptEnabled(true);preview.getSettings().setDomStorageEnabled(true);preview.getSettings().setAllowFileAccess(false);preview.getSettings().setAllowContentAccess(false);l.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
 LinearLayout bar=new LinearLayout(this);android.widget.HorizontalScrollView nav=new android.widget.HorizontalScrollView(this);nav.addView(bar);l.addView(nav);button(bar,"Website",()->refresh());button(bar,"Visual edit",()->startActivity(new Intent(this,com.xxxink.foundry.FoundryActivity.class)));button(bar,"Files",()->files(root()));button(bar,"Galleries",()->chooseGallery());button(bar,"Large files",()->largeFiles());button(bar,"Widgets",()->WidgetRegistry.show(this));button(bar,"Link folder",()->PublishQueue.choose(this));button(bar,"Queue folder",()->PublishQueue.stage(this));button(bar,"Publish queue",()->PublishQueue.publish(this));button(bar,"Print",()->printPage());button(bar,"Mini preview",()->miniPreview());
 LinearLayout tools=new LinearLayout(this);android.widget.HorizontalScrollView controls=new android.widget.HorizontalScrollView(this);controls.addView(tools);l.addView(controls);
 button(tools,"Import Webspace ZIP",()->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,1);});
 button(tools,"Start",()->startHost());button(tools,"777 Hosting",()->hostingPanel());button(tools,"Terminal",()->startActivity(new Intent(this,TerminalActivity.class)));
 button(tools,"Stop",this::stopHosting);
 
 button(tools,"?",()->new AlertDialog.Builder(this).setMessage("Only imported public website files are served. PHP is not executed. Keep the phone online. A separate authenticated tunnel must connect your domain to port 8788.").setPositiveButton("OK",null).show());
 if(root()==null)initializeDefaultSite();
 if(!handleToggle(getIntent()) && HostService.running) refresh();
 if(b==null){
  handleShare(getIntent());
  if(getIntent().getBooleanExtra(PICK_FOR_PUBLICATION,false)){
   getIntent().removeExtra(PICK_FOR_PUBLICATION);
   uploadFolder=null;
   pickMedia();
  }
 }
 if(Build.VERSION.SDK_INT>=33)requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},2);
 }
 @Override protected void onSaveInstanceState(Bundle out){
  out.putString("upload_folder",uploadFolder);
  super.onSaveInstanceState(out);
 }
 void handleShare(Intent incoming){if(incoming==null||(!Intent.ACTION_SEND.equals(incoming.getAction())&&!Intent.ACTION_SEND_MULTIPLE.equals(incoming.getAction())))return;if(root()==null){status.setText("Import your Webspace ZIP first, then share again.");return;}if(busy){status.setText("Another import is active. Please share again when finished.");return;}java.util.ArrayList<android.net.Uri> list=new java.util.ArrayList<>();if(Intent.ACTION_SEND_MULTIPLE.equals(incoming.getAction())){java.util.ArrayList<android.net.Uri> items=incoming.getParcelableArrayListExtra(Intent.EXTRA_STREAM);if(items!=null)list.addAll(items);}else{android.net.Uri u=incoming.getParcelableExtra(Intent.EXTRA_STREAM);if(u!=null)list.add(u);}if(list.isEmpty()&&incoming.getClipData()!=null)for(int i=0;i<incoming.getClipData().getItemCount();i++){android.net.Uri u=incoming.getClipData().getItemAt(i).getUri();if(u!=null)list.add(u);}list.removeIf(u->u==null||!"content".equals(u.getScheme()));if(list.isEmpty()){status.setText("No supported shared files.");return;}Intent data=new Intent();android.content.ClipData clip=android.content.ClipData.newRawUri("Shared media",list.get(0));for(int i=1;i<list.size();i++)clip.addItem(new android.content.ClipData.Item(list.get(i)));data.setClipData(clip);String[] dirs={"galleries","images","videos","documents","writings","audio"};new AlertDialog.Builder(this).setTitle("Choose public gallery for "+list.size()+" shared files").setItems(dirs,(d,i)->{uploadFolder=dirs[i];new AlertDialog.Builder(this).setTitle("Publish shared files?").setMessage("These files will be publicly accessible when your website is online. Confirm you have permission to publish them.").setNegativeButton("Cancel",null).setPositiveButton("Publish",(x,y)->upload(data)).show();}).setNegativeButton("Cancel",null).show();}
 @Override protected void onNewIntent(Intent intent){
  super.onNewIntent(intent);
  setIntent(intent);
  if(!handleToggle(intent)) handleShare(intent);
 }

 private boolean handleToggle(Intent intent) {
  if(!TOGGLE_HOSTING.equals(intent.getAction())) return false;
  intent.setAction(null);
  if(HostService.running) stopHosting();
  else startWithTunnel();
  return true;
 }

 private void startWithTunnel() {
  if(root()==null){status.setText("Initialize or import a website first.");return;}
  if(!HostService.running) startHost();
  if(!TermuxBridge.isInstalled(this)){
   status.setText("Local hosting requested. Install Termux to control the public tunnel.");
  }else if(TermuxBridge.hasPermission(this)){
   startTunnel();
  }else{
   status.setText("Local hosting requested. Grant Termux permission to start the public tunnel.");
   requestPermissions(new String[]{TermuxBridge.PERMISSION}, REQUEST_TUNNEL);
  }
 }

 private void startTunnel() {
  TermuxBridge.task(this,"start");
  status.setText("Public tunnel start requested. Check the terminal result and open the public site to verify.");
 }

 private void stopHosting() {
  stopService(new Intent(this,HostService.class));
  if(TermuxBridge.hasPermission(this)){
   TermuxBridge.task(this,"stop");
   status.setText("Local stop and dedicated tunnel stop requested.");
  }else status.setText("Local stop requested. Any tunnel started separately in Termux is still controlled there.");
 }

 @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
  super.onRequestPermissionsResult(request,permissions,results);
  if(request!=REQUEST_TUNNEL)return;
  if(results.length>0 && results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED) startTunnel();
  else status.setText("Termux permission declined. Local hosting can still run.");
 }

 void hostingPanel(){
  String[] options={"Start local server + tunnel","Stop local server + tunnel","Check Termux dependencies","Open command console","Open public website"};
  new AlertDialog.Builder(this).setTitle(TermuxBridge.DOMAIN).setItems(options,(dialog,choice)->{
   switch(choice){
    case 0: startWithTunnel(); break;
    case 1: stopHosting(); break;
    case 2: TermuxBridge.task(this,"check"); break;
    case 3: startActivity(new Intent(this,TerminalActivity.class)); break;
    case 4: startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://"+TermuxBridge.DOMAIN))); break;
    default: break;
   }
  }).show();
 }
 void largeFiles(){if(root()==null){status.setText("Import website first");return;}boolean enabled=getSharedPreferences("host",0).getBoolean("public_large_files",false);new AlertDialog.Builder(this).setTitle("Large-file library").setItems(new String[]{"Import public file","Open file library",enabled?"Disable file delivery":"Enable file delivery"},(d,i)->{if(i==0){Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT);pick.setType("*/*");pick.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(pick,42);}else if(i==1)preview.loadUrl("http://127.0.0.1:8788/files/");else if(enabled)getSharedPreferences("host",0).edit().putBoolean("public_large_files",false).apply();else new AlertDialog.Builder(this).setTitle("Enable public downloads?").setMessage("Files are public when your tunnel runs. Verify delivery provider terms and bandwidth before enabling. Do not publish confidential files.").setNegativeButton("Cancel",null).setPositiveButton("Enable",(x,y)->getSharedPreferences("host",0).edit().putBoolean("public_large_files",true).apply()).show();}).show();}
 void importLarge(Intent data){if(busy||root()==null||data.getData()==null)return;android.net.Uri u=data.getData();File base=root();new AlertDialog.Builder(this).setTitle("Copy into public file library?").setMessage("The file becomes public if large-file delivery is enabled. Ensure publication rights and enough storage for the full copy.").setNegativeButton("Cancel",null).setPositiveButton("Copy",(x,y)->{busy=true;new Thread(()->{File tmp=null;try{String name=null;try(android.database.Cursor c=getContentResolver().query(u,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst())name=c.getString(0);}if(!LargeFiles.allowed(name))throw new IOException("Unsupported file type");File dir=new File(base,"files");dir.mkdirs();File target=new File(dir,name);if(target.exists())throw new IOException("Filename already exists");tmp=File.createTempFile(".copy-",".tmp",dir);try(InputStream in=getContentResolver().openInputStream(u);OutputStream out=new FileOutputStream(tmp)){byte[] b=new byte[262144];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}if(!tmp.renameTo(target))throw new IOException("Cannot publish file");runOnUiThread(()->{busy=false;status.setText("File library import complete");});}catch(Exception e){runOnUiThread(()->{busy=false;status.setText("Import failed: "+e.getMessage());});}finally{if(tmp!=null)tmp.delete();}}).start();}).show();}
 void printPage(){if(root()==null)return;android.print.PrintManager manager=(android.print.PrintManager)getSystemService(PRINT_SERVICE);manager.print("XXXINK website",preview.createPrintDocumentAdapter("XXXINK website"),new android.print.PrintAttributes.Builder().build());}
 void miniPreview(){if(!getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)){status.setText("Picture-in-picture unavailable on this device");return;}try{enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(new android.util.Rational(9,16)).build());}catch(Exception e){status.setText("Mini preview unavailable: "+e.getMessage());}}
 @Override public void onPictureInPictureModeChanged(boolean active,android.content.res.Configuration c){super.onPictureInPictureModeChanged(active,c);android.view.ViewGroup parent=(android.view.ViewGroup)preview.getParent();for(int i=0;i<parent.getChildCount();i++){android.view.View v=parent.getChildAt(i);if(v!=preview)v.setVisibility(active?android.view.View.GONE:android.view.View.VISIBLE);}}
 void sharePublished(File f){try{android.net.Uri u=PublishedProvider.uri(this,root(),f);String type=getContentResolver().getType(u);if(type==null)throw new IOException("Not published media");Intent i=new Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM,u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);i.setClipData(ClipData.newRawUri(f.getName(),u));startActivity(Intent.createChooser(i,"Share published asset"));}catch(Exception e){status.setText("Share unavailable: "+e.getMessage());}}
 void initializeDefaultSite(){
  File site=new File(getFilesDir(),"xxxink-public");
  try{
   java.nio.file.Files.createDirectories(site.toPath());
   File legacy=new File(site,"legacy.json");
   if(!legacy.isFile())try(InputStream in=getAssets().open("legacy.json")){
    java.nio.file.Files.copy(in,legacy.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
   }
   getSharedPreferences("host",0).edit().putString("root",site.getCanonicalPath()).apply();
  }catch(IOException e){status.setText("Could not initialize the built-in site: "+e.getMessage());}
 }
 File root(){String p=getSharedPreferences("host",0).getString("root","");return p.isEmpty()?null:new File(p);}
 void refresh(){preview.loadUrl("http://127.0.0.1:8788/");}
 void startHost(){if(root()==null){status.setText("Import your public Webspace ZIP first.");return;}startForegroundService(new Intent(this,HostService.class));status.setText("Local hosting requested.");preview.postDelayed(()->refresh(),900);}
 void chooseGallery(){String[] dirs={"galleries","images","videos","documents","writings","audio"};new AlertDialog.Builder(this).setTitle("Publish files directly to…").setItems(dirs,(d,i)->{uploadFolder=dirs[i];pickMedia();}).show();}
 void pickMedia(){if(root()==null){status.setText("Import website first");return;}Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,3);}
 void files(File folder){if(folder==null){status.setText("Import website first");return;}File[] children=folder.listFiles();if(children==null)children=new File[0];java.util.Arrays.sort(children,(a,b)->a.getName().compareToIgnoreCase(b.getName()));final File[] items=children;String[] names=new String[items.length];for(int i=0;i<items.length;i++)names[i]=(items[i].isDirectory()?"📁 ":"")+items[i].getName();new AlertDialog.Builder(this).setTitle(folder.getName()).setItems(names,(d,i)->{if(items[i].isDirectory())files(items[i]);else new AlertDialog.Builder(this).setTitle(items[i].getName()).setItems(new String[]{"Open / edit","Share published asset"},(x,y)->{if(y==0)edit(items[i]);else sharePublished(items[i]);}).show();}).setNeutralButton("Upload here",(d,w)->{try{uploadFolder=folder.getCanonicalPath().substring(root().getCanonicalPath().length()).replaceFirst("^/+","");pickMedia();}catch(Exception ignored){}}).setNegativeButton("Close",null).show();}
 void edit(File f){if(!f.getName().toLowerCase(java.util.Locale.ROOT).matches(".*\\.(html|htm|css|js|txt|json)$")||f.length()>1048576){new AlertDialog.Builder(this).setMessage("File: "+f.getName()+" • "+f.length()+" bytes").setPositiveButton("OK",null).show();return;}try{EditText e=new EditText(this);e.setGravity(48);e.setTypeface(android.graphics.Typeface.MONOSPACE);e.setText(new String(java.nio.file.Files.readAllBytes(f.toPath()),java.nio.charset.StandardCharsets.UTF_8));new AlertDialog.Builder(this).setTitle("Edit "+f.getName()).setView(e).setNegativeButton("Cancel",null).setPositiveButton("Publish",(d,w)->{try{File backup=new File(getFilesDir(),"revisions");backup.mkdirs();java.nio.file.Files.copy(f.toPath(),new File(backup,System.nanoTime()+"-"+f.getName()).toPath());File tmp=File.createTempFile(".edit-",".tmp",f.getParentFile());java.nio.file.Files.write(tmp.toPath(),e.getText().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));java.nio.file.Files.move(tmp.toPath(),f.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);refresh();status.setText("Published "+f.getName());}catch(Exception ex){status.setText(ex.toString());}}).show();}catch(Exception ex){status.setText(ex.toString());}}
 void upload(Intent data){if(busy)return;busy=true;File base=root();String dest=uploadFolder;java.util.ArrayList<android.net.Uri> uris=new java.util.ArrayList<>();if(data.getClipData()!=null){for(int i=0;i<data.getClipData().getItemCount();i++)uris.add(data.getClipData().getItemAt(i).getUri());}else if(data.getData()!=null)uris.add(data.getData());status.setText("Publishing selected files…");new Thread(()->{int count=0;try{for(android.net.Uri u:uris){String name=null;try(android.database.Cursor c=getContentResolver().query(u,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst())name=c.getString(0);}if(name==null||name.contains("/")||name.indexOf(92)>=0||name.startsWith(".")||!name.toLowerCase(java.util.Locale.ROOT).matches(".*\\.(jpg|jpeg|png|webp|gif|avif|pdf|txt|mp4|webm|mp3|wav)$"))continue;File dir=new File(base,dest==null?PublishQueue.folder(name):dest).getCanonicalFile();if(!dir.equals(base.getCanonicalFile())&&!dir.getPath().startsWith(base.getCanonicalPath()+File.separator))throw new IOException("Invalid folder");
 if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Cannot create gallery");
 File f=new File(dir,name);if(f.exists())f=new File(dir,System.currentTimeMillis()+"-"+name);File tmp=File.createTempFile(".upload-",".tmp",dir);try(InputStream in=getContentResolver().openInputStream(u);OutputStream out=new FileOutputStream(tmp)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}if(!tmp.renameTo(f))throw new IOException("Publish failed");count++;}final int n=count;runOnUiThread(()->{busy=false;status.setText("Published "+n+" files");refresh();});}catch(Exception ex){runOnUiThread(()->{busy=false;status.setText("Upload failed: "+ex.getMessage());});}}).start();}
 void button(LinearLayout l,String s,Runnable r){Button b=new Button(this);b.setText(s);b.setOnClickListener(v->r.run());l.addView(b);}
 protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(req==42&&res==RESULT_OK&&data!=null){importLarge(data);return;}if(req==41&&res==RESULT_OK&&data!=null){PublishQueue.accept(this,data);return;}if(req==3&&res==RESULT_OK&&data!=null){
 if(uploadFolder!=null){upload(data);return;}
 new AlertDialog.Builder(this).setTitle("Publish selected media to XXX!NK?")
  .setMessage("Images, PDFs, videos, audio, and text will be filed by type. Original files become public while hosting is online. Confirm your publication rights.")
  .setNegativeButton("Cancel",null).setPositiveButton("Publish",(dialog,button)->upload(data)).show();
 return;
 }if(req!=1||res!=RESULT_OK||data==null||busy)return;busy=true;status.setText("Importing...");new Thread(()->{File stage=new File(getFilesDir(),"site-stage-"+System.nanoTime());stage.mkdirs();try(ZipInputStream z=new ZipInputStream(getContentResolver().openInputStream(data.getData()))){ZipEntry e;long total=0;int count=0;byte[] buf=new byte[65536];while((e=z.getNextEntry())!=null){if(++count>50000)throw new IOException("Too many files");File f=new File(stage,e.getName());if(!f.getCanonicalPath().startsWith(stage.getCanonicalPath()+File.separator))throw new IOException("Unsafe ZIP path");if(e.isDirectory()){f.mkdirs();continue;}f.getParentFile().mkdirs();try(FileOutputStream o=new FileOutputStream(f)){int n;while((n=z.read(buf))!=-1){total+=n;if(total>2147483648L)throw new IOException("ZIP exceeds 2 GiB");o.write(buf,0,n);}}}File root=new File(stage,"xxxznx/public");if(!root.isDirectory())root=new File(stage,"public");if(!root.isDirectory()){if(new File(stage,"index.html").isFile()||new File(stage,"studio/index.html").isFile())root=stage;else throw new IOException("No public website root found");}getSharedPreferences("host",0).edit().putString("root",root.getCanonicalPath()).commit();runOnUiThread(()->{busy=false;stopService(new Intent(this,HostService.class));preview.postDelayed(()->startHost(),500);});}catch(Exception ex){runOnUiThread(()->{busy=false;status.setText("Import failed: "+ex.getMessage());});}}).start();}
}