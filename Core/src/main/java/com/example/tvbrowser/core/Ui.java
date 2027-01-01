package com.example.tvbrowser.core;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.widget.Toast;

/** Colours and small drawing helpers, so every screen looks the same. */
public final class Ui {
    public static final int WHITE = 0xFFFFFFFF;
    public static final int BLACK = 0xFF000000;

    // The theme. See theme().
    static boolean light;
    /** The highlight, what is written on it, and the same colour as text on a panel. */
    public static int accent, onAccent, accentText;
    static int bar, ink, soft, faint, panel, button, row, rowButton, field, startPage, startButton, folder;

    /** Colours and a picture for the bar, from a theme that someone installed. Only Chunky has these. */
    public static final class Skin {
        public boolean light;
        public int bar, ink, field, fieldInk, accent;
        public Drawable picture;
    }

    /** Null while the browser wears its own colours. */
    public static Skin skin;

    static { theme(false, Theme.DEFAULT_ACCENT); }

    /** Sets every colour. Screens already built have to be painted again. */
    static void theme(boolean lightBars, int highlight) {
        if (skin != null) {
            lightBars = skin.light;
            highlight = skin.accent;
        }
        light = lightBars;
        bar = light ? WHITE : BLACK;
        ink = light ? 0xFF16161A : WHITE;
        soft = light ? 0xFF55555E : 0xFFB8B8B8;
        faint = light ? 0xFF6A6A73 : 0xFF888888;
        panel = light ? 0xFFF4F4F7 : 0xFF141414;
        button = light ? 0xFFE8E8ED : 0xFF242424;
        row = light ? WHITE : 0xFF1F1F1F;
        rowButton = light ? 0xFFE0E0E7 : 0xFF333333;
        field = light ? WHITE : 0xFF2A2A2A;
        startPage = light ? 0xFFF4F4F7 : 0xFF0C0C10;
        startButton = light ? WHITE : 0xFF24242B;
        folder = light ? 0xFF6B6B78 : 0xFF2B2B33;
        if (skin != null) {
            bar = skin.bar;
            panel = Theme.mix(panel, bar, 0.14f);
            startPage = Theme.mix(startPage, bar, 0.1f);
        }
        accent = Theme.visible(highlight, row, button, panel, rowButton);
        onAccent = Theme.inkOn(accent);
        accentText = Theme.readable(highlight, light ? panel : row, 4.5);
    }

    /** How large the words in menus are, or 0 for the usual size. Only Chunky changes this. */
    static int menuPercent;

    private static Toast lastToast;

    private Ui() {}

    /** The accent as a CSS colour, for text on a dark page. */
    public static String accentOnDark() { return Theme.code(Theme.readable(accent, 0xFF111111, 4.5)); }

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

    /**
     * Round, and in the accent colour while focused or under the cursor.
     * @param normal otherwise: a colour, 0 for nothing or 1 for a small frame
     */
    static Drawable buttonBackground(Context c, int normal) {
        StateListDrawable s = new StateListDrawable();
        if (Kind.TOUCH) s.addState(new int[]{android.R.attr.state_pressed}, round(c, rowButton, 24));
        s.addState(new int[]{android.R.attr.state_focused}, round(c, accent, 24));
        s.addState(new int[]{android.R.attr.state_activated}, round(c, accent, 24));
        s.addState(new int[]{android.R.attr.state_selected}, round(c, rowButton, 24));
        Drawable d = round(c, normal == 1 ? 0 : normal, normal == 1 ? 6 : 24);
        if (normal == 1) {
            ((GradientDrawable) d).setStroke(dp(c, 2), skin != null ? skin.ink : ink);
            d = new android.graphics.drawable.InsetDrawable(d, dp(c, 9), dp(c, 6), dp(c, 9), dp(c, 6));
        }
        s.addState(new int[0], d);
        return s;
    }
}
