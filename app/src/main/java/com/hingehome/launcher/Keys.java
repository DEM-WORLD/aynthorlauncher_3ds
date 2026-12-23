package com.hingehome.launcher;

import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;

/** Turns the Thor's buttons and sticks into the menu's button names. */
final class Keys {
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static boolean l, r;
    private static String held;
    private static float hx, hy;

    private static String name(int k) {
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT: return "left";
            case KeyEvent.KEYCODE_DPAD_RIGHT: return "right";
            case KeyEvent.KEYCODE_DPAD_UP: return "up";
            case KeyEvent.KEYCODE_DPAD_DOWN: return "down";
            case KeyEvent.KEYCODE_BUTTON_A: case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: return "a";
            case KeyEvent.KEYCODE_BUTTON_B: case KeyEvent.KEYCODE_BACK: case KeyEvent.KEYCODE_ESCAPE: return "b";
            case KeyEvent.KEYCODE_BUTTON_X: return "x";
            case KeyEvent.KEYCODE_BUTTON_Y: return "y";
            case KeyEvent.KEYCODE_BUTTON_L1: case KeyEvent.KEYCODE_BUTTON_L2: return "l";
            case KeyEvent.KEYCODE_BUTTON_R1: case KeyEvent.KEYCODE_BUTTON_R2: return "r";
            case KeyEvent.KEYCODE_BUTTON_START: case KeyEvent.KEYCODE_MENU: return "start";
            case KeyEvent.KEYCODE_BUTTON_SELECT: return "select";
            default: return null;
        }
    }

    static boolean key(KeyEvent e) {
        String n = name(e.getKeyCode());
        if (n == null) return false;
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_L1) { l = down; both(); }
        if (e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_R1) { r = down; both(); }
        boolean dir = n.equals("left") || n.equals("right") || n.equals("up") || n.equals("down");
        if (down && (e.getRepeatCount() == 0 || (dir && e.getRepeatCount() % 2 == 0))) Hub.press(n);
        return true;
    }

    private static final Runnable panic = Hub::panic;

    /** L and R held together for three seconds: both screens are rebuilt from nothing. */
    private static void both() {
        ui.removeCallbacks(panic);
        if (l && r) ui.postDelayed(panic, 3000);
    }

    private static final Runnable again = new Runnable() {
        @Override
        public void run() {
            if (held == null) return;
            Hub.press(held);
            ui.postDelayed(this, 110);
        }
    };

    static void stick(MotionEvent e) {
        float x = e.getAxisValue(MotionEvent.AXIS_HAT_X), y = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        if (x == 0 && y == 0) { x = e.getAxisValue(MotionEvent.AXIS_X); y = e.getAxisValue(MotionEvent.AXIS_Y); }
        // a stick has to go further to start than to keep going, so it never chatters
        float need = held == null ? .6f : .4f;
        String n = null;
        if (Math.abs(x) > Math.abs(y)) { if (x > need) n = "right"; else if (x < -need) n = "left"; }
        else { if (y > need) n = "down"; else if (y < -need) n = "up"; }
        if (n == null ? held == null : n.equals(held)) return;
        held = n;
        ui.removeCallbacks(again);
        if (n != null) { Hub.press(n); ui.postDelayed(again, 380); }
    }

    static void reset() {
        l = r = false;
        held = null;
        ui.removeCallbacks(again);
        ui.removeCallbacks(panic);
    }
}
