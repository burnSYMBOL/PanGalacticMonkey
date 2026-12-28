package com.example.tvbrowser.core;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.widget.Toast;

/** Colours and small drawing helpers, so every screen looks the same. */
public final class Ui {
    public static final int GREEN = 0xFF3DFF71;
    public static final int WHITE = 0xFFFFFFFF;
    public static final int GREY = 0xFFA8A8A8;
    public static final int BLACK = 0xFF000000;
    public static final int PANEL = 0xFF141414;
    public static final int BUTTON = 0xFF242424;

    private static Toast lastToast;

    private Ui() {}

    public static int dp(Context c, float dp) {
        return Math.round(dp * c.getResources().getDisplayMetrics().density);
    }

    /** Shows a message, replacing the previous one instead of queueing behind it. */
    public static void toast(Context c, String text) {
        if (lastToast != null) lastToast.cancel();
        lastToast = Toast.makeText(c.getApplicationContext(), text, Toast.LENGTH_SHORT);
        lastToast.show();
    }

    public static Drawable round(Context c, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    /** Green while focused or under the cursor, dark otherwise. */
    public static Drawable buttonBackground(Context c) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, round(c, GREEN, 6));
        s.addState(new int[]{android.R.attr.state_activated}, round(c, GREEN, 6));
        s.addState(new int[0], round(c, BUTTON, 6));
        return s;
    }
}
