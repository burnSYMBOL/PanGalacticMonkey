package com.example.tvbrowser.core;

import android.content.Context;
import android.graphics.Rect;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The built-in homepage: a search bar, and the bookmarks as tiles.
 *
 * <p>It is drawn by the app instead of being a web page, so it shows at once and needs no internet.
 */
final class StartPage extends ScrollView {
    interface Actions {
        void address();
        void chooseSearch();
        void open(Store.Link l);
        void openFolder(String name);
        void editTile(Store.Link l);
        void editFolder(String name);
        void addTile();
    }

    private int columns = 5;
    private static final int[] COLOURS = {0xFF7B3FE4, 0xFF0077C2, 0xFF00897B, 0xFFD84315, 0xFFC2185B, 0xFF5D6D00, 0xFF455A9C};

    static int colour(String host) { return COLOURS[(host.hashCode() & 0x7fffffff) % COLOURS.length]; }

    /** A picture behind it and the sites used most. Null where there are none. */
    private final Extras extras;
    private final Store store;
    private final Pictures pictures;
    private final Actions actions;
    private final LinearLayout box;
    private final List<List<View>> lines = new ArrayList<>(); // what the D-pad can reach, line by line
    private View lit;
    private final Rect r = new Rect();

    StartPage(Context c, Store s, Pictures p, Extras e, Actions a) {
        super(c);
        store = s;
        pictures = p;
        actions = a;
        extras = e;
        setFillViewport(true);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setDefaultFocusHighlight();
        box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        addView(box);
    }

    private void setDefaultFocusHighlight() {
        if (android.os.Build.VERSION.SDK_INT >= 26) setDefaultFocusHighlightEnabled(false);
    }

    /** Builds everything again after bookmarks or settings changed. */
    void refresh() {
        if (extras == null || !extras.paintStart(this)) setBackgroundColor(Ui.startPage);
        int wide = getResources().getConfiguration().screenWidthDp;
        if (Kind.TOUCH) columns = Math.max(3, Math.min(7, wide / 130));
        int side = Kind.TOUCH && wide < 600 ? 12 : 48;
        box.setPadding(Ui.dp(getContext(), side), Ui.dp(getContext(), 28), Ui.dp(getContext(), side), Ui.dp(getContext(), 60));
        int[] at = where(lit);
        box.removeAllViews();
        lines.clear();
        lit = null;
        Context c = getContext();

        TextView head = new TextView(c);
        head.setText("PanGalactic Monkey");
        head.setTextColor(Ui.accentText);
        head.setTextSize(24);
        head.setGravity(Gravity.CENTER);
        box.addView(head);

        LinearLayout bar = new LinearLayout(c);
        String engine = SearchEngines.nameOf(store.search);
        TextView search = button("Search with " + engine + " or enter an address", actions::address);
        search.setTextColor(Ui.soft);
        bar.addView(search, new LinearLayout.LayoutParams(0, Ui.dp(c, 48), 1));
        TextView pick = button(engine + " \u25BE", actions::chooseSearch);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.dp(c, 48));
        lp.leftMargin = Ui.dp(c, 8);
        bar.addView(pick, lp);
        lp = new LinearLayout.LayoutParams(Ui.dp(c, Kind.TOUCH ? Math.min(620, wide - 2 * side - 12) : 620), -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = Ui.dp(c, 14);
        lp.bottomMargin = Ui.dp(c, 18);
        box.addView(bar, lp);
        List<View> first = new ArrayList<>();
        first.add(search);
        first.add(pick);
        lines.add(first);

        List<View> tiles = new ArrayList<>();
        for (String f : store.folders) {
            tiles.add(tile(f, "\uD83D\uDCC1", Ui.folder, null, () -> actions.openFolder(f), () -> actions.editFolder(f)));
        }
        for (Store.Link l : store.bookmarks) {
            if (l.folder != null) continue;
            String host = Urls.host(l.url);
            String shown = l.title.trim().isEmpty() ? host : l.title.trim();
            String letter = shown.isEmpty() ? "?" : new String(Character.toChars(shown.codePointAt(0))).toUpperCase();
            tiles.add(tile(l.title, letter, colour(host), l,
                    () -> actions.open(l), () -> actions.editTile(l)));
        }
        tiles.add(tile("Add a tile", "+", Ui.folder, null, actions::addTile, null));
        addTiles(tiles);
        if (extras != null) {
            List<View> most = new ArrayList<>();
            for (Store.Link l : extras.mostVisited(columns)) {
                most.add(tile(l.title, l.title.substring(0, 1).toUpperCase(), colour(Urls.host(l.url)), l, () -> actions.open(l), () -> extras.visitedTile(l)));
            }
            if (!most.isEmpty()) {
                TextView name = new TextView(c);
                name.setText("Most visited");
                name.setTextColor(extras.inkOverPicture(Ui.soft));
                name.setTextSize(15);
                name.setPadding(Ui.dp(c, 8), Ui.dp(c, 14), 0, Ui.dp(c, 2));
                box.addView(name);
                addTiles(most);
            }
        }
        TextView hint = new TextView(c);
        hint.setText(Kind.TOUCH ? "Hold a tile to rename it, change its picture or move it" : "Hold OK on a tile to rename it, change its picture or move it");
        hint.setTextColor(extras == null ? Ui.faint : extras.inkOverPicture(Ui.faint));
        hint.setTextSize(13);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, Ui.dp(c, 14), 0, 0);
        box.addView(hint);

        if (at != null && at[0] < lines.size()) {
            List<View> line = lines.get(at[0]);
            light(line.get(Math.min(at[1], line.size() - 1)));
        }
    }

    private void addTiles(List<View> tiles) {
        Context c = getContext();
        LinearLayout row = null;
        // Empty places at the end keep the last row's tiles as wide as the others.
        for (int i = 0; i < tiles.size() || i % columns != 0; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(c);
                row.setWeightSum(columns);
                box.addView(row, new LinearLayout.LayoutParams(-1, -2));
                lines.add(new ArrayList<>());
            }
            LinearLayout.LayoutParams t = new LinearLayout.LayoutParams(0, Ui.dp(c, 112), 1);
            int m = Ui.dp(c, 6);
            t.setMargins(m, m, m, m);
            row.addView(i < tiles.size() ? tiles.get(i) : new View(c), t);
            if (i < tiles.size()) lines.get(lines.size() - 1).add(tiles.get(i));
        }
    }

    /** Lets go of the tiles and their pictures while a web page is in front. refresh() brings them back. */
    void empty() {
        box.removeAllViews();
        lines.clear();
        lit = null;
        if (extras != null) setBackgroundColor(Ui.startPage);
    }

    private TextView button(String text, Runnable r) {
        Context c = getContext();
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextColor(Ui.ink);
        t.setTextSize(16);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(Ui.dp(c, 18), 0, Ui.dp(c, 18), 0);
        t.setBackground(Ui.round(c, Ui.startButton, 24));
        t.setOnClickListener(v -> r.run());
        t.setFocusable(false); // the page draws its own highlight
        return t;
    }

    private View tile(String name, String letter, int colour, Store.Link l, Runnable click, Runnable hold) {
        Context c = getContext();
        FrameLayout f = new FrameLayout(c);
        f.setBackground(Ui.round(c, colour, 10));
        f.setClipToOutline(true);
        f.setContentDescription(name);

        TextView big = new TextView(c);
        big.setText(letter);
        big.setTextColor(Ui.WHITE);
        big.setTextSize(34);
        big.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams mid = new FrameLayout.LayoutParams(-1, -1);
        mid.bottomMargin = Ui.dp(c, 28);
        f.addView(big, mid);

        if (l != null) {
            ImageView picture = new ImageView(c);
            boolean own = l.image != null;
            FrameLayout.LayoutParams at = own ? new FrameLayout.LayoutParams(-1, -1)
                    : new FrameLayout.LayoutParams(Ui.dp(c, 52), Ui.dp(c, 52), Gravity.CENTER_HORIZONTAL);
            if (!own) at.topMargin = Ui.dp(c, 16);
            picture.setScaleType(own ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
            f.addView(picture, at);
            pictures.load(l, b -> {
                picture.setImageBitmap(b);
                big.setVisibility(INVISIBLE);
            });
        }

        TextView label = new TextView(c);
        label.setText(name);
        label.setTextColor(Ui.WHITE);
        label.setTextSize(14);
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setGravity(Gravity.CENTER);
        int p = Ui.dp(c, 6);
        label.setPadding(p, p, p, p);
        label.setBackgroundColor(0x99000000);
        f.addView(label, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        f.setOnClickListener(v -> click.run());
        f.setFocusable(false);
        if (hold != null) f.setOnLongClickListener(v -> {
            hold.run();
            return true;
        });
        return f;
    }

    // ---- highlight ----

    private int[] where(View v) {
        if (v == null) return null;
        for (int i = 0; i < lines.size(); i++) {
            int j = lines.get(i).indexOf(v);
            if (j >= 0) return new int[]{i, j};
        }
        return null;
    }

    private void light(View v) {
        if (lit == v) return;
        if (lit != null) {
            ring(lit, null);
            lit.animate().scaleX(1).scaleY(1).setDuration(90);
        }
        lit = v;
        if (v == null) return;
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setStroke(Ui.dp(getContext(), 3), Theme.readable(Ui.accent, Ui.startPage, 2));
        ring.setCornerRadius(Ui.dp(getContext(), v.getParent() instanceof LinearLayout && v instanceof TextView ? 24 : 10));
        ring(v, ring);
        v.animate().scaleX(1.03f).scaleY(1.03f).setDuration(90);
    }

    private static void ring(View v, android.graphics.drawable.Drawable d) {
        if (v instanceof FrameLayout) ((FrameLayout) v).setForeground(d);
        else if (android.os.Build.VERSION.SDK_INT >= 23) v.setForeground(d);
        else v.setAlpha(d == null ? 0.8f : 1);
    }

    /** Lights up what is under the cursor. */
    void hover(float x, float y) {
        if (lit != null) { // nearly always still the same one
            bounds(lit, r);
            if (r.contains((int) x, (int) y)) return;
        }
        for (List<View> line : lines) {
            for (View v : line) {
                bounds(v, r);
                if (r.contains((int) x, (int) y)) {
                    light(v);
                    return;
                }
            }
        }
        light(null);
    }

    void showHighlight(boolean on) {
        light(on ? lines.isEmpty() ? null : lit != null ? lit : lines.get(0).get(0) : null);
    }

    /** Moves the highlight. False means it was already at the top. */
    boolean move(int key) {
        int[] at = where(lit);
        if (at == null) {
            light(lines.get(0).get(0));
            return true;
        }
        List<View> line = lines.get(at[0]);
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (at[1] > 0) light(line.get(at[1] - 1));
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (at[1] < line.size() - 1) light(line.get(at[1] + 1));
                break;
            default:
                int next = at[0] + (key == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
                if (next < 0) return false;
                if (next < lines.size()) light(nearest(lines.get(next), lit));
        }
        bounds(lit, r);
        if (at[0] > 0 && where(lit)[0] == 0) smoothScrollTo(0, 0);
        else if (r.top < 0) smoothScrollBy(0, r.top - Ui.dp(getContext(), 20));
        else if (r.bottom > getHeight()) smoothScrollBy(0, r.bottom - getHeight() + Ui.dp(getContext(), 20));
        return true;
    }

    private View nearest(List<View> line, View from) {
        Rect a = new Rect(), b = new Rect();
        bounds(from, a);
        View best = null;
        int least = Integer.MAX_VALUE;
        for (View v : line) {
            bounds(v, b);
            int d = Math.abs(a.centerX() - b.centerX());
            if (d < least) {
                least = d;
                best = v;
            }
        }
        return best;
    }

    private void bounds(View v, Rect r) {
        r.set(0, 0, v.getWidth(), v.getHeight());
        offsetDescendantRectToMyCoords(v, r);
        r.offset(0, -getScrollY());
    }

    /** Where OK should press while the highlight is used instead of the cursor. */
    float[] litPoint() {
        if (lit == null) return null;
        bounds(lit, r);
        return new float[]{r.exactCenterX(), r.exactCenterY()};
    }

    @Override
    public void onViewAdded(View child) {
        super.onViewAdded(child);
        ((ViewGroup) child).setClipChildren(false);
    }
}
