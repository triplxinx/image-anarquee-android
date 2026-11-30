package com.xxxink.bridge;

import android.app.*;
import android.content.*;
import android.os.*;
import com.xxxink.foundry.DraftStore;
import fi.iki.elonen.NanoHTTPD;
import java.io.*;

public final class FoundryReleaseService extends Service {
    public static final String URL="http://127.0.0.1:8791/";
    private NanoHTTPD server;
    public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null||"stop".equals(intent.getAction())){stopSelf();return START_NOT_STICKY;}
        NotificationManager manager=getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("foundry-release","Foundry local release",NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop=PendingIntent.getService(this,8791,new Intent(this,FoundryReleaseService.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
        startForeground(8791,new Notification.Builder(this,"foundry-release").setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Experimental Foundry release").setContentText(URL).addAction(0,"Stop",stop).build());
        if(server!=null)return START_NOT_STICKY;
        try{
            DraftStore store=new DraftStore(new File(getFilesDir(),"foundry"));
            server=new NanoHTTPD("127.0.0.1",8791){
                @Override public Response serve(IHTTPSession request){
                    if(request.getMethod()!=Method.GET&&request.getMethod()!=Method.HEAD)
                        return newFixedLengthResponse(Response.Status.METHOD_NOT_ALLOWED,"text/plain","Read only");
                    try{
                        String uri=request.getUri();
                        if(uri==null||!uri.startsWith("/"))return missing();
                        String name=uri.equals("/")?"index.html":uri.substring(1);
                        if(name.endsWith("/"))name+="index.html";
                        String mime=DraftStore.mime(name);
                        File file=store.publicFile(name);
                        if(file==null||mime==null||!file.isFile())return missing();
                        Response response=LargeFiles.stream(file,request,mime,null);
                        response.addHeader("Cache-Control","no-store");
                        response.addHeader("X-Content-Type-Options","nosniff");
                        response.addHeader("Referrer-Policy","no-referrer");
                        return response;
                    }catch(IOException|RuntimeException ignored){return missing();}
                }
                Response missing(){return newFixedLengthResponse(Response.Status.NOT_FOUND,"text/plain","No published file");}
            };
            server.start(3000,false);
        }catch(IOException error){stopSelf();}
        return START_NOT_STICKY;
    }
    @Override public void onDestroy(){if(server!=null)server.stop();super.onDestroy();}
}
