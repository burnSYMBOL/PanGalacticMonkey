package com.example.tvbrowser.core;

import android.graphics.Insets;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

/** Draws a window behind the system's bars and keeps its content clear of them and of the keyboard. */
@SuppressWarnings("deprecation") // the older half is the only way before Android 11
final class Edges {
    private static final int BEHIND = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
    private static final int HIDDEN = View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;

    interface Keyboard { void changed(boolean up); }

    private Edges() {}

    /** @param keyboard told on every change of the edges, or null */
    static void fit(Window w, View root, Keyboard keyboard) {
        if (Build.VERSION.SDK_INT >= 30) w.setDecorFitsSystemWindows(false);
        else w.getDecorView().setSystemUiVisibility(BEHIND);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            boolean up;
            if (Build.VERSION.SDK_INT >= 30) {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime()
                        | (Kind.TOUCH ? WindowInsets.Type.displayCutout() : 0));
                v.setPadding(i.left, i.top, i.right, i.bottom);
                up = in.isVisible(WindowInsets.Type.ime());
            } else {
                v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(),
                        in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
                up = in.getSystemWindowInsetBottom() > in.getStableInsetBottom();
            }
            if (keyboard != null) keyboard.changed(up);
            return in.consumeSystemWindowInsets();
        });
    }

    static void hideBars(Window w, boolean hide) {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = w.getInsetsController();
            if (c == null) return;
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            if (hide) c.hide(WindowInsets.Type.systemBars());
            else c.show(WindowInsets.Type.systemBars());
        } else {
            w.getDecorView().setSystemUiVisibility(hide ? BEHIND | HIDDEN : BEHIND);
        }
    }
}
