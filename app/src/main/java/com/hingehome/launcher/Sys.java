package com.hingehome.launcher;

import android.app.ActivityManager;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Display;
import android.hardware.display.DisplayManager;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;

/** Heat, memory, power and speed, once a second, and only while the Thor monitor is on screen. */
final class Sys {
    private static Handler h;
    private static boolean on;
    static volatile boolean slow;                        // Optimization is on: look every five seconds, not every second
    private static List<File> cpu, gpu;
    private static int cores;

    static synchronized void watch(boolean b) {
        if (h == null) {
            if (!b) return;
            HandlerThread t = new HandlerThread("monitor", android.os.Process.THREAD_PRIORITY_BACKGROUND);
            t.start();
            h = new Handler(t.getLooper());
        }
        if (b == on) return;
        on = b;
        h.removeCallbacks(tick);
        if (b) h.post(tick);
    }

    private static final Runnable tick = new Runnable() {
        @Override
        public void run() {
            ScreenActivity t = Hub.top, b = Hub.bottom;
            if (!on || ((t == null || !t.shown) && (b == null || !b.shown))) { on = false; return; }
            try { Hub.all(read()); } catch (Exception ignored) { }
            h.postDelayed(this, slow ? 5000 : 1000);
        }
    };

    private static String line(File f) {
        try (BufferedReader r = new BufferedReader(new FileReader(f))) { return r.readLine(); } catch (Exception e) { return null; }
    }

    /** Android hides some of these on some devices. Whatever can't be read is left out. */
    private static void find() {
        cpu = new ArrayList<>();
        gpu = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            File z = new File("/sys/class/thermal/thermal_zone" + i);
            String t = line(new File(z, "type"));
            if (t == null) { if (i > 90) break; else continue; }
            t = t.toLowerCase();
            if (t.startsWith("gpu")) gpu.add(new File(z, "temp"));
            else if (t.startsWith("cpu") && !t.contains("step")) cpu.add(new File(z, "temp"));
        }
        while (cpu.size() > 10) cpu.remove(cpu.size() - 1);
        cores = Runtime.getRuntime().availableProcessors();
    }

    private static Double hottest(List<File> l) {
        double m = 0;
        for (File f : l) try {
            double v = Double.parseDouble(line(f).trim());
            if (v > 1000) v /= 1000;
            if (v > 5 && v < 150) m = Math.max(m, v);
        } catch (Exception ignored) { }
        return m > 0 ? m : null;
    }

    static JSONObject read() throws Exception {
        if (cpu == null) find();
        JSONObject o = Hub.msg("sys", null);
        o.putOpt("cpu", hottest(cpu));
        o.putOpt("gpu", hottest(gpu));
        Intent b = Hub.app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int t = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
            if (t > 0) o.put("bt", t / 10.0);
            long i = Math.abs(Hub.app.getSystemService(BatteryManager.class).getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW));
            if (i != Math.abs(Long.MIN_VALUE) && i > 0 && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) == 0) {
                if (i < 20_000) i *= 1000;                      // some devices answer in thousandths
                double w = i / 1e6 * b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000.0;
                if (w > .05 && w < 60) o.put("w", Math.round(w * 10) / 10.0);
            }
        }
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        Hub.app.getSystemService(ActivityManager.class).getMemoryInfo(m);
        if (m.totalMem > 0) o.put("ram", Math.round(100.0 * (m.totalMem - m.availMem) / m.totalMem));
        double g = 0;
        for (int i = 0; i < cores; i++) try { g = Math.max(g, Double.parseDouble(line(new File("/sys/devices/system/cpu/cpu" + i + "/cpufreq/scaling_cur_freq")).trim()) / 1e6); } catch (Exception ignored) { }
        if (g > .05) o.put("ghz", Math.round(g * 10) / 10.0);
        Display d = Hub.app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        if (d != null) o.put("hz", Math.round(d.getRefreshRate()));
        return o;
    }
}
