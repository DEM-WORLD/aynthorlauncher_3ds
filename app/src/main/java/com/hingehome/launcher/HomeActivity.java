package com.hingehome.launcher;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Display;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

/**
 * The home screen. It runs on the Thor's top screen and puts the app grid on
 * the bottom screen as a Presentation.
 *
 * The freeze fix: the bottom-screen menu only exists while this screen is
 * visible. As soon as a game or app takes over (onStop), the menu is removed
 * from the bottom screen, so it can never stay stuck there. It comes back
 * when you press Home.
 */
public final class HomeActivity extends Activity implements AppGridView.Host {

    private static final String HINT_MENU = "A Open  \u00b7  X Options  \u00b7  Y Other screen  \u00b7  L/R Scroll  \u00b7  Start Settings";
    private static final String HINT_RELEASED = "Tap here or press Home to bring the menu back to the bottom screen";

    private final Handler main = new Handler(Looper.getMainLooper());
    private LauncherModel model;
    private DisplayManager displays;

    private LinearLayout root;
    private TopScreenView top;
    private AppGridView embeddedGrid;
    private BottomPresentation presentation;

    private boolean started;
    /** True after an app was opened on the bottom screen: leave that screen alone. */
    private boolean bottomReleased;

    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override
        public void onDisplayAdded(int displayId) {
            if (started) updateScreens();
        }

        @Override
        public void onDisplayRemoved(int displayId) {
            if (started) updateScreens();
        }

        @Override
        public void onDisplayChanged(int displayId) {
            if (started) updateScreens();
        }
    };

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            model.reload();
        }
    };

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateBattery(intent);
        }
    };

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        model = LauncherModel.get(this);
        displays = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        top = new TopScreenView(this);
        top.setOnClickListener(v -> {
            if (bottomReleased) {
                bottomReleased = false;
                updateScreens();
            }
        });
        root.addView(top, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        hideStatusBar(getWindow());

        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addAction(Intent.ACTION_PACKAGE_REPLACED);
        pf.addDataScheme("package");
        register(packageReceiver, pf);
        Intent battery = register(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery != null) updateBattery(battery);

        displays.registerDisplayListener(displayListener, main);
    }

    private Intent register(BroadcastReceiver r, IntentFilter f) {
        if (Build.VERSION.SDK_INT >= 33) {
            return registerReceiver(r, f, Context.RECEIVER_EXPORTED);
        }
        return registerReceiver(r, f);
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        updateScreens();
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideStatusBar(getWindow());
    }

    @Override
    protected void onStop() {
        started = false;
        // An app or game now covers the home screen: let go of the bottom screen.
        dismissPresentation();
        super.onStop();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home was pressed while we were already the home screen.
        AppGridView g = activeGrid();
        if (g != null) g.dismissMenu();
        model.exitFolder();
        bottomReleased = false;
        if (started) updateScreens();
    }

    @Override
    protected void onDestroy() {
        displays.unregisterDisplayListener(displayListener);
        try {
            unregisterReceiver(packageReceiver);
            unregisterReceiver(batteryReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        dismissPresentation();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- the two screens

    private int myDisplayId() {
        Display d = Build.VERSION.SDK_INT >= 30 ? getDisplay() : getWindowManager().getDefaultDisplay();
        return d != null ? d.getDisplayId() : Display.DEFAULT_DISPLAY;
    }

    /** The Thor's other screen, or null on a one-screen device or when it is off. */
    private Display otherDisplay() {
        int mine = myDisplayId();
        for (Display d : displays.getDisplays()) {
            if (d.getDisplayId() == mine) continue;
            if ((d.getFlags() & Display.FLAG_PRIVATE) != 0) continue; // screen recorders and casts
            if (d.getState() == Display.STATE_OFF) continue;
            return d;
        }
        return null;
    }

    private void updateScreens() {
        Display other = otherDisplay();
        if (other != null) {
            removeEmbeddedGrid();
            top.setCompact(false);
            if (bottomReleased) {
                dismissPresentation();
                top.setHint(HINT_RELEASED);
            } else {
                showPresentation(other);
                top.setHint(presentation != null ? HINT_MENU : "");
            }
            if (presentation == null && !bottomReleased) {
                // The bottom screen refused the menu: use this screen for everything.
                addEmbeddedGrid();
            }
        } else {
            dismissPresentation();
            addEmbeddedGrid();
        }
    }

    private void showPresentation(Display d) {
        if (presentation != null) {
            if (presentation.getDisplay().getDisplayId() == d.getDisplayId() && presentation.isShowing()) return;
            dismissPresentation();
        }
        BottomPresentation p = new BottomPresentation(this, d, this);
        try {
            p.show();
            presentation = p;
        } catch (WindowManager.InvalidDisplayException | IllegalStateException e) {
            presentation = null;
        }
    }

    private void dismissPresentation() {
        if (presentation != null) {
            try {
                presentation.dismiss();
            } catch (Exception ignored) {
            }
            presentation = null;
        }
    }

    private void addEmbeddedGrid() {
        top.setCompact(true);
        top.setHint("");
        if (embeddedGrid != null) return;
        embeddedGrid = new AppGridView(this, this);
        root.addView(embeddedGrid, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.6f));
        embeddedGrid.requestFocus();
    }

    private void removeEmbeddedGrid() {
        if (embeddedGrid == null) return;
        root.removeView(embeddedGrid);
        embeddedGrid = null;
    }

    private AppGridView activeGrid() {
        if (embeddedGrid != null) return embeddedGrid;
        if (presentation != null && presentation.isShowing()) return presentation.grid();
        return null;
    }

    static void hideStatusBar(Window w) {
        if (w == null) return;
        if (Build.VERSION.SDK_INT >= 30) {
            View decor = w.getDecorView();
            decor.post(() -> {
                WindowInsetsController c = decor.getWindowInsetsController();
                if (c != null) {
                    c.hide(WindowInsets.Type.statusBars());
                    c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                }
            });
        } else {
            w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }
    }

    // ---------------------------------------------------------------- buttons

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        AppGridView g = activeGrid();
        if (g != null && g.handleKey(event)) return true;
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) return true; // home never closes
        if (bottomReleased && event.getAction() == KeyEvent.ACTION_DOWN
                && (event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_A || event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_START)) {
            bottomReleased = false;
            updateScreens();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent ev) {
        AppGridView g = activeGrid();
        if (g != null && g.handleMotion(ev)) return true;
        return super.dispatchGenericMotionEvent(ev);
    }

    private void updateBattery(Intent i) {
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
        if (level >= 0 && scale > 0) top.setBattery(level * 100 / scale, charging);
    }

    // ---------------------------------------------------------------- AppGridView.Host

    @Override
    public void launch(LauncherModel.AppItem app, boolean otherScreen) {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(app.tvOnly ? Intent.CATEGORY_LEANBACK_LAUNCHER : Intent.CATEGORY_LAUNCHER);
        intent.setComponent(app.component);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);

        int target = myDisplayId();
        if (otherScreen) {
            Display other = otherDisplay();
            if (other == null) {
                toast("The other screen is off");
                return;
            }
            target = other.getDisplayId();
            // Clear the menu off the bottom screen before the app opens there.
            bottomReleased = true;
            dismissPresentation();
            top.setHint(HINT_RELEASED);
        }
        startOn(intent, target);
    }

    private void startOn(Intent intent, int displayId) {
        try {
            ActivityOptions o = ActivityOptions.makeBasic();
            o.setLaunchDisplayId(displayId);
            startActivity(intent, o.toBundle());
        } catch (SecurityException | IllegalArgumentException e) {
            try {
                startActivity(intent);
            } catch (Exception e2) {
                toast("Couldn't open that app");
            }
        } catch (Exception e) {
            toast("Couldn't open that app");
        }
    }

    @Override
    public void showAppInfo(LauncherModel.AppItem app) {
        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", app.component.getPackageName(), null));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startOn(i, myDisplayId());
    }

    @Override
    public void uninstall(LauncherModel.AppItem app) {
        Intent i = new Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.component.getPackageName(), null));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startOn(i, myDisplayId());
    }

    @Override
    public void promptRename(LauncherModel.FolderItem folder) {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        input.setSingleLine(true);
        input.setText(folder.name);
        input.setSelectAllOnFocus(true);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        input.setPadding(pad, pad / 2, pad, pad / 2);
        new AlertDialog.Builder(this)
                .setTitle("Rename folder")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> model.renameFolder(folder, input.getText().toString()))
                .setNegativeButton("Cancel", null)
                .show();
        input.requestFocus();
    }

    @Override
    public void openHomeSettings() {
        Intent i = new Intent(Settings.ACTION_HOME_SETTINGS);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startOn(i, myDisplayId());
    }

    @Override
    public void openAndroidSettings() {
        Intent i = new Intent(Settings.ACTION_SETTINGS);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startOn(i, myDisplayId());
    }

    @Override
    public boolean hasOtherScreen() {
        return otherDisplay() != null;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
