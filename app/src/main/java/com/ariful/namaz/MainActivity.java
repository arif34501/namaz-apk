package com.ariful.namaz;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Color;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends Activity {
    // এই ঠিকানা কখনো বদলাবেন না: বদলালে সেভ করা হিসাব দেখা যাবে না
    private static final String HOST = "appassets.androidplatform.net";
    private static final int REQ_OPEN = 1, REQ_SAVE = 2;

    // ওয়েবের a.download (blob) WebView-তে কাজ করে না, তাই Android-এ পাঠানো হয়
    private static final String DOWNLOAD_HOOK =
        "(function(){if(window.__nb)return;window.__nb=1;"
        + "var o=HTMLAnchorElement.prototype.click;"
        + "HTMLAnchorElement.prototype.click=function(){"
        + "if(this.hasAttribute('download')&&this.href.indexOf('blob:')===0){"
        + "var n=this.download;fetch(this.href).then(function(r){return r.text()})"
        + ".then(function(t){AndroidBridge.save(n,t)});return}"
        + "return o.apply(this,arguments)}})()";

    private WebView web;
    private ValueCallback<Uri[]> fileCallback;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true);
        }
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(10, 12, 11));
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(10, 12, 11));
        root.addView(web);
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setTextZoom(100);

        web.addJavascriptInterface(new Bridge(), "AndroidBridge");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return local(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !HOST.equals(request.getUrl().getHost());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript(DOWNLOAD_HOOK, null);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                // .json ফাইলের ধরন ফোনভেদে আলাদা, তাই সব ফাইল দেখানো হয়
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*");
                try {
                    startActivityForResult(i, REQ_OPEN);
                } catch (ActivityNotFoundException e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });
        web.loadUrl("https://" + HOST + "/index.html");
    }

    private WebResourceResponse local(Uri url) {
        String host = url.getHost();
        String name = url.getLastPathSegment() == null ? "index.html" : url.getLastPathSegment();
        String path;
        if (HOST.equals(host)) path = "www/" + name;
        else if ("fonts.googleapis.com".equals(host)) path = "fonts/fonts.css";
        else if ("fonts.gstatic.com".equals(host)) path = "fonts/" + name;
        else return null;

        String mime = name.endsWith(".png") ? "image/png"
                : name.endsWith(".js") ? "text/javascript"
                : name.endsWith(".woff2") ? "font/woff2"
                : name.endsWith(".webmanifest") ? "application/manifest+json"
                : "text/html";
        if ("fonts.googleapis.com".equals(host)) mime = "text/css";
        Map<String, String> headers = new HashMap<>();
        headers.put("Access-Control-Allow-Origin", "*");
        try {
            InputStream in = getAssets().open(path);
            return new WebResourceResponse(mime, "UTF-8", 200, "OK", headers, in);
        } catch (IOException e) {
            return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", headers,
                    new ByteArrayInputStream(new byte[0]));
        }
    }

    private File pendingFile() {
        return new File(getCacheDir(), "pending-backup.json");
    }

    private final class Bridge {
        @JavascriptInterface
        public void save(String name, String text) {
            try {
                writeText(pendingFile(), text);
            } catch (IOException e) {
                toast("ব্যাকআপ তৈরি করা যায়নি");
                return;
            }
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/json")
                        .putExtra(Intent.EXTRA_TITLE, name);
                try {
                    startActivityForResult(i, REQ_SAVE);
                } catch (ActivityNotFoundException e) {
                    toast("ফাইল সেভ করার অ্যাপ পাওয়া যায়নি");
                }
            });
        }
    }

    private static void writeText(File f, String text) throws IOException {
        try (OutputStream out = new java.io.FileOutputStream(f)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private void toast(String msg) {
        runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
        if (req == REQ_OPEN && fileCallback != null) {
            fileCallback.onReceiveValue(uri == null ? null : new Uri[]{uri});
            fileCallback = null;
        } else if (req == REQ_SAVE && uri != null) {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (Build.VERSION.SDK_INT >= 26) {
                    Files.copy(pendingFile().toPath(), out);
                } else {
                    try (InputStream in = new java.io.FileInputStream(pendingFile())) {
                        byte[] buf = new byte[8192];
                        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                    }
                }
                toast("ব্যাকআপ সেভ হয়েছে");
            } catch (Exception e) {
                toast("ব্যাকআপ সেভ করা যায়নি");
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (web != null) web.destroy();
        super.onDestroy();
    }
}
