package com.xxxink.bridge;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import studio.ellis.archivedesk.SafeWindow;

public final class HostingSetupActivity extends Activity {
    private static final String TOKEN_COMMAND = "bash -c 'umask 077; dir=\"$HOME/.config/777-host\"; "
            + "mkdir -p \"$dir\" || exit; "
            + "if test -s \"$dir/tunnel.token\"; then printf \"Existing token kept.\\n\"; exit; fi; "
            + "read -rsp \"Paste the existing Cloudflare tunnel token, then press Enter: \" token; printf \"\\n\"; "
            + "if [[ \"$token\" =~ ^[A-Za-z0-9_+=/-]+$ ]]; then "
            + "printf \"%s\\n\" \"$token\" > \"$dir/tunnel.token\" && chmod 600 \"$dir/tunnel.token\" "
            + "&& printf \"Token saved.\\n\"; else printf \"Token not saved. Paste only the token.\\n\"; fi'";
    private TextView result;
    private Button check;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int spacing = Math.round(20 * getResources().getDisplayMetrics().density);
        content.setPadding(spacing, spacing, spacing, spacing);
        scroll.addView(content);
        TextView title = text(content, "Connect 777 Hosting");
        title.setTextSize(24);
        text(content, "1. Stop hosting in any older 777 app. Open Hosting controls here to start this phone’s website and tunnel.");
        button(content, "Open hosting controls", () -> startActivity(
                new Intent(this, HostControlActivity.class).setAction(HostControlActivity.CONTROLS)));
        text(content, "2. In Cloudflare Zero Trust, open the existing tunnel for 777.xxxink.xyz. "
                + "Its Published application route should use HTTP and point to 127.0.0.1:8087.");
        button(content, "Open Cloudflare Zero Trust",
                () -> open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://one.dash.cloudflare.com/"))));
        text(content, "3. In regular Termux, install cloudflared and tmux if needed. If the tunnel token is "
                + "missing, copy the setup command below, paste it into Termux and follow its prompt. "
                + "Paste only the token from the existing tunnel. The command keeps an existing token file.");
        button(content, "Copy Termux token setup command", () -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("777 setup", TOKEN_COMMAND));
            Toast.makeText(this, "Paste the command into Termux", Toast.LENGTH_SHORT).show();
        });
        button(content, "Open Termux", () -> {
            Intent termux = getPackageManager().getLaunchIntentForPackage("com.termux");
            if (termux == null) Toast.makeText(this, "Termux isn't installed", Toast.LENGTH_LONG).show();
            else open(termux);
        });
        text(content, "4. Return to Hosting controls and start or resume. Then check whether this phone answers at both the local and public addresses.");
        check = button(content, "Check local and public connection", this::checkConnection);
        result = text(content, "");
        result.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        SafeWindow.setContent(this, scroll);
    }

    private void checkConnection() {
        check.setEnabled(false);
        result.setText("Checking this phone and 777.xxxink.xyz…");
        boolean paused = getSharedPreferences("host", MODE_PRIVATE).getBoolean("public_paused", false);
        new Thread(() -> {
            String verified = HostingConnection.verify(paused);
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                result.setText(verified);
                check.setEnabled(true);
            });
        }, "777 hosting connection check").start();
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException missing) {
            Toast.makeText(this, "No app can open this destination", Toast.LENGTH_LONG).show();
        }
    }

    private TextView text(LinearLayout content, String value) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(16);
        view.setPadding(0, 12, 0, 12);
        content.addView(view);
        return view;
    }

    private Button button(LinearLayout content, String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setOnClickListener(view -> action.run());
        content.addView(button);
        return button;
    }
}
