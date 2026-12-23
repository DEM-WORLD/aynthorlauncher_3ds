package com.hingehome.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.view.Display;

import org.json.JSONException;
import org.json.JSONObject;

/** Holds both screens together: what is shown where, who gets told what, and how each comes back. */
final class Hub {
    static final String TAG = "DEMOS";
    static final Handler ui = new Handler(Looper.getMainLooper());
    static App app;
    static ScreenActivity top, bottom;
    static long freshAt;                                 // when a check-up last restarted both screens
    private static boolean asked;
    private static boolean tiltOn;
    private static float bx, by, sx = 9, sy = 9;

    static void log(String who, String m) {
        Log.i(TAG, who + ": " + m);
    }

    static JSONObject msg(String e, String w) {
        JSONObject o = new JSONObject();
        try {
            o.put("e", e);
            if (w != null) o.put("w", w);
        } catch (JSONException ignored) { }
        return o;
    }

    static void all(JSONObject o) {
        ui.post(() -> {
            if (top != null) top.tell(o);
            if (bottom != null) bottom.tell(o);
        });
    }

    static void trouble(String m) {
        JSONObject o = msg("trouble", null);
        try { o.put("m", m); } catch (JSONException ignored) { }
        ui.postDelayed(() -> { ScreenActivity a = main(); if (a != null) a.tell(o); }, 3000);
    }

    /** The window that runs the menu: the bottom one, or the only one. */
    static ScreenActivity main() {
        return bottom != null ? bottom : top;
    }

    static void press(String k) {
        ScreenActivity a = main();
        if (a == null) return;
        JSONObject o = msg("key", null);
        try { o.put("p", k); } catch (JSONException ignored) { }
        a.tell(o);
    }

    static void panic() {
        log("hub", "L and R held, rebuilding both");
        if (top != null) top.build();
        if (bottom != null) bottom.build();
        trouble("L and R were held, so both screens were rebuilt");
    }

    // ---- which screen is which
    static Display secondDisplay(Context c) {
        DisplayManager m = c.getSystemService(DisplayManager.class);
        Display best = null;
        for (Display d : m.getDisplays()) {
            if (d.getDisplayId() == Display.DEFAULT_DISPLAY || (d.getFlags() & Display.FLAG_PRIVATE) != 0) continue;
            // The Thor's own second screen is built in. A cast or a recorder shows up as a presentation screen
            if (best == null || ((best.getFlags() & Display.FLAG_PRESENTATION) != 0 && (d.getFlags() & Display.FLAG_PRESENTATION) == 0)) best = d;
        }
        return best;
    }

    static int displayOf(String w) {
        Display d = "bot".equals(w) ? secondDisplay(app) : null;
        return d == null ? Display.DEFAULT_DISPLAY : d.getDisplayId();
    }

    static void attach(ScreenActivity a) {
        if (a instanceof BottomActivity) { if (bottom != null && bottom != a) bottom.finish(); bottom = a; }
        else top = a;
    }

    static void detach(ScreenActivity a) {
        if (bottom == a) bottom = null;
        if (top == a) top = null;
    }

    /** Puts our own menu window on a screen, over whatever is there. */
    static void home(String w, boolean quiet) {
        go(w, quiet, false);
        settle(w, 3, false);
    }

    private static final Runnable[] waiting = new Runnable[2];

    /** You opened something yourself, so there is nothing left to bring back on that screen. */
    static void leave(String w) {
        int n = "bot".equals(w) ? 1 : 0;
        if (waiting[n] != null) ui.removeCallbacks(waiting[n]);
        waiting[n] = null;
    }

    /**
     * Now and then Android agrees to bring a window back and then leaves the other app in front, or an app that was
     * still opening puts itself on top again. So look, ask again if need be, and look once more after it came back.
     */
    static void settle(String w, int tries, boolean came) {
        leave(w);
        Runnable r = () -> {
            ScreenActivity a = "bot".equals(w) ? bottom : top;
            if (tries <= 0 || !awake() || locked()) return;
            if ("bot".equals(w) && secondDisplay(app) == null) return;
            if (a != null && a.shown && a.resumed) {
                if (!came) settle(w, 1, true);
                return;
            }
            log("hub", "the " + w + " window did not come back, asking again");
            go(w, true, tries == 1);
            settle(w, tries - 1, false);
        };
        waiting["bot".equals(w) ? 1 : 0] = r;
        ui.postDelayed(r, 2200);
    }

    static boolean locked() {
        return app.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked();
    }

    private static void go(String w, boolean quiet, boolean plain) {
        boolean bot = "bot".equals(w);
        if (bot && secondDisplay(app) == null) return;
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(bot ? Intent.CATEGORY_SECONDARY_HOME : Intent.CATEGORY_HOME)
                .setClass(app, bot ? BottomActivity.class : TopActivity.class).putExtra("quiet", quiet)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Context from = bot ? (bottom != null ? bottom : top != null ? top : app) : (top != null ? top : app);
        if (plain && !bot && isHome()) { i.setComponent(null); from = app; }        // the last try goes the way the Home button does
        try {
            from.startActivity(i, ActivityOptions.makeBasic().setLaunchDisplayId(displayOf(w)).toBundle());
        } catch (Exception e) {
            log("hub", "could not go home on " + w + ": " + e);
        }
    }

    // ---- after waking, Android sometimes gives neither window the buttons. Then they go nowhere until a touch
    private static long wokeAt;
    private static int noFocus;

    static void guard() {
        wokeAt = System.currentTimeMillis();
        noFocus = 0;
        ui.removeCallbacks(focus);
        ui.postDelayed(focus, 1500);
    }

    private static final Runnable focus = new Runnable() {
        @Override
        public void run() {
            if (System.currentTimeMillis() - wokeAt > 25_000 || !awake()) return;
            ui.postDelayed(this, 1500);
            boolean t = top != null && top.shown, b = bottom != null && bottom.shown;
            // an app on either screen may rightly have them, and so may the lock screen
            if (locked()) { noFocus = 0; return; }
            // on show, but Android never gave it its turn: a window that can't hear buttons
            boolean st = t && !top.resumed, sb = b && !bottom.resumed;
            if (st || sb) {
                if (++noFocus == 2 || noFocus == 5) {
                    log("hub", "asleep after waking: " + (st ? "top " : "") + (sb ? "bot" : ""));
                    if (st) go("top", true, false);
                    if (sb) go("bot", true, false);
                }
                return;
            }
            if (!t || (!b && secondDisplay(app) != null)) { noFocus = 0; return; }
            if (top.hasWindowFocus() || (b && bottom.hasWindowFocus())) { noFocus = 0; return; }
            if (++noFocus < 2) return;
            log("hub", "no window has the buttons, taking them back (" + noFocus + ")");
            if (noFocus == 2) trouble("The buttons had gone quiet after waking, so the menu took them back");
            go("top", true, false);
            if (b) ui.postDelayed(() -> go("bot", true, false), 250);
        }
    };

    // ---- the same can happen after Home. Once either window had the buttons it stops looking, so it never gets in the way of anything pulled down over the menu
    static volatile long focusAt;
    private static long homeAt;
    private static int looks;

    static void guardHome() {
        homeAt = System.currentTimeMillis();
        looks = 0;
        ui.removeCallbacks(homeFocus);
        ui.postDelayed(homeFocus, 1500);
    }

    private static final Runnable homeFocus = new Runnable() {
        @Override
        public void run() {
            boolean two = secondDisplay(app) != null;
            if (++looks > 5 || focusAt >= homeAt || !awake() || locked()) return;
            if (top == null || (two && bottom == null) || top.hasWindowFocus() || (two && bottom.hasWindowFocus())) return;
            ui.postDelayed(this, 1500);
            // still on its way back, or something was opened: not our turn
            if (!top.shown || !top.resumed || (two && (!bottom.shown || !bottom.resumed))) return;
            log("hub", "no window has the buttons after Home, taking them back");
            go("top", true, false);
            if (two) ui.postDelayed(() -> go("bot", true, false), 250);
        }
    };

    static void ensureBottom(Activity from) {
        ui.postDelayed(() -> { if (bottom == null && top != null && secondDisplay(app) != null) home("bot", true); }, 700);
    }

    static boolean isHome() {
        RoleManager r = app.getSystemService(RoleManager.class);
        return r != null && r.isRoleAvailable(RoleManager.ROLE_HOME) && r.isRoleHeld(RoleManager.ROLE_HOME);
    }

    /** Asks once. If Android ever drops the menu as the Home app by itself, as it does after a crash, it asks once more. */
    static void askToBeHome(Activity a) {
        android.content.SharedPreferences p = app.getSharedPreferences("crash", 0);
        if (isHome()) { p.edit().putBoolean("was", true).putBoolean("asked", true).apply(); return; }
        if (asked || (p.getBoolean("asked", false) && !p.getBoolean("was", false))) return;
        asked = true;
        ui.postDelayed(() -> { if (!a.isDestroyed() && !isHome()) { p.edit().putBoolean("asked", true).putBoolean("was", false).apply(); role(a); } }, 2500);
    }

    static void role(Activity a) {
        RoleManager r = app.getSystemService(RoleManager.class);
        try {
            if (r != null && r.isRoleAvailable(RoleManager.ROLE_HOME) && !r.isRoleHeld(RoleManager.ROLE_HOME))
                a.startActivityForResult(r.createRequestRoleIntent(RoleManager.ROLE_HOME), 8);
        } catch (Exception e) {
            log("hub", "home role: " + e);
        }
    }

    // ---- what is covering what
    static boolean awake() {
        return app.getSystemService(PowerManager.class).isInteractive();
    }

    static void shown(ScreenActivity a) {
        all(msg("shown", name(a)));
        status();
    }

    static void hidden(ScreenActivity a) {
        String n = name(a);
        // A screen that goes to sleep also hides its window. Wait a moment to tell the two apart
        ui.postDelayed(() -> { if (awake() && !a.shown && !a.isDestroyed()) all(msg("covered", n)); }, 250);
    }

    static String name(ScreenActivity a) {
        return a instanceof BottomActivity ? "bot" : "top";
    }

    static void homeKey(ScreenActivity a, boolean was) {
        guardHome();
        JSONObject o = msg("homekey", name(a));
        try { o.put("was", was).put("top", top != null && top.shown).put("bot", bottom != null && bottom.shown); } catch (JSONException ignored) { }
        all(o);
    }

    static void picked(ScreenActivity a, Uri u) {
        JSONObject o = msg("picked", null);
        if (u != null) try { o.put("url", "/picked/" + Files_.keep(u)); o.put("name", Files_.nameOf(app, u)); } catch (JSONException ignored) { }
        ui.post(() -> { ScreenActivity m = main(); if (m != null) m.tell(o); });
    }

    // ---- battery, network, sleep, installed apps
    static void start(App a) {
        app = a;
        IntentFilter f = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        a.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                String s = String.valueOf(i.getAction());
                if (s.equals(Intent.ACTION_SCREEN_OFF)) { Keys.reset(); all(msg("sleep", null)); }
                else if (s.equals(Intent.ACTION_SCREEN_ON)) { all(msg("wake", null)); status(); guard(); }
                else status();
            }
        }, f);
        IntentFilter p = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        p.addAction(Intent.ACTION_PACKAGE_REMOVED);
        p.addAction(Intent.ACTION_PACKAGE_CHANGED);
        p.addDataScheme("package");
        a.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                ui.removeCallbacks(apps);
                ui.postDelayed(apps, 800);
            }
        }, p);
        try {
            a.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { ui.post(Hub::status); }
                @Override public void onLost(Network n) { ui.post(Hub::status); }
            });
        } catch (Exception ignored) { }
        a.getSystemService(DisplayManager.class).registerDisplayListener(new DisplayManager.DisplayListener() {
            @Override public void onDisplayAdded(int id) { ui.postDelayed(Hub::screens, 600); }
            @Override public void onDisplayRemoved(int id) { ui.postDelayed(Hub::screens, 600); }
            @Override public void onDisplayChanged(int id) { }
        }, ui);
    }

    private static final Runnable apps = () -> { Files_.icons.evictAll(); all(msg("apps", null)); };

    /** A second screen appeared or went away. */
    private static void screens() {
        if (top == null) return;
        if (!top.mode.equals(top.screen())) { log("hub", "screens changed, now " + top.screen()); if (top.shown) top.build(); }
        if (secondDisplay(app) != null) ensureBottom(top);
    }

    private static String last = "";

    static void status() {
        Intent b = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        JSONObject o = msg("status", null);
        try {
            int lv = b == null ? 100 : b.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            o.put("bat", lv);
            o.put("chg", b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0);
            ConnectivityManager cm = app.getSystemService(ConnectivityManager.class);
            NetworkCapabilities c = cm.getNetworkCapabilities(cm.getActiveNetwork());
            boolean wifi = c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
            o.put("net", c == null ? "Offline" : wifi ? "Wi-Fi" : c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "Wired" : "Online");
            int sig = c == null ? 0 : 4;
            if (wifi) {
                @SuppressWarnings("deprecation") int rssi = app.getSystemService(WifiManager.class).getConnectionInfo().getRssi();
                if (rssi > -127) sig = 1 + WifiManager.calculateSignalLevel(rssi, 4);
            }
            o.put("sig", sig);
        } catch (Exception ignored) { }
        all(o);
    }

    // ---- how the Thor is being held, for the light on the glass
    private static final SensorEventListener tilt = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent e) {
            float x = e.values[0], y = e.values[1];
            if (sx > 8 && sy > 8) { bx = x; by = y; }
            bx += (x - bx) * .01f;                       // slowly take however it is held as level
            by += (y - by) * .01f;
            float nx = Math.max(-1, Math.min(1, (x - bx) / -4)), ny = Math.max(-1, Math.min(1, (y - by) / 4));
            if (Math.abs(nx - sx) + Math.abs(ny - sy) < .05f) return;
            sx = nx;
            sy = ny;
            if (top != null && top.shown) top.js("self.demNative&&demNative({e:'tilt',x:" + nx + ",y:" + ny + "})");
        }

        @Override public void onAccuracyChanged(Sensor s, int a) { }
    };

    static volatile boolean lean;

    /** Optimization: no tilt sensor, a slower monitor, and the icons kept in memory go. */
    static void lean(boolean v) {
        lean = v;
        Sys.slow = v;
        if (v) Files_.icons.evictAll();
        ui.post(() -> { if (top != null) tilt(top, top.resumed); });
    }

    /** Closes apps that only wait in the background. Android itself keeps the ones that are on show, play music or download. */
    static void sweep() {
        new Thread(() -> {
            ActivityManager am = app.getSystemService(ActivityManager.class);
            ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(m);
            long was = m.availMem;
            String kb = String.valueOf(android.provider.Settings.Secure.getString(app.getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD));
            for (String p : Files_.packages(app)) if (!p.equals(app.getPackageName()) && !kb.startsWith(p + "/")) try { am.killBackgroundProcesses(p); } catch (RuntimeException e) { log("hub", "sweep: " + e); }
            try { Thread.sleep(1500); } catch (InterruptedException ignored) { }
            am.getMemoryInfo(m);
            JSONObject o = msg("swept", null);
            try { o.put("mb", Math.max(0, (m.availMem - was) >> 20)); } catch (JSONException ignored) { }
            log("hub", "sweep: " + o);
            ui.post(() -> { ScreenActivity a = main(); if (a != null) a.tell(o); });
        }).start();
    }

    static void tilt(ScreenActivity a, boolean on) {
        on &= !lean;
        if (a instanceof BottomActivity || on == tiltOn) return;
        SensorManager m = app.getSystemService(SensorManager.class);
        Sensor s = m == null ? null : m.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if (s == null) return;
        tiltOn = on;
        if (on) m.registerListener(tilt, s, 40_000); else m.unregisterListener(tilt);
    }
}
