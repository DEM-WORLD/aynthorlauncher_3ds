package com.hingehome.launcher;

import android.app.ActivityOptions;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.KeyEvent;
import android.webkit.JavascriptInterface;

import org.json.JSONObject;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Everything the menu can ask Android to do. Only the app's own pages can reach it. */
final class Bridge {
    private final ScreenActivity a;

    Bridge(ScreenActivity a) {
        this.a = a;
    }

    private static <T> T onUi(Callable<T> c, T otherwise) {
        FutureTask<T> f = new FutureTask<>(c);
        Hub.ui.post(f);
        try { return f.get(2, TimeUnit.SECONDS); } catch (Exception e) { return otherwise; }
    }

    @JavascriptInterface
    public String apps() {
        return Files_.apps(Hub.app);
    }

    @JavascriptInterface
    public void post(String from, String m) {
        Hub.ui.post(() -> {
            ScreenActivity to = "top".equals(from) ? Hub.bottom : Hub.top;
            if (to != null && to != a) to.js("self.demMsg&&demMsg(" + JSONObject.quote(m) + ")");
        });
    }

    /** Opens an app on the screen that was picked. */
    @JavascriptInterface
    public boolean launch(String id, String w) {
        return onUi(() -> {
            String[] p = id.split("/", 2);
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(new ComponentName(p[0], p[1]))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            int d = Hub.displayOf(w);
            try {
                a.startActivity(i, ActivityOptions.makeBasic().setLaunchDisplayId(d).toBundle());
                Hub.log("launch", id + " on display " + d);
                return true;
            } catch (ActivityNotFoundException | SecurityException | IllegalArgumentException e) {
                Hub.log("launch", id + " failed: " + e);
                Intent n = Hub.app.getPackageManager().getLaunchIntentForPackage(p[0]);
                if (n == null) return false;
                try { a.startActivity(n, ActivityOptions.makeBasic().setLaunchDisplayId(d).toBundle()); return true; } catch (Exception x) { return false; }
            }
        }, false);
    }

    @JavascriptInterface
    public void home(String w) {
        Hub.ui.post(() -> Hub.home(w, true));
    }

    @JavascriptInterface
    public boolean isShown(String w) {
        ScreenActivity s = "bot".equals(w) ? Hub.bottom : Hub.top;
        return s != null && s.shown;
    }

    @JavascriptInterface
    public void log(String who, String m) {
        Hub.log(who, m);
    }

    @JavascriptInterface
    public void ready(String who) {
        Hub.ui.post(() -> { a.ready = true; Hub.log(who, "ready"); Hub.status(); });
    }

    /** On only while testing: adb shell setprop log.tag.DEMOS VERBOSE */
    @JavascriptInterface
    public boolean debug() {
        return android.util.Log.isLoggable(Hub.TAG, android.util.Log.VERBOSE);
    }

    @JavascriptInterface
    public boolean safe() {
        boolean s = App.safe;
        App.safe = false;
        return s;
    }

    @JavascriptInterface
    public String version() {
        try { return Hub.app.getPackageManager().getPackageInfo(Hub.app.getPackageName(), 0).versionName; } catch (PackageManager.NameNotFoundException e) { return ""; }
    }

    @JavascriptInterface
    public void copy(String t) {
        Hub.ui.post(() -> a.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("DEM//OS", t)));
    }

    @JavascriptInterface
    public void buzz(int ms) {
        Vibrator v = a.getSystemService(Vibrator.class);
        if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(Math.max(1, Math.min(ms, 80)), VibrationEffect.DEFAULT_AMPLITUDE));
    }

    @JavascriptInterface
    public void media(String k) {
        int c = "next".equals(k) ? KeyEvent.KEYCODE_MEDIA_NEXT : "prev".equals(k) ? KeyEvent.KEYCODE_MEDIA_PREVIOUS : KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
        AudioManager m = a.getSystemService(AudioManager.class);
        m.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, c));
        m.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, c));
    }

    @JavascriptInterface
    public void pick(String who, String type) {
        Hub.ui.post(() -> {
            try {
                a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type), 7);
            } catch (Exception e) {
                Hub.trouble("There is no file picker to open");
            }
        });
    }

    @JavascriptInterface
    public void open(String who, String what) {
        Hub.ui.post(() -> {
            switch (what) {
                case "settings": go(new Intent(Settings.ACTION_SETTINGS)); break;
                case "home": go(new Intent(Settings.ACTION_HOME_SETTINGS)); break;
                case "role": if (Hub.isHome()) go(new Intent(Settings.ACTION_HOME_SETTINGS)); else Hub.role(a); break;
                case "files": files(); break;
                case "restart": restart(); break;
                default: break;
            }
        });
    }

    private boolean go(Intent i) {
        try {
            a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), ActivityOptions.makeBasic().setLaunchDisplayId(Hub.displayOf("top")).toBundle());
            return true;
        } catch (Exception e) {
            Hub.log("open", String.valueOf(e));
            return false;
        }
    }

    private void files() {
        Uri root = Uri.parse("content://com.android.externalstorage.documents/root/primary");
        for (String pkg : new String[]{"com.google.android.documentsui", "com.android.documentsui"}) {
            if (go(new Intent(Intent.ACTION_VIEW).setDataAndType(root, "vnd.android.document/root").setPackage(pkg))) return;
        }
        if (!go(new Intent(Intent.ACTION_VIEW).setDataAndType(root, "vnd.android.document/root"))) Hub.trouble("There is no files app to open");
    }

    private void restart() {
        Context c = Hub.app;
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setClass(c, TopActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        a.startActivity(i, ActivityOptions.makeBasic().setLaunchDisplayId(0).toBundle());
        Hub.ui.postDelayed(() -> { android.os.Process.killProcess(android.os.Process.myPid()); }, 250);
    }
}
