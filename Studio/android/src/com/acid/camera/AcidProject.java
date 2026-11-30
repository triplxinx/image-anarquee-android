package com.acid.camera;

import android.content.Context;
import android.graphics.*;
import android.media.ExifInterface;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** The source file is immutable. Drafts and undo history live in a separate atomic file. */
public final class AcidProject {
    enum Format {
        PHOTO("Photo",0,0), COVER("Album cover",3000,3000), FLYER("Flyer",2400,3000),
        EMAIL("Email artwork",1200,630), DOCUMENTARY("Documentary still",1920,1080),
        YOUTUBE("YouTube thumbnail",1280,720), CARD("Scan trading card",0,0);
        final String label;
        final int width, height;
        Format(String label,int width,int height) { this.label=label;this.width=width;this.height=height; }
    }

    static final class Edit {
        Format format=Format.PHOTO;
        FxState fx=new FxState();
        String title="", subtitle="";
        int x=50,y=50,scale=1;
        Edit copy() {
            Edit e=new Edit();
            e.format=format;e.fx=fx.copy();e.title=title;e.subtitle=subtitle;e.x=x;e.y=y;e.scale=scale;
            return e;
        }
        JSONObject json() throws JSONException {
            return new JSONObject().put("format",format.name()).put("fx",new JSONObject(fx.json()))
                .put("title",title).put("subtitle",subtitle).put("x",x).put("y",y).put("scale",scale);
        }
        static Edit parse(JSONObject json) throws Exception {
            Edit e=new Edit();
            e.format=Format.valueOf(json.getString("format"));
            e.fx=FxState.parse(json.getJSONObject("fx").toString());
            e.title=json.getString("title");e.subtitle=json.getString("subtitle");
            e.x=json.getInt("x");e.y=json.getInt("y");e.scale=json.getInt("scale");
            return e;
        }
    }

    final File dir;
    private final ArrayList<Edit> history=new ArrayList<>();
    private int position;

    private AcidProject(File dir) { this.dir=dir; }
    File source() { return new File(dir,"source"); }
    File thumb() {return new File(dir,"thumbnail.jpg");}
    Edit current() {return history.get(position).copy();}

    static File library(Context context) {return new File(context.getFilesDir(),"acid-projects");}
    public static File original(Context context,String identifier) {
        if(identifier==null||!identifier.matches("[0-9]{13}-[a-f0-9-]{36}"))return null;
        File file=new File(new File(library(context),identifier),"source");
        return file.isFile()?file:null;
    }
    public static String mime(File file) {
        BitmapFactory.Options bounds=new BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getPath(),bounds);
        return bounds.outMimeType;
    }

    static AcidProject create(Context context,InputStream source,Edit edit) throws Exception {
        File directory=new File(library(context),System.currentTimeMillis()+"-"+UUID.randomUUID());
        if(!directory.mkdirs())throw new IOException("Cannot create capture project");
        AcidProject p=new AcidProject(directory);
        try {
            try(OutputStream out=new FileOutputStream(p.source())) {
                byte[] chunk=new byte[65536];
                long total=0;
                for(int count;(count=source.read(chunk))!=-1;) {
                    total+=count;
                    if(total>64L*1024*1024)throw new IOException("Image exceeds 64 MiB");
                    out.write(chunk,0,count);
                }
            }
            Bitmap preview=decode(p.source(),320);
            try(OutputStream out=new FileOutputStream(p.thumb())) {
                if(!preview.compress(Bitmap.CompressFormat.JPEG,87,out))throw new IOException("Thumbnail encoding failed");
            } finally {preview.recycle();}
            p.history.add(edit.copy());
            p.save();
            return p;
        } catch(Exception|OutOfMemoryError error) {
            File[] files=directory.listFiles();
            if(files!=null)for(File file:files)file.delete();
            directory.delete();
            throw error;
        }
    }
    static AcidProject open(File directory) throws Exception {
        AcidProject p=new AcidProject(directory);
        JSONObject json=new JSONObject(new String(new AtomicFile(new File(directory,"draft.json")).readFully(),StandardCharsets.UTF_8));
        JSONArray entries=json.getJSONArray("history");
        for(int i=0;i<entries.length();i++)p.history.add(Edit.parse(entries.getJSONObject(i)));
        p.position=json.getInt("position");
        if(p.position<0||p.position>=p.history.size())throw new IOException("Invalid draft history");
        return p;
    }
    void commit(Edit edit) throws Exception {
        if(edit.json().toString().equals(history.get(position).json().toString()))return;
        ArrayList<Edit> previous=new ArrayList<>(history);
        int cursor=position;
        history.subList(position+1,history.size()).clear();
        history.add(edit.copy());
        if(history.size()>24)history.remove(0);
        position=history.size()-1;
        try {save();}
        catch(Exception error) {history.clear();history.addAll(previous);position=cursor;throw error;}
    }
    boolean step(int delta) throws Exception {
        int next=position+delta;
        if(next<0||next>=history.size())return false;
        int before=position;
        position=next;
        try {save();}
        catch(Exception error) {position=before;throw error;}
        return true;
    }
    private void save() throws Exception {
        JSONArray entries=new JSONArray();
        for(Edit edit:history)entries.put(edit.json());
        byte[] bytes=new JSONObject().put("history",entries).put("position",position).toString().getBytes(StandardCharsets.UTF_8);
        AtomicFile file=new AtomicFile(new File(dir,"draft.json"));
        FileOutputStream out=file.startWrite();
        try {out.write(bytes);file.finishWrite(out);}
        catch(IOException e) {file.failWrite(out);throw e;}
    }

    static Bitmap decode(File file,int longest) throws IOException {
        if(android.os.Build.VERSION.SDK_INT>=28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file),(decoder,info,source)->{
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                float ratio=Math.min(1,longest/(float)Math.max(w,h));
                decoder.setTargetSize(Math.max(1,Math.round(w*ratio)),Math.max(1,Math.round(h*ratio)));
            });
        }
        BitmapFactory.Options bounds=new BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getPath(),bounds);
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inSampleSize=1;
        while(Math.max(bounds.outWidth,bounds.outHeight)/options.inSampleSize>longest*1.4)
            options.inSampleSize*=2;
        Bitmap bitmap=BitmapFactory.decodeFile(file.getPath(),options);
        if(bitmap==null)throw new IOException("Could not decode this image");
        Matrix matrix=new Matrix();
        try {
            int orientation=new ExifInterface(file.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION,1);
            switch(orientation) {
                case 2: matrix.setScale(-1,1);break;
                case 3: matrix.setRotate(180);break;
                case 4: matrix.setScale(1,-1);break;
                case 5: matrix.setRotate(90);matrix.postScale(-1,1);break;
                case 6: matrix.setRotate(90);break;
                case 7: matrix.setRotate(270);matrix.postScale(-1,1);break;
                case 8: matrix.setRotate(270);break;
            }
        } catch(IOException ignored) {}
        Bitmap corrected=Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),matrix,true);
        if(corrected!=bitmap)bitmap.recycle();
        return corrected;
    }

    Bitmap render(Context context,Edit edit,boolean export) throws Exception {
        Bitmap original=decode(source(),export?(edit.fx.active()?3000:4200):760);
        try {
            Bitmap image=edit.fx.active()?FxView.processStill(context,original,edit.fx):original;
            try {return compose(image,edit,export);}
            finally {if(image!=original)image.recycle();}
        } finally {original.recycle();}
    }

    private static Bitmap compose(Bitmap input,Edit edit,boolean export) {
        int w=edit.format.width>0?edit.format.width:input.getWidth();
        int h=edit.format.height>0?edit.format.height:input.getHeight();
        float ratio=export?Math.min(edit.scale,4800f/Math.max(w,h)):760f/Math.max(w,h);
        w=Math.max(1,Math.round(w*ratio));h=Math.max(1,Math.round(h*ratio));
        Bitmap output=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(output);
        canvas.drawColor(Color.BLACK);
        float fill=Math.max(w/(float)input.getWidth(),h/(float)input.getHeight());
        float dw=input.getWidth()*fill,dh=input.getHeight()*fill;
        float left=(w-dw)*edit.x/100f,top=(h-dh)*edit.y/100f;
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(input,null,new RectF(left,top,left+dw,top+dh),paint);
        if(export&&edit.scale>1)sharpen(output);
        if(edit.title.isEmpty()&&edit.subtitle.isEmpty())return output;
        float unit=Math.min(w,h);
        boolean upper=edit.format==Format.COVER||edit.format==Format.FLYER;
        float start=upper?0:h*.61f,end=upper?h*.39f:h;
        paint.setShader(new LinearGradient(0,start,0,end,upper?0xe9000912:0x00000912,
            upper?0x00000912:0xe9000912,Shader.TileMode.CLAMP));
        canvas.drawRect(0,start,w,end,paint);
        paint.setShader(null);
        float titleBase=upper?unit*.13f:h-unit*.125f;
        paint.setTypeface(Typeface.create("sans-serif-condensed",Typeface.BOLD));
        paint.setColor(Color.WHITE);
        fitted(canvas,paint,edit.title,w*.055f,titleBase,w*.89f,unit*.11f);
        paint.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
        paint.setColor(0xffd3ff9c);
        fitted(canvas,paint,edit.subtitle,w*.057f,titleBase+unit*.07f,w*.88f,unit*.048f);
        return output;
    }
    private static void fitted(Canvas canvas,Paint paint,String text,float x,float y,float width,float size) {
        paint.setTextSize(size);
        float measured=paint.measureText(text);
        if(measured>width)paint.setTextSize(size*width/measured);
        canvas.drawText(text,x,y,paint);
    }
    private static void sharpen(Bitmap image) {
        int w=image.getWidth(),h=image.getHeight();
        int[] above=new int[w],row=new int[w],below=new int[w],output=new int[w];
        image.getPixels(above,0,w,0,0,w,1);
        if(h<3||w<3)return;
        image.getPixels(row,0,w,0,1,w,1);
        for(int y=1;y<h-1;y++){
            image.getPixels(below,0,w,0,y+1,w,1);
            output[0]=row[0];output[w-1]=row[w-1];
            for(int x=1;x<w-1;x++){
                int center=row[x],left=row[x-1],right=row[x+1];
                output[x]=Color.rgb(detail(center,left,right,above[x],below[x],16),
                    detail(center,left,right,above[x],below[x],8),detail(center,left,right,above[x],below[x],0));
            }
            image.setPixels(output,0,w,0,y,w,1);
            int[] next=above;above=row;row=below;below=next;
        }
    }
    private static int detail(int center,int left,int right,int top,int bottom,int shift) {
        int mid=center>>shift&255;
        int neighbors=(left>>shift&255)+(right>>shift&255)+(top>>shift&255)+(bottom>>shift&255);
        return Math.max(0,Math.min(255,mid+(4*mid-neighbors)/7));
    }
}
