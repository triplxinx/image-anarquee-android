package com.xxxink.bridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** Confirm a single share received from Android, or manage existing shares from 777 Hosting. */
public final class SecretShareActivity extends Activity {
    private static final int TERMUX_PERMISSION = 77;
    private Thread staging;
    private volatile boolean closed;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (!Intent.ACTION_SEND.equals(getIntent().getAction())) {
            // Only our hosting panel uses a plain internal intent to open management.
            if (getIntent().getAction() == null && getComponentName().equals(getIntent().getComponent()) && getClass().getName().equals(getComponentName().getClassName())) manage();
            else finish();
            return;
        }
        Uri file = null;
        try {
            file = getIntent().getParcelableExtra(Intent.EXTRA_STREAM);
            ClipData clip = getIntent().getClipData();
            if (file == null && clip != null && clip.getItemCount() == 1) file = clip.getItemAt(0).getUri();
        } catch (RuntimeException ignored) {}
        if (file == null || !"content".equals(file.getScheme())) {
            new AlertDialog.Builder(this).setTitle("777 needs a file")
                    .setMessage("In Files, select one file and use Share → 777.")
                    .setPositiveButton("Close", (dialog, button) -> finish())
                    .setOnCancelListener(dialog -> finish()).show();
            return;
        }
        Uri source = file;
        new AlertDialog.Builder(this).setTitle("How long can the recipient start?")
                .setItems(new String[]{"777 seconds · 12:57", "7 minutes + 77 seconds · 8:17",
                        "7 hours, 7 minutes, 7 seconds · 7:07:07"}, (dialog, index) -> confirmStage(source, index))
                .setNegativeButton("Cancel", (dialog, button) -> finish())
                .setOnCancelListener(dialog -> finish()).show();
    }

    private void confirmStage(Uri source, int duration) {
        new AlertDialog.Builder(this).setTitle("Create a private download link?")
                .setMessage("777 makes a private copy on this phone. Anyone holding the link can be the first "
                        + "to start. After that, the same browser can retry until the recipient confirms.")
                .setPositiveButton("Create link", (dialog, button) -> stage(source, duration))
                .setNegativeButton("Cancel", (dialog, button) -> finish())
                .setOnCancelListener(dialog -> finish()).show();
    }

    private void stage(Uri source, int duration) {
        AlertDialog progress = new AlertDialog.Builder(this).setTitle("Preparing link")
                .setMessage("Copying the file to private storage. The timer starts after this copy.")
                .setNegativeButton("Cancel", (dialog, button) -> finish())
                .setOnCancelListener(dialog -> finish()).show();
        staging = new Thread(() -> {
            try (InputStream input = getContentResolver().openInputStream(source)) {
                SecretShares store = SecretShares.in(getFilesDir());
                SecretShares.Share share = store.stage(input, displayName(source), SecretShares.DURATIONS[duration]);
                runOnUiThread(() -> {
                    if (closed || isFinishing()) {
                        new Thread(() -> store.revoke(share.token), "777 cancelled share cleanup").start();
                        return;
                    }
                    progress.dismiss();
                    startHost();
                    showLink(share);
                });
            } catch (IOException | RuntimeException error) {
                runOnUiThread(() -> {
                    if (closed || isFinishing()) return;
                    progress.dismiss();
                    new AlertDialog.Builder(this).setTitle("Could not prepare the file")
                            .setMessage("Check that the source is available and the phone has room for a private copy.")
                            .setPositiveButton("Close", (dialog, button) -> finish())
                            .setOnCancelListener(dialog -> finish()).show();
                });
            }
        }, "777 private share staging");
        staging.start();
    }

    private String displayName(Uri uri) {
        String name = "";
        try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
        } catch (RuntimeException ignored) {}
        if (name == null) name = "";
        name = name.replaceAll("[\\p{Cntrl}/\\\\]", "_").trim();
        if (name.length() > 180) name = name.substring(0, 180);
        return name.isEmpty() || ".".equals(name) || "..".equals(name) ? "download" : name;
    }

    private void startHost() {
        if (!HostService.isRunning()) {
            startForegroundService(new Intent(this, HostService.class).setAction(HostService.START_SHARING));
        }
        android.content.SharedPreferences settings = getSharedPreferences("host", MODE_PRIVATE);
        if (!settings.getBoolean("public_paused", false) && settings.getBoolean("start_with_tunnel", false)) {
            if (TermuxBridge.permitted(this)) requestTunnel();
        }
    }

    private void requestTunnel() {
        getSharedPreferences("host", MODE_PRIVATE).edit().putBoolean("tunnel_requested", true).apply();
        TermuxBridge.run(this, TermuxBridge.START);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == TERMUX_PERMISSION && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            requestTunnel();
        }
    }

    private void showLink(SecretShares.Share share) {
        String url = SecretShares.PUBLIC_URL + share.path();
        boolean paused = getSharedPreferences("host", MODE_PRIVATE).getBoolean("public_paused", false);
        new AlertDialog.Builder(this).setTitle("777 link ready")
                .setMessage(url + (paused ? "\n\nPublic access is paused. Resume it from 777 Hosting."
                        : "\n\nKeep the phone online with the 777 website and tunnel running."))
                .setPositiveButton("Share link", (dialog, button) -> {
                    Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url);
                    startActivity(Intent.createChooser(send, "Send 777 download link"));
                    finish();
                })
                .setNeutralButton("Copy link", (dialog, button) -> {
                    getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("777 link", url));
                    Toast.makeText(this, "777 link copied", Toast.LENGTH_SHORT).show();
                    finish();
                })
                .setNegativeButton("Close", (dialog, button) -> finish())
                .setOnCancelListener(dialog -> finish()).show();
    }

    private void manage() {
        try {
            SecretShares store = SecretShares.in(getFilesDir());
            List<SecretShares.Share> shares = store.list();
            AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle("Private file shares")
                    .setNegativeButton("Close", (view, button) -> finish())
                    .setOnCancelListener(view -> finish());
            if (shares.isEmpty()) dialog.setMessage("No active shares. In Files, use Share → 777.");
            else {
                String[] labels = new String[shares.size()];
                for (int i = 0; i < shares.size(); i++) {
                    SecretShares.Share share = shares.get(i);
                    labels[i] = share.name + (share.claimed() ? " · waiting for confirmation" : " · waiting to start");
                }
                dialog.setItems(labels, (view, index) -> shareOptions(store, shares.get(index)));
            }
            dialog.show();
        } catch (IOException error) {
            new AlertDialog.Builder(this).setTitle("Share storage unavailable")
                    .setPositiveButton("Close", (dialog, button) -> finish())
                    .setOnCancelListener(dialog -> finish()).show();
        }
    }

    private void shareOptions(SecretShares store, SecretShares.Share selected) {
        new AlertDialog.Builder(this).setTitle(selected.name)
                .setItems(new String[]{"Copy link", "Revoke link"}, (dialog, index) -> {
                    if (index == 0 && store.get(selected.token) != null) {
                        getSystemService(ClipboardManager.class).setPrimaryClip(
                                ClipData.newPlainText("777 link", SecretShares.PUBLIC_URL + selected.path()));
                        Toast.makeText(this, "777 link copied", Toast.LENGTH_SHORT).show();
                        manage();
                    } else if (index == 1) {
                        new AlertDialog.Builder(this).setTitle("Revoke this link?")
                                .setMessage("The recipient will lose access to the shared copy.")
                                .setPositiveButton("Revoke", (view, button) -> {
                                    if (!store.revoke(selected.token)) Toast.makeText(this,
                                            "Could not revoke the link. Try again.", Toast.LENGTH_LONG).show();
                                    manage();
                                })
                                .setNegativeButton("Back", (view, button) -> manage())
                                .setOnCancelListener(view -> manage()).show();
                    } else manage();
                })
                .setNegativeButton("Back", (dialog, button) -> manage())
                .setOnCancelListener(dialog -> manage()).show();
    }

    @Override protected void onDestroy() {
        closed = true;
        if (staging != null) staging.interrupt();
        super.onDestroy();
    }
}
