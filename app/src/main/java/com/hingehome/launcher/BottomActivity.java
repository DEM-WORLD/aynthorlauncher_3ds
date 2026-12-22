package com.hingehome.launcher;

/** The bottom screen. It runs the menu, and lives on its own whatever the top screen is doing. */
public class BottomActivity extends ScreenActivity {
    @Override
    String screen() {
        return "bot";
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Opened on the main screen by mistake (for example with no second screen connected)
        if (getDisplay() != null && getDisplay().getDisplayId() == android.view.Display.DEFAULT_DISPLAY) finish();
    }
}
