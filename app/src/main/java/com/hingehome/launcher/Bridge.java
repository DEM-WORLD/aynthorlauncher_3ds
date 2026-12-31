package com.hingehome.launcher;

import android.app.ActivityOptions;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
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
        if (id.startsWith("game:")) return onUi(() -> {
            String[] g = id.split("\\|", 2);
            Hub.leave(w);
            String no = Games.play(a, g[0], g.length > 1 ? g[1] : "", Hub.displayOf(w));
            if (no != null) { JSONObject o = Hub.msg("gamesay", null); o.put("k", "fail").put("v", no); ScreenActivity m = Hub.main(); if (m != null) m.tell(o); }
            return no == null;
        }, false);
        return onUi(() -> {
            String[] p = id.split("/", 2);
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(new ComponentName(p[0], p[1]))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            int d = Hub.displayOf(w);
            Hub.leave(w);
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

    /** Home was pressed: see to it that the menu really is, and stays, on this screen. */
    @JavascriptInterface
    public void stay(String w) {
        Hub.ui.post(() -> Hub.settle(w, 3, false));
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
        Hub.ui.post(() -> { a.ready = true; a.fitIn(300); Hub.log(who, "ready"); Hub.status(); });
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

    /** Is anything playing right now? The start sound stays quiet then. */
    @JavascriptInterface
    public boolean busy() {
        try { return Hub.app.getSystemService(android.media.AudioManager.class).isMusicActive(); } catch (Exception e) { return false; }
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
        Hub.ui.post(() -> Media.control(k));
    }

    // ---- All apps: what Android itself can do with an app
    @JavascriptInterface
    public boolean appinfo(String id) {
        return onUi(() -> go(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", id.split("/")[0], null))), false);
    }

    /** Android shows its own question first. It comes up on the screen that was touched. */
    @JavascriptInterface
    public boolean uninstall(String id) {
        return onUi(() -> {
            try {
                a.startActivity(new Intent(Intent.ACTION_DELETE, Uri.fromParts("package", id.split("/")[0], null)));
                return true;
            } catch (Exception e) {
                Hub.log("uninstall", String.valueOf(e));
                return false;
            }
        }, false);
    }

    /** Room left: [["Thor", free, all], ["SD card", free, all]] in GB. */
    @JavascriptInterface
    public String disk() { return Files_.disk(); }

    // ---- Optimization
    @JavascriptInterface
    public void lean(boolean v) { Hub.lean(v); }

    /** Closes what only waits in the background, so that a game has the memory. keep: apps that stay, whatever happens. */
    @JavascriptInterface
    public void room(String keep) { Room.make(keep); }

    @JavascriptInterface
    public String power() {
        android.os.PowerManager p = Hub.app.getSystemService(android.os.PowerManager.class);
        try { return new JSONObject().put("saver", p.isPowerSaveMode()).put("heat", p.getCurrentThermalStatus()).put("free", Room.mem()[0]).put("total", Room.mem()[1]).toString(); } catch (org.json.JSONException e) { return "{}"; }
    }

    // ---- your own games
    @JavascriptInterface
    public String games() {
        return Games.tell();
    }

    @JavascriptInterface
    public void gamesDo(String what, String arg) {
        switch (what) {
            case "pick": Hub.ui.post(() -> Games.pick(a)); break;
            case "drop": Games.drop(arg); break;
            case "scan": Games.scan(); break;
            case "covers": Games.getCovers(); break;
            case "art": Games.getArt(arg, null); break;
            case "art1": { String[] p = arg.split("\\|", 2); if (p.length == 2 && p[0].matches("game:[0-9a-f]{4,20}")) Games.getArt(p[1], p[0]); break; }
            case "noart": if (arg.isEmpty() || arg.matches("game:[0-9a-f]{4,20}")) Games.dropArt(arg); break;
            case "stop": Games.stopCovers = true; break;
            default: break;
        }
    }

    @JavascriptInterface
    public boolean cover(String id, String data) {
        return Games.setCover(id, data);
    }

    // ---- widgets
    @JavascriptInterface
    public void watch(boolean on) {
        Sys.watch(on);
    }

    @JavascriptInterface
    public void listen(boolean on) {
        Hub.ui.post(() -> Media.listen(on));
    }

    @JavascriptInterface
    public void net(int id, String url) {
        Net.get(id, url);
    }

    @JavascriptInterface
    public boolean savePic(String id, String data) {
        return Files_.savePic(id, data);
    }

    /** Clears out widget pictures that nothing has used for a week. Your own originals are never touched. */
    @JavascriptInterface
    public void prune(String keep) {
        Files_.prune(keep);
    }

    @JavascriptInterface
    public void keepLive(String slot, String url) {
        Files_.keepLive(slot, url);
    }

    @JavascriptInterface
    public void pruneLive(String keep) {
        Files_.pruneLive(keep);
    }

    /** The only pages the menu may open: DEM's own, and the ones it thanks. */
    private static final java.util.Set<String> LINKS = new java.util.HashSet<>(java.util.Arrays.asList("dem-world.github.io", "www.instagram.com", "ko-fi.com", "open-meteo.com", "github.com"));

    @JavascriptInterface
    public boolean link(String url) {
        Uri to = Uri.parse(url);
        return "https".equals(to.getScheme()) && LINKS.contains(to.getHost()) && onUi(() -> go(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)), false);
    }

    // ---- the check-up
    /** Sends real button events into one window, the same way the Thor's buttons arrive. */
    @JavascriptInterface
    public void keys(String w) {
        Hub.ui.post(() -> {
            ScreenActivity t = "bot".equals(w) ? Hub.bottom : Hub.top;
            if (t == null) return;
            for (int k : new int[]{KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2}) {
                t.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, k));
                t.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, k));
            }
        });
    }

    @JavascriptInterface
    public boolean fresh() {
        return System.currentTimeMillis() - Hub.freshAt < 15_000;
    }

    @JavascriptInterface
    public String info() {
        JSONObject o = new JSONObject();
        try {
            org.json.JSONArray l = new org.json.JSONArray();
            for (android.view.Display d : Hub.app.getSystemService(android.hardware.display.DisplayManager.class).getDisplays()) {
                android.view.Display.Mode m = d.getMode();
                l.put(new org.json.JSONArray().put(Math.max(m.getPhysicalWidth(), m.getPhysicalHeight())).put(Math.min(m.getPhysicalWidth(), m.getPhysicalHeight())).put(Math.round(d.getRefreshRate())));
            }
            android.content.pm.PackageInfo w = android.webkit.WebView.getCurrentWebViewPackage();
            o.put("screens", l).put("model", android.os.Build.MODEL).put("os", android.os.Build.VERSION.RELEASE).put("home", Hub.isHome()).put("web", w == null ? "" : w.versionName).put("music", Media.allowed());
            android.os.PowerManager p = Hub.app.getSystemService(android.os.PowerManager.class);
            o.put("saver", p.isPowerSaveMode()).put("heat", p.getCurrentThermalStatus());
            android.content.SharedPreferences c = Hub.app.getSharedPreferences("crash", Context.MODE_PRIVATE);
            if (c.getString("last", null) != null) { o.put("crash", c.getString("last", "")); c.edit().remove("last").apply(); }
        } catch (Exception ignored) { }
        return o.toString();
    }

    @JavascriptInterface
    public String trim() {
        Runtime.getRuntime().gc();
        android.app.ActivityManager.MemoryInfo m = new android.app.ActivityManager.MemoryInfo();
        Hub.app.getSystemService(android.app.ActivityManager.class).getMemoryInfo(m);
        try { return new JSONObject().put("mb", android.os.Debug.getPss() / 1024).put("low", m.lowMemory).toString(); } catch (org.json.JSONException e) { return "{}"; }
    }

    @JavascriptInterface
    public void pick(String who, String type) {
        Hub.ui.post(() -> {
            try {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
                if ("live".equals(type)) i.setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"video/*", "image/gif", "image/webp"});
                else i.setType(type);
                a.startActivityForResult(i, 7);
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
                case "storage": go(new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)); break;
                case "saver": go(new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)); break;
                case "home": go(new Intent(Settings.ACTION_HOME_SETTINGS)); break;
                case "role": if (Hub.isHome()) go(new Intent(Settings.ACTION_HOME_SETTINGS)); else Hub.role(a); break;
                case "files": files(); break;
                case "notif": notif(); break;
                case "top": if (Hub.top != null) Hub.top.build(); break;
                case "refresh": Hub.freshAt = System.currentTimeMillis(); if (Hub.top != null) Hub.top.build(); if (Hub.bottom != null) Hub.bottom.build(); break;
                case "restart": restart(); break;
                default: break;
            }
        });
    }

    private boolean go(Intent i) {
        Hub.leave("top");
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

    private void notif() {
        String me = new ComponentName(Hub.app, MediaAccess.class).flattenToString();
        if (android.os.Build.VERSION.SDK_INT >= 30 && go(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, me))) return;
        if (!go(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) Hub.trouble("Android's notification access page would not open");
    }

    private void restart() {
        Context c = Hub.app;
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setClass(c, TopActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        a.startActivity(i, ActivityOptions.makeBasic().setLaunchDisplayId(0).toBundle());
        Hub.ui.postDelayed(() -> { android.os.Process.killProcess(android.os.Process.myPid()); }, 250);
    }
}
