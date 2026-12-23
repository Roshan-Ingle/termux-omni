package com.termux.app.omni;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import androidx.core.content.ContextCompat;
import com.termux.R;
import android.os.Build;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.app.TermuxActivity;
import com.termux.shared.logger.Logger;
import com.termux.shared.termux.TermuxConstants;
import com.termux.terminal.TerminalSession;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import rikka.shizuku.Shizuku;

/**
 * Manages Shizuku binder lifecycle, permission requests, and one-tap UID 2000 (shell)
 * session launching via rish extracted from the installed Shizuku app.
 */
public class ShizukuShellManager {

    private static final String LOG_TAG = "ShizukuShellManager";
    private static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";
    private static final int SHIZUKU_PERMISSION_REQUEST_CODE = 20001;

    private final TermuxActivity mActivity;
    private Button mStatusButton;
    private boolean mLaunchAfterGrant = false;

    private final Shizuku.OnBinderReceivedListener mBinderReceivedListener;
    private final Shizuku.OnBinderDeadListener mBinderDeadListener;
    private final Shizuku.OnRequestPermissionResultListener mPermissionResultListener;

    public ShizukuShellManager(@NonNull TermuxActivity activity) {
        this.mActivity = activity;
        this.mBinderReceivedListener = () -> {
            Logger.logDebug(LOG_TAG, "Shizuku binder received");
            mActivity.runOnUiThread(this::updateButtonState);
        };
        this.mBinderDeadListener = () -> {
            Logger.logDebug(LOG_TAG, "Shizuku binder dead");
            mActivity.runOnUiThread(this::updateButtonState);
        };
        this.mPermissionResultListener = (requestCode, grantResult) -> {
            if (requestCode != SHIZUKU_PERMISSION_REQUEST_CODE) return;
            boolean granted = grantResult == PackageManager.PERMISSION_GRANTED;
            mActivity.runOnUiThread(() -> {
                updateButtonState();
                if (granted && mLaunchAfterGrant) {
                    mLaunchAfterGrant = false;
                    launchShizukuShell();
                } else if (!granted) {
                    mLaunchAfterGrant = false;
                    mActivity.showToast("Shizuku permission denied", true);
                }
            });
        };
    }

    public void attach(@Nullable Button statusButton) {
        this.mStatusButton = statusButton;
        Shizuku.addBinderReceivedListenerSticky(mBinderReceivedListener);
        Shizuku.addBinderDeadListener(mBinderDeadListener);
        Shizuku.addRequestPermissionResultListener(mPermissionResultListener);
        if (mStatusButton != null) {
            mStatusButton.setOnClickListener(v -> onShizukuButtonClicked());
        }
        updateButtonState();
    }

    public void detach() {
        Shizuku.removeBinderReceivedListener(mBinderReceivedListener);
        Shizuku.removeBinderDeadListener(mBinderDeadListener);
        Shizuku.removeRequestPermissionResultListener(mPermissionResultListener);
        mStatusButton = null;
    }

    public static boolean isShizukuRunningStatic() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean hasShizukuPermissionStatic() {
        try {
            return isShizukuRunningStatic()
                && !Shizuku.isPreV11()
                && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static String getStatusLabel() {
        if (hasShizukuPermissionStatic()) {
            return "Ready · Tap to launch shell";
        } else if (isShizukuRunningStatic()) {
            return "Running · Tap to grant permission";
        } else {
            return "Offline · Start Shizuku service first";
        }
    }

    public boolean isShizukuRunning() {
        return isShizukuRunningStatic();
    }

    public boolean hasShizukuPermission() {
        return hasShizukuPermissionStatic();
    }

    public void updateButtonState() {
        if (mStatusButton == null) return;
        if (hasShizukuPermission()) {
            mStatusButton.setText("Shizuku · Ready");
            mStatusButton.setBackgroundTintList(ColorStateList.valueOf(
                ContextCompat.getColor(mActivity, R.color.m3_ready_container)));
            mStatusButton.setTextColor(
                ContextCompat.getColor(mActivity, R.color.m3_ready_on_container));
        } else if (isShizukuRunning()) {
            mStatusButton.setText("Shizuku · Grant");
            mStatusButton.setBackgroundTintList(ColorStateList.valueOf(
                ContextCompat.getColor(mActivity, R.color.m3_warn_container)));
            mStatusButton.setTextColor(
                ContextCompat.getColor(mActivity, R.color.m3_warn_on_container));
        } else {
            mStatusButton.setText("Shizuku · Off");
            mStatusButton.setBackgroundTintList(ColorStateList.valueOf(
                ContextCompat.getColor(mActivity, R.color.m3_surface_container)));
            mStatusButton.setTextColor(
                ContextCompat.getColor(mActivity, R.color.m3_on_surface_variant));
        }
    }

    public void onShizukuButtonClicked() {
        if (!isShizukuRunning()) {
            mActivity.showToast("Start Shizuku service first (Wireless Debugging or ADB)", true);
            return;
        }
        if (Shizuku.isPreV11()) {
            mActivity.showToast("Shizuku v11+ is required", true);
            return;
        }
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            launchShizukuShell();
        } else if (Shizuku.shouldShowRequestPermissionRationale()) {
            mActivity.showToast("Enable Shizuku permission for Termux Premium in Shizuku app", true);
        } else {
            mLaunchAfterGrant = true;
            Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE);
        }
    }

    public void launchShizukuShell() {
        TerminalSession session = mActivity.getCurrentSession();
        if (session == null || !session.isRunning()) {
            mActivity.showToast("No active terminal session", true);
            return;
        }

        new Thread(() -> {
            try {
                File rishScript = prepareRishEnvironment(mActivity);
                mActivity.runOnUiThread(() -> {
                    TerminalSession current = mActivity.getCurrentSession();
                    if (current != null && current.isRunning()) {
                        String cmd = "\"" + rishScript.getAbsolutePath() + "\"\n";
                        current.write(cmd);
                        mActivity.showToast("Launching UID 2000 Shizuku shell...", false);
                    }
                });
            } catch (Exception e) {
                Logger.logStackTraceWithMessage(LOG_TAG, "Failed to prepare rish", e);
                mActivity.runOnUiThread(() ->
                    mActivity.showToast("Shizuku rish setup failed: " + e.getMessage(), true));
            }
        }).start();
    }

    @NonNull
    public static File prepareRishEnvironment(@NonNull Context context) throws Exception {
        File omniBinDir = new File(TermuxConstants.TERMUX_HOME_DIR_PATH, ".termux/omni-bin");
        if (!omniBinDir.exists() && !omniBinDir.mkdirs()) {
            throw new IllegalStateException("Could not create " + omniBinDir.getAbsolutePath());
        }

        File dexFile = new File(omniBinDir, "rish_shizuku.dex");
        extractRishDexFromShizukuApk(context, dexFile);

        File rishFile = new File(omniBinDir, "rish");
        String pkgName = context.getPackageName();
        String rishContent =
            "#!/system/bin/sh\n" +
            "BASEDIR=$(dirname \"$0\")\n" +
            "DEX=\"$BASEDIR/rish_shizuku.dex\"\n" +
            "if [ ! -f \"$DEX\" ]; then\n" +
            "  echo \"Missing rish_shizuku.dex\" >&2\n" +
            "  exit 1\n" +
            "fi\n" +
            "if [ \"$(getprop ro.build.version.sdk)\" -ge 34 ]; then\n" +
            "  chmod 400 \"$DEX\" 2>/dev/null || true\n" +
            "fi\n" +
            "export RISH_APPLICATION_ID=\"" + pkgName + "\"\n" +
            "exec /system/bin/app_process -Djava.class.path=\"$DEX\" /system/bin --nice-name=rish rikka.shizuku.shell.ShizukuShellLoader \"$@\"\n";

        try (FileOutputStream fos = new FileOutputStream(rishFile)) {
            fos.write(rishContent.getBytes(StandardCharsets.UTF_8));
        }
        //noinspection ResultOfMethodCallIgnored
        rishFile.setExecutable(true, false);
        //noinspection ResultOfMethodCallIgnored
        rishFile.setReadable(true, false);
        return rishFile;
    }

    private static void extractRishDexFromShizukuApk(@NonNull Context context, @NonNull File targetDex) throws Exception {
        ApplicationInfo appInfo;
        try {
            appInfo = context.getPackageManager().getApplicationInfo(SHIZUKU_PACKAGE, 0);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException("Shizuku app (" + SHIZUKU_PACKAGE + ") is not installed");
        }

        if (targetDex.exists()) {
            // Make writable temporarily before replacing
            //noinspection ResultOfMethodCallIgnored
            targetDex.setWritable(true, true);
        }

        try (ZipFile zipFile = new ZipFile(appInfo.sourceDir)) {
            ZipEntry entry = zipFile.getEntry("assets/rish_shizuku.dex");
            if (entry == null) {
                throw new IllegalStateException("assets/rish_shizuku.dex not found inside Shizuku APK");
            }
            try (InputStream is = zipFile.getInputStream(entry);
                 FileOutputStream fos = new FileOutputStream(targetDex)) {
                byte[] buf = new byte[8192];
                int read;
                while ((read = is.read(buf)) != -1) {
                    fos.write(buf, 0, read);
                }
            }
        }

        // Android 14+ requires dynamically loaded DEX files to be read-only
        if (Build.VERSION.SDK_INT >= 34) {
            //noinspection ResultOfMethodCallIgnored
            targetDex.setWritable(false, false);
        }
        //noinspection ResultOfMethodCallIgnored
        targetDex.setReadable(true, false);
    }
}
