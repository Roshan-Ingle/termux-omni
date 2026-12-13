package com.termux.app.omni;

import android.annotation.SuppressLint;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.termux.R;
import com.termux.app.TermuxActivity;

/**
 * Controls the collapsible split-screen WebView visual canvas inside TermuxActivity
 * for rendering localhost web servers, HTML/JS dashboards, and charts without leaving the app.
 */
public class OmniWebViewController {

    private static final String DEFAULT_URL = "http://localhost:8080";

    private final TermuxActivity mActivity;
    private View mPanelContainer;
    private WebView mWebView;
    private EditText mUrlInput;
    private Button mExpandButton;
    private Button mCanvasToggleButton;
    private boolean mIsExpanded = false;
    private boolean mHasLoadedOnce = false;

    public OmniWebViewController(@NonNull TermuxActivity activity) {
        this.mActivity = activity;
    }

    @SuppressLint("SetJavaScriptEnabled")
    public void attach() {
        mPanelContainer = mActivity.findViewById(R.id.omni_webview_panel);
        mWebView = mActivity.findViewById(R.id.omni_webview);
        mUrlInput = mActivity.findViewById(R.id.omni_webview_url_input);
        mExpandButton = mActivity.findViewById(R.id.omni_webview_expand_button);
        mCanvasToggleButton = mActivity.findViewById(R.id.omni_canvas_button);

        if (mPanelContainer == null || mWebView == null || mUrlInput == null) {
            return;
        }

        mWebView.setBackgroundColor(Color.parseColor("#0F1218"));

        WebSettings settings = mWebView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setAllowFileAccess(true);

        mWebView.setWebChromeClient(new WebChromeClient());
        mWebView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (url != null && mUrlInput != null && !url.startsWith("data:") && !url.equals("about:blank")) {
                    mUrlInput.setText(url);
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    String failedUrl = request.getUrl() != null ? request.getUrl().toString() : DEFAULT_URL;
                    showDarkOfflinePage(failedUrl);
                }
            }
        });

        mUrlInput.setText(DEFAULT_URL);
        mUrlInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO
                || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                loadFromInput();
                return true;
            }
            return false;
        });

        View goBtn = mActivity.findViewById(R.id.omni_webview_go_button);
        if (goBtn != null) goBtn.setOnClickListener(v -> loadFromInput());

        View reloadBtn = mActivity.findViewById(R.id.omni_webview_reload_button);
        if (reloadBtn != null) reloadBtn.setOnClickListener(v -> loadFromInput());

        View closeBtn = mActivity.findViewById(R.id.omni_webview_close_button);
        if (closeBtn != null) closeBtn.setOnClickListener(v -> hide());

        if (mExpandButton != null) {
            mExpandButton.setOnClickListener(v -> toggleExpandHeight());
        }

        bindPortChip(R.id.omni_port_3000, "http://localhost:3000");
        bindPortChip(R.id.omni_port_5173, "http://localhost:5173");
        bindPortChip(R.id.omni_port_8000, "http://localhost:8000");
        bindPortChip(R.id.omni_port_8080, "http://localhost:8080");
        updateCanvasButtonState();
    }

    private void showDarkOfflinePage(@NonNull String targetUrl) {
        if (mWebView == null) return;
        String safeUrl = targetUrl
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;");
        String html =
            "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>" +
            "<style>" +
            "body{margin:0;background:#0F1218;color:#E6EAF2;font-family:-apple-system,Roboto,sans-serif;padding:20px;}" +
            ".card{background:#1A1F29;border:1px solid #2A313F;border-radius:20px;padding:18px;}" +
            ".tag{display:inline-block;background:#243146;color:#C5DAFF;font-size:12px;padding:4px 10px;border-radius:12px;margin-bottom:10px;}" +
            "h3{margin:4px 0 8px;font-size:17px;color:#E6EAF2;}" +
            "p{margin:0 0 12px;font-size:13px;line-height:1.45;color:#A6B0C3;}" +
            "code{display:block;background:#141820;border:1px solid #2A313F;border-radius:12px;padding:10px 12px;color:#80CBC4;font-size:12px;overflow-x:auto;}" +
            "</style></head><body>" +
            "<div class='card'>" +
            "<span class='tag'>Canvas Ready</span>" +
            "<h3>No server listening at " + safeUrl + "</h3>" +
            "<p>Start a local server in the terminal below, then tap Reload or a port pill above.</p>" +
            "<code>python3 -m http.server 8080</code>" +
            "</div></body></html>";
        mWebView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
    }

    private void bindPortChip(int viewId, @NonNull String url) {
        View v = mActivity.findViewById(viewId);
        if (v != null) {
            v.setOnClickListener(clicked -> openUrl(url));
        }
    }

    public boolean isVisible() {
        return mPanelContainer != null && mPanelContainer.getVisibility() == View.VISIBLE;
    }

    public void toggle() {
        if (isVisible()) {
            hide();
        } else {
            show();
        }
    }

    public void show() {
        if (mPanelContainer == null) return;
        mPanelContainer.setVisibility(View.VISIBLE);
        applySplitWeight();
        updateCanvasButtonState();
        if (!mHasLoadedOnce) {
            mHasLoadedOnce = true;
            loadFromInput();
        }
    }

    public void hide() {
        if (mPanelContainer == null) return;
        mPanelContainer.setVisibility(View.GONE);
        updateCanvasButtonState();
    }

    private void updateCanvasButtonState() {
        if (mCanvasToggleButton == null) return;
        if (isVisible()) {
            mCanvasToggleButton.setBackgroundTintList(ColorStateList.valueOf(
                ContextCompat.getColor(mActivity, R.color.m3_primary_container)));
            mCanvasToggleButton.setTextColor(
                ContextCompat.getColor(mActivity, R.color.m3_on_primary_container));
        } else {
            mCanvasToggleButton.setBackgroundTintList(ColorStateList.valueOf(
                ContextCompat.getColor(mActivity, R.color.m3_secondary_container)));
            mCanvasToggleButton.setTextColor(
                ContextCompat.getColor(mActivity, R.color.m3_on_secondary_container));
        }
    }

    public void openUrl(@Nullable String rawUrl) {
        if (mPanelContainer == null || mWebView == null) return;
        String normalized = normalizeUrl(rawUrl);
        if (mUrlInput != null) {
            mUrlInput.setText(normalized);
        }
        mPanelContainer.setVisibility(View.VISIBLE);
        applySplitWeight();
        updateCanvasButtonState();
        mHasLoadedOnce = true;
        mWebView.loadUrl(normalized);
    }

    private void loadFromInput() {
        if (mUrlInput == null || mWebView == null) return;
        String url = normalizeUrl(mUrlInput.getText().toString());
        mUrlInput.setText(url);
        mWebView.loadUrl(url);
    }

    @NonNull
    private String normalizeUrl(@Nullable String raw) {
        if (raw == null) return DEFAULT_URL;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return DEFAULT_URL;
        if (trimmed.startsWith(":")) {
            return "http://localhost" + trimmed;
        }
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://") && !trimmed.startsWith("file://")) {
            return "http://" + trimmed;
        }
        return trimmed;
    }

    private void toggleExpandHeight() {
        mIsExpanded = !mIsExpanded;
        applySplitWeight();
        if (mExpandButton != null) {
            mExpandButton.setText(mIsExpanded ? "50%" : "75%");
        }
    }

    private void applySplitWeight() {
        if (mPanelContainer == null) return;
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) mPanelContainer.getLayoutParams();
        params.weight = mIsExpanded ? 2.5f : 1.0f;
        mPanelContainer.setLayoutParams(params);
    }

    public void destroy() {
        if (mWebView != null) {
            mWebView.destroy();
            mWebView = null;
        }
    }
}
