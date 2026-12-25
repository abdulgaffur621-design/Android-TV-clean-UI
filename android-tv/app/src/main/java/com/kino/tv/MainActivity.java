package com.kino.tv;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int REQ_STORAGE_PERMISSION = 1001;
    private static final int REQ_PICK_TREE = 1002;
    private static final String PREFS_NAME = "kino_tv_prefs";
    private static final String KEY_TREE_URIS = "saf_tree_uris";

    private WebView webView;
    private LocalMediaServer mediaServer;
    private final ExecutorService scanPool = Executors.newSingleThreadExecutor();
    private volatile String cachedLibraryJson = "{\"items\":[],\"count\":0}";

    private final class TvBridge {
        @JavascriptInterface
        public void openKeyboard() {
            runOnUiThread(() -> {
                webView.requestFocus();
                InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(webView, InputMethodManager.SHOW_IMPLICIT);
                }
            });
        }

        @JavascriptInterface
        public String getEnvironmentInfo() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("isAndroidTV", true);
                obj.put("hasPermission", hasVideoReadPermission());
                obj.put("serverPort", mediaServer != null ? mediaServer.getPort() : 0);
                obj.put("savedTreeCount", getSavedTreeUris().size());
            } catch (Exception ignored) {
            }
            return obj.toString();
        }

        @JavascriptInterface
        public String getNativeLibraryJson() {
            return cachedLibraryJson;
        }

        @JavascriptInterface
        public void requestStorageScan() {
            runOnUiThread(() -> {
                if (hasVideoReadPermission()) {
                    triggerBackgroundScan(true);
                } else {
                    String perm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                            ? Manifest.permission.READ_MEDIA_VIDEO
                            : Manifest.permission.READ_EXTERNAL_STORAGE;
                    requestPermissions(new String[]{perm}, REQ_STORAGE_PERMISSION);
                }
            });
        }

        @JavascriptInterface
        public void pickTvFolder() {
            runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    );
                    startActivityForResult(intent, REQ_PICK_TREE);
                } catch (ActivityNotFoundException e) {
                    notifyJsMessage("Folder picker is unavailable on this TV OS; scanning TV & USB storage automatically.");
                    requestStorageScan();
                }
            });
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        mediaServer = new LocalMediaServer(this);
        try {
            mediaServer.start();
        } catch (IOException ignored) {
        }

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#090B10"));
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setUserAgentString(settings.getUserAgentString() + " KinoAndroidTV/1.0");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (hasVideoReadPermission() || !getSavedTreeUris().isEmpty()) {
                    triggerBackgroundScan(false);
                }
            }
        });
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new TvBridge(), "AndroidTV");

        setContentView(webView);
        applyImmersiveFullscreen();
        webView.requestFocus();
        webView.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onDestroy() {
        if (mediaServer != null) {
            mediaServer.stop();
        }
        scanPool.shutdownNow();
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
            webView.requestFocus();
        }
        applyImmersiveFullscreen();
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applyImmersiveFullscreen();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_STORAGE_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                triggerBackgroundScan(true);
            } else {
                notifyJsMessage("Storage permission denied. Grant video access in TV Settings or use Pick TV Folder.");
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_TREE && resultCode == RESULT_OK && data != null) {
            Uri treeUri = data.getData();
            if (treeUri != null) {
                try {
                    getContentResolver().takePersistableUriPermission(
                            treeUri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                    );
                } catch (SecurityException ignored) {
                }
                saveTreeUri(treeUri);
                triggerBackgroundScan(true);
            }
        }
    }

    private boolean hasVideoReadPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private List<Uri> getSavedTreeUris() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        Set<String> set = prefs.getStringSet(KEY_TREE_URIS, new HashSet<>());
        List<Uri> out = new ArrayList<>();
        for (String s : set) {
            try {
                out.add(Uri.parse(s));
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    private void saveTreeUri(Uri uri) {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        Set<String> existing = new HashSet<>(prefs.getStringSet(KEY_TREE_URIS, new HashSet<>()));
        existing.add(uri.toString());
        prefs.edit().putStringSet(KEY_TREE_URIS, existing).apply();
    }

    private void triggerBackgroundScan(boolean showFeedback) {
        scanPool.execute(() -> {
            String json = LocalMediaLibrary.scanToJson(this, mediaServer, getSavedTreeUris());
            cachedLibraryJson = json;
            runOnUiThread(() -> {
                if (webView != null) {
                    String safeJson = JSONObject.quote(json);
                    webView.evaluateJavascript(
                            "window.__kinoOnNativeLibrary && window.__kinoOnNativeLibrary(JSON.parse(" + safeJson + "), " + showFeedback + ")",
                            null
                    );
                }
            });
        });
    }

    private void notifyJsMessage(String msg) {
        runOnUiThread(() -> {
            if (webView != null) {
                webView.evaluateJavascript(
                        "window.__kinoOnNativeMessage && window.__kinoOnNativeMessage(" + JSONObject.quote(msg) + ")",
                        null
                );
            }
        });
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (webView == null) {
            return super.dispatchKeyEvent(event);
        }

        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            switch (event.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    dispatchJsKey("ArrowUp");
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    dispatchJsKey("ArrowDown");
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    dispatchJsKey("ArrowLeft");
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    dispatchJsKey("ArrowRight");
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    dispatchJsKey("Enter");
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                    dispatchJsKey(" ");
                    return true;
                case KeyEvent.KEYCODE_MEDIA_REWIND:
                    dispatchJsKey("ArrowLeft");
                    return true;
                case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                    dispatchJsKey("ArrowRight");
                    return true;
                case KeyEvent.KEYCODE_MENU:
                    webView.evaluateJavascript("window.__kinoAndroidTv && window.__kinoAndroidTv.openMenu()", null);
                    return true;
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_ESCAPE:
                    handleTvBack();
                    return true;
                default:
                    break;
            }
        } else if (event.getAction() == KeyEvent.ACTION_UP) {
            int code = event.getKeyCode();
            if (code == KeyEvent.KEYCODE_BACK
                    || code == KeyEvent.KEYCODE_ESCAPE
                    || code == KeyEvent.KEYCODE_DPAD_CENTER
                    || code == KeyEvent.KEYCODE_DPAD_UP
                    || code == KeyEvent.KEYCODE_DPAD_DOWN
                    || code == KeyEvent.KEYCODE_DPAD_LEFT
                    || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                return true;
            }
        }

        return super.dispatchKeyEvent(event);
    }

    private void dispatchJsKey(String key) {
        String escaped = key.replace("'", "\\'");
        String script = "if (window.__kinoAndroidTv) { "
                + "var handled = window.__kinoAndroidTv.dispatchKey('" + escaped + "'); "
                + "if (handled && '" + escaped + "' === 'Enter' && document.activeElement && (document.activeElement.id === 'searchInput' || document.activeElement.id === 'lanServerInput') && window.AndroidTV) { "
                + "window.AndroidTV.openKeyboard(); "
                + "} "
                + "}";
        webView.evaluateJavascript(script, null);
    }

    private void handleTvBack() {
        webView.evaluateJavascript(
                "window.__kinoAndroidTv ? window.__kinoAndroidTv.handleBack() : false",
                value -> {
                    if ("false".equals(value) || "null".equals(value)) {
                        finish();
                    }
                }
        );
    }

    @SuppressWarnings("deprecation")
    private void applyImmersiveFullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                );
            }
        } else {
            View decor = getWindow().getDecorView();
            decor.setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            );
        }
    }
}
