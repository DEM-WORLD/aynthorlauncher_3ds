package com.hingehome.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.LruCache;
import android.webkit.WebResourceResponse;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Hands the menu its own files, the real app icons, and pictures you pick. */
final class Files_ {
    static final LruCache<String, byte[]> icons = new LruCache<String, byte[]>(6 << 20) {
        @Override protected int sizeOf(String k, byte[] v) { return v.length; }
    };
    private static final Map<Integer, Uri> picks = new HashMap<>();
    private static int next = 1;

    static synchronized int keep(Uri u) {
        picks.put(next, u);
        return next++;
    }

    static String nameOf(Context c, Uri u) {
        try (Cursor q = c.getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (q != null && q.moveToFirst()) return q.getString(0);
        } catch (Exception ignored) { }
        return "file";
    }

    static WebResourceResponse serve(Context c, Uri u) {
        String p = u.getPath() == null ? "" : u.getPath();
        try {
            if (p.startsWith("/pic/")) {
                java.io.File f = pic(p.substring(5));
                byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
                return bytes(b.length > 12 && b[0] == 'R' && b[8] == 'W' ? "image/webp" : b.length > 3 && b[1] == 'P' ? "image/png" : "image/jpeg", b);
            }
            if (p.startsWith("/live/")) {
                java.io.File f = live(p.substring(6));
                String x = f.getName().substring(f.getName().indexOf('.') + 1);
                return new WebResourceResponse(x.equals("gif") || x.equals("webp") ? "image/" + x : x.equals("webm") ? "video/webm" : "video/mp4", null, new java.io.FileInputStream(f));
            }
            if (p.startsWith("/art/") && Media.art != null) return bytes("image/jpeg", Media.art);
            if (p.startsWith("/icon/game:")) { byte[] b = Games.picture(p.substring(6)); return b == null ? none() : bytes("image/webp", b); }
            if (p.startsWith("/hero/game:") || p.startsWith("/logo/game:")) {
                java.io.File f = p.startsWith("/hero/") ? Games.hero(p.substring(6)) : Games.logo(p.substring(6));
                return f.exists() ? bytes("image/webp", java.nio.file.Files.readAllBytes(f.toPath())) : none();
            }
            if (p.startsWith("/icon/")) return bytes("image/png", icon(c, p.substring(6)));
            if (p.startsWith("/picked/")) {
                Uri f = picks.get(Integer.parseInt(p.substring(8)));
                String t = c.getContentResolver().getType(f);
                return new WebResourceResponse(t == null ? "application/octet-stream" : t, null, c.getContentResolver().openInputStream(f));
            }
            String n = p.equals("/") ? "index.html" : p.substring(1);
            InputStream in = c.getAssets().open("www/" + n);
            String t = n.endsWith(".html") ? "text/html" : n.endsWith(".js") ? "text/javascript" : n.endsWith(".woff2") ? "font/woff2" : n.endsWith(".woff") ? "font/woff" : "application/octet-stream";
            return new WebResourceResponse(t, t.startsWith("text") ? "utf-8" : null, in);
        } catch (Exception e) {
            return none();
        }
    }

    static WebResourceResponse none() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, new ByteArrayInputStream(new byte[0]));
    }

    // ---- pictures on widgets, kept as small copies in the app's own storage
    private static java.io.File pic(String id) {
        if (!id.matches("[a-z0-9]{1,14}")) throw new IllegalArgumentException("name");
        return new java.io.File(new java.io.File(Hub.app.getFilesDir(), "pic"), id);
    }

    static boolean savePic(String id, String data) {
        try {
            java.io.File f = pic(id);
            f.getParentFile().mkdirs();
            java.nio.file.Files.write(f.toPath(), android.util.Base64.decode(data, android.util.Base64.DEFAULT));
            return true;
        } catch (Exception e) {
            Hub.log("picture", String.valueOf(e));
            return false;
        }
    }

    static void prune(String keep) {
        java.io.File[] l = new java.io.File(Hub.app.getFilesDir(), "pic").listFiles();
        List<String> k = java.util.Arrays.asList(keep.split(","));
        if (l != null) for (java.io.File f : l) if (!k.contains(f.getName()) && System.currentTimeMillis() - f.lastModified() > 7L * 86_400_000) f.delete();
    }

    // ---- live wallpapers: a copy of the video or GIF you picked, so it keeps working when the original moves
    private static final long LIVE_MAX = 150L << 20;

    private static java.io.File live(String id) {
        if (!id.matches("[a-z0-9]{2,12}\\.(mp4|webm|gif|webp|mkv|mov)")) throw new IllegalArgumentException("name");
        return new java.io.File(new java.io.File(Hub.app.getFilesDir(), "live"), id);
    }

    static void keepLive(String slot, String url) {
        new Thread(() -> {
            JSONObject o = Hub.msg("live", null);
            java.io.File t = null;
            try {
                o.put("slot", slot);
                Uri u;
                synchronized (Files_.class) { u = picks.get(Integer.parseInt(url.substring(url.lastIndexOf('/') + 1))); }
                String m = String.valueOf(Hub.app.getContentResolver().getType(u)), n = nameOf(Hub.app, u).toLowerCase(java.util.Locale.ROOT);
                String x = m.contains("gif") ? "gif" : m.contains("webp") ? "webp" : m.contains("webm") ? "webm" : m.contains("matroska") || n.endsWith(".mkv") ? "mkv" : m.contains("quicktime") ? "mov" : m.startsWith("video/") || n.endsWith(".mp4") ? "mp4" : null;
                if (x == null) { o.put("m", "Pick a video, a GIF or an animated WebP."); return; }
                java.io.File f = live(Long.toString(System.currentTimeMillis(), 36) + "." + x);
                f.getParentFile().mkdirs();
                t = new java.io.File(f.getPath() + ".part");
                long all = 0, room = f.getParentFile().getUsableSpace() - (300L << 20);
                try (InputStream in = Hub.app.getContentResolver().openInputStream(u); java.io.OutputStream out = new java.io.FileOutputStream(t)) {
                    byte[] b = new byte[1 << 16];
                    for (int r; (r = in.read(b)) > 0; out.write(b, 0, r)) {
                        all += r;
                        if (all > LIVE_MAX) { o.put("m", "That file is over 150 MB. A shorter clip works better as a wallpaper."); return; }
                        if (all > room) { o.put("m", "There is not enough room on the device for a copy."); return; }
                    }
                }
                if (all > 0 && t.renameTo(f)) o.put("id", f.getName()); else o.put("m", "That file is empty.");
            } catch (Exception e) {
                Hub.log("live", String.valueOf(e));
                try { o.put("m", "That file could not be read."); } catch (Exception ignored) { }
            } finally {
                if (t != null) t.delete();
                Hub.ui.post(() -> { ScreenActivity a = Hub.main(); if (a != null) a.tell(o); });
            }
        }, "live").start();
    }

    /** Clears out copies that no style uses any more. A new one gets a day first. Your own originals are never touched. */
    static void pruneLive(String keep) {
        java.io.File[] l = new java.io.File(Hub.app.getFilesDir(), "live").listFiles();
        List<String> k = java.util.Arrays.asList(keep.split(","));
        if (l != null) for (java.io.File f : l) if (!k.contains(f.getName()) && System.currentTimeMillis() - f.lastModified() > 86_400_000L) f.delete();
    }

    private static WebResourceResponse bytes(String t, byte[] b) {
        return new WebResourceResponse(t, null, new ByteArrayInputStream(b));
    }

    /** The icon as a full square: both layers of a modern icon, without the circle Android usually cuts it to. */
    private static byte[] icon(Context c, String id) throws Exception {
        byte[] b = icons.get(id);
        if (b != null) return b;
        String[] s = id.split("/", 2);
        PackageManager pm = c.getPackageManager();
        Drawable d = pm.getActivityInfo(new ComponentName(s[0], s[1]), 0).loadUnbadgedIcon(pm);
        int z = 256;
        Bitmap m = Bitmap.createBitmap(z, z, Bitmap.Config.ARGB_8888);
        Canvas v = new Canvas(m);
        if (d instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable a = (AdaptiveIconDrawable) d;
            int o = z / 4;                                  // the outer sixth of each side is only there for effects
            v.drawColor(Color.WHITE);
            for (Drawable x : new Drawable[]{a.getBackground(), a.getForeground()}) if (x != null) { x.setBounds(-o, -o, z + o, z + o); x.draw(v); }
        } else {
            // An older icon has its own shape, so it sits on white with a little room
            v.drawColor(Color.WHITE);
            int o = z / 12;
            d.setBounds(o, o, z - o, z - o);
            d.draw(v);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        m.compress(Bitmap.CompressFormat.PNG, 100, out);
        m.recycle();
        b = out.toByteArray();
        icons.put(id, b);
        return b;
    }

    static String apps(Context c) {
        PackageManager pm = c.getPackageManager();
        JSONArray a = new JSONArray();
        HashSet<String> seen = new HashSet<>();
        List<ResolveInfo> l = new ArrayList<>(pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0));
        HashSet<String> normal = new HashSet<>();
        for (ResolveInfo r : l) normal.add(r.activityInfo.packageName);
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), 0))
            if (!normal.contains(r.activityInfo.packageName)) l.add(r);          // apps that only have a TV icon
        for (ResolveInfo r : l) try {
            if (r.activityInfo.packageName.equals(c.getPackageName())) continue;
            String id = r.activityInfo.packageName + "/" + r.activityInfo.name;
            if (!seen.add(id)) continue;
            ApplicationInfo i = r.activityInfo.applicationInfo;
            CharSequence k = ApplicationInfo.getCategoryTitle(c, i.category);
            boolean game = i.category == ApplicationInfo.CATEGORY_GAME;
            a.put(new JSONObject().put("i", id).put("n", String.valueOf(r.loadLabel(pm)).trim()).put("d", game ? "Game" : k != null ? k.toString() : "App").put("gm", game || Games.plays(i.packageName))
                    .put("sy", (i.flags & ApplicationInfo.FLAG_SYSTEM) != 0).put("at", installed(pm, i.packageName)));
        } catch (Exception ignored) { }
        Hub.log("apps", a.length() + " found");
        return a.toString();
    }

    private static long installed(PackageManager pm, String p) {
        try { return pm.getPackageInfo(p, 0).firstInstallTime; } catch (Exception e) { return 0; }
    }

    /** Room left on the device and on an SD card, in GB. */
    static String disk() {
        JSONArray a = new JSONArray();
        try {
            android.app.usage.StorageStatsManager m = Hub.app.getSystemService(android.app.usage.StorageStatsManager.class);
            java.util.UUID u = android.os.storage.StorageManager.UUID_DEFAULT;
            a.put(new JSONArray().put("Thor").put(gb(m.getFreeBytes(u))).put(gb(m.getTotalBytes(u))));
        } catch (Exception e) {
            android.os.StatFs f = new android.os.StatFs(android.os.Environment.getDataDirectory().getPath());
            try { a.put(new JSONArray().put("Thor").put(gb(f.getAvailableBytes())).put(gb(f.getTotalBytes()))); } catch (Exception ignored) { }
        }
        try {
            java.io.File[] l = Hub.app.getExternalFilesDirs(null);
            for (int i = 1; i < l.length; i++) {
                if (l[i] == null) continue;
                android.os.StatFs f = new android.os.StatFs(l[i].getPath());
                a.put(new JSONArray().put("SD card").put(gb(f.getAvailableBytes())).put(gb(f.getTotalBytes())));
                break;
            }
        } catch (Exception ignored) { }
        return a.toString();
    }

    private static double gb(long b) { return Math.round(b / 1e8) / 10.0; }
}
