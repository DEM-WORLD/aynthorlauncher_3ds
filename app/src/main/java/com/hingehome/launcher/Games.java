package com.hingehome.launcher;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Your own games. You pick the folder they are in, this looks through it without ever changing anything, and opens a
 * game in the app that plays it. The menu only gets names. Which app understands what is in systems.json.
 */
final class Games {
    private static final int MOST = 4000, DEEP = 5;
    private static final ExecutorService work = Executors.newSingleThreadExecutor(), web = Executors.newSingleThreadExecutor();
    private static final Set<String> SKIP = new HashSet<>(Arrays.asList("saves", "save", "savedata", "savestates", "states", "system", "bios",
            "firmware", "keys", "cheats", "update", "updates", "dlc", "patches", "mods", "shaders", "screenshots", "config", "manuals", "videos", "android", "nand", "sdmc", "cache", "txt", "tools"));
    private static final Set<String> ART = new HashSet<>(Arrays.asList("covers", "cover", "boxart", "boxarts", "boxfront", "box2dfront", "namedboxarts", "images", "miximages", "media", "downloadedmedia", "downloadedimages"));
    private static final Pattern TITLE_ID = Pattern.compile("(?i)[\\[(]?(0100[0-9a-f]{12})[\\])]?"), EXTRA = Pattern.compile("(?i)[\\[(](upd|update|dlc|patch|addon)[^\\])]*[\\])]"),
            TAGS = Pattern.compile("\\s*[\\[(][^\\])]*[\\])]"), DISC = Pattern.compile("(?i)\\s*[\\[(]?(disc|disk|cd)\\s*([0-9]+|[a-d])(\\s*of\\s*[0-9]+)?[\\])]?");

    private static JSONArray systems;
    private static final Map<String, JSONObject> bySys = new HashMap<>();
    private static final Map<String, String> byDir = new HashMap<>(), byExt = new HashMap<>();
    private static Map<String, JSONObject> games = new LinkedHashMap<>();
    private static volatile boolean busy;
    static volatile boolean stopCovers;

    private static SharedPreferences pref() { return Hub.app.getSharedPreferences("games", 0); }
    private static File list() { return new File(Hub.app.getFilesDir(), "games.json"); }
    private static File covers() { File f = new File(Hub.app.getFilesDir(), "cover"); f.mkdirs(); return f; }

    private static synchronized void ready() {
        if (systems != null) return;
        try (InputStream in = Hub.app.getAssets().open("systems.json")) {
            JSONArray l = new JSONArray(new String(all(in, 1 << 20), StandardCharsets.UTF_8));
            for (int i = 0; i < l.length(); i++) {
                JSONObject s = l.getJSONObject(i);
                String id = s.getString("id");
                bySys.put(id, s);
                for (int k = 0; k < s.getJSONArray("dirs").length(); k++) byDir.put(s.getJSONArray("dirs").getString(k), id);
                for (int k = 0; k < s.getJSONArray("own").length(); k++) byExt.put(s.getJSONArray("own").getString(k), id);
            }
            systems = l;
            if (list().exists()) games = parse(new JSONArray(new String(Files.readAllBytes(list().toPath()), StandardCharsets.UTF_8)));
        } catch (Exception e) {
            Hub.log("games", "could not start: " + e);
            if (systems == null) systems = new JSONArray();
        }
    }

    private static Map<String, JSONObject> parse(JSONArray a) throws JSONException {
        Map<String, JSONObject> m = new LinkedHashMap<>();
        for (int i = 0; i < a.length(); i++) m.put(a.getJSONObject(i).getString("i"), a.getJSONObject(i));
        return m;
    }

    private static byte[] all(InputStream in, int most) throws java.io.IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = in.read(b)) > 0; ) { o.write(b, 0, n); if (o.size() > most) throw new java.io.IOException("too big"); }
        return o.toByteArray();
    }

    // ---- what the menu is told
    static synchronized String tell() {
        ready();
        JSONObject o = new JSONObject();
        try {
            JSONArray g = new JSONArray(), sy = new JSONArray(), r = new JSONArray();
            Map<String, Integer> count = new HashMap<>();
            for (JSONObject x : games.values()) {
                g.put(new JSONObject().put("i", x.getString("i")).put("n", x.getString("n")).put("s", x.getString("s")).put("x", x.getJSONObject("f").names()).put("c", x.has("c") || cover(x.getString("i")).exists() ? stamp(x.getString("i")) : 0));
                count.merge(x.getString("s"), 1, Integer::sum);
            }
            PackageManager pm = Hub.app.getPackageManager();
            for (int i = 0; i < systems.length(); i++) {
                JSONObject s = systems.getJSONObject(i);
                if (!count.containsKey(s.getString("id"))) continue;
                JSONArray p = new JSONArray(), want = new JSONArray();
                Set<String> names = new LinkedHashSet<>();
                JSONArray l = s.getJSONArray("p");
                for (int k = 0; k < l.length(); k++) {
                    JSONObject q = l.getJSONObject(k);
                    names.add(q.getString("n"));
                    if (!there(pm, q)) continue;
                    JSONObject e = new JSONObject().put("p", q.getString("p")).put("n", label(pm, q));
                    if (q.has("x")) e.put("x", q.getJSONArray("x"));
                    p.put(e);
                }
                for (String n : names) want.put(n);
                sy.put(new JSONObject().put("id", s.getString("id")).put("n", s.getString("n")).put("s", s.getString("s")).put("c", s.getString("c")).put("p", p).put("want", want).put("k", count.get(s.getString("id"))));
            }
            for (Uri u : roots()) r.put(new JSONObject().put("u", u.toString()).put("n", nice(u)));
            o.put("games", g).put("sys", sy).put("roots", r).put("busy", busy);
        } catch (JSONException e) {
            Hub.log("games", String.valueOf(e));
        }
        return o.toString();
    }

    private static long stamp(String id) { long t = cover(id).lastModified(); return t == 0 ? 1 : t / 1000; }

    private static boolean there(PackageManager pm, JSONObject q) throws JSONException {
        try {
            return pm.getActivityInfo(new ComponentName(q.getString("p"), q.getString("c")), 0).exported;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** The name the app gives itself, so a renamed build is recognised. RetroArch also says with which core. */
    private static String label(PackageManager pm, JSONObject q) throws JSONException {
        String n = q.getString("n");
        try { n = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(q.getString("p"), 0))).trim(); } catch (PackageManager.NameNotFoundException ignored) { }
        return q.has("k") ? n + ", " + q.getString("k") : n;
    }

    static void changed() {
        Hub.all(Hub.msg("games", null));
    }

    private static void say(String k, Object v) {
        JSONObject o = Hub.msg("gamesay", null);
        try { o.put("k", k).put("v", v); } catch (JSONException ignored) { }
        Hub.ui.post(() -> { ScreenActivity m = Hub.main(); if (m != null) m.tell(o); });
    }

    // ---- the folders you picked
    private static List<Uri> roots() {
        List<Uri> l = new ArrayList<>();
        for (UriPermission p : Hub.app.getContentResolver().getPersistedUriPermissions()) if (p.isReadPermission() && DocumentsContract.isTreeUri(p.getUri())) l.add(p.getUri());
        return l;
    }

    private static String nice(Uri u) {
        String[] p = DocumentsContract.getTreeDocumentId(u).split(":", 2);
        String d = p.length > 1 ? p[1] : "";
        return ("primary".equals(p[0]) ? "" : "SD card/") + (d.isEmpty() ? "primary".equals(p[0]) ? "Internal storage" : "everything" : d);
    }

    static void pick(Activity a) {
        try {
            a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), 9);
        } catch (Exception e) {
            Hub.trouble("There is no folder picker to open");
        }
    }

    static void picked(Uri u) {
        if (u == null) { say("none", 0); return; }
        try {
            Hub.app.getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Hub.log("games", "folder added: " + nice(u));
            scan();
        } catch (Exception e) {
            Hub.log("games", "folder: " + e);
            say("fail", "Android did not allow that folder");
        }
    }

    static void drop(String root) {
        try {
            Hub.app.getContentResolver().releasePersistableUriPermission(Uri.parse(root), Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception e) {
            Hub.log("games", "remove: " + e);
        }
        synchronized (Games.class) {
            ready();
            for (Iterator<JSONObject> i = games.values().iterator(); i.hasNext(); ) if (root.equals(i.next().optString("r"))) i.remove();
            store();
        }
        changed();
    }

    // ---- looking through them
    static void scan() {
        if (busy) return;
        busy = true;
        work.execute(() -> {
            long t = System.currentTimeMillis();
            synchronized (Games.class) { ready(); }
            Map<String, JSONObject> found = new LinkedHashMap<>();
            List<String> lost = new ArrayList<>();
            for (Uri r : roots()) {
                Look w = new Look(r, found);
                try {
                    w.dir(DocumentsContract.getTreeDocumentId(r), sysOf(last(nice(r))), 0, false);
                } catch (Exception e) {
                    // an SD card that is out right now: keep what was known about it
                    Hub.log("games", nice(r) + " could not be read: " + e);
                    lost.add(r.toString());
                }
                w.done();
            }
            synchronized (Games.class) {
                for (JSONObject o : games.values()) if (lost.contains(o.optString("r"))) found.putIfAbsent(o.optString("i"), o);
                games = found;
                store();
                busy = false;
            }
            Hub.log("games", found.size() + " found in " + (System.currentTimeMillis() - t) + " ms" + (lost.isEmpty() ? "" : ", " + lost.size() + " folder not there"));
            changed();
            say(lost.isEmpty() ? "done" : "away", found.size());
        });
    }

    private static void store() {
        try {
            JSONArray a = new JSONArray();
            for (JSONObject o : games.values()) a.put(o);
            File n = new File(list().getPath() + ".new");
            Files.write(n.toPath(), a.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(n.toPath(), list().toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            Hub.log("games", "could not be saved: " + e);
        }
    }

    private static String flat(String n) { return n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""); }
    private static String last(String p) { return p.substring(p.lastIndexOf('/') + 1); }

    static String sysOf(String dir) {
        String f = flat(dir), s = byDir.get(f);
        // "Nintendo - Game Boy Advance", "GBA roms", "PS2 games"
        if (s == null) s = byDir.get(f.replaceAll("(roms?|games?|isos?)$", ""));
        if (s == null && dir.contains(" - ")) s = byDir.get(flat(dir.substring(dir.lastIndexOf(" - ") + 3)));
        return s;
    }

    static String clean(String base) {
        String n = TAGS.matcher(base).replaceAll("").replace('_', ' ').replaceAll("\\s+", " ").trim();
        if (n.isEmpty()) n = base;
        Matcher m = Pattern.compile("^(.*), (The|A|An|Die|Der|Das|Les?|La)\\b(.*)$").matcher(n);
        return m.matches() ? m.group(2) + " " + m.group(1) + m.group(3) : n;
    }

    private static String id(String sys, String key) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-1").digest((sys + "|" + key).getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder("game:");
            for (int i = 0; i < 7; i++) b.append(String.format(Locale.ROOT, "%02x", h[i]));
            return b.toString();
        } catch (Exception e) {
            return "game:" + Integer.toHexString((sys + key).hashCode());
        }
    }

    /** One look through one folder you picked. */
    private static final class Look {
        final Uri root;
        final Map<String, JSONObject> to;
        final Map<String, String> art = new HashMap<>();
        final List<JSONObject> mine = new ArrayList<>();
        final ContentResolver cr = Hub.app.getContentResolver();
        long told;

        Look(Uri r, Map<String, JSONObject> m) { root = r; to = m; }

        void dir(String doc, String sys, int depth, boolean pictures) {
            List<String[]> dirs = new ArrayList<>(), files = new ArrayList<>();
            try (Cursor c = cr.query(DocumentsContract.buildChildDocumentsUriUsingTree(root, doc), new String[]{Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE}, null, null, null)) {
                if (c == null) throw new IllegalStateException("no answer");
                while (c.moveToNext()) {
                    String n = c.getString(1);
                    if (n == null || n.startsWith(".")) continue;
                    (Document.MIME_TYPE_DIR.equals(c.getString(2)) ? dirs : files).add(new String[]{c.getString(0), n});
                }
            } catch (RuntimeException e) {
                if (depth == 0) throw e;
                Hub.log("games", "skipped a folder: " + e);
                return;
            }
            Set<String> sheets = new HashSet<>();                       // a .cue or .m3u stands for the files next to it
            boolean cue = false;
            for (String[] f : files) {
                String x = ext(f[1]);
                if (x.equals("cue") || x.equals("gdi")) cue = true;
                if (x.equals("m3u")) sheets.add(DISC.matcher(base(f[1])).replaceAll("").trim().toLowerCase(Locale.ROOT));
            }
            for (String[] f : files) {
                if (to.size() >= MOST) return;
                String x = ext(f[1]), b = base(f[1]);
                if (x.equals("png") || x.equals("jpg") || x.equals("jpeg") || x.equals("webp")) { if (pictures || sys != null) art.putIfAbsent(b.toLowerCase(Locale.ROOT), f[0]); continue; }
                if (pictures) continue;
                String s = sys != null && has(bySys.get(sys), x) ? sys : byExt.get(x);
                if (s == null || cue && (x.equals("bin") || x.equals("img") || x.equals("iso"))) continue;
                if (!x.equals("m3u") && sheets.contains(DISC.matcher(b).replaceAll("").trim().toLowerCase(Locale.ROOT))) continue;
                Matcher t = TITLE_ID.matcher(b);
                String title = s.equals("switch") && t.find() ? t.group(1).toLowerCase(Locale.ROOT) : null;
                if (s.equals("switch") && (EXTRA.matcher(b).find() || title != null && !title.endsWith("000"))) continue;     // an update or an extra, not a game
                add(s, b, x, f[0], title);
            }
            long now = System.currentTimeMillis();
            if (now - told > 700) { told = now; say("found", to.size()); }
            if (depth >= DEEP) return;
            for (String[] d : dirs) {
                String f = flat(d[1]), s = sysOf(d[1]);
                if (SKIP.contains(f) && s == null) continue;
                boolean p = pictures || ART.contains(f);
                dir(d[0], s != null ? s : sys, depth + 1, p);
            }
        }

        private void add(String s, String b, String x, String doc, String title) {
            String n = clean(b), d = disc(b);
            if (d != null) n += " (Disc " + d + ")";
            // the same Switch game as .nsp for one app and as .nup for another is one game
            String key = s.equals("switch") ? title != null ? title : flat(n) : n.toLowerCase(Locale.ROOT);
            try {
                String i = id(s, key);
                JSONObject o = to.get(i);
                if (o == null && title != null) for (JSONObject q : mine) if (q.getString("s").equals(s) && flat(q.getString("n")).equals(flat(n))) o = q;
                if (o == null && s.equals("switch") && title == null) for (JSONObject q : mine) if (q.getString("s").equals(s) && flat(q.getString("n")).equals(flat(n))) o = q;
                if (o == null) {
                    o = new JSONObject().put("i", i).put("n", n).put("s", s).put("b", b).put("r", root.toString()).put("f", new JSONObject());
                    if (title != null) o.put("t", title);
                    to.put(i, o);
                    mine.add(o);
                }
                if (!o.getJSONObject("f").has(x)) o.getJSONObject("f").put(x, doc);
            } catch (JSONException e) {
                Hub.log("games", String.valueOf(e));
            }
        }

        void done() {
            for (JSONObject o : mine) try {
                String a = art.get(o.getString("b").toLowerCase(Locale.ROOT));
                if (a != null) o.put("c", a);
            } catch (JSONException ignored) { }
        }
    }

    private static String disc(String b) {
        Matcher m = Pattern.compile("(?i)[\\[(](?:disc|disk|cd)\\s*([0-9]+|[a-d])").matcher(b);
        return m.find() ? m.group(1).toUpperCase(Locale.ROOT) : null;
    }

    private static boolean has(JSONObject s, String x) {
        JSONArray a = s.optJSONArray("ext");
        for (int i = 0; a != null && i < a.length(); i++) if (x.equals(a.optString(i))) return true;
        return false;
    }

    private static String ext(String n) { int i = n.lastIndexOf('.'); return i < 1 ? "" : n.substring(i + 1).toLowerCase(Locale.ROOT); }
    private static String base(String n) { int i = n.lastIndexOf('.'); return i < 1 ? n : n.substring(0, i); }

    // ---- playing one
    /** Where the file is for apps that want a plain path: internal storage or an SD card. */
    static String path(String doc) {
        String[] p = doc.split(":", 2);
        if (p.length < 2) return null;
        return ("primary".equals(p[0]) ? "/storage/emulated/0/" : "/storage/" + p[0] + "/") + p[1];
    }

    /** Opens a game. Gives null when it went well, otherwise what went wrong in plain words. */
    static String play(Activity a, String id, String pkg, int display) {
        JSONObject g, s = null, q = null;
        synchronized (Games.class) { ready(); g = games.get(id); }
        try {
            if (g == null) return "That game is not in your games folder any more";
            s = bySys.get(g.getString("s"));
            JSONArray l = s.getJSONArray("p");
            for (int i = 0; i < l.length(); i++) if (l.getJSONObject(i).getString("p").equals(pkg) && there(Hub.app.getPackageManager(), l.getJSONObject(i))) { q = l.getJSONObject(i); break; }
            if (q == null) return "That app is not installed any more";
            JSONObject f = g.getJSONObject("f");
            String x = null;
            JSONArray can = q.has("x") ? q.getJSONArray("x") : s.getJSONArray("ext");
            for (int i = 0; i < can.length() && x == null; i++) if (f.has(can.getString(i))) x = can.getString(i);
            if (x == null) x = f.keys().next();
            String doc = f.getString(x);
            Uri u = DocumentsContract.buildDocumentUriUsingTree(Uri.parse(g.getString("r")), doc);
            try (Cursor c = Hub.app.getContentResolver().query(u, new String[]{Document.COLUMN_SIZE}, null, null, null)) {
                if (c == null || !c.moveToFirst()) return "The file is not there. Is the SD card in?";
            } catch (RuntimeException e) {
                return "The file is not there. Is the SD card in?";
            }
            Intent i = new Intent(q.has("a") ? q.getString("a") : null).setComponent(new ComponentName(pkg, q.getString("c")));
            if (q.has("d")) { if (q.has("t")) i.setDataAndType(u, q.getString("t")); else i.setData(u); }
            JSONObject e = q.optJSONObject("e");
            if (e != null) for (Iterator<String> k = e.keys(); k.hasNext(); ) {
                String n = k.next(), v = e.getString(n);
                String val = v.equals("uri") ? u.toString() : v.equals("path") ? path(doc) : v.substring(1);
                if (val != null) i.putExtra(n, val);
            }
            i.setClipData(ClipData.newRawUri("", u));                        // so the right to read it goes along, also for apps that only get its address as text
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (q.optInt("f") == 1) i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            try { Hub.app.grantUriPermission(pkg, u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception z) { Hub.log("games", "grant: " + z); }
            a.startActivity(i, ActivityOptions.makeBasic().setLaunchDisplayId(display).toBundle());
            Hub.log("games", "opened " + g.getString("n") + " (" + x + ") with " + pkg + " on display " + display);
            return null;
        } catch (Exception e) {
            Hub.log("games", "play: " + e);
            return "It would not open with that app";
        }
    }

    // ---- covers
    static File cover(String id) { return new File(covers(), id.replaceAll("[^a-z0-9]", "")); }

    /** A small copy of a cover, made the first time it is asked for. */
    static byte[] picture(String id) throws Exception {
        File f = cover(id);
        if (!f.exists()) {
            JSONObject g;
            synchronized (Games.class) { ready(); g = games.get(id); }
            if (g == null || !g.has("c")) return null;
            try (InputStream in = Hub.app.getContentResolver().openInputStream(DocumentsContract.buildDocumentUriUsingTree(Uri.parse(g.getString("r")), g.getString("c")))) {
                if (!save(id, all(in, 24 << 20))) return null;
            }
        }
        return Files.readAllBytes(f.toPath());
    }

    private static boolean save(String id, byte[] b) throws java.io.IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, o);
        if (o.outWidth < 8 || o.outHeight < 8) return false;
        o.inSampleSize = Integer.highestOneBit(Math.max(1, Math.max(o.outWidth, o.outHeight) / 512));
        o.inJustDecodeBounds = false;
        Bitmap m = BitmapFactory.decodeByteArray(b, 0, b.length, o);
        if (m == null) return false;
        float k = Math.min(1f, 512f / Math.max(m.getWidth(), m.getHeight()));
        Bitmap z = k < 1 ? Bitmap.createScaledBitmap(m, Math.max(1, Math.round(m.getWidth() * k)), Math.max(1, Math.round(m.getHeight() * k)), true) : m;
        ByteArrayOutputStream w = new ByteArrayOutputStream();
        z.compress(android.os.Build.VERSION.SDK_INT >= 30 ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP, 88, w);
        File n = new File(cover(id).getPath() + ".new");
        Files.write(n.toPath(), w.toByteArray());
        Files.move(n.toPath(), cover(id).toPath(), StandardCopyOption.REPLACE_EXISTING);
        return true;
    }

    static boolean setCover(String id, String data) {
        if (!id.matches("game:[0-9a-f]{4,20}")) return false;
        try {
            if (data.isEmpty()) { cover(id).delete(); changed(); return true; }
            boolean ok = save(id, android.util.Base64.decode(data, android.util.Base64.DEFAULT));
            if (ok) changed();
            return ok;
        } catch (Exception e) {
            Hub.log("games", "cover: " + e);
            return false;
        }
    }

    /** Fetches missing covers from the libretro project's free collection on GitHub. Runs only when you ask for it. Titles are matched here, on the device; only the address of a cover goes out. */
    private static volatile String why = "";

    static void getCovers() {
        stopCovers = false;
        why = "";
        List<JSONObject> l;
        synchronized (Games.class) { ready(); l = new ArrayList<>(games.values()); }
        web.execute(() -> {
            int got = 0, seen = 0, todo = 0, broken = 0, named = 0;
            List<JSONObject> need = new ArrayList<>();
            for (JSONObject g : l) if (!g.has("c") && !cover(g.optString("i")).exists() && !bySys.get(g.optString("s")).optString("art").isEmpty()) need.add(g);
            todo = need.size();
            need.sort((x, y) -> x.optString("s").compareTo(y.optString("s")));      // one list of names in memory at a time
            Map<String, Covers> lists = new HashMap<>();
            for (JSONObject g : need) {
                if (stopCovers || broken > 6) break;
                seen++;
                String sys = g.optString("s"), t = null;
                Covers c = lists.get(sys);
                try {
                    if (c == null) try (java.io.Reader in = new java.io.InputStreamReader(Hub.app.getAssets().open("covers/" + sys + ".txt"), StandardCharsets.UTF_8)) { lists.clear(); lists.put(sys, c = new Covers(in)); }
                    t = c.find(DISC.matcher(g.optString("b")).replaceAll("").trim(), g.optString("n"));
                } catch (Exception e) { why = String.valueOf(e); }
                if (t != null) {
                    named++;
                    int r = fetch(g.optString("i"), c.home, t, true);
                    if (r == 200) { got++; broken = 0; } else if (r != 404) broken++;
                }
                if (seen % 5 == 0 || seen == todo) { say("covers", seen + " of " + todo); if (got > 0) changed(); }
            }
            Hub.log("games", "covers: " + got + " added, " + seen + " of " + todo + " looked for, " + named + " known" + (why.isEmpty() ? "" : ", " + why));
            changed();
            say(broken > 6 || broken > 0 && broken == named ? "offline" : "covered", got);
        });
    }

    private static int fetch(String id, String home, String name, boolean follow) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("https://raw.githubusercontent.com/libretro-thumbnails/" + home + "/Named_Boxarts/" + enc(name) + ".png").openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "DEM-OS launcher");
            int r = c.getResponseCode();
            if (r != 200) { why = "the server said " + r; return r; }
            byte[] b;
            try (InputStream in = c.getInputStream()) { b = all(in, 12 << 20); }
            String t = b.length < 300 ? new String(b, StandardCharsets.UTF_8).trim() : "";             // the collection uses small files that only name another one
            if (follow && t.endsWith(".png") && !t.contains("/")) return fetch(id, home, t.substring(0, t.length() - 4), false);
            return save(id, b) ? 200 : 404;
        } catch (Exception e) {
            why = String.valueOf(e);
            return -1;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String enc(String s) throws java.io.UnsupportedEncodingException { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); }
}
