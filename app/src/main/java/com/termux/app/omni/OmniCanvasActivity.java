package com.termux.app.omni;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.termux.R;

/**
 * Full-screen Canvas Activity launched as a separate document tab in Android Recent Apps
 * (like Chrome tabs), with zero split-screen clamping.
 */
public class OmniCanvasActivity extends AppCompatActivity {

    public static final String EXTRA_URL = "com.termux.omni.EXTRA_CANVAS_URL";

    private WebView mWebView;
    private EditText mUrlInput;

    public static void launchNewTab(@NonNull Context context, @Nullable String url) {
        Intent intent = new Intent(context, OmniCanvasActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        if (!(context instanceof android.app.Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        String target = (url != null && !url.trim().isEmpty())
            ? url.trim()
            : OmniPrefs.getDefaultCanvasUrl(context);
        intent.putExtra(EXTRA_URL, target);
        // Unique data URI ensures Android treats each launch as a distinct Recent Apps tab
        intent.setData(Uri.parse("termux-canvas://tab/" + System.currentTimeMillis()));
        context.startActivity(intent);
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_omni_canvas);

        mWebView = findViewById(R.id.canvas_webview);
        mUrlInput = findViewById(R.id.canvas_url_input);

        mWebView.setBackgroundColor(Color.BLACK);

        WebSettings settings = mWebView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setAllowFileAccess(true);

        mWebView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onReceivedTitle(WebView view, String title) {
                updateRecentsLabel(title, view.getUrl());
            }
        });

        mWebView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return false;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                if (url != null && !url.startsWith("data:") && !url.equals("about:blank")) {
                    mUrlInput.setText(url);
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (url != null && !url.startsWith("data:") && !url.equals("about:blank")) {
                    mUrlInput.setText(url);
                    updateRecentsLabel(view.getTitle(), url);
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    String failedUrl = request.getUrl() != null
                        ? request.getUrl().toString()
                        : OmniPrefs.getDefaultCanvasUrl(OmniCanvasActivity.this);
                    showOfflinePage(failedUrl);
                }
            }
        });

        mUrlInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO
                || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                loadUrl(mUrlInput.getText().toString());
                return true;
            }
            return false;
        });

        View backBtn = findViewById(R.id.canvas_back_button);
        if (backBtn != null) backBtn.setOnClickListener(v -> {
            if (mWebView.canGoBack()) mWebView.goBack();
        });

        View forwardBtn = findViewById(R.id.canvas_forward_button);
        if (forwardBtn != null) forwardBtn.setOnClickListener(v -> {
            if (mWebView.canGoForward()) mWebView.goForward();
        });

        View reloadBtn = findViewById(R.id.canvas_reload_button);
        if (reloadBtn != null) reloadBtn.setOnClickListener(v -> loadUrl(mUrlInput.getText().toString()));

        View closeBtn = findViewById(R.id.canvas_close_button);
        if (closeBtn != null) closeBtn.setOnClickListener(v -> finishAndRemoveTask());

        bindPortChip(R.id.canvas_port_3000, "http://localhost:3000");
        bindPortChip(R.id.canvas_port_5173, "http://localhost:5173");
        bindPortChip(R.id.canvas_port_8000, "http://localhost:8000");
        bindPortChip(R.id.canvas_port_8080, "http://localhost:8080");

        String initialUrl = getIntent() != null ? getIntent().getStringExtra(EXTRA_URL) : null;
        if (initialUrl == null || initialUrl.trim().isEmpty()) {
            initialUrl = OmniPrefs.getDefaultCanvasUrl(this);
        }
        loadUrl(initialUrl);
    }

    private void bindPortChip(int viewId, @NonNull String url) {
        View v = findViewById(viewId);
        if (v != null) {
            v.setOnClickListener(clicked -> loadUrl(url));
        }
    }

    private void loadUrl(@Nullable String raw) {
        String url = normalizeUrl(raw);
        mUrlInput.setText(url);
        updateRecentsLabel(null, url);
        mWebView.loadUrl(url);
    }

    @NonNull
    private String normalizeUrl(@Nullable String raw) {
        String fallback = OmniPrefs.getDefaultCanvasUrl(this);
        if (raw == null) return fallback;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return fallback;
        if (trimmed.startsWith(":")) return "http://localhost" + trimmed;
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://") && !trimmed.startsWith("file://")) {
            return "http://" + trimmed;
        }
        return trimmed;
    }

    private void updateRecentsLabel(@Nullable String pageTitle, @Nullable String url) {
        String label = "Canvas";
        if (pageTitle != null && !pageTitle.trim().isEmpty() && !pageTitle.startsWith("http")) {
            label = "Canvas · " + pageTitle.trim();
        } else if (url != null && !url.trim().isEmpty()) {
            try {
                Uri uri = Uri.parse(url);
                String host = uri.getHost();
                int port = uri.getPort();
                if (host != null) {
                    label = "Canvas · " + host + (port > 0 ? ":" + port : "");
                }
            } catch (Exception ignored) {}
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            setTaskDescription(new ActivityManager.TaskDescription(label, 0, Color.BLACK));
        } else {
            //noinspection deprecation
            setTaskDescription(new ActivityManager.TaskDescription(label, null, Color.BLACK));
        }
    }

    private void showOfflinePage(@NonNull String targetUrl) {
        String safeUrl = targetUrl
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;");
        String html =
            "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>" +
            "<style>" +
            "body{margin:0;background:#000;color:#F4F4F5;font-family:-apple-system,Roboto,sans-serif;padding:24px;}" +
            ".card{background:#0C0C10;border:1px solid rgba(255,255,255,0.14);border-radius:18px;padding:20px;}" +
            ".tag{display:inline-block;background:rgba(255,255,255,0.08);border:1px solid rgba(255,255,255,0.14);color:#E4E4E7;font-size:11px;padding:4px 10px;border-radius:999px;margin-bottom:10px;letter-spacing:0.4px;}" +
            "h3{margin:4px 0 8px;font-size:16px;color:#FFF;}" +
            "p{margin:0 0 14px;font-size:13px;line-height:1.5;color:#8B8F9A;}" +
            "code{display:block;background:#050507;border:1px solid rgba(255,255,255,0.12);border-radius:12px;padding:11px 13px;color:#6EE7B7;font-size:12.5px;overflow-x:auto;}" +
            "</style></head><body>" +
            "<div class='card'>" +
            "<span class='tag'>CANVAS TAB</span>" +
            "<h3>No server listening at " + safeUrl + "</h3>" +
            "<p>Switch back to Termux Premium, start a local server, then return to this tab and tap Reload.</p>" +
            "<code>python3 -m http.server 8080</code>" +
            "</div></body></html>";
        mWebView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
    }

    @Override
    public void onBackPressed() {
        if (mWebView != null && mWebView.canGoBack()) {
            mWebView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (mWebView != null) {
            mWebView.destroy();
            mWebView = null;
        }
        super.onDestroy();
    }
}
