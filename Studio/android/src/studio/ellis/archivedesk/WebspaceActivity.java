package studio.ellis.archivedesk;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import com.xxxink.bridge.HostActivity;

public final class WebspaceActivity extends Activity {
    private static final String PUBLIC_HOST = "xxxink-public-studio.trabbledoopiddy.chatgpt.site";
    private static final String PUBLIC_ROOT = "https://" + PUBLIC_HOST;
    private WebView site;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        LinearLayout links = new LinearLayout(this);
        add(links, "Site", () -> site.loadUrl(PUBLIC_ROOT + "/"));
        add(links, "Files", () -> site.loadUrl(PUBLIC_ROOT + "/files"));
        add(links, "777 host", () -> startActivity(new Intent(this, HostActivity.class)));
        if(getIntent().getBooleanExtra("acid-dock",false)){
            com.acid.camera.AcidLiveTile tile=new com.acid.camera.AcidLiveTile(this,
                com.acid.camera.MainActivity::dashboardFrame,this::finish);
            float density=getResources().getDisplayMetrics().density;
            links.addView(tile,new LinearLayout.LayoutParams(Math.round(100*density),Math.round(53*density)));
        }
        panel.addView(links);
        site = new WebView(this);
        site.getSettings().setJavaScriptEnabled(true);
        site.getSettings().setDomStorageEnabled(true);
        site.getSettings().setAllowFileAccess(false);
        site.getSettings().setAllowContentAccess(false);
        site.getSettings().setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        site.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (!request.isForMainFrame()) return false;
                if ("https".equals(uri.getScheme()) && PUBLIC_HOST.equalsIgnoreCase(uri.getHost()) && uri.getPort() == -1) return false;
                if (request.hasGesture() && "https".equals(uri.getScheme())) openExternal(uri);
                return true;
            }
        });
        site.setDownloadListener((url, agent, disposition, mime, length) -> {
            Uri uri = Uri.parse(url);
            if ("https".equals(uri.getScheme()) && PUBLIC_HOST.equalsIgnoreCase(uri.getHost()) && uri.getPort() == -1) openExternal(uri);
        });
        panel.addView(site, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(panel);
        if (android.os.Build.VERSION.SDK_INT >= 35) panel.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                    | android.view.WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        if (state == null || site.restoreState(state) == null) site.loadUrl(PUBLIC_ROOT + "/");
    }

    private void add(LinearLayout row, String title, Runnable run) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setOnClickListener(view -> run.run());
        row.addView(button, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void openExternal(Uri uri) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)); }
        catch (ActivityNotFoundException ignored) {
            android.widget.Toast.makeText(this, "No browser is available.", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        site.saveState(state);
        super.onSaveInstanceState(state);
    }

    @Override public void onBackPressed() {
        if (site.canGoBack()) site.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        ((android.view.ViewGroup)site.getParent()).removeView(site);
        site.destroy();
        super.onDestroy();
    }
}
