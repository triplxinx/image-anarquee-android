package com.xxxink.bridge;
import android.app.*;
import android.appwidget.*;
import android.content.*;
import android.widget.*;
public final class HostWidget extends AppWidgetProvider {
 public void onUpdate(Context c,AppWidgetManager m,int[] ids){for(int id:ids){RemoteViews v=new RemoteViews(c.getPackageName(),studio.ellis.archivedesk.studio.R.layout.host_widget);v.setTextViewText(studio.ellis.archivedesk.studio.R.id.host_state,HostService.running?"Local on · Tap for controls":"Local off · Tap for controls");Intent i=new Intent(c,HostControlActivity.class).putExtra("widget_toggle",true);v.setOnClickPendingIntent(studio.ellis.archivedesk.studio.R.id.host_toggle,PendingIntent.getActivity(c,id,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));v.setOnClickPendingIntent(studio.ellis.archivedesk.studio.R.id.host_state,HostControlActivity.action(c,HostControlActivity.CONTROLS,310));m.updateAppWidget(id,v);}}
 static void refresh(Context c){AppWidgetManager m=AppWidgetManager.getInstance(c);int[] ids=m.getAppWidgetIds(new ComponentName(c,HostWidget.class));new HostWidget().onUpdate(c,m,ids);}
}