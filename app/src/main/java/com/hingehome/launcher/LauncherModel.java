package com.hingehome.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Holds every app, the user's order and folders, and which tile is selected.
 * Both screens read from this one object, so the top screen always shows
 * whatever is selected on the bottom screen. Main thread only, except icon loading.
 */
public final class LauncherModel {

    public interface Listener {
        void onModelChanged();
    }

    public abstract static class Item {
        public abstract String label();
    }

    public static final class AppItem extends Item {
        public final ComponentName component;
        public String name;
        public volatile Bitmap icon;
        public boolean tvOnly;

        AppItem(ComponentName component, String name) {
            this.component = component;
            this.name = name;
        }

        public String key() {
            return component.flattenToString();
        }

        @Override
        public String label() {
            return name;
        }
    }

    public static final class FolderItem extends Item {
        public String name;
        public final ArrayList<AppItem> apps = new ArrayList<>();

        FolderItem(String name) {
            this.name = name;
        }

        @Override
        public String label() {
            return name;
        }
    }

    private static final String PREFS = "hinge_home";
    private static final String KEY_LAYOUT = "layout";
    private static final String KEY_HIDDEN = "hidden";
    private static final String KEY_ROWS = "rows";
    private static final String KEY_THEME = "theme";
    private static final int ICON_PX = 192;

    private static LauncherModel instance;

    private final Context app;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService iconLoader = Executors.newSingleThreadExecutor();
    private final ArrayList<Listener> listeners = new ArrayList<>();

    private final ArrayList<Item> root = new ArrayList<>();
    private final Map<String, AppItem> installed = new HashMap<>();
    private final Set<String> hidden = new HashSet<>();

    private FolderItem openFolder;
    private int rootSelected;
    private int folderSelected;
    private int rows;
    private int themeIndex;

    public static LauncherModel get(Context context) {
        if (instance == null) {
            instance = new LauncherModel(context.getApplicationContext());
        }
        return instance;
    }

    private LauncherModel(Context app) {
        this.app = app;
        this.prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.rows = clamp(prefs.getInt(KEY_ROWS, 3), 1, 5);
        this.themeIndex = prefs.getInt(KEY_THEME, 0);
        String hiddenJson = prefs.getString(KEY_HIDDEN, "[]");
        try {
            JSONArray arr = new JSONArray(hiddenJson);
            for (int i = 0; i < arr.length(); i++) hidden.add(arr.getString(i));
        } catch (Exception ignored) {
        }
        reload();
    }

    // ---------------------------------------------------------------- listeners

    public void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void notifyChanged() {
        for (Listener l : new ArrayList<>(listeners)) l.onModelChanged();
    }

    // ---------------------------------------------------------------- loading

    /** Reads the installed apps and rebuilds the menu from the saved layout. */
    public void reload() {
        PackageManager pm = app.getPackageManager();
        Map<String, AppItem> found = new HashMap<>();
        addLaunchables(pm, Intent.CATEGORY_LAUNCHER, false, found);
        addLaunchables(pm, Intent.CATEGORY_LEANBACK_LAUNCHER, true, found);

        // Keep the icons we already have for apps that are still installed.
        for (Map.Entry<String, AppItem> e : found.entrySet()) {
            AppItem old = installed.get(e.getKey());
            if (old != null && old.icon != null) e.getValue().icon = old.icon;
        }
        installed.clear();
        installed.putAll(found);

        String keepFolderName = openFolder != null ? openFolder.name : null;
        root.clear();
        Set<String> placed = new HashSet<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_LAYOUT, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if ("folder".equals(o.optString("t"))) {
                    FolderItem f = new FolderItem(o.optString("n", "Folder"));
                    JSONArray apps = o.optJSONArray("a");
                    if (apps != null) {
                        for (int j = 0; j < apps.length(); j++) {
                            AppItem a = installed.get(apps.getString(j));
                            if (a != null && !hidden.contains(a.key()) && placed.add(a.key())) f.apps.add(a);
                        }
                    }
                    if (!f.apps.isEmpty()) root.add(f);
                } else {
                    AppItem a = installed.get(o.optString("c"));
                    if (a != null && !hidden.contains(a.key()) && placed.add(a.key())) root.add(a);
                }
            }
        } catch (Exception ignored) {
        }

        ArrayList<AppItem> fresh = new ArrayList<>();
        for (AppItem a : installed.values()) {
            if (!placed.contains(a.key()) && !hidden.contains(a.key())) fresh.add(a);
        }
        sortByName(fresh);
        root.addAll(fresh);

        openFolder = null;
        if (keepFolderName != null) {
            for (Item it : root) {
                if (it instanceof FolderItem && ((FolderItem) it).name.equals(keepFolderName)) {
                    openFolder = (FolderItem) it;
                }
            }
        }
        rootSelected = clamp(rootSelected, 0, Math.max(0, root.size() - 1));
        if (openFolder != null) {
            folderSelected = clamp(folderSelected, 0, Math.max(0, openFolder.apps.size() - 1));
        }
        save();
        loadMissingIcons();
        notifyChanged();
    }

    private void addLaunchables(PackageManager pm, String category, boolean tv, Map<String, AppItem> out) {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(category);
        List<ResolveInfo> list = pm.queryIntentActivities(intent, 0);
        for (ResolveInfo ri : list) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(app.getPackageName())) continue;
            // An app that has a phone launcher icon keeps that one.
            boolean samePackageListed = false;
            for (AppItem existing : out.values()) {
                if (existing.component.getPackageName().equals(pkg)) {
                    samePackageListed = true;
                    break;
                }
            }
            if (tv && samePackageListed) continue;
            ComponentName cn = new ComponentName(pkg, ri.activityInfo.name);
            CharSequence label = ri.loadLabel(pm);
            AppItem item = new AppItem(cn, label != null ? label.toString() : pkg);
            item.tvOnly = tv;
            out.put(item.key(), item);
        }
    }

    private void loadMissingIcons() {
        final ArrayList<AppItem> todo = new ArrayList<>();
        for (AppItem a : installed.values()) if (a.icon == null) todo.add(a);
        if (todo.isEmpty()) return;
        iconLoader.execute(() -> {
            PackageManager pm = app.getPackageManager();
            int done = 0;
            for (AppItem a : todo) {
                try {
                    Drawable d;
                    if (a.tvOnly) {
                        d = pm.getActivityBanner(a.component);
                        if (d == null) d = pm.getActivityIcon(a.component);
                    } else {
                        d = pm.getActivityIcon(a.component);
                    }
                    a.icon = toBitmap(d);
                } catch (Exception e) {
                    a.icon = null;
                }
                if (++done % 12 == 0) main.post(this::notifyChanged);
            }
            main.post(this::notifyChanged);
        });
    }

    private static Bitmap toBitmap(Drawable d) {
        int w = d.getIntrinsicWidth();
        int h = d.getIntrinsicHeight();
        if (w <= 0 || h <= 0) {
            w = ICON_PX;
            h = ICON_PX;
        }
        float scale = (float) ICON_PX / Math.max(w, h);
        int bw = Math.max(1, Math.round(w * scale));
        int bh = Math.max(1, Math.round(h * scale));
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        d.setBounds(0, 0, bw, bh);
        d.draw(c);
        return b;
    }

    private static void sortByName(List<? extends Item> list) {
        final Collator col = Collator.getInstance();
        Collections.sort(list, (a, b) -> col.compare(a.label(), b.label()));
    }

    // ---------------------------------------------------------------- saving

    public void save() {
        JSONArray arr = new JSONArray();
        try {
            for (Item it : root) {
                JSONObject o = new JSONObject();
                if (it instanceof FolderItem) {
                    FolderItem f = (FolderItem) it;
                    o.put("t", "folder");
                    o.put("n", f.name);
                    JSONArray apps = new JSONArray();
                    for (AppItem a : f.apps) apps.put(a.key());
                    o.put("a", apps);
                } else {
                    o.put("t", "app");
                    o.put("c", ((AppItem) it).key());
                }
                arr.put(o);
            }
        } catch (Exception ignored) {
        }
        JSONArray hid = new JSONArray();
        for (String h : hidden) hid.put(h);
        prefs.edit()
                .putString(KEY_LAYOUT, arr.toString())
                .putString(KEY_HIDDEN, hid.toString())
                .putInt(KEY_ROWS, rows)
                .putInt(KEY_THEME, themeIndex)
                .apply();
    }

    // ---------------------------------------------------------------- what is on screen

    /** The tiles shown right now: the main menu, or the open folder's apps. */
    public List<? extends Item> current() {
        return openFolder != null ? openFolder.apps : root;
    }

    public FolderItem openFolder() {
        return openFolder;
    }

    public int selected() {
        return openFolder != null ? folderSelected : rootSelected;
    }

    public Item selectedItem() {
        List<? extends Item> cur = current();
        int s = selected();
        return s >= 0 && s < cur.size() ? cur.get(s) : null;
    }

    public void select(int index) {
        int max = current().size() - 1;
        int v = clamp(index, 0, Math.max(0, max));
        if (openFolder != null) folderSelected = v;
        else rootSelected = v;
        notifyChanged();
    }

    public int rows() {
        return rows;
    }

    public void setRows(int r) {
        rows = clamp(r, 1, 5);
        save();
        notifyChanged();
    }

    public int themeIndex() {
        return themeIndex;
    }

    public void setThemeIndex(int t) {
        themeIndex = ((t % Theme.COUNT) + Theme.COUNT) % Theme.COUNT;
        save();
        notifyChanged();
    }

    public int hiddenCount() {
        return hidden.size();
    }

    // ---------------------------------------------------------------- folders

    public void enterFolder(FolderItem f) {
        openFolder = f;
        folderSelected = 0;
        notifyChanged();
    }

    /** Returns true if a folder was open. */
    public boolean exitFolder() {
        if (openFolder == null) return false;
        int idx = root.indexOf(openFolder);
        openFolder = null;
        if (idx >= 0) rootSelected = idx;
        notifyChanged();
        return true;
    }

    public void renameFolder(FolderItem f, String name) {
        String n = name == null ? "" : name.trim();
        f.name = n.isEmpty() ? "Folder" : n;
        save();
        notifyChanged();
    }

    /** Puts every app in the folder back on the main menu, where the folder was. */
    public void ungroup(FolderItem f) {
        int idx = root.indexOf(f);
        if (idx < 0) return;
        if (openFolder == f) openFolder = null;
        root.remove(idx);
        root.addAll(idx, f.apps);
        rootSelected = idx;
        save();
        notifyChanged();
    }

    public void removeFromFolder(FolderItem f, AppItem a) {
        int fIdx = root.indexOf(f);
        if (fIdx < 0 || !f.apps.remove(a)) return;
        root.add(fIdx + 1, a);
        if (f.apps.isEmpty()) {
            root.remove(f);
            if (openFolder == f) openFolder = null;
            rootSelected = clamp(fIdx, 0, Math.max(0, root.size() - 1));
        } else {
            folderSelected = clamp(folderSelected, 0, f.apps.size() - 1);
        }
        save();
        notifyChanged();
    }

    // ---------------------------------------------------------------- moving tiles

    /** Moves a tile inside the list on screen. */
    public void move(int from, int to) {
        if (openFolder != null) {
            moveIn(openFolder.apps, from, to);
            folderSelected = clamp(to, 0, openFolder.apps.size() - 1);
        } else {
            moveIn(root, from, to);
            rootSelected = clamp(to, 0, root.size() - 1);
        }
        save();
        notifyChanged();
    }

    private static <T> void moveIn(List<T> list, int from, int to) {
        if (from < 0 || from >= list.size()) return;
        T t = list.remove(from);
        int dest = clamp(to, 0, list.size());
        list.add(dest, t);
    }

    /**
     * Drops the tile at {@code from} onto the tile at {@code onto}. On the main menu
     * this makes a folder, or adds the app to the folder it was dropped on.
     * Returns false when that kind of drop is not allowed.
     */
    public boolean dropOnto(int from, int onto) {
        if (openFolder != null || from == onto) return false;
        if (from < 0 || from >= root.size() || onto < 0 || onto >= root.size()) return false;
        Item dragged = root.get(from);
        Item target = root.get(onto);
        if (!(dragged instanceof AppItem)) return false;
        AppItem app = (AppItem) dragged;
        if (target instanceof FolderItem) {
            ((FolderItem) target).apps.add(app);
            root.remove(from);
            rootSelected = root.indexOf(target);
        } else {
            FolderItem f = new FolderItem("Folder");
            f.apps.add((AppItem) target);
            f.apps.add(app);
            root.set(onto, f);
            root.remove(from);
            rootSelected = root.indexOf(f);
        }
        save();
        notifyChanged();
        return true;
    }

    // ---------------------------------------------------------------- hiding / sorting

    public void hide(AppItem a) {
        hidden.add(a.key());
        if (openFolder != null) {
            openFolder.apps.remove(a);
            if (openFolder.apps.isEmpty()) {
                root.remove(openFolder);
                openFolder = null;
            }
        } else {
            root.remove(a);
        }
        for (Item it : new ArrayList<>(root)) {
            if (it instanceof FolderItem) {
                FolderItem f = (FolderItem) it;
                f.apps.remove(a);
                if (f.apps.isEmpty()) root.remove(f);
            }
        }
        rootSelected = clamp(rootSelected, 0, Math.max(0, root.size() - 1));
        folderSelected = openFolder == null ? 0 : clamp(folderSelected, 0, Math.max(0, openFolder.apps.size() - 1));
        save();
        notifyChanged();
    }

    public void unhideAll() {
        hidden.clear();
        save();
        reload();
    }

    /** Puts all loose apps in A to Z order. Folders keep their place at the front. */
    public void sortAll() {
        ArrayList<FolderItem> folders = new ArrayList<>();
        ArrayList<AppItem> apps = new ArrayList<>();
        for (Item it : root) {
            if (it instanceof FolderItem) {
                folders.add((FolderItem) it);
                sortByName(((FolderItem) it).apps);
            } else {
                apps.add((AppItem) it);
            }
        }
        sortByName(folders);
        sortByName(apps);
        root.clear();
        root.addAll(folders);
        root.addAll(apps);
        openFolder = null;
        rootSelected = 0;
        save();
        notifyChanged();
    }

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
