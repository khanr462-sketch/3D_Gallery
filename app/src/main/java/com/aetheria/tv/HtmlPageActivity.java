package com.aetheria.tv;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Message;
import android.view.Gravity;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.File;

/** Full-screen view of an HTML file. Links to the web open in Chrome, where sign-in works. */
public class HtmlPageActivity extends Activity {
    private WebView web;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(true);
        web.setWebViewClient(new Links());
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onCreateWindow(WebView view, boolean dialog, boolean userGesture, Message msg) {
                // New windows (for example sign-in pop-ups) open in Chrome
                WebView tmp = new WebView(HtmlPageActivity.this);
                tmp.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                        openOutside(r.getUrl());
                        return true;
                    }
                });
                ((WebView.WebViewTransport) msg.obj).setWebView(tmp);
                msg.sendToTarget();
                return true;
            }
        });

        FrameLayout root = new FrameLayout(this);
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        Button close = new Button(this);
        close.setText("✕");
        close.setTextColor(0xFFFFFFFF);
        close.setBackgroundColor(0x99000000);
        close.setOnClickListener(v -> finish());
        int size = dp(36);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.END);
        lp.setMargins(0, dp(6), dp(6), 0);
        root.addView(close, lp);
        setContentView(root);

        String path = getIntent().getStringExtra("path");
        String uri = getIntent().getStringExtra("uri");
        new Thread(() -> {
            try {
                File f = ArchiveOps.workFile(this, path, uri, "page.html");
                String url = Uri.fromFile(f).toString();
                runOnUiThread(() -> web.loadUrl(url));
            } catch (Exception e) {
                runOnUiThread(() -> {
                    Toast.makeText(this, "Could not open this page", Toast.LENGTH_LONG).show();
                    finish();
                });
            }
        }).start();
    }

    private class Links extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            String sc = u.getScheme() == null ? "" : u.getScheme();
            // Pages inside the file stay here; everything else goes to Chrome
            if (sc.equals("file") || sc.equals("about") || sc.equals("data") || sc.equals("blob")) return false;
            openOutside(u);
            return true;
        }
    }

    private void openOutside(Uri u) {
        Intent i = new Intent(Intent.ACTION_VIEW, u);
        i.setPackage("com.android.chrome");
        try {
            startActivity(i);
            return;
        } catch (ActivityNotFoundException ignored) {
        }
        i.setPackage(null);
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No app can open this link", Toast.LENGTH_SHORT).show();
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
