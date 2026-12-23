package com.termux.app.omni;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.termux.R;
import com.termux.shared.logger.Logger;
import com.termux.shared.termux.TermuxConstants;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Lightweight local loopback HTTP API bridge embedded inside TermuxService.
 * Exposes native Android capabilities (Battery, Clipboard, Toast, Vibrate, Wi-Fi,
 * Notification, and Canvas URL opening) to CLI wrappers in ~/.termux/omni-bin/
 * without requiring the separate Termux:API plugin APK.
 */
public class OmniApiServer {

    private static final String LOG_TAG = "OmniApiServer";
    public static final String ACTION_OPEN_CANVAS = "com.termux.omni.ACTION_OPEN_CANVAS";
    public static final String EXTRA_CANVAS_URL = "url";
    private static final String OMNI_NOTIFY_CHANNEL = "termux_omni_api_notifications";

    private final Context mContext;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private ServerSocket mServerSocket;
    private Thread mServerThread;
    private volatile boolean mRunning = false;
    private String mAuthToken;
    private int mPort = -1;

    public OmniApiServer(@NonNull Context context) {
        this.mContext = context.getApplicationContext();
    }

    public synchronized void start() {
        if (mRunning) return;
        mAuthToken = generateToken();
        mRunning = true;
        mServerThread = new Thread(this::runServer, "OmniApiServer");
        mServerThread.setDaemon(true);
        mServerThread.start();
    }

    public synchronized void stop() {
        mRunning = false;
        if (mServerSocket != null) {
            try {
                mServerSocket.close();
            } catch (Exception ignored) {
            }
            mServerSocket = null;
        }
    }

    private void runServer() {
        try {
            mServerSocket = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
            mPort = mServerSocket.getLocalPort();
            writeEnvAndCliWrappers(mPort, mAuthToken);
            Logger.logInfo(LOG_TAG, "OmniApiServer listening on 127.0.0.1:" + mPort);

            while (mRunning) {
                Socket client = mServerSocket.accept();
                new Thread(() -> handleClient(client), "OmniApiClient").start();
            }
        } catch (Exception e) {
            if (mRunning) {
                Logger.logStackTraceWithMessage(LOG_TAG, "OmniApiServer stopped with error", e);
            }
        }
    }

    private void handleClient(@NonNull Socket socket) {
        try (Socket s = socket;
             BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
             OutputStream out = s.getOutputStream()) {

            s.setSoTimeout(3000);
            String requestLine = in.readLine();
            if (requestLine == null || requestLine.isEmpty()) return;

            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            String rawTarget = parts[1];

            String providedToken = "";
            String line;
            while ((line = in.readLine()) != null && !line.isEmpty()) {
                int idx = line.indexOf(':');
                if (idx > 0 && "x-omni-token".equalsIgnoreCase(line.substring(0, idx).trim())) {
                    providedToken = line.substring(idx + 1).trim();
                }
            }

            if (!mAuthToken.equals(providedToken)) {
                sendResponse(out, 403, "application/json", "{\"error\":\"unauthorized\"}\n");
                return;
            }

            String path = rawTarget;
            Map<String, String> query = new HashMap<>();
            int qIdx = rawTarget.indexOf('?');
            if (qIdx >= 0) {
                path = rawTarget.substring(0, qIdx);
                parseQuery(rawTarget.substring(qIdx + 1), query);
            }

            String body;
            switch (path) {
                case "/battery":
                    body = handleBattery();
                    break;
                case "/toast":
                    body = handleToast(query.get("text"));
                    break;
                case "/vibrate":
                    body = handleVibrate(query.get("ms"));
                    break;
                case "/clipboard/get":
                    body = handleClipboardGet();
                    break;
                case "/clipboard/set":
                    body = handleClipboardSet(query.get("text"));
                    break;
                case "/wifi":
                    body = handleWifi();
                    break;
                case "/notify":
                    body = handleNotify(query.get("title"), query.get("text"));
                    break;
                case "/canvas/open":
                    body = handleOpenCanvas(query.get("url"));
                    break;
                default:
                    sendResponse(out, 404, "application/json", "{\"error\":\"unknown_endpoint\"}\n");
                    return;
            }
            sendResponse(out, 200, "application/json", body + "\n");
        } catch (Exception e) {
            Logger.logDebug(LOG_TAG, "Client error: " + e.getMessage());
        }
    }

    private String handleBattery() throws Exception {
        Intent status = mContext.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        JSONObject obj = new JSONObject();
        if (status != null) {
            int level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int pct = (level >= 0 && scale > 0) ? (int) ((level * 100f) / scale) : -1;
            int temp = status.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
            int plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            obj.put("percentage", pct);
            obj.put("temperature_c", temp / 10.0);
            obj.put("plugged", plugged != 0);
        }
        return obj.toString();
    }

    private String handleToast(String text) {
        final String msg = text != null ? text : "";
        mMainHandler.post(() -> Toast.makeText(mContext, msg, Toast.LENGTH_SHORT).show());
        return "{\"ok\":true}";
    }

    private String handleVibrate(String msStr) {
        long ms = 200L;
        try {
            if (msStr != null) ms = Math.max(10L, Math.min(5000L, Long.parseLong(msStr)));
        } catch (NumberFormatException ignored) {
        }
        Vibrator v = (Vibrator) mContext.getSystemService(Context.VIBRATOR_SERVICE);
        if (v != null && v.hasVibrator()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                //noinspection deprecation
                v.vibrate(ms);
            }
        }
        return "{\"ok\":true,\"ms\":" + ms + "}";
    }

    private String handleClipboardGet() throws Exception {
        AtomicReference<String> ref = new AtomicReference<>("");
        CountDownLatch latch = new CountDownLatch(1);
        mMainHandler.post(() -> {
            try {
                ClipboardManager cm = (ClipboardManager) mContext.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip()) {
                    ClipData clip = cm.getPrimaryClip();
                    if (clip != null && clip.getItemCount() > 0 && clip.getItemAt(0).getText() != null) {
                        ref.set(clip.getItemAt(0).getText().toString());
                    }
                }
            } finally {
                latch.countDown();
            }
        });
        latch.await(2, TimeUnit.SECONDS);
        JSONObject obj = new JSONObject();
        obj.put("text", ref.get());
        return obj.toString();
    }

    private String handleClipboardSet(String text) {
        final String value = text != null ? text : "";
        mMainHandler.post(() -> {
            ClipboardManager cm = (ClipboardManager) mContext.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Termux Premium", value));
            }
        });
        return "{\"ok\":true}";
    }

    private String handleWifi() throws Exception {
        JSONObject obj = new JSONObject();
        WifiManager wm = (WifiManager) mContext.getSystemService(Context.WIFI_SERVICE);
        if (wm != null) {
            WifiInfo info = wm.getConnectionInfo();
            if (info != null) {
                obj.put("ssid", info.getSSID());
                obj.put("link_speed_mbps", info.getLinkSpeed());
                obj.put("rssi", info.getRssi());
                int ip = info.getIpAddress();
                String ipStr = (ip & 0xff) + "." + ((ip >> 8) & 0xff) + "." + ((ip >> 16) & 0xff) + "." + ((ip >> 24) & 0xff);
                obj.put("ip", ipStr);
            }
        }
        return obj.toString();
    }

    private String handleNotify(String title, String text) {
        NotificationManager nm = (NotificationManager) mContext.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                    OMNI_NOTIFY_CHANNEL, "Termux Premium API", NotificationManager.IMPORTANCE_DEFAULT);
                nm.createNotificationChannel(ch);
            }
            Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(mContext, OMNI_NOTIFY_CHANNEL)
                : new Notification.Builder(mContext);
            builder.setSmallIcon(R.drawable.ic_service_notification)
                .setContentTitle(title != null ? title : "Termux Premium")
                .setContentText(text != null ? text : "")
                .setAutoCancel(true);
            nm.notify((int) (System.currentTimeMillis() & 0xffff), builder.build());
        }
        return "{\"ok\":true}";
    }

    private String handleOpenCanvas(String url) {
        Intent intent = new Intent(ACTION_OPEN_CANVAS);
        intent.setPackage(mContext.getPackageName());
        intent.putExtra(EXTRA_CANVAS_URL, url != null ? url : "http://localhost:8080");
        mContext.sendBroadcast(intent);
        return "{\"ok\":true}";
    }

    private void sendResponse(OutputStream out, int code, String contentType, String body) throws Exception {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String header = "HTTP/1.1 " + code + " OK\r\n" +
            "Content-Type: " + contentType + "\r\n" +
            "Content-Length: " + bytes.length + "\r\n" +
            "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.flush();
    }

    private void parseQuery(String qs, Map<String, String> out) {
        for (String pair : qs.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                try {
                    String k = URLDecoder.decode(pair.substring(0, eq), "UTF-8");
                    String v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                    out.put(k, v);
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void writeEnvAndCliWrappers(int port, String token) {
        try {
            File termuxDir = new File(TermuxConstants.TERMUX_HOME_DIR_PATH, ".termux");
            File binDir = new File(termuxDir, "omni-bin");
            if (!binDir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                binDir.mkdirs();
            }

            File envFile = new File(termuxDir, ".omni_api_env");
            String envContent = "OMNI_API_PORT=" + port + "\nOMNI_API_TOKEN=" + token + "\n";
            try (FileOutputStream fos = new FileOutputStream(envFile)) {
                fos.write(envContent.getBytes(StandardCharsets.UTF_8));
            }
            //noinspection ResultOfMethodCallIgnored
            envFile.setReadable(false, false);
            //noinspection ResultOfMethodCallIgnored
            envFile.setReadable(true, true);

            String helperHeader =
                "#!/data/data/com.termux/files/usr/bin/sh\n" +
                ". \"$HOME/.termux/.omni_api_env\"\n";

            writeScript(binDir, "omni-battery", helperHeader +
                "curl -s -H \"X-Omni-Token: $OMNI_API_TOKEN\" \"http://127.0.0.1:$OMNI_API_PORT/battery\"\n");
            writeScript(binDir, "omni-wifi", helperHeader +
                "curl -s -H \"X-Omni-Token: $OMNI_API_TOKEN\" \"http://127.0.0.1:$OMNI_API_PORT/wifi\"\n");
            writeScript(binDir, "omni-clipboard-get", helperHeader +
                "curl -s -H \"X-Omni-Token: $OMNI_API_TOKEN\" \"http://127.0.0.1:$OMNI_API_PORT/clipboard/get\"\n");
            writeScript(binDir, "omni-clipboard-set", helperHeader +
                "curl -s -G -H \"X-Omni-Token: $OMNI_API_TOKEN\" --data-urlencode \"text=$*\" \"http://127.0.0.1:$OMNI_API_PORT/clipboard/set\"\n");
            writeScript(binDir, "omni-toast", helperHeader +
                "curl -s -G -H \"X-Omni-Token: $OMNI_API_TOKEN\" --data-urlencode \"text=$*\" \"http://127.0.0.1:$OMNI_API_PORT/toast\"\n");
            writeScript(binDir, "omni-vibrate", helperHeader +
                "curl -s -H \"X-Omni-Token: $OMNI_API_TOKEN\" \"http://127.0.0.1:$OMNI_API_PORT/vibrate?ms=${1:-200}\"\n");
            writeScript(binDir, "omni-notify", helperHeader +
                "curl -s -G -H \"X-Omni-Token: $OMNI_API_TOKEN\" --data-urlencode \"title=${1:-Termux Premium}\" --data-urlencode \"text=${2:-}\" \"http://127.0.0.1:$OMNI_API_PORT/notify\"\n");
            writeScript(binDir, "omni-open-canvas", helperHeader +
                "curl -s -G -H \"X-Omni-Token: $OMNI_API_TOKEN\" --data-urlencode \"url=${1:-http://localhost:8080}\" \"http://127.0.0.1:$OMNI_API_PORT/canvas/open\"\n");
        } catch (Exception e) {
            Logger.logStackTraceWithMessage(LOG_TAG, "Failed to install omni-bin CLI wrappers", e);
        }
    }

    private void writeScript(File dir, String name, String content) throws Exception {
        File f = new File(dir, name);
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
        }
        //noinspection ResultOfMethodCallIgnored
        f.setExecutable(true, false);
        //noinspection ResultOfMethodCallIgnored
        f.setReadable(true, false);
    }

    private String generateToken() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder(32);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
