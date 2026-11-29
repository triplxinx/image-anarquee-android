package com.xxxink.bridge;
import android.app.*;
import android.appwidget.*;
import android.content.*;
import android.widget.*;
public final class TerminalWidget extends AppWidgetProvider {
 public void onUpdate(Context c,AppWidgetManager m,int[] ids){for(int id:ids){RemoteViews v=new RemoteViews(c.getPackageName(),studio.ellis.archivedesk.studio.R.layout.terminal_widget);v.setOnClickPendingIntent(studio.ellis.archivedesk.studio.R.id.terminal_open,PendingIntent.getActivity(c,id,new Intent(c,TerminalActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));m.updateAppWidget(id,v);}}
}