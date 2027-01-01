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
    final TextView address, tabs;
    /** The last two have a soft background while they are on. The very last is only there where this edition makes pages dark. */
    final ImageButton star, reload, cursor, dark;
    private View hovered;
    /** A letter for each button as they are made below. A capital one is hidden. */
    static final String ORDER = "abcdefghijk";
    private String order = ORDER;

    interface Actions {
        void home(); void address(); void star(); void back(); void forward(); void reload();
        void edition(); void dark(); void cursorMode(); void tabs(); void menu(); void nextTab(int by);
    }

    private final Actions actions;
    private float downX, downY;

    /** A finger that goes sideways over the bar changes the tab. */
    @Override
    public boolean onInterceptTouchEvent(android.view.MotionEvent e) {
        if (!Kind.TOUCH) return false;
        if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
            downX = e.getX();
            downY = e.getY();
        }
        return isSwipe(e);
    }

    private boolean isSwipe(android.view.MotionEvent e) {
        float x = Math.abs(e.getX() - downX);
        return x > Ui.dp(getContext(), 32) && x > 2 * Math.abs(e.getY() - downY);
    }

    @Override
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(android.view.MotionEvent e) {
        if (Kind.TOUCH && e.getActionMasked() == android.view.MotionEvent.ACTION_UP && isSwipe(e)) actions.nextTab(e.getX() < downX ? 1 : -1);
        return Kind.TOUCH || super.onTouchEvent(e);
    }

    TopBar(Context c, Actions a, String editionIcon, String editionLabel, boolean darkens) {
        super(c);
        actions = a;
        setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(c, 6);
        setPadding(p, p, p, p);
        icon(Icon.HOME, "Home", a::home);
        address = text("", a::address);
        address.setGravity(Gravity.CENTER_VERTICAL);
        address.setHint("Search or enter address");
        address.setEllipsize(TextUtils.TruncateAt.END);
        ((LayoutParams) address.getLayoutParams()).width = 0;
        ((LayoutParams) address.getLayoutParams()).weight = 1;
        star = icon(Icon.STAR_OUTLINE, "Bookmark this page", a::star);
        icon(Icon.BACK, "Back", a::back);
        icon(Icon.FORWARD, "Forward", a::forward);
        reload = icon(Icon.RELOAD, "Reload", a::reload);
        icon(editionIcon, editionLabel, a::edition);
        dark = darkens ? icon(Icon.CONTRAST, "Dark pages", a::dark) : null;
        cursor = icon(Icon.CURSOR, "Cursor", a::cursorMode);
        tabs = text("1", a::tabs);
        tabs.setContentDescription("Tabs");
        tabs.setMinWidth(Ui.dp(c, 44));
        icon(Icon.MENU, "Menu", a::menu);
        for (int i = 0; i < ORDER.length(); i++) getChildAt(i).setId(ORDER.charAt(i));
        paint();
    }

    /** Puts the buttons in this order. Those of add-ons stay behind the one that lists them. */
    String arrange(String to) {
        order = to.matches("(?i)(?!.*(.).*\\1)[a-k]{11}") ? to : ORDER;
        java.util.List<View> pins = new java.util.ArrayList<>();
        for (int i = 0; i < getChildCount(); i++) if (getChildAt(i) instanceof PinnedButton) pins.add(getChildAt(i));
        for (char c : order.toCharArray()) {
            findViewById(Character.toLowerCase(c)).bringToFront();
            if (c == 'g' || c == 'G') for (View v : pins) v.bringToFront();
        }
        fit();
        return order;
    }

    /** Never the address and the menu, or there would be no way back. */
    boolean hidden(View v) { return v != address && v.getId() != 'k' && order.indexOf(v.getId() - 32) >= 0; }

    // ---- phones ----

    /** Upright phones only have room for the address, Reload, the tabs and the menu. */
    boolean small() { return getResources().getConfiguration().screenWidthDp < 600; }

    private boolean stays(View v) { return v instanceof PinnedButton && ((PinnedButton) v).first || v == address || v == reload || v == tabs || v.getId() == 'k'; }

    void fit() {
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            v.setVisibility(hidden(v) || Kind.TOUCH && (v == cursor || small() && !stays(v)) ? GONE : VISIBLE);
        }
    }

    /** The buttons that didn't fit, for the top of the menu. */
    View rest(android.app.Dialog menu) {
        LinearLayout l = new LinearLayout(getContext());
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v == cursor || stays(v) || hidden(v)) continue;
            ImageButton b = new ImageButton(getContext());
            b.setImageDrawable(((ImageButton) v).getDrawable().getConstantState() == null ? ((ImageButton) v).getDrawable()
                    : ((ImageButton) v).getDrawable().getConstantState().newDrawable());
            b.setContentDescription(v.getContentDescription());
            b.setBackground(Ui.buttonBackground(getContext(), 0));
            b.setImageTintList(((ImageButton) v).getImageTintList());
            b.setSelected(v.isSelected());
            b.setPadding(0, 0, 0, 0);
            b.setOnClickListener(x -> {
                menu.dismiss();
                v.performClick();
            });
            LayoutParams lp = new LayoutParams(0, Ui.dp(getContext(), 48), 1);
            lp.rightMargin = Ui.dp(getContext(), 4);
            l.addView(b, lp);
        }
        return l;
    }

    /** Puts on the colours of the current theme. */
    void paint() {
        if (Ui.skin != null && Ui.skin.picture != null) setBackground(Ui.skin.picture);
        else setBackgroundColor(Ui.bar);
        ColorStateList ink = ink(Ui.skin != null ? Ui.skin.ink : Ui.ink);
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            v.setBackground(Ui.buttonBackground(getContext(), v == address ? Ui.skin != null ? Ui.skin.field : Ui.button : v == tabs ? 1 : 0));
            if (v instanceof ImageButton) ((ImageButton) v).setImageTintList(ink);
            else ((TextView) v).setTextColor(ink);
        }
        address.setHintTextColor(Ui.faint);
        if (Ui.skin != null) address.setTextColor(ink(Ui.skin.fieldInk));
    }

    private static ColorStateList ink(int normal) {
        return new ColorStateList(new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_activated}, {}},
                new int[]{Ui.onAccent, Ui.onAccent, normal});
    }

    // ---- buttons of add-ons ----

    PinnedButton pin(String label, Runnable r) {
        PinnedButton b = new PinnedButton(getContext());
        b.setContentDescription(label);
        b.setBackground(Ui.buttonBackground(getContext(), 0));
        int before = 0;
        for (int i = 0; i < getChildCount(); i++) if (getChildAt(i) instanceof PinnedButton) before++;
        b.first = before < 2;
        add(b, Ui.dp(getContext(), 44), r);
        arrange(order);
        return b;
    }

    void unpin() {
        for (int i = getChildCount() - 1; i >= 0; i--) if (getChildAt(i) instanceof PinnedButton) removeViewAt(i);
    }

    private ImageButton icon(String outline, String label, Runnable r) {
        ImageButton b = new ImageButton(getContext());
        b.setImageDrawable(Icon.of(getContext(), outline));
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
        int p = Ui.dp(getContext(), 14);
        t.setPadding(p, 0, p, 0);
        add(t, LayoutParams.WRAP_CONTENT, r);
        return t;
    }

    private void add(View v, int width, Runnable r) {
        v.setFocusable(true);
        v.setOnClickListener(x -> r.run());
        LayoutParams lp = new LayoutParams(width, Ui.dp(getContext(), Kind.TOUCH ? 42 : 36));
        lp.rightMargin = Ui.dp(getContext(), 4);
        addView(v, lp);
    }

    View childAt(float x, float y) {
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == VISIBLE && x >= v.getLeft() && x < v.getRight() && y >= 0 && y < getHeight()) return v;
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
