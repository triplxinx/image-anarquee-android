package com.xxxink.bridge;
import android.app.*;
import android.widget.*;
import android.webkit.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import org.json.*;
final class VisualEditor {
 static void open(HostActivity a){
 File root=a.root();if(root==null){a.status.setText("Import website first");return;}
 File target=new File(root,"index.html");if(!target.isFile()){new AlertDialog.Builder(a).setMessage("Visual editing requires a static homepage (index.html). The native PHP-compatible homepage is generated dynamically; use the widget controls for it.").setPositiveButton("OK",null).show();return;}
 final File file=target;
 try{if(file.length()>4194304)throw new IOException("Homepage exceeds editor limit");
 String source=new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);
 WebView w=new WebView(a);w.getSettings().setJavaScriptEnabled(true);w.getSettings().setAllowFileAccess(false);w.getSettings().setAllowContentAccess(false);
 w.setWebViewClient(new WebViewClient(){public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));}});
 LinearLayout l=new LinearLayout(a);l.setOrientation(1);TextView tip=new TextView(a);tip.setText("Tap text to edit. Drag a section using its handle, or use the arrow buttons. Changes stay in this draft until Publish.");l.addView(tip);
 l.addView(w,new LinearLayout.LayoutParams(-1,0,1));
 String script=new String(HostService.readStream(a.getAssets().open("visual-editor.js")),StandardCharsets.UTF_8);
 w.setWebViewClient(new WebViewClient(){public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){String u=r.getUrl().toString();if(u.startsWith("http://127.0.0.1:8087/")&&r.getMethod().equals("GET")){try{java.net.URLConnection c=new java.net.URL(u).openConnection();c.setConnectTimeout(1500);c.setReadTimeout(3000);String m=c.getContentType();if(m!=null&&(m.startsWith("image/")||m.startsWith("text/css")||m.startsWith("font/")))return new WebResourceResponse(m.split(";")[0],"UTF-8",c.getInputStream());}catch(Exception ignored){}}return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));}public void onPageFinished(WebView v,String u){v.evaluateJavascript(script,null);}});
 // Disable page scripts and interactive embeds in the editing copy; original source remains unchanged on disk.
 String draft=source.replaceAll("(?is)<script\\b[^>]*>.*?</script\\s*>","").replaceAll("(?is)<iframe\\b[^>]*>.*?</iframe\\s*>","").replaceAll("(?i)\\s+on[a-z]+\\s*=\\s*(?:\"[^\"]*\"|'[^']*'|[^\\s>]+)","");
 w.loadDataWithBaseURL("http://127.0.0.1:8087/",draft,"text/html","UTF-8",null);
 AlertDialog d=new AlertDialog.Builder(a).setTitle("Visual layout editor").setView(l).setNegativeButton("Discard",null).setPositiveButton("Save draft",null).create();d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->w.evaluateJavascript("JSON.stringify(window.pocketChanges ? window.pocketChanges() : null)",result->{try{Object decoded=new JSONTokener(result).nextValue();if(!(decoded instanceof String))throw new IOException("Editor not ready");JSONObject changes=new JSONObject((String)decoded);File dir=new File(a.getFilesDir(),"visual-drafts");dir.mkdirs();File out=new File(dir,"homepage-layout.json");Files.write(out.toPath(),changes.toString().getBytes(StandardCharsets.UTF_8));a.status.setText("Layout draft saved; original page preserved.");d.dismiss();}catch(Exception e){a.status.setText("Save failed: "+e.getMessage());}})));d.setOnDismissListener(x->w.destroy());d.show();
 }catch(Exception e){a.status.setText("Editor unavailable: "+e.getMessage());}
 }
}
