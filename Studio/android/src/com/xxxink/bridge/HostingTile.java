package com.xxxink.bridge;
import android.service.quicksettings.*;
import android.content.*;
import android.os.Build;
public final class HostingTile extends TileService {
 @Override public void onStartListening(){super.onStartListening();update();}
 void update(){Tile t=getQsTile();if(t==null)return;t.setLabel("XXX!NK Host");t.setState(HostService.running?Tile.STATE_ACTIVE:Tile.STATE_INACTIVE);if(Build.VERSION.SDK_INT>=29)t.setSubtitle(HostService.running?"Local server online":"Local server offline");t.updateTile();}
 @Override public void onClick(){super.onClick();unlockAndRun(()->{if(HostService.running){stopService(new Intent(this,HostService.class));}else{Intent i=new Intent(this,HostActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);if(Build.VERSION.SDK_INT>=34)startActivityAndCollapse(android.app.PendingIntent.getActivity(this,0,i,android.app.PendingIntent.FLAG_IMMUTABLE|android.app.PendingIntent.FLAG_UPDATE_CURRENT));else startActivityAndCollapse(i);}new android.os.Handler(getMainLooper()).postDelayed(()->update(),700);});}
}