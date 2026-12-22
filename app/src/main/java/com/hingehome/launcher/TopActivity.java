package com.hingehome.launcher;

/** The top screen, and the home app. */
public class TopActivity extends ScreenActivity {
    @Override
    String screen() {
        return Hub.secondDisplay(this) == null ? "one" : "top";
    }

    @Override
    protected void onStart() {
        super.onStart();
        Hub.ensureBottom(this);
        Hub.askToBeHome(this);
    }
}
