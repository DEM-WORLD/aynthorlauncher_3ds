package com.hingehome.launcher;

import android.app.ActivityManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.session.MediaController;
import android.provider.Settings;

import java.util.HashSet;
import java.util.Set;

/** Room in memory for a game. Android only lets go of apps that wait in the background: what is on a screen, plays or is needed stays. */
final class Room {
    private static boolean busy;

    /** Free and total memory, in MB. */
    static long[] mem() {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        Hub.app.getSystemService(ActivityManager.class).getMemoryInfo(m);
        return new long[]{m.availMem >> 20, m.totalMem >> 20};
    }

    static synchronized void make(String keep) {
        if (busy) return;
        busy = true;
        Thread t = new Thread(() -> {
            long before = mem()[0];
            int n = 0;
            try {
                PackageManager pm = Hub.app.getPackageManager();
                ActivityManager am = Hub.app.getSystemService(ActivityManager.class);
                Set<String> stay = new HashSet<>();
                for (String x : keep.split(" ")) stay.add(x.split("[/|]")[0]);
                stay.add(Hub.app.getPackageName());
                ResolveInfo h = pm.resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0);
                if (h != null) stay.add(h.activityInfo.packageName);
                String k = Settings.Secure.getString(Hub.app.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
                if (k != null) stay.add(k.split("/")[0]);
                MediaController c = Media.now();
                if (c != null) stay.add(c.getPackageName());
                Set<String> seen = new HashSet<>();
                for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                    ApplicationInfo i = r.activityInfo.applicationInfo;
                    String p = i.packageName;
                    if (!seen.add(p) || stay.contains(p) || (i.flags & ApplicationInfo.FLAG_PERSISTENT) != 0) continue;
                    if (i.category == ApplicationInfo.CATEGORY_GAME || Games.plays(p)) continue;      // a game in the background may hold progress that is not saved yet
                    am.killBackgroundProcesses(p);
                    n++;
                }
                Thread.sleep(1500);
            } catch (Exception e) {
                Hub.log("room", String.valueOf(e));
            }
            long[] m = mem();
            org.json.JSONObject o = Hub.msg("room", null);
            try { o.put("mb", Math.max(0, m[0] - before)).put("free", m[0]).put("total", m[1]).put("asked", n); } catch (org.json.JSONException ignored) { }
            Hub.all(o);
            synchronized (Room.class) { busy = false; }
        }, "room");
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }
}
