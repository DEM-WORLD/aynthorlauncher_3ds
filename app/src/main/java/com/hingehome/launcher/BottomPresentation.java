package com.hingehome.launcher;

import android.app.Presentation;
import android.content.Context;
import android.os.Bundle;
import android.view.Display;
import android.view.KeyEvent;
import android.view.MotionEvent;

/** Shows the app grid on the Thor's bottom screen. */
final class BottomPresentation extends Presentation {

    private final AppGridView.Host host;
    private AppGridView grid;

    BottomPresentation(Context outer, Display display, AppGridView.Host host) {
        super(outer, display, R.style.HingeHome_Presentation);
        this.host = host;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        grid = new AppGridView(getContext(), host);
        setContentView(grid);
        setCancelable(false);
        HomeActivity.hideStatusBar(getWindow());
        grid.requestFocus();
    }

    AppGridView grid() {
        return grid;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (grid != null && grid.handleKey(event)) return true;
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent ev) {
        if (grid != null && grid.handleMotion(ev)) return true;
        return super.dispatchGenericMotionEvent(ev);
    }
}
