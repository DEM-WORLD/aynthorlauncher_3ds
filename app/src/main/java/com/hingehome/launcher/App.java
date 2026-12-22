package com.hingehome.launcher;

import android.app.Application;
import android.content.SharedPreferences;

/** Notices when the whole app dies over and over, so it can come back in Safe mode. */
public class App extends Application {
    static boolean safe;

    @Override
    public void onCreate() {
        super.onCreate();
        final SharedPreferences p = getSharedPreferences("crash", MODE_PRIVATE);
        long now = System.currentTimeMillis();
        String[] t = p.getString("times", "").split(",");
        int recent = 0;
        for (String s : t) if (!s.isEmpty() && now - Long.parseLong(s) < 90_000) recent++;
        safe = recent >= 3;
        if (safe) p.edit().remove("times").commit();
        final Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
            p.edit().putString("times", p.getString("times", "") + "," + System.currentTimeMillis())
                    .putString("last", String.valueOf(e)).commit();
            if (old != null) old.uncaughtException(thread, e);
        });
        // lets the emulator test look inside; never on in normal use
        if (android.util.Log.isLoggable(Hub.TAG, android.util.Log.VERBOSE)) android.webkit.WebView.setWebContentsDebuggingEnabled(true);
        Hub.start(this);
    }
}
