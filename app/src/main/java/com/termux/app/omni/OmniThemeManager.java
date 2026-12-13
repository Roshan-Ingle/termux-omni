package com.termux.app.omni;

import android.app.Activity;
import android.content.res.AssetManager;

import androidx.annotation.NonNull;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.termux.app.TermuxActivity;
import com.termux.shared.logger.Logger;
import com.termux.shared.termux.TermuxConstants;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Built-in Termux:Styling replacement that bundles curated color schemes in assets/omni-themes/
 * and applies them directly to ~/.termux/colors.properties without external plugin APKs.
 */
public class OmniThemeManager {

    private static final String LOG_TAG = "OmniThemeManager";
    private static final String THEMES_ASSET_DIR = "omni-themes";

    public static void showThemePickerDialog(@NonNull TermuxActivity activity) {
        AssetManager assets = activity.getAssets();
        String[] files;
        try {
            files = assets.list(THEMES_ASSET_DIR);
        } catch (Exception e) {
            Logger.logStackTraceWithMessage(LOG_TAG, "Failed to list bundled themes", e);
            activity.showToast("Failed to load bundled themes", true);
            return;
        }

        if (files == null || files.length == 0) {
            activity.showToast("No bundled themes found", true);
            return;
        }

        Arrays.sort(files);
        List<String> labels = new ArrayList<>();
        List<String> assetFiles = new ArrayList<>();
        for (String f : files) {
            if (f.endsWith(".properties")) {
                assetFiles.add(f);
                labels.add(f.replace(".properties", "").replace("_", " "));
            }
        }
        labels.add("Reset to Default Colors");

        new MaterialAlertDialogBuilder(activity)
            .setTitle("Termux Omni Themes")
            .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                if (which == assetFiles.size()) {
                    resetColors(activity);
                } else {
                    applyThemeAsset(activity, assetFiles.get(which), labels.get(which));
                }
            })
            .setNegativeButton(android.R.string.cancel, null)
            .show();
    }

    private static void applyThemeAsset(@NonNull TermuxActivity activity, @NonNull String assetFileName, @NonNull String label) {
        try {
            File termuxDir = new File(TermuxConstants.TERMUX_HOME_DIR_PATH, ".termux");
            if (!termuxDir.exists() && !termuxDir.mkdirs()) {
                throw new IllegalStateException("Cannot create ~/.termux directory");
            }
            File colorsFile = new File(termuxDir, "colors.properties");
            try (InputStream is = activity.getAssets().open(THEMES_ASSET_DIR + "/" + assetFileName);
                 FileOutputStream fos = new FileOutputStream(colorsFile)) {
                byte[] buf = new byte[4096];
                int read;
                while ((read = is.read(buf)) != -1) {
                    fos.write(buf, 0, read);
                }
            }
            TermuxActivity.updateTermuxActivityStyling(activity, true);
            activity.showToast("Applied theme: " + label, false);
        } catch (Exception e) {
            Logger.logStackTraceWithMessage(LOG_TAG, "Failed to apply theme " + assetFileName, e);
            activity.showToast("Failed to apply theme: " + e.getMessage(), true);
        }
    }

    private static void resetColors(@NonNull TermuxActivity activity) {
        File colorsFile = new File(TermuxConstants.TERMUX_HOME_DIR_PATH, ".termux/colors.properties");
        if (colorsFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            colorsFile.delete();
        }
        TermuxActivity.updateTermuxActivityStyling(activity, true);
        activity.showToast("Reset terminal colors to default", false);
    }
}
