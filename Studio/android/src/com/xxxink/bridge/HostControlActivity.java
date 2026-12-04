package com.xxxink.bridge;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import java.io.File;

/** Private entry point shared by the launcher, widget and hosting notification. */
public final class HostControlActivity extends HostActivity {
    static final String CONTROLS = "com.xxxink.bridge.HOST_CONTROLS";
    static final String STOP = "com.xxxink.bridge.HOST_STOP";
    static final String PAUSE = "com.xxxink.bridge.HOST_PAUSE";

    static PendingIntent action(Context context, String action, int requestCode) {
        Intent intent = new Intent(context, HostControlActivity.class)
            .setAction(action).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    public static void startOnLaunch(Activity activity) {
        SharedPreferences settings = activity.getSharedPreferences("host", Context.MODE_PRIVATE);
        if (!settings.getBoolean("start_on_launch", false)) return;
        String root = settings.getString("root", "");
        if (root.isEmpty() || !new File(root).isDirectory()) return;
        if (!HostService.running) activity.startForegroundService(new Intent(activity, HostService.class));
        if (settings.getBoolean("start_with_tunnel", false) && !settings.getBoolean("public_paused", false)
                && activity.checkSelfPermission(TermuxBridge.PERMISSION) == PackageManager.PERMISSION_GRANTED) {
            TermuxBridge.run(activity, TermuxBridge.START);
            settings.edit().putBoolean("tunnel_requested", true).apply();
        }
    }
}
