package com.xxxink.bridge;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.util.Base64;
import android.util.AtomicFile;
import fi.iki.elonen.NanoHTTPD;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.json.*;

/** The owner changes releases locally. The HTTP host serves only the visible current release. */
public final class ManagedGalleries {
    private static final String PREFIX = "/collections/";
    private static final int MAX_ENTRIES = 120;
    private static final Set<String> STATES = new HashSet<>(Arrays.asList(
        "unverified","reviewed","timestamp-pending","timestamp-verified","registered"));
    private static final Set<String> TEMPLATES = new HashSet<>(Arrays.asList("grid","contact","feature"));
    private final File base;

    public ManagedGalleries(Context context) {
        base=new File(context.getFilesDir(),"private/managed-galleries");
    }

    private static String key(String value) throws IOException {
        if(value==null||!value.matches("[a-z0-9][a-z0-9-]{0,79}"))throw new IOException("Invalid gallery ID");
        return value;
    }

    private static boolean hash(String value) {return value!=null&&value.matches("[a-f0-9]{64}");}

    private static File directory(File file) throws IOException {
        if(!file.isDirectory()&&!file.mkdirs()&&!file.isDirectory())throw new IOException("Could not create gallery storage");
        return file;
    }

    private static JSONObject read(File file) throws IOException, JSONException {
        if(!file.isFile())return new JSONObject();
        if(file.length()>2_000_000)throw new IOException("Gallery record too large");
        return new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
    }

    private static void write(File file,byte[] bytes) throws IOException {
        AtomicFile atomic=new AtomicFile(file);
        FileOutputStream out=atomic.startWrite();
        try{out.write(bytes);atomic.finishWrite(out);}
        catch(IOException|RuntimeException error){atomic.failWrite(out);throw error;}
    }

    private static void write(File file,JSONObject data) throws IOException {
        write(file,data.toString().getBytes(StandardCharsets.UTF_8));
    }

    private File gallery(String id) throws IOException {return new File(base,key(id));}
    private File policyFile() {return new File(base,"suppressions.json");}

    private static String text(JSONObject data,String field,int max) {
        String value=data.optString(field,"").trim();
        return value.substring(0,Math.min(max,value.length()));
    }

    private JSONObject sanitize(JSONObject data) throws IOException, JSONException {
        JSONObject result=new JSONObject();
        String title=text(data,"title",120),template=data.optString("template");
        if(title.isEmpty()||!TEMPLATES.contains(template))throw new IOException("Choose a title and a gallery template");
        JSONArray photos=data.getJSONArray("photos");
        if(photos.length()<1||photos.length()>MAX_ENTRIES)throw new IOException("A gallery contains 1–120 images");
        JSONArray sanitized=new JSONArray();
        Set<String> seen=new HashSet<>();
        for(int i=0;i<photos.length();i++){
            JSONObject photo=photos.getJSONObject(i);
            String digest=photo.getString("hash"), status=photo.optString("status");
            if(!hash(digest)||!seen.add(digest)||!STATES.contains(status))throw new IOException("Invalid gallery image record");
            JSONArray ancestry=photo.optJSONArray("ancestry"), parents=new JSONArray();
            if(ancestry!=null){
                if(ancestry.length()>32)throw new IOException("Image lineage is too deep");
                for(int j=0;j<ancestry.length();j++){
                    String ancestor=ancestry.getString(j);
                    if(!hash(ancestor))throw new IOException("Invalid gallery lineage");
                    parents.put(ancestor);
                }
            }
            sanitized.put(new JSONObject().put("hash",digest).put("ancestry",parents)
                .put("name",text(photo,"name",180)).put("status",status)
                .put("considering",photo.optBoolean("considering"))
                .put("blocked",photo.optBoolean("blocked",true))
                .put("selected",photo.optBoolean("selected")));
        }
        return result.put("title",title).put("template",template).put("photos",sanitized);
    }

    public JSONObject admin(String action,JSONObject data) throws Exception {
        synchronized(ManagedGalleries.class){
            directory(base);
            if("suppress".equals(action)){
                JSONArray hashes=data.getJSONArray("hashes");
                if(hashes.length()>500)throw new IOException("Review up to 500 assets per change");
                JSONObject policy=read(policyFile());
                for(int i=0;i<hashes.length();i++){
                    String digest=hashes.getString(i);
                    if(hash(digest))policy.put(digest,UUID.randomUUID().toString());
                }
                write(policyFile(),policy);return new JSONObject();
            }
            if("list".equals(action)){
                JSONArray found=new JSONArray();
                File[] dirs=base.listFiles(File::isDirectory);
                if(dirs!=null)for(File dir:dirs){
                    JSONObject state=read(new File(dir,"releases.json"));
                    JSONObject draft=read(new File(dir,"draft.json"));
                    JSONObject live=state.optJSONObject("live");
                    if(draft.length()>0||live!=null)found.put(new JSONObject().put("id",dir.getName())
                        .put("title",draft.optString("title",live==null?"Gallery":live.optString("title")))
                        .put("live",live!=null));
                }
                return new JSONObject().put("galleries",found);
            }
            String id=key(data.getString("id"));
            File dir=gallery(id);
            File draftFile=new File(dir,"draft.json"),releaseFile=new File(dir,"releases.json");
            JSONObject state=read(releaseFile), draft=read(draftFile);
            switch(action){
                case "read": {
                    JSONObject checkpoint=state.optJSONObject("previous");
                    if(checkpoint!=null){
                        JSONArray seen=new JSONArray(),photos=checkpoint.getJSONArray("photos");
                        JSONObject policy=read(policyFile());
                        for(int i=0;i<photos.length();i++){
                            JSONObject photo=photos.getJSONObject(i);
                            if(visible(photo,policy))seen.put(photo);
                        }
                        state.put("checkpoint",new JSONObject().put("title",checkpoint.getString("title"))
                            .put("template",checkpoint.getString("template")).put("photos",seen));
                    }
                    return state.put("draft",draft);
                }
                case "save": {
                    JSONObject next=sanitize(data.getJSONObject("draft"));
                    String from=text(data,"source",100);
                    if(!from.isEmpty())next.put("source",from);
                    JSONObject policy=read(policyFile());
                    JSONArray photos=next.getJSONArray("photos");
                    for(int i=0;i<photos.length();i++){
                        JSONObject photo=photos.getJSONObject(i);
                        photo.put("epochs",epochs(photo,policy));
                    }
                    next.put("expected",draft.length()==0?state.optString("revision"):draft.optString("expected"));
                    next.put("version",UUID.randomUUID().toString());
                    write(new File(directory(dir),"draft.json"),next);
                    return state.put("draft",next);
                }
                case "photo": {
                    String digest=data.getString("hash");
                    String version=data.getString("version");
                    if(!version.equals(draft.optString("version"))||find(draft,digest)==null)
                        throw new IOException("Save the gallery draft before adding its proofs");
                    String encoded=data.getString("jpeg");
                    if(encoded.length()>450_000)throw new IOException("Proof is too large");
                    byte[] jpg=Base64.decode(encoded,Base64.DEFAULT);
                    BitmapFactory.Options bounds=new BitmapFactory.Options();
                    bounds.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(jpg,0,jpg.length,bounds);
                    if(!"image/jpeg".equals(bounds.outMimeType)||bounds.outWidth<=0||bounds.outHeight<=0||
                        (long)bounds.outWidth*bounds.outHeight>1_500_000)throw new IOException("Use a bounded JPEG proof");
                    File proof=proof(dir,digest);
                    if(!proof.isFile())write(proof,jpg);
                    return new JSONObject();
                }
                case "publish": {
                    if(draft.length()==0||!draft.optString("version").equals(data.optString("version")))
                        throw new IOException("Review the current saved draft first");
                    if(!state.optString("revision").equals(draft.optString("expected")))
                        throw new IOException("Live gallery changed. Rebase the draft and review it again.");
                    JSONArray photos=draft.getJSONArray("photos");
                    JSONObject policy=read(policyFile());
                    for(int i=0;i<photos.length();i++){
                        JSONObject photo=photos.getJSONObject(i);
                        if(photo.optBoolean("selected")&&!photo.optBoolean("blocked")){
                            if(!proof(dir,photo.getString("hash")).isFile())throw new IOException("Add each visible watermarked proof before publishing");
                            if(!visible(photo,policy))throw new IOException("Image eligibility changed since the draft was saved. Preview again.");
                            photo.put("token",UUID.randomUUID().toString());
                        }
                    }
                    swap(state,draft);
                    write(releaseFile,state);
                    draft.put("expected",state.getString("revision"));
                    write(draftFile,draft);
                    return state.put("draft",draft);
                }
                case "revert":
                    if(!state.has("previous")||!state.optString("revision").equals(data.optString("revision")))
                        throw new IOException("Reload the gallery before reverting");
                    swap(state,state.opt("previous"));
                    write(releaseFile,state);
                    return state.put("draft",draft);
                case "rebase":
                    if(draft.length()==0)throw new IOException("Save a draft first");
                    draft.put("expected",state.optString("revision")).put("version",UUID.randomUUID().toString());
                    write(draftFile,draft);return state.put("draft",draft);
                default: throw new IOException("Unknown gallery action");
            }
        }
    }

    private static void swap(JSONObject state,Object next) throws JSONException {
        state.put("previous",state.opt("live")==null?JSONObject.NULL:state.opt("live"));
        state.put("live",next);
        state.put("revision",UUID.randomUUID().toString());
    }

    private static JSONObject epochs(JSONObject photo,JSONObject policy) throws JSONException {
        JSONObject result=new JSONObject();
        String digest=photo.getString("hash");
        result.put(digest,policy.optString(digest));
        JSONArray lineage=photo.getJSONArray("ancestry");
        for(int i=0;i<lineage.length();i++){
            String ancestor=lineage.getString(i);
            result.put(ancestor,policy.optString(ancestor));
        }
        return result;
    }

    private static boolean visible(JSONObject photo,JSONObject policy) throws JSONException {
        if(photo==null||!photo.optBoolean("selected")||photo.optBoolean("blocked",true))return false;
        JSONObject captured=photo.optJSONObject("epochs"), current=epochs(photo,policy);
        if(captured==null)return false;
        Iterator<String> each=current.keys();
        while(each.hasNext()){
            String key=each.next();
            if(!current.getString(key).equals(captured.optString(key,"!")))return false;
        }
        return true;
    }

    private static File proof(File dir,String digest) throws IOException {
        if(!hash(digest))throw new IOException("Invalid proof ID");
        return new File(dir,digest+".jpg");
    }

    private static JSONObject find(JSONObject view,String digest) throws JSONException {
        JSONArray photos=view.optJSONArray("photos");
        if(photos!=null)for(int i=0;i<photos.length();i++){
            JSONObject photo=photos.getJSONObject(i);
            if(digest.equals(photo.optString("hash")))return photo;
        }
        return null;
    }

    public static boolean handles(String path){return "/collections".equals(path)||path.startsWith(PREFIX);}

    public NanoHTTPD.Response serve(String path) {
        synchronized(ManagedGalleries.class){
            try{
                if(path.equals("/collections")||path.equals(PREFIX))return index();
                String[] parts=path.substring(PREFIX.length()).split("/",-1);
                if(parts.length>2)return missing();
                File dir=gallery(parts[0]);
                JSONObject live=read(new File(dir,"releases.json")).optJSONObject("live");
                if(live==null)return missing();
                JSONObject policy=read(policyFile());
                if(parts.length==1||parts[1].isEmpty()){
                    StringBuilder cards=new StringBuilder();
                    JSONArray photos=live.getJSONArray("photos");
                    for(int i=0;i<photos.length();i++){
                        JSONObject photo=photos.getJSONObject(i);
                        if(!visible(photo,policy))continue;
                        String name=escape(photo.optString("name"));
                        cards.append("<figure><img loading=lazy alt=\"").append(name).append("\" src=\"")
                          .append(PREFIX).append(parts[0]).append('/').append(photo.getString("token"))
                          .append(".jpg\"><figcaption>").append(name).append("</figcaption></figure>");
                    }
                    return page(live.getString("title"),"<section class=\""+live.getString("template")+"\">"+cards+"</section>");
                }
                String file=parts[1];
                if(!file.endsWith(".jpg"))return missing();
                String token=file.substring(0,file.length()-4);
                if(!token.matches("[a-f0-9-]{36}"))return missing();
                JSONArray photos=live.getJSONArray("photos");
                for(int i=0;i<photos.length();i++){
                    JSONObject photo=photos.getJSONObject(i);
                    if(!token.equals(photo.optString("token"))||!visible(photo,policy))continue;
                    File proof=proof(dir,photo.getString("hash"));
                    if(proof.isFile())return secure(NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK,
                        "image/jpeg",new FileInputStream(proof),proof.length()));
                }
                return missing();
            }catch(Exception unavailable){return missing();}
        }
    }

    private NanoHTTPD.Response index() throws Exception {
        StringBuilder list=new StringBuilder("<ul>");
        File[] dirs=base.listFiles(File::isDirectory);
        if(dirs!=null)for(File dir:dirs){
            JSONObject live=read(new File(dir,"releases.json")).optJSONObject("live");
            if(live!=null)list.append("<li><a href=\"").append(PREFIX).append(key(dir.getName())).append("/\">")
                .append(escape(live.getString("title"))).append("</a></li>");
        }
        return page("Curated collections",list.append("</ul>").toString());
    }

    private static String escape(String text){
        return text.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");
    }

    private static NanoHTTPD.Response page(String title,String body){
        return secure(NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK,"text/html; charset=utf-8",
            "<!doctype html><html lang=en><meta charset=utf-8><meta name=viewport content=\"width=device-width,initial-scale=1\">"
            +"<title>"+escape(title)+"</title><style>body{background:#141118;color:#f5eff5;font:16px system-ui;margin:auto;max-width:84rem;padding:1rem}a{color:#dfeb90}section{display:grid;gap:1rem;grid-template-columns:repeat(auto-fill,minmax(min(100%,16rem),1fr))}.contact{grid-template-columns:repeat(auto-fill,minmax(min(100%,10rem),1fr))}.feature{grid-template-columns:1fr}.feature img{max-height:75vh}figure{margin:0}img{display:block;width:100%;object-fit:contain}figcaption{padding:.35rem 0}</style>"
            +"<nav><a href=\"/?page=gallery\">XXX!NK Gallery</a> · <a href=/collections/>Collections</a></nav><main><h1>"+escape(title)+"</h1>"+body+"</main>"));
    }

    private static NanoHTTPD.Response secure(NanoHTTPD.Response res){
        res.addHeader("Cache-Control","private, no-store");
        res.addHeader("X-Content-Type-Options","nosniff");
        res.addHeader("Content-Security-Policy","default-src 'none'; img-src 'self'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
        return res;
    }

    private static NanoHTTPD.Response missing(){
        return secure(NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND,"text/plain","Not found"));
    }
}
