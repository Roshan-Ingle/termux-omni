package com.termux.app.omni;

import android.annotation.SuppressLint;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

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

        if (mPanelContainer == null || mWebView == null || mUrlInput == null) {
            return;
        }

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
                if (url != null && mUrlInput != null) {
                    mUrlInput.setText(url);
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
        if (reloadBtn != null) reloadBtn.setOnClickListener(v -> {
            if (mWebView.getUrl() != null) {
                mWebView.reload();
            } else {
                loadFromInput();
            }
        });

        View closeBtn = mActivity.findViewById(R.id.omni_webview_close_button);
        if (closeBtn != null) closeBtn.setOnClickListener(v -> hide());

        if (mExpandButton != null) {
            mExpandButton.setOnClickListener(v -> toggleExpandHeight());
        }

        bindPortChip(R.id.omni_port_3000, "http://localhost:3000");
        bindPortChip(R.id.omni_port_5173, "http://localhost:5173");
        bindPortChip(R.id.omni_port_8000, "http://localhost:8000");
        bindPortChip(R.id.omni_port_8080, "http://localhost:8080");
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
        if (!mHasLoadedOnce) {
            mHasLoadedOnce = true;
            loadFromInput();
        }
    }

    public void hide() {
        if (mPanelContainer == null) return;
        mPanelContainer.setVisibility(View.GONE);
    }

    public void openUrl(@Nullable String rawUrl) {
        if (mPanelContainer == null || mWebView == null) return;
        String normalized = normalizeUrl(rawUrl);
        if (mUrlInput != null) {
            mUrlInput.setText(normalized);
        }
        mPanelContainer.setVisibility(View.VISIBLE);
        applySplitWeight();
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
