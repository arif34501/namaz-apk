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

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** মূল ওয়েব অ্যাপটি অপরিবর্তিত রেখে WebView-এ দেখায়। */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String START = "https://" + HOST + "/web/index.html";
    private static final int PICK_FILE = 1, SAVE_FILE = 2;

    // blob ডাউনলোড (Backup) WebView নিজে পারে না, তাই ফাইলটি Android-কে দেওয়া হয়
    private static final String DOWNLOAD_HOOK =
        "(function(){if(window.__dl)return;window.__dl=1;"
        + "var c=HTMLAnchorElement.prototype.click;"
        + "HTMLAnchorElement.prototype.click=function(){"
        + "if(this.download&&this.href.indexOf('blob:')===0){var n=this.download;"
        + "fetch(this.href).then(function(r){return r.text()}).then(function(t){AndroidFiles.save(n,t)});return}"
        + "return c.apply(this,arguments)}})()";

    private WebView web;
    private ValueCallback<Uri[]> fileCallback;
    private String pendingText;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true);
        }
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#0a0c0b"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setTextZoom(100);
        web.addJavascriptInterface(new Files(), "AndroidFiles");
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#0a0c0b"));
        root.addView(web);
        // Android 15-এ স্ট্যাটাস বার/কিবোর্ডের নিচে লেখা ঢাকা না পড়ার জন্য
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(root);
        web.loadUrl(START);
    }

    private class Client extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            String path = u.getPath() == null ? "" : u.getPath();
            if ("fonts.googleapis.com".equals(u.getHost())) return asset("fonts/fonts.css", "text/css");
            if (!HOST.equals(u.getHost())) return null;
            String p = path.startsWith("/") ? path.substring(1) : path;
            return asset(p, mime(p));
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            view.evaluateJavascript(DOWNLOAD_HOOK, null);
        }
    }

    private WebResourceResponse asset(String path, String mime) {
        try {
            WebResourceResponse r = new WebResourceResponse(mime, "UTF-8", getAssets().open(path));
            r.setResponseHeaders(java.util.Collections.singletonMap("Access-Control-Allow-Origin", "*"));
            return r;
        } catch (IOException e) {
            return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", null, null);
        }
    }

    private static String mime(String p) {
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js")) return "text/javascript";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".ttf")) return "font/ttf";
        if (p.endsWith(".webmanifest")) return "application/manifest+json";
        return "application/octet-stream";
    }

    private class Chrome extends WebChromeClient {
        @Override
        public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = cb;
            // অনেক ফোনে .json ফাইলের ধরন আলাদা থাকে, তাই সব ফাইল বাছাই করা যায়
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            try {
                startActivityForResult(i, PICK_FILE);
            } catch (ActivityNotFoundException e) {
                fileCallback = null;
                return false;
            }
            return true;
        }
    }

    private class Files {
        @JavascriptInterface
        public void save(String name, String text) {
            runOnUiThread(() -> {
                pendingText = text;
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/json")
                        .putExtra(Intent.EXTRA_TITLE, name);
                try {
                    startActivityForResult(i, SAVE_FILE);
                } catch (ActivityNotFoundException e) {
                    toast("ফাইল সেভ করা যায়নি");
                }
            });
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        Uri uri = (result == RESULT_OK && data != null) ? data.getData() : null;
        if (code == PICK_FILE && fileCallback != null) {
            fileCallback.onReceiveValue(uri == null ? null : new Uri[]{uri});
            fileCallback = null;
        } else if (code == SAVE_FILE && uri != null) {
            if (pendingText == null) {
                toast("ফাইল সেভ হয়নি, আবার Backup চাপুন");
                return;
            }
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                out.write(pendingText.getBytes(StandardCharsets.UTF_8));
                toast("ব্যাকআপ সেভ হয়েছে");
            } catch (IOException e) {
                toast("ফাইল সেভ করা যায়নি");
            }
            pendingText = null;
        }
    }

    private void toast(String m) {
        Toast.makeText(this, m, Toast.LENGTH_LONG).show();
    }
}
