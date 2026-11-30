package com.xxxink.foundry;

import android.content.Context;
import android.net.Uri;
import android.webkit.*;
import java.io.*;
import java.util.*;

final class FoundryPreview extends WebView {
    private final String origin="draft-"+UUID.randomUUID()+".invalid";
    private final DraftStore store;
    private final String script;
    private volatile Snapshot active;
    private static final class Snapshot {
        final DraftStore.Revision revision;
        final String file,marker,preview,nonce;
        Snapshot(DraftStore.Revision revision,String file,String marker,String preview){
            this.revision=revision;this.file=file;this.marker=marker;this.preview=preview;
            nonce=UUID.randomUUID().toString();
        }
    }
    FoundryPreview(Context context,DraftStore store)throws IOException{
        super(context);
        this.store=store;
        try(InputStream in=context.getAssets().open("foundry/xray.js")){
            script=new String(DraftStore.read(in,32768),java.nio.charset.StandardCharsets.UTF_8);
        }
        WebSettings settings=getSettings();
        settings.setJavaScriptEnabled(true);settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);
        settings.setDomStorageEnabled(false);settings.setGeolocationEnabled(false);settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);settings.setUseWideViewPort(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(this,false);
        setWebChromeClient(new WebChromeClient(){
            @Override public void onPermissionRequest(PermissionRequest request){request.deny();}
            @Override public boolean onShowFileChooser(WebView w,ValueCallback<Uri[]> result,FileChooserParams params){result.onReceiveValue(null);return true;}
        });
        setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                return answer(request);
            }
            @Override public void onPageFinished(WebView view,String url){
                Snapshot snapshot=active;
                if(snapshot!=null&&url.equals(address(snapshot)))
                    evaluateJavascript(script.replace("__FOUNDARY_MARKER__",org.json.JSONObject.quote(snapshot.marker)),null);
            }
        });
    }
    private String address(Snapshot snapshot){return "https://"+origin+"/"+Uri.encode(snapshot.file,"/")+"?view="+snapshot.nonce;}
    void show(DraftStore.Revision revision,String file,String source)throws IOException{
        String marker="data-fd-"+UUID.randomUUID().toString().substring(0,12);
        String html=new SiteMarkup(source).preview(marker);
        Snapshot snapshot=new Snapshot(revision,file,marker,html);
        active=snapshot;loadUrl(address(snapshot));
    }
    private WebResourceResponse answer(WebResourceRequest request){
        Snapshot snapshot=active;
        Uri url=request.getUrl();
        if(snapshot==null||!"https".equals(url.getScheme())||!origin.equals(url.getHost())||url.getPort()!=-1
            ||url.getUserInfo()!=null||!"GET".equals(request.getMethod()))return blocked();
        try{
            String path=url.getPath();
            if(path==null||!path.startsWith("/"))return blocked();
            String name=path.substring(1);
            if(request.isForMainFrame()){
                if(!url.toString().equals(address(snapshot)))return blocked();
                Map<String,String> headers=Collections.singletonMap("Content-Security-Policy",
                    "default-src 'none'; style-src 'self' 'unsafe-inline'; img-src 'self' data:;"+
                    "font-src 'self'; media-src 'self'; base-uri 'none'; form-action 'none'; frame-src 'none';"+
                    "script-src 'none'; connect-src 'none'; object-src 'none'; worker-src 'none'");
                return new WebResourceResponse("text/html","UTF-8",200,"OK",headers,
                    new ByteArrayInputStream(DraftStore.bytes(snapshot.preview)));
            }
            String mime=DraftStore.mime(name);
            if(mime==null||!(mime.equals("text/css")||mime.startsWith("image/")||mime.startsWith("font/")
                ||mime.startsWith("audio/")||mime.startsWith("video/")))return blocked();
            File file=store.file(snapshot.revision,name);
            if(file==null)return blocked();
            return new WebResourceResponse(mime,mime.equals("text/css")?"UTF-8":null,new FileInputStream(file));
        }catch(IOException|RuntimeException error){return blocked();}
    }
    private WebResourceResponse blocked(){
        return new WebResourceResponse("text/plain","UTF-8",404,"Blocked",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
    }
}
