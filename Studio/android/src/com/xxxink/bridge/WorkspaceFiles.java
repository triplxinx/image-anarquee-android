package com.xxxink.bridge;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.LongConsumer;

final class WorkspaceFiles {
    static final String AUTHORITY="com.android.externalstorage.documents";
    static final String ROOT="primary:Documents/DigitalFoundry";
    static final long LARGE=4L*1024*1024*1024, REGULAR=512L*1024*1024;
    final ContentResolver content;
    private final Uri tree;

    WorkspaceFiles(Context context,Uri tree) {
        if(!accepted(tree))throw new IllegalArgumentException("Select Internal storage / Documents / DigitalFoundry.");
        this.tree=tree;content=context.getContentResolver();
    }
    static boolean accepted(Uri tree){
        return tree!=null&&AUTHORITY.equals(tree.getAuthority())&&DocumentsContract.isTreeUri(tree)
            && ROOT.equals(DocumentsContract.getTreeDocumentId(tree));
    }
    Uri directory(boolean output){
        String id=ROOT+(output?"/output":"/input");
        return DocumentsContract.buildDocumentUriUsingTree(tree,id);
    }
    static String extension(ContentResolver resolver,Uri source) throws IOException {
        try(Cursor cursor=resolver.query(source,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(cursor!=null&&cursor.moveToFirst()){
                String name=cursor.getString(0);
                int dot=name==null?-1:name.lastIndexOf('.');
                if(dot>=0){String ext=name.substring(dot+1).toLowerCase(Locale.ROOT);
                    if(ext.matches("mp4|mov|mkv|webm|m4v|png|jpe?g|webp|tiff?|pdf"))return ext;}
            }
        }
        throw new IOException("Choose a supported video, image or PDF file.");
    }
    Uri stage(InputStream source,String filename,String mime,long limit,LongConsumer progress) throws Exception {
        Uri parent=directory(false);
        Uri temporary=DocumentsContract.createDocument(content,parent,mime,filename+".part");
        if(temporary==null)throw new IOException("Termux workspace input folder is unavailable.");
        boolean complete=false;
        try {
            try(OutputStream out=content.openOutputStream(temporary,"w")){
                if(out==null)throw new IOException("Workspace is not writable.");
                byte[] block=new byte[256*1024];
                long total=0,nextReport=0;
                for(int n;(n=source.read(block))!=-1;){
                    total+=n;
                    if(total>limit)throw new IOException("Input exceeds the workflow's size limit.");
                    out.write(block,0,n);
                    if(total>=nextReport){progress.accept(total);nextReport=total+8*1024*1024;}
                }
                if(total==0)throw new IOException("Input file is empty.");
                progress.accept(total);
            }
            Uri renamed=DocumentsContract.renameDocument(content,temporary,filename);
            if(renamed==null||!DocumentsContract.getDocumentId(renamed).endsWith("/"+filename)){
                if(renamed!=null)DocumentsContract.deleteDocument(content,renamed);
                throw new IOException("Workspace filename is already in use.");
            }
            complete=true;return renamed;
        } finally {
            if(!complete)try{DocumentsContract.deleteDocument(content,temporary);}catch(Exception ignored){}
        }
    }
    static String hex(byte[] bytes){
        StringBuilder out=new StringBuilder(bytes.length*2);
        for(byte b:bytes){out.append(Character.forDigit(b>>>4&15,16));out.append(Character.forDigit(b&15,16));}
        return out.toString();
    }
    static String checksum(InputStream in) throws Exception {
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        byte[] chunk=new byte[65536];
        for(int n;(n=in.read(chunk))!=-1;)sha.update(chunk,0,n);
        return hex(sha.digest());
    }
}
