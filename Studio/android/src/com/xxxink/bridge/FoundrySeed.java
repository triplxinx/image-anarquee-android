package com.xxxink.bridge;

import android.content.Context;
import fi.iki.elonen.NanoHTTPD;
import org.json.JSONArray;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Seed an editable static snapshot from the same renderer and assets as the original native host. */
public final class FoundrySeed {
    public static Map<String,byte[]> load(Context context)throws Exception{
        Map<String,byte[]> files=new TreeMap<>();
        File model=new File(context.getFilesDir(),"foundry-seed");
        model.mkdirs();
        try(InputStream source=context.getAssets().open("legacy.json");FileOutputStream out=new FileOutputStream(new File(model,"legacy.json"))){
            out.write(HostService.readStream(source));
        }
        JSONArray empty=new JSONArray();
        for(String page:Arrays.asList("home","gallery","archive","cinema","text","tools")){
            NanoHTTPD.Response response=PhpCompat.page(model,page,empty,false);
            try(InputStream in=response.getData()){
                String html=new String(HostService.readStream(in),StandardCharsets.UTF_8);
                for(String link:Arrays.asList("home","gallery","archive","cinema","text","tools")){
                    String route=link.equals("home")?"/":"/"+link+".html";
                    html=html.replace("/?page="+link,route);
                }
                files.put(page.equals("home")?"index.html":page+".html",html.getBytes(StandardCharsets.UTF_8));
            }
        }
        for(String asset:Arrays.asList("mobile.css","mobile.js","header.mp4","header.webp","pocket-widgets.js")){
            try(InputStream in=context.getAssets().open(asset)){
                files.put("_pocket/"+(asset.equals("pocket-widgets.js")?"widgets.js":asset),HostService.readStream(in));
            }
        }
        files.put("_pocket/widgets.json",WidgetRegistry.config(context).getBytes(StandardCharsets.UTF_8));
        files.put("_pocket/assets.json","[]".getBytes(StandardCharsets.UTF_8));
        return files;
    }
}
