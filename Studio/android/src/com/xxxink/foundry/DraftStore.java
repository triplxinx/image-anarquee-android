package com.xxxink.foundry;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Content-addressed revisions, isolated branches and one atomic release pointer. */
public final class DraftStore {
    public static final int MAX_TEXT=2*1024*1024, MAX_FILE=24*1024*1024, MAX_FILES=800;
    public static final long MAX_SITE=96L*1024*1024;
    private static final String HEX="[a-f0-9]{64}";
    private static final Set<String> PRIVATE=new HashSet<>(Arrays.asList("admin","api","studio","private","draft","drafts","config","secrets","credentials","revisions","node_modules","vendor"));
    private static final Object LOCK=new Object();
    private final Path root;
    public DraftStore(File root) throws IOException {
        this.root=root.toPath();
        for(String path:Arrays.asList("objects","revisions","branches","receipts","jobs"))Files.createDirectories(this.root.resolve(path));
    }
    public static final class Revision {
        public final String id,parent;
        public final SortedMap<String,String> files;
        Revision(String id,String parent,Map<String,String> files){
            this.id=id;this.parent=parent;this.files=Collections.unmodifiableSortedMap(new TreeMap<>(files));
        }
    }
    public static String path(String input)throws IOException{
        if(input==null||input.isEmpty()||input.length()>240||input.startsWith("/")||input.endsWith("/"))throw new IOException("Invalid site path");
        for(String part:input.split("/",-1)){
            String lower=part.toLowerCase(Locale.ROOT);
            String stem=lower.replaceFirst("\\.[^.]+$","");
            if(!part.matches("[A-Za-z0-9_][A-Za-z0-9_. -]{0,79}")||PRIVATE.contains(lower)||PRIVATE.contains(stem)
                ||lower.matches(".*(?:token|password|credential|secret|keystore|\\.bak).*")||part.endsWith(" ")||part.endsWith("."))
                throw new IOException("Private or invalid path: "+input);
        }
        if(mime(input)==null)throw new IOException("File type is not in the static website allowlist: "+input);
        return input;
    }
    static boolean isHtml(String name){return name.matches("(?i).*\\.html?$");}
    public static String mime(String name){
        if(name.equals("_pocket/assets.json")||name.equals("_pocket/widgets.json"))return "application/json";
        String suffix=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        switch(suffix){
            case "html":case "htm":return "text/html";
            case "css":return "text/css";
            case "js":case "mjs":return "application/javascript";
            case "txt":return "text/plain";
            case "jpg":case "jpeg":return "image/jpeg";
            case "png":return "image/png";
            case "gif":return "image/gif";
            case "webp":return "image/webp";
            case "avif":return "image/avif";
            case "ico":return "image/x-icon";
            case "mp4":return "video/mp4";
            case "webm":return "video/webm";
            case "mp3":return "audio/mpeg";
            case "wav":return "audio/wav";
            case "woff":return "font/woff";
            case "woff2":return "font/woff2";
            default:return null;
        }
    }
    public static boolean text(String name){
        String mime=mime(name);
        return mime!=null&&(mime.startsWith("text/")||mime.equals("application/javascript")||mime.equals("application/json"));
    }
    static String hash(byte[] content){
        try{
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(content);
            StringBuilder hex=new StringBuilder(64);
            for(byte n:digest)hex.append(Character.forDigit(n>>>4&15,16)).append(Character.forDigit(n&15,16));
            return hex.toString();
        }catch(java.security.NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    static byte[] read(InputStream stream,int cap)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] chunk=new byte[32768];
        for(int n;(n=stream.read(chunk))!=-1;){
            if(out.size()+n>cap)throw new IOException("File exceeds "+cap+" bytes");
            out.write(chunk,0,n);
        }
        return out.toByteArray();
    }
    static void atomic(Path target,byte[] bytes)throws IOException{
        Path temp=Files.createTempFile(target.getParent(),".writing-","");
        try{
            try(FileOutputStream stream=new FileOutputStream(temp.toFile())){
                stream.write(bytes);stream.getFD().sync();
            }
            Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            // Android filesystems differ on opening directory descriptors. The pointer rename remains atomic.
            try(FileChannel directory=FileChannel.open(target.getParent(),StandardOpenOption.READ)){directory.force(true);}
            catch(IOException|UnsupportedOperationException ignored){}
        }finally{Files.deleteIfExists(temp);}
    }
    static byte[] bytes(String text){return text.getBytes(StandardCharsets.UTF_8);}
    private Path branch(String name)throws IOException{
        if(name==null||!name.matches("[a-z][a-z0-9-]{0,31}"))throw new IOException("Use a lowercase branch name");
        return root.resolve("branches").resolve(name);
    }
    private Path object(String hash)throws IOException{
        if(hash==null||!hash.matches(HEX))throw new IOException("Invalid storage object");
        return root.resolve("objects").resolve(hash);
    }
    private void put(Map<String,String> list,String name,byte[] value)throws IOException{
        path(name);
        int limit=text(name)?MAX_TEXT:MAX_FILE;
        if(value.length==0||value.length>limit)throw new IOException("Invalid size for "+name);
        String id=hash(value);
        Path file=object(id);
        if(!Files.exists(file)){
            if(root.toFile().getUsableSpace()<value.length+64L*1024*1024)throw new IOException("Keep 64 MiB free for draft storage");
            atomic(file,value);
        }
        list.put(name,id);
    }
    private Revision saveRevision(String parent,Map<String,String> files)throws IOException{
        if(files.size()>MAX_FILES)throw new IOException("Too many files in this site");
        long size=0;
        StringBuilder manifest=new StringBuilder(parent==null?"-":parent).append('\n');
        for(Map.Entry<String,String> file:new TreeMap<>(files).entrySet()){
            size+=Files.size(object(file.getValue()));
            if(size>MAX_SITE)throw new IOException("Site exceeds 96 MiB");
            manifest.append(file.getValue()).append('\t').append(file.getKey()).append('\n');
        }
        byte[] data=bytes(manifest.toString());
        String id=hash(data);
        Path target=root.resolve("revisions").resolve(id);
        if(!Files.exists(target))atomic(target,data);
        return new Revision(id,parent,files);
    }
    public Revision revision(String id)throws IOException{
        if(id==null||!id.matches(HEX))throw new IOException("Invalid revision");
        List<String> lines=Files.readAllLines(root.resolve("revisions").resolve(id),StandardCharsets.UTF_8);
        TreeMap<String,String> files=new TreeMap<>();
        for(int i=1;i<lines.size();i++){
            String[] pair=lines.get(i).split("\t",2);
            if(pair.length!=2||!pair[0].matches(HEX))throw new IOException("Corrupt revision");
            files.put(path(pair[1]),pair[0]);
        }
        return new Revision(id,lines.get(0).equals("-")?null:lines.get(0),files);
    }
    private List<String> refs(Path file)throws IOException{return Files.readAllLines(file,StandardCharsets.UTF_8);}
    public Revision head(String name)throws IOException{return revision(refs(branch(name)).get(0));}
    public List<String> branches()throws IOException{
        ArrayList<String> result=new ArrayList<>();
        try(DirectoryStream<Path> stream=Files.newDirectoryStream(root.resolve("branches"))){
            for(Path path:stream){String name=path.getFileName().toString();if(name.matches("[a-z][a-z0-9-]{0,31}"))result.add(name);}
        }
        Collections.sort(result);return result;
    }
    public Revision seed(Map<String,byte[]> files)throws IOException{
        synchronized(LOCK){
            if(Files.exists(branch("main")))return head("main");
            Map<String,String> names=new TreeMap<>();
            for(Map.Entry<String,byte[]> entry:files.entrySet())put(names,entry.getKey(),entry.getValue());
            Revision next=saveRevision(null,names);
            atomic(branch("main"),bytes(next.id+"\n"));
            return next;
        }
    }
    public void fork(String name,String id)throws IOException{
        synchronized(LOCK){Path ref=branch(name);revision(id);if(Files.exists(ref))throw new IOException("This draft branch already exists");atomic(ref,bytes(id+"\n"));}
    }
    private void check(String expected,String actual)throws IOException{
        if(!Objects.equals(expected,actual))throw new IOException("Revision changed. Reload and retry.");
    }
    public Revision edit(String branch,String expected,String name,byte[] data)throws IOException{
        synchronized(LOCK){
            Revision current=head(branch);check(expected,current.id);
            Map<String,String> files=new TreeMap<>(current.files);
            put(files,name,data);
            if(files.equals(current.files))return current;
            Revision next=saveRevision(current.id,files);
            atomic(branch(branch),bytes(next.id+"\n"));return next;
        }
    }
    public Revision importZip(String branch,String expected,InputStream input)throws IOException{
        synchronized(LOCK){
            Revision current=head(branch);check(expected,current.id);
            Map<String,String> files=new TreeMap<>();
            long total=0;
            try(ZipInputStream zip=new ZipInputStream(input)){
                for(ZipEntry entry;(entry=zip.getNextEntry())!=null;){
                    if(entry.isDirectory())continue;
                    String name=path(entry.getName());
                    if(files.containsKey(name)||files.size()>=MAX_FILES)throw new IOException("Duplicate or too many ZIP entries");
                    byte[] data=read(zip,text(name)?MAX_TEXT:MAX_FILE);
                    total+=data.length;if(total>MAX_SITE)throw new IOException("ZIP exceeds the expanded size limit");
                    put(files,name,data);
                }
            } catch(IllegalArgumentException malformed){throw new IOException("Malformed ZIP",malformed);}
            if(!files.containsKey("index.html"))throw new IOException("ZIP needs index.html at its root");
            Revision next=saveRevision(current.id,files);
            atomic(branch(branch),bytes(next.id+"\n"));return next;
        }
    }
    public Revision step(String branch,String expected,boolean redo)throws IOException{
        synchronized(LOCK){
            Path ref=branch(branch);List<String> stack=refs(ref);
            check(expected,stack.get(0));Revision current=revision(expected);
            if(redo){
                if(stack.size()<2)throw new IOException("No later revision");
                stack.remove(0);
            }else{
                if(current.parent==null)throw new IOException("No earlier revision");
                stack.add(0,current.parent);
            }
            Revision next=revision(stack.get(0));
            atomic(ref,bytes(String.join("\n",stack)+"\n"));return next;
        }
    }
    public File file(Revision rev,String name)throws IOException{
        String id=rev.files.get(path(name));
        return id==null?null:object(id).toFile();
    }
    public String source(Revision rev,String name)throws IOException{
        File file=file(rev,name);
        if(file==null||!text(name))throw new IOException("No editable source");
        try(InputStream in=new FileInputStream(file)){return new String(read(in,MAX_TEXT),StandardCharsets.UTF_8);}
    }
    public void export(Revision rev,OutputStream output)throws IOException{
        try(ZipOutputStream zip=new ZipOutputStream(output)){
            for(String name:rev.files.keySet()){
                zip.putNextEntry(new ZipEntry(name));Files.copy(file(rev,name).toPath(),zip);zip.closeEntry();
            }
        }
    }
    public String published()throws IOException{
        Path ref=root.resolve("release");
        if(!Files.isRegularFile(ref))return null;
        String receipt=refs(ref).get(0);
        if(!receipt.matches("[a-f0-9-]{36}"))throw new IOException("Invalid release pointer");
        return refs(root.resolve("receipts").resolve(receipt)).get(0);
    }
    public File publicFile(String requested)throws IOException{
        String released=published();
        if(released==null)return null;
        return file(revision(released),requested);
    }
    public List<String> releaseHistory()throws IOException{
        ArrayList<String> result=new ArrayList<>();
        Path pointer=root.resolve("release");
        String key=Files.isRegularFile(pointer)?refs(pointer).get(0):"-";
        while(!key.equals("-")&&result.size()<100){
            if(!key.matches("[a-f0-9-]{36}"))throw new IOException("Invalid previous release pointer");
            List<String> event=refs(root.resolve("receipts").resolve(key));
            result.add(event.get(0));key=event.get(2);
        }
        return result;
    }
    public void validate(Revision rev)throws IOException{
        if(!rev.files.containsKey("index.html"))throw new IOException("Release needs an index.html");
        for(String name:rev.files.keySet()){
            if(!text(name))continue;
            String source=source(rev,name);
            String lower=source.toLowerCase(Locale.ROOT);
            if(source.indexOf(0)>=0||lower.contains("-----begin private key-----")||
                lower.contains("-----begin rsa private key-----")||lower.contains("-----begin openssh private key-----")
                ||java.util.regex.Pattern.compile("(?i)(?:github_pat_[a-z0-9_]{20,}|gh[pousr]_[a-z0-9]{24,}|sk-(?:proj-)?[a-z0-9_-]{28,}|AKIA[A-Z0-9]{16})").matcher(source).find())
                throw new IOException("Possible private material in "+name);
        }
    }
    public String publish(String branch,String expected,String expectedRelease)throws IOException{
        synchronized(LOCK){
            Revision staged=head(branch);check(expected,staged.id);check(expectedRelease,published());
            validate(staged);return promote(staged.id,"publish");
        }
    }
    public String rollback(String id,String expectedRelease)throws IOException{
        synchronized(LOCK){
            check(expectedRelease,published());
            if(!releaseHistory().contains(id))throw new IOException("Select a previously released revision");
            return promote(id,"rollback");
        }
    }
    String publishJob(String branch,String expected,String expectedRelease,String job)throws IOException {
        synchronized(LOCK){
            Path record=root.resolve("receipts").resolve(job);
            if(Files.isRegularFile(record)){
                List<String> receipt=refs(record);
                if(!receipt.get(0).equals(expected))throw new IOException("Publication receipt mismatch");
                Path pointer=root.resolve("release");
                String current=Files.isRegularFile(pointer)?refs(pointer).get(0):"-";
                for(int i=0;!current.equals("-")&&i<100;i++){
                    if(current.equals(job))return job;
                    current=refs(root.resolve("receipts").resolve(current)).get(2);
                }
                check(receipt.get(2),Files.isRegularFile(pointer)?refs(pointer).get(0):"-");
                atomic(pointer,bytes(job+"\n"));return job;
            }
            Revision draft=head(branch);check(expected,draft.id);check(expectedRelease,published());
            validate(draft);
            return promote(draft.id,"automation",job);
        }
    }
    private String promote(String id,String action)throws IOException{
        return promote(id,action,UUID.randomUUID().toString());
    }
    private String promote(String id,String action,String key)throws IOException {
        Path pointer=root.resolve("release");
        String previous=Files.isRegularFile(pointer)?refs(pointer).get(0):"-";
        atomic(root.resolve("receipts").resolve(key),bytes(id+"\n"+action+"\n"+previous+"\n"+System.currentTimeMillis()+"\n"));
        atomic(pointer,bytes(key+"\n"));
        return key;
    }
    Path jobs(){return root.resolve("jobs");}
}
