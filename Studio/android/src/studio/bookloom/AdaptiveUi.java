package studio.bookloom;

import android.content.res.Configuration;

/** Window profiles, not OEM forks: compact <600dp, medium <840dp, expanded >=840dp. */
public final class AdaptiveUi {
  public static String profile(int width) {
    return width < 600
        ? "Compact phone"
        : width < 840 ? "Medium / small tablet" : "Expanded tablet / desktop";
  }

  public static boolean landscape(Configuration c) {
    return c.orientation == Configuration.ORIENTATION_LANDSCAPE;
  }

  public static int padding(int width) {
    return Math.max(width < 600 ? 12 : width < 840 ? 24 : 32, (width - 1120) / 2);
  }

  public static int proofHeight(Configuration c) {
    return Math.max(180, Math.min(c.screenHeightDp - 240, c.screenWidthDp >= 600 ? 660 : 430));
  }
}
