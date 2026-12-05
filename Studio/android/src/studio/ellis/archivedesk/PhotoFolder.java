package studio.ellis.archivedesk;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.webkit.WebResourceResponse;
import java.io.*;
import java.util.*;
import org.json.*;

final class PhotoFolder {
    private static final int MAX_FILES = 20000;
    private static final int MAX_DIRS = 2500;
    private static final long MAX_BYTES = 100L * 1024 * 1024;
    private static final String[] COLUMNS = {"document_id","_display_name","mime_type","_size"};
    private final ContentResolver resolver;
    private Uri tree;
    private List<Photo> photos = Collections.emptyList();
    private String scanId = "";
    private boolean scanning;

    PhotoFolder(ContentResolver resolver) {this.resolver=resolver;}

    synchronized void link(Uri folder) throws IOException {
        if(folder==null||!"content".equals(folder.getScheme())||!DocumentsContract.isTreeUri(folder))
            throw new IOException("Choose a folder in Android Files.");
        if(scanning)throw new IOException("Wait for the current scan.");
        tree=folder;photos=Collections.emptyList();scanId="";
    }

    synchronized boolean linked() {return tree!=null;}
    synchronized String linkedUri() {return tree==null?null:tree.toString();}

    JSONObject scan(boolean recursive) throws Exception {
        Uri folder;
        synchronized(this){
            if(tree==null)throw new IOException("Choose a photo folder first.");
            if(scanning)throw new IOException("The folder is already being scanned.");
            folder=tree;scanning=true;
        }
        try{
            List<Photo> found=new ArrayList<>();
            Deque<String> pending=new ArrayDeque<>();
            Set<String> visited=new HashSet<>(), seen=new HashSet<>();
            pending.add(DocumentsContract.getTreeDocumentId(folder));
            int skipped=0, unreadable=0;
            boolean limited=false;
            while(!pending.isEmpty()){
                String id=pending.removeFirst();
                if(!visited.add(id))continue;
                if(visited.size()>MAX_DIRS){limited=true;break;}
                Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(folder,id);
                try(Cursor cursor=resolver.query(children,COLUMNS,null,null,null)){
                    if(cursor==null)throw new IOException("Folder could not be read.");
                    while(cursor.moveToNext()){
                        String doc=cursor.getString(0),name=cursor.getString(1),type=cursor.getString(2);
                        if(doc==null||doc.isEmpty())continue;
                        if(DocumentsContract.Document.MIME_TYPE_DIR.equals(type)){
                            if(recursive&&!visited.contains(doc)){
                                if(pending.size()<MAX_DIRS)pending.addLast(doc);else limited=true;
                            }
                            continue;
                        }
                        if(!image(name,type)||!seen.add(doc))continue;
                        long size=cursor.isNull(3)?-1:cursor.getLong(3);
                        if(size==0||size>MAX_BYTES){skipped++;continue;}
                        if(found.size()==MAX_FILES){limited=true;break;}
                        found.add(new Photo(DocumentsContract.buildDocumentUriUsingTree(folder,doc),name,type,size));
                    }
                }catch(IOException|RuntimeException error){
                    if(id.equals(DocumentsContract.getTreeDocumentId(folder)))throw new IOException("Android could not read this folder. Choose it again.",error);
                    unreadable++;
                }
                if(found.size()==MAX_FILES&&(limited||!pending.isEmpty())){limited=true;break;}
            }
            found.sort(Comparator.comparing(photo->photo.name,String.CASE_INSENSITIVE_ORDER));
            synchronized(this){
                photos=found;scanId=UUID.randomUUID().toString();
                return new JSONObject().put("id",scanId).put("count",found.size()).put("skipped",skipped)
                    .put("unreadable",unreadable).put("limited",limited);
            }
        }finally{synchronized(this){scanning=false;}}
    }

    private static boolean image(String name,String type){
        if(name==null||name.isEmpty())return false;
        return name.toLowerCase(Locale.ROOT).matches(".*\\.(jpe?g|png|webp|gif|avif|hei[cf]|tiff?|bmp)$")||
            (type!=null&&type.matches("image/(jpeg|png|webp|gif|avif|hei[cf]|tiff|bmp)"));
    }

    synchronized String page(String id,int start) throws Exception {
        if(scanId.isEmpty()||!scanId.equals(id)||start<0||start>photos.size())throw new IOException("Rescan the folder.");
        JSONArray page=new JSONArray();
        for(int i=start;i<Math.min(photos.size(),start+100);i++){
            Photo item=photos.get(i);
            page.put(new JSONObject().put("index",i).put("name",item.name).put("size",item.size)
                .put("type",item.type==null?"":item.type));
        }
        return page.toString();
    }

    WebResourceResponse read(String id,String index) throws IOException {
        Photo item;
        synchronized(this){
            if(scanId.isEmpty()||!scanId.equals(id)||index==null||!index.matches("[0-9]{1,5}"))
                throw new IOException("Scan expired.");
            int position=Integer.parseInt(index);
            if(position>=photos.size())throw new IOException("Photo unavailable.");
            item=photos.get(position);
        }
        InputStream stream=resolver.openInputStream(item.uri);
        if(stream==null)throw new IOException("Photo unavailable.");
        return new WebResourceResponse("application/octet-stream",null,200,"OK",
            Collections.singletonMap("Cache-Control","no-store"),new FilterInputStream(stream){
            long bytes;
            private void count(int n) throws IOException {
                if(n>0){
                    bytes+=n;
                    if(bytes>MAX_BYTES)throw new IOException("Image exceeds 100 MiB.");
                }
            }
            @Override public int read() throws IOException {int value=in.read();if(value>=0)count(1);return value;}
            @Override public int read(byte[] b,int off,int len) throws IOException {int n=in.read(b,off,len);count(n);return n;}
        });
    }

    private static final class Photo {
        final Uri uri; final String name,type; final long size;
        Photo(Uri uri,String name,String type,long size){this.uri=uri;this.name=name;this.type=type;this.size=size;}
    }
}
