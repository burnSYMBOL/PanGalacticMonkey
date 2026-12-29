package com.example.tvbrowser.core;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The row of buttons above the page. */
final class TopBar extends LinearLayout {
    final TextView address, cursor, tabs;
    final ImageButton star, reload;
    private View hovered;

    interface Actions {
        void home(); void address(); void star(); void back(); void forward(); void reload();
        void edition(); void cursorMode(); void tabs(); void menu();
    }

    TopBar(Context c, Actions a, int editionIcon, String editionLabel) {
        super(c);
        setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(c, 6);
        setPadding(p, p, p, p);
        icon(R.drawable.ic_home, "Home", a::home);
        address = text("", a::address);
        address.setGravity(Gravity.CENTER_VERTICAL);
        address.setHint("Search or enter address");
        address.setEllipsize(TextUtils.TruncateAt.END);
        ((LayoutParams) address.getLayoutParams()).width = 0;
        ((LayoutParams) address.getLayoutParams()).weight = 1;
        star = icon(R.drawable.ic_star_outline, "Bookmark this page", a::star);
        icon(R.drawable.ic_back, "Back", a::back);
        icon(R.drawable.ic_forward, "Forward", a::forward);
        reload = icon(R.drawable.ic_reload, "Reload", a::reload);
        icon(editionIcon, editionLabel, a::edition);
        cursor = text("Cursor: ON", a::cursorMode);
        tabs = text("Tabs (1)", a::tabs);
        icon(R.drawable.ic_menu, "Menu", a::menu);
        paint();
    }

    /** Puts on the colours of the current theme. */
    void paint() {
        setBackgroundColor(Ui.bar);
        ColorStateList ink = new ColorStateList(
                new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_activated}, {}},
                new int[]{Ui.onAccent, Ui.onAccent, Ui.ink});
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            v.setBackground(Ui.buttonBackground(getContext()));
            if (v instanceof ImageButton) ((ImageButton) v).setImageTintList(ink);
            else ((TextView) v).setTextColor(ink);
        }
        address.setHintTextColor(Ui.faint);
    }

    private ImageButton icon(int res, String label, Runnable r) {
        ImageButton b = new ImageButton(getContext());
        b.setImageResource(res);
        b.setContentDescription(label);
        b.setPadding(0, 0, 0, 0);
        add(b, Ui.dp(getContext(), 44), r);
        return b;
    }

    private TextView text(String s, Runnable r) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(14);
        t.setSingleLine();
        t.setGravity(Gravity.CENTER);
        int p = Ui.dp(getContext(), 10);
        t.setPadding(p, 0, p, 0);
        add(t, LayoutParams.WRAP_CONTENT, r);
        return t;
    }

    private void add(View v, int width, Runnable r) {
        v.setFocusable(true);
        v.setOnClickListener(x -> r.run());
        LayoutParams lp = new LayoutParams(width, Ui.dp(getContext(), 36));
        lp.rightMargin = Ui.dp(getContext(), 4);
        addView(v, lp);
    }

    View childAt(float x, float y) {
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (x >= v.getLeft() && x < v.getRight() && y >= 0 && y < getHeight()) return v;
        }
        return null;
    }

    /** Lights up the button under the on-screen cursor. */
    void hover(View v) {
        if (v == hovered) return;
        if (hovered != null) hovered.setActivated(false);
        if (v != null) v.setActivated(true);
        hovered = v;
    }
}
