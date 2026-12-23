package com.termux.app.activities;

import android.content.Context;
import android.os.Bundle;
import android.os.Environment;
import android.widget.EditText;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceDataStore;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.termux.R;
import com.termux.app.models.UserAction;
import com.termux.app.omni.OmniPrefs;
import com.termux.app.omni.OmniThemeManager;
import com.termux.app.omni.ShizukuShellManager;
import com.termux.shared.activities.ReportActivity;
import com.termux.shared.activity.media.AppCompatActivityUtils;
import com.termux.shared.android.AndroidUtils;
import com.termux.shared.android.PackageUtils;
import com.termux.shared.file.FileUtils;
import com.termux.shared.interact.ShareUtils;
import com.termux.shared.models.ReportInfo;
import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.TermuxUtils;
import com.termux.shared.termux.settings.preferences.TermuxAPIAppSharedPreferences;
import com.termux.shared.termux.settings.preferences.TermuxAppSharedPreferences;
import com.termux.shared.termux.settings.preferences.TermuxFloatAppSharedPreferences;
import com.termux.shared.termux.settings.preferences.TermuxTaskerAppSharedPreferences;
import com.termux.shared.termux.settings.preferences.TermuxWidgetAppSharedPreferences;
import com.termux.shared.theme.NightMode;

public class SettingsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        AppCompatActivityUtils.setNightMode(this, NightMode.getAppNightMode().getName(), true);

        setContentView(R.layout.activity_settings);
        if (savedInstanceState == null) {
            getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.settings, new RootPreferencesFragment())
                .commit();
        }

        AppCompatActivityUtils.setToolbar(this, com.termux.shared.R.id.toolbar);
        AppCompatActivityUtils.setShowBackButtonInActionBar(this, true);
    }

    @Override
    public boolean onSupportNavigateUp() {
        onBackPressed();
        return true;
    }

    public static class RootPreferencesFragment extends PreferenceFragmentCompat {
        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            Context context = getContext();
            if (context == null) return;

            PreferenceManager preferenceManager = getPreferenceManager();
            preferenceManager.setPreferenceDataStore(UnifiedSettingsDataStore.getInstance(context));

            setPreferencesFromResource(R.xml.root_preferences, rootKey);

            configureOmniPreferences(context);

            new Thread() {
                @Override
                public void run() {
                    boolean anyPlugin = false;
                    anyPlugin |= configureTermuxAPIPreference(context);
                    anyPlugin |= configureTermuxFloatPreference(context);
                    anyPlugin |= configureTermuxTaskerPreference(context);
                    anyPlugin |= configureTermuxWidgetPreference(context);

                    final boolean showPluginsCategory = anyPlugin;
                    if (getActivity() != null) {
                        getActivity().runOnUiThread(() -> {
                            PreferenceCategory pluginsCategory = findPreference("plugins");
                            if (pluginsCategory != null) {
                                pluginsCategory.setVisible(showPluginsCategory);
                            }
                        });
                    }

                    configureAboutPreference(context);
                    configureDonatePreference(context);
                }
            }.start();
        }

        @Override
        public void onResume() {
            super.onResume();
            Context context = getContext();
            if (context != null) {
                refreshShizukuSummary();
                refreshCanvasUrlSummary(context);
            }
        }

        private void configureOmniPreferences(@NonNull Context context) {
            Preference themePref = findPreference("omni_theme");
            if (themePref != null) {
                themePref.setOnPreferenceClickListener(preference -> {
                    OmniThemeManager.showThemePickerDialog(context);
                    return true;
                });
            }

            Preference canvasUrlPref = findPreference("omni_canvas_default_url");
            if (canvasUrlPref != null) {
                canvasUrlPref.setSummary(OmniPrefs.getDefaultCanvasUrl(context));
                canvasUrlPref.setOnPreferenceClickListener(preference -> {
                    showDefaultCanvasUrlDialog(context, canvasUrlPref);
                    return true;
                });
            }

            Preference shizukuPref = findPreference("omni_shizuku_status");
            if (shizukuPref != null) {
                shizukuPref.setSummary(ShizukuShellManager.getStatusLabel());
                shizukuPref.setOnPreferenceClickListener(preference -> {
                    if (!ShizukuShellManager.isShizukuRunningStatic()) {
                        Toast.makeText(context, "Start Shizuku service first (Wireless Debugging or ADB)", Toast.LENGTH_LONG).show();
                    } else if (ShizukuShellManager.hasShizukuPermissionStatic()) {
                        Toast.makeText(context, "Shizuku is ready. Launch it from Quick Controls (⋯) or the drawer.", Toast.LENGTH_SHORT).show();
                    } else {
                        try {
                            rikka.shizuku.Shizuku.requestPermission(20001);
                        } catch (Throwable t) {
                            Toast.makeText(context, "Open the Shizuku app to grant permission to Termux Premium", Toast.LENGTH_LONG).show();
                        }
                    }
                    refreshShizukuSummary();
                    return true;
                });
            }
        }

        private void refreshShizukuSummary() {
            Preference shizukuPref = findPreference("omni_shizuku_status");
            if (shizukuPref != null) {
                shizukuPref.setSummary(ShizukuShellManager.getStatusLabel());
            }
        }

        private void refreshCanvasUrlSummary(@NonNull Context context) {
            Preference canvasUrlPref = findPreference("omni_canvas_default_url");
            if (canvasUrlPref != null) {
                canvasUrlPref.setSummary(OmniPrefs.getDefaultCanvasUrl(context));
            }
        }

        private void showDefaultCanvasUrlDialog(@NonNull Context context, @NonNull Preference pref) {
            final String[] presets = new String[] {
                "http://localhost:3000",
                "http://localhost:5173",
                "http://localhost:8000",
                "http://localhost:8080",
                "Custom URL..."
            };

            new MaterialAlertDialogBuilder(context)
                .setTitle("Default Canvas URL")
                .setItems(presets, (dialog, which) -> {
                    if (which == presets.length - 1) {
                        showCustomCanvasUrlInputDialog(context, pref);
                    } else {
                        OmniPrefs.setDefaultCanvasUrl(context, presets[which]);
                        pref.setSummary(OmniPrefs.getDefaultCanvasUrl(context));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        }

        private void showCustomCanvasUrlInputDialog(@NonNull Context context, @NonNull Preference pref) {
            EditText input = new EditText(context);
            input.setSingleLine(true);
            input.setText(OmniPrefs.getDefaultCanvasUrl(context));
            input.setSelection(input.getText().length());
            int pad = (int) (20 * context.getResources().getDisplayMetrics().density);
            input.setPadding(pad, pad / 2, pad, pad / 2);

            new MaterialAlertDialogBuilder(context)
                .setTitle("Custom Canvas URL")
                .setView(input)
                .setPositiveButton("Save", (dialog, which) -> {
                    OmniPrefs.setDefaultCanvasUrl(context, input.getText().toString());
                    pref.setSummary(OmniPrefs.getDefaultCanvasUrl(context));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        }

        private boolean configureTermuxAPIPreference(@NonNull Context context) {
            Preference termuxAPIPreference = findPreference("termux_api");
            if (termuxAPIPreference != null) {
                TermuxAPIAppSharedPreferences preferences = TermuxAPIAppSharedPreferences.build(context, false);
                boolean visible = preferences != null;
                termuxAPIPreference.setVisible(visible);
                return visible;
            }
            return false;
        }

        private boolean configureTermuxFloatPreference(@NonNull Context context) {
            Preference termuxFloatPreference = findPreference("termux_float");
            if (termuxFloatPreference != null) {
                TermuxFloatAppSharedPreferences preferences = TermuxFloatAppSharedPreferences.build(context, false);
                boolean visible = preferences != null;
                termuxFloatPreference.setVisible(visible);
                return visible;
            }
            return false;
        }

        private boolean configureTermuxTaskerPreference(@NonNull Context context) {
            Preference termuxTaskerPreference = findPreference("termux_tasker");
            if (termuxTaskerPreference != null) {
                TermuxTaskerAppSharedPreferences preferences = TermuxTaskerAppSharedPreferences.build(context, false);
                boolean visible = preferences != null;
                termuxTaskerPreference.setVisible(visible);
                return visible;
            }
            return false;
        }

        private boolean configureTermuxWidgetPreference(@NonNull Context context) {
            Preference termuxWidgetPreference = findPreference("termux_widget");
            if (termuxWidgetPreference != null) {
                TermuxWidgetAppSharedPreferences preferences = TermuxWidgetAppSharedPreferences.build(context, false);
                boolean visible = preferences != null;
                termuxWidgetPreference.setVisible(visible);
                return visible;
            }
            return false;
        }

        private void configureAboutPreference(@NonNull Context context) {
            Preference aboutPreference = findPreference("about");
            if (aboutPreference != null) {
                aboutPreference.setOnPreferenceClickListener(preference -> {
                    new Thread() {
                        @Override
                        public void run() {
                            String title = "About";

                            StringBuilder aboutString = new StringBuilder();
                            aboutString.append(TermuxUtils.getAppInfoMarkdownString(context, TermuxUtils.AppInfoMode.TERMUX_AND_PLUGIN_PACKAGES));
                            aboutString.append("\n\n").append(AndroidUtils.getDeviceInfoMarkdownString(context, true));
                            aboutString.append("\n\n").append(TermuxUtils.getImportantLinksMarkdownString(context));

                            String userActionName = UserAction.ABOUT.getName();

                            ReportInfo reportInfo = new ReportInfo(userActionName,
                                TermuxConstants.TERMUX_APP.TERMUX_SETTINGS_ACTIVITY_NAME, title);
                            reportInfo.setReportString(aboutString.toString());
                            reportInfo.setReportSaveFileLabelAndPath(userActionName,
                                Environment.getExternalStorageDirectory() + "/" +
                                    FileUtils.sanitizeFileName(TermuxConstants.TERMUX_APP_NAME + "-" + userActionName + ".log", true, true));

                            ReportActivity.startReportActivity(context, reportInfo);
                        }
                    }.start();

                    return true;
                });
            }
        }

        private void configureDonatePreference(@NonNull Context context) {
            Preference donatePreference = findPreference("donate");
            if (donatePreference != null) {
                String signingCertificateSHA256Digest = PackageUtils.getSigningCertificateSHA256DigestForPackage(context);
                if (signingCertificateSHA256Digest != null) {
                    String apkRelease = TermuxUtils.getAPKRelease(signingCertificateSHA256Digest);
                    if (apkRelease == null || apkRelease.equals(TermuxConstants.APK_RELEASE_GOOGLE_PLAYSTORE_SIGNING_CERTIFICATE_SHA256_DIGEST)) {
                        donatePreference.setVisible(false);
                        return;
                    } else {
                        donatePreference.setVisible(true);
                    }
                }

                donatePreference.setOnPreferenceClickListener(preference -> {
                    ShareUtils.openUrl(context, TermuxConstants.TERMUX_DONATE_URL);
                    return true;
                });
            }
        }
    }

    static class UnifiedSettingsDataStore extends PreferenceDataStore {

        private final Context mContext;
        private final TermuxAppSharedPreferences mPreferences;
        private static UnifiedSettingsDataStore mInstance;

        private UnifiedSettingsDataStore(@NonNull Context context) {
            mContext = context.getApplicationContext();
            mPreferences = TermuxAppSharedPreferences.build(mContext, true);
        }

        public static synchronized UnifiedSettingsDataStore getInstance(@NonNull Context context) {
            if (mInstance == null) {
                mInstance = new UnifiedSettingsDataStore(context);
            }
            return mInstance;
        }

        @Override
        public void putBoolean(String key, boolean value) {
            if (key == null) return;
            switch (key) {
                case OmniPrefs.KEY_SHOW_TOP_BAR:
                    OmniPrefs.setShowTopBar(mContext, value);
                    break;
                case OmniPrefs.KEY_SHOW_COMPOSER:
                    OmniPrefs.setShowComposer(mContext, value);
                    break;
                case "show_terminal_toolbar":
                    if (mPreferences != null) mPreferences.setShowTerminalToolbar(value);
                    break;
                case "soft_keyboard_enabled":
                    if (mPreferences != null) mPreferences.setSoftKeyboardEnabled(value);
                    break;
                case "soft_keyboard_enabled_only_if_no_hardware":
                    if (mPreferences != null) mPreferences.setSoftKeyboardEnabledOnlyIfNoHardware(value);
                    break;
                case "terminal_margin_adjustment":
                    if (mPreferences != null) mPreferences.setTerminalMarginAdjustment(value);
                    break;
                case "keep_screen_on":
                    if (mPreferences != null) mPreferences.setKeepScreenOn(value);
                    break;
                default:
                    break;
            }
        }

        @Override
        public boolean getBoolean(String key, boolean defValue) {
            if (key == null) return defValue;
            switch (key) {
                case OmniPrefs.KEY_SHOW_TOP_BAR:
                    return OmniPrefs.isShowTopBar(mContext);
                case OmniPrefs.KEY_SHOW_COMPOSER:
                    return OmniPrefs.isShowComposer(mContext);
                case "show_terminal_toolbar":
                    return mPreferences != null ? mPreferences.shouldShowTerminalToolbar() : defValue;
                case "soft_keyboard_enabled":
                    return mPreferences != null ? mPreferences.isSoftKeyboardEnabled() : defValue;
                case "soft_keyboard_enabled_only_if_no_hardware":
                    return mPreferences != null ? mPreferences.isSoftKeyboardEnabledOnlyIfNoHardware() : defValue;
                case "terminal_margin_adjustment":
                    return mPreferences != null ? mPreferences.isTerminalMarginAdjustmentEnabled() : defValue;
                case "keep_screen_on":
                    return mPreferences != null ? mPreferences.shouldKeepScreenOn() : defValue;
                default:
                    return defValue;
            }
        }
    }
}
