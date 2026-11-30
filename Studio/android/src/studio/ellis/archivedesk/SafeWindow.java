package studio.ellis.archivedesk;

import android.app.Activity;
import android.graphics.Insets;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;

/** Keeps the app viewport inside Android's system UI on edge-to-edge devices. */
public final class SafeWindow {
    private SafeWindow() {}

    public static void setContent(Activity activity, View content) {
        activity.setContentView(frame(activity.getWindow(), content));
    }

    public static View frame(Window window, View content) {
        // Before edge-to-edge enforcement, the platform decor fits these windows.
        if (Build.VERSION.SDK_INT < 35) return content;

        int softInputMode = window.getAttributes().softInputMode;
        window.setSoftInputMode((softInputMode & ~WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)
            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        FrameLayout frame = new FrameLayout(content.getContext());
        frame.addView(content, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        frame.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            Insets safe = Insets.max(bars, insets.getInsets(WindowInsets.Type.ime()));
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            // The child viewport already starts inside these edges. Pass only remaining insets.
            return insets.inset(safe.left, safe.top, safe.right, safe.bottom);
        });
        return frame;
    }
}
