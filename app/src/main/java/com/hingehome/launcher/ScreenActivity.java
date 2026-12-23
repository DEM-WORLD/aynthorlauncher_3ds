package com.hingehome.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.ConsoleMessage;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONObject;

/**
 * One screen. It draws the menu, passes buttons to it, and rebuilds itself if the drawing side dies or stops answering.
 */
public abstract class ScreenActivity extends Activity {
    static final String HOST = "demos.app";
    final Handler ui = new Handler(Looper.getMainLooper());
    FrameLayout root;
    WebView web;
    boolean shown, ready, wasCovered, resumed;
    String mode;
    int missed;
    long built;

    abstract String screen();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);
        Hub.attach(this);
        build();
        ui.postDelayed(beat, 8000);
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    void build() {
        ready = false;
        missed = 0;
        built = System.currentTimeMillis();
        mode = screen();
        if (web != null) {
            root.removeView(web);
            try { web.destroy(); } catch (Throwable ignored) { }
        }
        final WebView w = web = new WebView(this);
        w.setBackgroundColor(Color.BLACK);
        w.setOverScrollMode(View.OVER_SCROLL_NEVER);
        w.setVerticalScrollBarEnabled(false);
        w.setHorizontalScrollBarEnabled(false);
        w.setHapticFeedbackEnabled(false);
        w.setLongClickable(false);
        w.setOnLongClickListener(v -> true);
        w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setTextZoom(100);
        s.setSupportZoom(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        w.addJavascriptInterface(new Bridge(this), "ThorN");
        w.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                Hub.log(mode, m.messageLevel() + " " + m.message() + " (" + m.sourceId() + ":" + m.lineNumber() + ")");
                return true;
            }
        });
        w.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                return HOST.equals(u.getHost()) ? Files_.serve(ScreenActivity.this, u) : Files_.none();        // the page itself never goes online
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !HOST.equals(r.getUrl().getHost());
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                // Android took the drawing process away, usually to give a game more memory
                Hub.log(mode, "renderer gone, crash=" + d.didCrash());
                if (v == web) {
                    root.removeView(v);
                    web = null;
                    v.destroy();
                    if (shown) ui.postDelayed(ScreenActivity.this::rebuildIfGone, 300);
                }
                return true;
            }
        });
        root.addView(w, new FrameLayout.LayoutParams(-1, -1));
        w.loadUrl("https://" + HOST + "/index.html?screen=" + mode);
        w.requestFocus();
    }

    void rebuildIfGone() {
        if (web == null && !isDestroyed()) build();
    }

    /** Runs a line of script in the menu. */
    void js(String code) {
        if (web != null) web.evaluateJavascript(code, null);
    }

    void tell(JSONObject o) {
        js("self.demNative&&demNative(" + o + ")");
    }

    /** Asks the page if it is alive. After twenty seconds of silence the screen is rebuilt. */
    final Runnable beat = new Runnable() {
        @Override
        public void run() {
            ui.postDelayed(this, 5000);
            long age = System.currentTimeMillis() - built;
            if (!shown || web == null || age < 12_000) return;
            if (!ready) {
                // still starting. Give it a full minute before trying again
                if (age > 60_000) { Hub.log(mode, "never started, rebuilding"); build(); }
                return;
            }
            if (missed >= 4) {
                Hub.log(mode, "stopped answering, rebuilding");
                build();
                Hub.trouble("The " + ("bot".equals(mode) ? "bottom" : "top") + " screen stopped answering, so it was rebuilt");
                return;
            }
            missed++;
            web.evaluateJavascript("self.demBeat?demBeat():0", v -> { if ("1".equals(v)) missed = 0; });
        }
    };

    @Override
    protected void onStart() {
        super.onStart();
        shown = true;
        rebuildIfGone();
        if (!mode.equals(screen())) build();     // a second screen was plugged in or taken away
        Hub.shown(this);
        Media.check();
    }

    @Override
    protected void onStop() {
        shown = false;
        wasCovered = true;
        super.onStop();
        Hub.hidden(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        js("self.demHold&&demHold(0)");
        fullscreen();
        Hub.tilt(this, true);
    }

    @Override
    protected void onPause() {
        resumed = false;
        js("self.demHold&&demHold(1)");      // whatever is opening now gets the graphics chip to itself
        Hub.tilt(this, false);
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.hasCategory(Intent.CATEGORY_HOME) || i.hasCategory(Intent.CATEGORY_SECONDARY_HOME))
            if (!i.getBooleanExtra("quiet", false)) Hub.homeKey(this, !shown);
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        Hub.detach(this);
        if (web != null) {
            root.removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean f) {
        super.onWindowFocusChanged(f);
        if (f) { fullscreen(); Hub.focusAt = System.currentTimeMillis(); }
        Keys.reset();
    }

    void fullscreen() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    // ---- the controller. Whichever screen has the buttons, they all go to the one menu
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (Keys.key(e)) return true;
        return super.dispatchKeyEvent(e);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (e.isFromSource(InputDevice.SOURCE_JOYSTICK) && e.getAction() == MotionEvent.ACTION_MOVE) {
            Keys.stick(e);
            return true;
        }
        return super.dispatchGenericMotionEvent(e);
    }

    @Override
    protected void onActivityResult(int code, int result, Intent d) {
        super.onActivityResult(code, result, d);
        if (code == 9) Games.picked(result == RESULT_OK && d != null ? d.getData() : null);
        if (code == 7) Hub.picked(this, result == RESULT_OK && d != null ? d.getData() : null);
    }
}
