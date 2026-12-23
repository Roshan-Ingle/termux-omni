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

        mWebView.setBackgroundColor(Color.parseColor("#0D1016"));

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
                    String defaultUrl = OmniPrefs.getDefaultCanvasUrl(mActivity);
                    String failedUrl = request.getUrl() != null ? request.getUrl().toString() : defaultUrl;
                    showDarkOfflinePage(failedUrl);
                }
            }
        });

        mUrlInput.setText(OmniPrefs.getDefaultCanvasUrl(mActivity));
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

    public void syncDefaultUrlIfUnloaded() {
        if (!mHasLoadedOnce && mUrlInput != null) {
            mUrlInput.setText(OmniPrefs.getDefaultCanvasUrl(mActivity));
        }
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
            "body{margin:0;background:#0D1016;color:#E6EAF2;font-family:-apple-system,Roboto,sans-serif;padding:20px;}" +
            ".card{background:#151A22;border:1px solid #242A36;border-radius:16px;padding:16px;}" +
            ".tag{display:inline-block;background:#1E293B;color:#93C5FD;font-size:11px;padding:3px 9px;border-radius:10px;margin-bottom:8px;}" +
            "h3{margin:4px 0 6px;font-size:15px;color:#E6EAF2;}" +
            "p{margin:0 0 10px;font-size:12.5px;line-height:1.45;color:#94A3B8;}" +
            "code{display:block;background:#0D1016;border:1px solid #242A36;border-radius:10px;padding:9px 12px;color:#80CBC4;font-size:12px;overflow-x:auto;}" +
            "</style></head><body>" +
            "<div class='card'>" +
            "<span class='tag'>Canvas</span>" +
            "<h3>Nothing listening at " + safeUrl + "</h3>" +
            "<p>Start a local server in the terminal below, then tap Reload or a port chip above.</p>" +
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
            mCanvasToggleButton.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
            mCanvasToggleButton.setTextColor(
                ContextCompat.getColor(mActivity, R.color.m3_on_surface_variant));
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
        String fallback = OmniPrefs.getDefaultCanvasUrl(mActivity);
        if (raw == null) return fallback;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return fallback;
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
