package com.termux.app.omni;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

/**
 * Lightweight SharedPreferences store for Termux Premium UI and workflow settings.
 */
public final class OmniPrefs {

    private static final String PREFS_NAME = "termux_omni_prefs";
    public static final String KEY_SHOW_TOP_BAR = "omni_show_top_bar";
    public static final String KEY_SHOW_COMPOSER = "omni_show_composer";
    public static final String KEY_DEFAULT_CANVAS_URL = "omni_canvas_default_url";
    public static final String DEFAULT_CANVAS_URL = "http://localhost:8080";

    private OmniPrefs() {}

    private static SharedPreferences getPrefs(@NonNull Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isShowTopBar(@NonNull Context context) {
        return getPrefs(context).getBoolean(KEY_SHOW_TOP_BAR, true);
    }

    public static void setShowTopBar(@NonNull Context context, boolean show) {
        getPrefs(context).edit().putBoolean(KEY_SHOW_TOP_BAR, show).apply();
    }

    public static boolean isShowComposer(@NonNull Context context) {
        return getPrefs(context).getBoolean(KEY_SHOW_COMPOSER, true);
    }

    public static void setShowComposer(@NonNull Context context, boolean show) {
        getPrefs(context).edit().putBoolean(KEY_SHOW_COMPOSER, show).apply();
    }

    @NonNull
    public static String getDefaultCanvasUrl(@NonNull Context context) {
        String url = getPrefs(context).getString(KEY_DEFAULT_CANVAS_URL, DEFAULT_CANVAS_URL);
        if (url == null || url.trim().isEmpty()) {
            return DEFAULT_CANVAS_URL;
        }
        return url.trim();
    }

    public static void setDefaultCanvasUrl(@NonNull Context context, @NonNull String url) {
        String trimmed = url.trim();
        if (trimmed.isEmpty()) {
            trimmed = DEFAULT_CANVAS_URL;
        } else if (trimmed.startsWith(":")) {
            trimmed = "http://localhost" + trimmed;
        } else if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://") && !trimmed.startsWith("file://")) {
            trimmed = "http://" + trimmed;
        }
        getPrefs(context).edit().putString(KEY_DEFAULT_CANVAS_URL, trimmed).apply();
    }
}
