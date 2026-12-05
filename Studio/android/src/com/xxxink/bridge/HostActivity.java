package com.xxxink.bridge;

import studio.ellis.archivedesk.SafeWindow;
import android.app.*;
import android.content.*;
import android.os.*;
import android.widget.*;
import java.io.*;
import java.util.zip.*;

public class HostActivity extends Activity {
 public static final String SETUP_ONLY = "com.xxxink.bridge.SETUP_ONLY";
 boolean setupOnly(){return getIntent().getBooleanExtra(SETUP_ONLY,false);}
 public static final String REVIEW_PUBLICATION_QUEUE = "com.xxxink.bridge.REVIEW_PUBLICATION_QUEUE";
 public static final String PICK_FOR_PUBLICATION = "com.xxxink.bridge.PICK_FOR_PUBLICATION";
 private static final int TERMUX_PERMISSION_REQUEST = 77;
 private String pendingTunnelCommand;
 TextView status; android.webkit.WebView preview; String uploadFolder="galleries"; boolean busy=false;
 public void onCreate(Bundle b){super.onCreate(b);if(b!=null){
 uploadFolder=b.getString("upload_folder");
 pendingTunnelCommand=b.getString("pending_tunnel_command");
 } LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(24,24,24,24);SafeWindow.setContent(this, l);
 l.setBackgroundColor(0xff111115); status=new TextView(this);status.setTextColor(0xffeeeeee);status.setText("XXX!NK Pocket Host\nUse the built-in site or import a Webspace ZIP. Local origin: http://127.0.0.1:8087. Public HTTPS requires a separate tunnel.");l.addView(status);
 preview=new android.webkit.WebView(this);preview.setWebViewClient(new android.webkit.WebViewClient(){public boolean shouldOverrideUrlLoading(android.webkit.WebView v,android.webkit.WebResourceRequest q){android.net.Uri u=q.getUrl();return !"http".equals(u.getScheme())||!"127.0.0.1".equals(u.getHost())||u.getPort()!=8087;}});preview.getSettings().setJavaScriptEnabled(true);preview.getSettings().setDomStorageEnabled(true);preview.getSettings().setAllowFileAccess(false);preview.getSettings().setAllowContentAccess(false);l.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
 LinearLayout bar=new LinearLayout(this);android.widget.HorizontalScrollView nav=new android.widget.HorizontalScrollView(this);nav.addView(bar);l.addView(nav);button(bar,"Website",()->refresh());button(bar,"Visual edit",()->VisualEditor.open(this));button(bar,"Digital Foundry",()->startActivity(new Intent(this,FoundryActivity.class)));button(bar,"Files",()->files(root()));button(bar,"Galleries",()->chooseGallery());button(bar,"Large files",()->largeFiles());button(bar,"Widgets",()->WidgetRegistry.show(this));button(bar,"Link folder",()->PublishQueue.choose(this));button(bar,"Queue folder",()->PublishQueue.stage(this));button(bar,"Publish queue",()->PublishQueue.publish(this));button(bar,"Print",()->printPage());button(bar,"Mini preview",()->miniPreview());
 LinearLayout tools=new LinearLayout(this);android.widget.HorizontalScrollView controls=new android.widget.HorizontalScrollView(this);controls.addView(tools);l.addView(controls);
 button(tools,"Import Webspace ZIP",()->{if(setupOnly()&&HostService.running){status.setText("Stop local hosting before replacing its website files.");return;}Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,1);});
 button(tools,"Start",()->startHosting());button(tools,"777 Hosting",()->hostingPanel());button(tools,"Connect 777",()->openConnectionSetup());button(tools,"Terminal",()->startActivity(new Intent(this,TerminalActivity.class)));
 button(tools,"Stop",()->stopHosting(false));
 
 button(tools,"?",()->new AlertDialog.Builder(this).setMessage("Only imported public website files are served. PHP is not executed. Keep the phone online. A separate authenticated tunnel must connect your domain to 127.0.0.1:8087.").setPositiveButton("OK",null).show());
 if(root()==null)initializeDefaultSite();
 if(!handleHostControl(getIntent())&&root()!=null&&!setupOnly()&&b==null)startHost();
 else if(root()!=null){if(HostService.running)refresh();else status.setText("Local website files ready. Use Start to preview them.");}
 if(b==null){
  handleShare(getIntent());
  if(getIntent().getBooleanExtra(REVIEW_PUBLICATION_QUEUE,false))PublishQueue.publish(this);
  if(getIntent().getBooleanExtra(PICK_FOR_PUBLICATION,false)){
   getIntent().removeExtra(PICK_FOR_PUBLICATION);
   uploadFolder=null;
   pickMedia();
  }
 }
 if(!setupOnly()&&Build.VERSION.SDK_INT>=33)requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},2);
 }
 @Override protected void onSaveInstanceState(Bundle out){
  out.putString("upload_folder",uploadFolder);
  out.putString("pending_tunnel_command",pendingTunnelCommand);
  super.onSaveInstanceState(out);
 }
 void handleShare(Intent incoming){if(incoming==null||(!Intent.ACTION_SEND.equals(incoming.getAction())&&!Intent.ACTION_SEND_MULTIPLE.equals(incoming.getAction())))return;if(root()==null){status.setText("Import your Webspace ZIP first, then share again.");return;}if(busy){status.setText("Another import is active. Please share again when finished.");return;}java.util.ArrayList<android.net.Uri> list=new java.util.ArrayList<>();if(Intent.ACTION_SEND_MULTIPLE.equals(incoming.getAction())){java.util.ArrayList<android.net.Uri> items=incoming.getParcelableArrayListExtra(Intent.EXTRA_STREAM);if(items!=null)list.addAll(items);}else{android.net.Uri u=incoming.getParcelableExtra(Intent.EXTRA_STREAM);if(u!=null)list.add(u);}if(list.isEmpty()&&incoming.getClipData()!=null)for(int i=0;i<incoming.getClipData().getItemCount();i++){android.net.Uri u=incoming.getClipData().getItemAt(i).getUri();if(u!=null)list.add(u);}list.removeIf(u->u==null||!"content".equals(u.getScheme()));if(list.isEmpty()){status.setText("No supported shared files.");return;}Intent data=new Intent();android.content.ClipData clip=android.content.ClipData.newRawUri("Shared media",list.get(0));for(int i=1;i<list.size();i++)clip.addItem(new android.content.ClipData.Item(list.get(i)));data.setClipData(clip);String[] dirs={"galleries","images","videos","documents","writings","audio"};new AlertDialog.Builder(this).setTitle("Choose public gallery for "+list.size()+" shared files").setItems(dirs,(d,i)->{uploadFolder=dirs[i];new AlertDialog.Builder(this).setTitle("Publish shared files?").setMessage("These files will be publicly accessible when your website is online. Confirm you have permission to publish them.").setNegativeButton("Cancel",null).setPositiveButton("Publish",(x,y)->upload(data)).show();}).setNegativeButton("Cancel",null).show();}
 @Override protected void onNewIntent(Intent i){
  super.onNewIntent(i);
  setIntent(i);
  if(!handleHostControl(i))handleShare(i);
 }

 private boolean handleHostControl(Intent intent){
  if(!(this instanceof HostControlActivity))return false;
  String action=intent.getAction();
  if(HostControlActivity.CONTROLS.equals(action)){
   intent.setAction(null);
   hostingPanel();
   return true;
  }
  if(HostControlActivity.STOP.equals(action)||HostControlActivity.PAUSE.equals(action)){
   intent.setAction(null);
   if(HostControlActivity.STOP.equals(action))stopHosting(false);else pausePublic();
   return true;
  }
  if(!intent.getBooleanExtra("widget_toggle",false))return false;
  intent.removeExtra("widget_toggle");
  if(HostService.running)stopHosting(false);else startHosting();
  return true;
 }

 private android.content.SharedPreferences hostingSettings(){return getSharedPreferences("host",0);}

 private void pausePublic(){
  hostingSettings().edit().putBoolean("public_paused",true).apply();
  requestTunnel(TermuxBridge.STOP);
 }

 private void startPublic(boolean restart){
  if(!startHost(restart))return;
  hostingSettings().edit().putBoolean("public_paused",false).apply();
  requestTunnel(restart?TermuxBridge.RESTART:TermuxBridge.START);
 }
 private boolean startTunnelWithWebsite(){
  return getSharedPreferences("host",0).getBoolean("start_with_tunnel",false);
 }

 private void startHosting(){
  if(startHost()&&startTunnelWithWebsite()&&!hostingSettings().getBoolean("public_paused",false))requestTunnel(TermuxBridge.START);
 }

 private void stopHosting(boolean forceTunnel){
  stopService(new Intent(this,HostService.class));
  status.setText("Stopping local website");
  if(forceTunnel||startTunnelWithWebsite()||getSharedPreferences("host",0).getBoolean("tunnel_requested",false))requestTunnel(TermuxBridge.STOP);
 }

 private void requestTunnel(String command){
  pendingTunnelCommand=command;
  if(!TermuxBridge.permitted(this))return;
  pendingTunnelCommand=null;
  if(!TermuxBridge.CHECK.equals(command)){
   getSharedPreferences("host",0).edit().putBoolean("tunnel_requested",!TermuxBridge.STOP.equals(command)).apply();
  }
  TermuxBridge.run(this,command);
  status.setText((TermuxBridge.START.equals(command)||TermuxBridge.RESTART.equals(command))
      ?"Tunnel start requested. Check the public site or open Terminal for the result."
      :"Termux request sent. Open Terminal for the result.");
 }

 @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
  super.onRequestPermissionsResult(request,permissions,results);
  if(request!=TERMUX_PERMISSION_REQUEST||pendingTunnelCommand==null)return;
  String command=pendingTunnelCommand;
  pendingTunnelCommand=null;
  if(results.length>0&&results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)requestTunnel(command);
  else status.setText("Termux command permission was not granted. Local hosting is separate.");
 }

 private void openConnectionSetup(){startActivity(new Intent(this,HostingSetupActivity.class));}

 void hostingPanel(){
  String paired=startTunnelWithWebsite()?"Turn off tunnel with website":"Start tunnel with website";
  boolean launch=hostingSettings().getBoolean("start_on_launch",false);
  String[] options={"Start / resume website and tunnel","Restart website and tunnel","Pause public access",
      "Stop website and tunnel",paired,launch?"Turn off start when app opens":"Start when app opens",
      "Check Termux dependencies","Open Termux console","Open public website","Manage private file shares","Set up and check connection"};
  new AlertDialog.Builder(this).setTitle("777 Hosting controls").setItems(options,(dialog,choice)->{
   switch(choice){
    case 0: startPublic(false);break;
    case 1: startPublic(true);break;
    case 2: pausePublic();break;
    case 3: stopHosting(true);break;
    case 4:
     if(startTunnelWithWebsite())setTunnelPreference(false);
     else new AlertDialog.Builder(this).setTitle("Start tunnel with website?")
      .setMessage("The website controls, home-screen widget and Quick Settings tile can control the dedicated Termux tunnel. Configure its token and public route first. The local site listens on 127.0.0.1:8087.")
      .setNegativeButton("Cancel",null).setPositiveButton("Enable",(d,w)->setTunnelPreference(true)).show();
     break;
    case 5:
     hostingSettings().edit().putBoolean("start_on_launch",!launch).apply();
     status.setText(launch?"Automatic startup disabled":"Automatic startup enabled for the next fresh app launch");
     break;
    case 6: requestTunnel(TermuxBridge.CHECK);break;
    case 7: startActivity(new Intent(this,TerminalActivity.class));break;
    case 8: startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://777.xxxink.xyz")));break;
    case 9: startActivity(new Intent(this,SecretShareActivity.class));break;
    case 10: openConnectionSetup();break;
   }
  }).show();
 }

 private void setTunnelPreference(boolean enabled){
  getSharedPreferences("host",0).edit().putBoolean("start_with_tunnel",enabled).apply();
  status.setText(enabled?"Website controls will also request the Termux tunnel":"Website controls will only control the local server");
 }
 void largeFiles(){if(root()==null){status.setText("Import website first");return;}boolean enabled=getSharedPreferences("host",0).getBoolean("public_large_files",false);new AlertDialog.Builder(this).setTitle("Large-file library").setItems(new String[]{"Import public file","Open file library",enabled?"Disable file delivery":"Enable file delivery"},(d,i)->{if(i==0){Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT);pick.setType("*/*");pick.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(pick,42);}else if(i==1)preview.loadUrl("http://127.0.0.1:8087/files/");else if(enabled)getSharedPreferences("host",0).edit().putBoolean("public_large_files",false).apply();else new AlertDialog.Builder(this).setTitle("Enable public downloads?").setMessage("Files are public when your tunnel runs. Verify delivery provider terms and bandwidth before enabling. Do not publish confidential files.").setNegativeButton("Cancel",null).setPositiveButton("Enable",(x,y)->getSharedPreferences("host",0).edit().putBoolean("public_large_files",true).apply()).show();}).show();}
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
 void refresh(){preview.loadUrl("http://127.0.0.1:8087/");}
 boolean startHost(){return startHost(false);}
 boolean startHost(boolean restart){
  if(busy){status.setText("Wait for the current website operation to finish.");return false;}
  if(root()==null){status.setText("Import your public Webspace ZIP first.");return false;}
  Intent service = new Intent(this,HostService.class);
  if(restart)service.setAction(HostService.RESTART);
  startForegroundService(service);
  status.setText("Local hosting requested. Verify public access separately.");
  preview.postDelayed(()->refresh(),900);
  return true;
 }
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
 }if(req!=1||res!=RESULT_OK||data==null||busy)return;busy=true;status.setText("Importing...");new Thread(()->{File stage=new File(getFilesDir(),"site-stage-"+System.nanoTime());stage.mkdirs();try(ZipInputStream z=new ZipInputStream(getContentResolver().openInputStream(data.getData()))){ZipEntry e;long total=0;int count=0;byte[] buf=new byte[65536];while((e=z.getNextEntry())!=null){if(++count>50000)throw new IOException("Too many files");File f=new File(stage,e.getName());if(!f.getCanonicalPath().startsWith(stage.getCanonicalPath()+File.separator))throw new IOException("Unsafe ZIP path");if(e.isDirectory()){f.mkdirs();continue;}f.getParentFile().mkdirs();try(FileOutputStream o=new FileOutputStream(f)){int n;while((n=z.read(buf))!=-1){total+=n;if(total>2147483648L)throw new IOException("ZIP exceeds 2 GiB");o.write(buf,0,n);}}}File root=new File(stage,"xxxznx/public");if(!root.isDirectory())root=new File(stage,"public");if(!root.isDirectory()){if(new File(stage,"index.html").isFile()||new File(stage,"studio/index.html").isFile())root=stage;else throw new IOException("No public website root found");}getSharedPreferences("host",0).edit().putString("root",root.getCanonicalPath()).commit();runOnUiThread(()->{busy=false;if(setupOnly()){status.setText("Website imported. Use Start to preview it locally.");}else{stopService(new Intent(this,HostService.class));preview.postDelayed(()->startHost(),500);}});}catch(Exception ex){runOnUiThread(()->{busy=false;status.setText("Import failed: "+ex.getMessage());});}}).start();}
}