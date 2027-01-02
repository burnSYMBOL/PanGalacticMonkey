package com.example.tvbrowser.core;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The one list screen used for every menu, prompt and manager.
 *
 * <p>It keeps its own selection rather than relying on Android focus, so the highlight is always
 * visible, Up and Down wrap around, Left and Right adjust values or reach a row's second button,
 * and a key that is still held from the previous screen can never trigger anything here.
 */
public final class Panel extends Dialog {

    public interface Adjust { void by(int direction); }
    public interface Submit { void text(String text); }

    /** One line in the list. */
    public static final class Row {
        String title, subtitle, value, extra;
        Runnable click, extraClick;
        Adjust adjust;
        boolean keepOpen;
        Integer swatch;
        android.graphics.Bitmap picture;
        /** The website whose icon goes in front, and where icons come from. */
        String site;
        Pictures icons;

        public Row(String title, Runnable click) {
            this.title = title;
            this.click = click;
        }

        public Row subtitle(String s) { subtitle = s; return this; }
        public Row value(String s) { value = s; return this; }
        /** A dot of this colour at the end of the row. */
        Row swatch(int color) { value = ""; swatch = color; return this; }
        /** Beside the words, or under them if it is very wide. */
        public Row picture(android.graphics.Bitmap b) { picture = b; return this; }
        Row site(Pictures from, String url) { icons = from; site = url; return this; }
        /** A second button at the end of the row, reached with Right. */
        public Row extra(String label, Runnable r) { extra = label; extraClick = r; return this; }
        /** Left and Right change a value. */
        public Row adjust(Adjust a) { adjust = a; keepOpen = true; return this; }
        /** The panel stays on screen after this row is chosen. */
        public Row stay() { keepOpen = true; return this; }
    }

    /** Fills the list. Called again by {@link #refresh()}. */
    public interface Builder { void build(List<Row> rows); }

    private final Activity activity;
    private final List<Row> rows = new ArrayList<>();
    private final Rows adapter = new Rows();
    private final String title;
    private String message;
    private android.graphics.Bitmap picture;
    private View top;
    private boolean low;
    private static Panel current; // the one in front
    private Builder builder;
    private String inputHint, inputText;
    private boolean inputIsAddress, emptyAllowed, secret, digits;
    private Submit submit, typing;

    private ListView list;
    private EditText input;
    private TextView messageView, head;
    private LinearLayout box;
    private int selected;          // -1 while the text box has the focus
    private boolean onExtra;       // the selected row's second button is highlighted
    private int armedKey;          // key that was pressed down inside this panel

    public Panel(Activity a, String title) {
        super(Ui.menuPercent == 0 ? a : larger(a), R.style.PanelTheme);
        this.activity = a;
        this.title = title;
    }

    private static Context larger(Activity a) {
        android.view.ContextThemeWrapper w = new android.view.ContextThemeWrapper(a, a.getTheme());
        android.content.res.Configuration c = new android.content.res.Configuration();
        c.fontScale = a.getResources().getConfiguration().fontScale * Ui.menuPercent / 100f;
        w.applyOverrideConfiguration(c);
        return w;
    }

    interface Keys { boolean key(KeyEvent e); }
    private Keys keys;

    /** Sees every button before the panel does. */
    Panel keys(Keys k) { keys = k; return this; }

    public Panel message(String m) { message = m; return this; }

    /** A picture under the title, such as a code to scan. */
    Panel picture(android.graphics.Bitmap b) { picture = b; return this; }

    /** A small one in the corner, so that the page can be seen. */
    Panel low() { low = true; return this; }

    /** Buttons under the title. */
    Panel top(View v) { top = v; return this; }

    /** The panel on screen that has a text box, for typing from a phone. */
    static Panel withInput() { return current != null && current.isShowing() && current.input != null ? current : null; }

    static Panel showing() { return current != null && current.isShowing() ? current : null; }

    @Override
    protected void onStart() {
        super.onStart();
        current = this;
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (current == this) current = null;
    }

    String title() { return title; }

    public Panel rows(Builder b) { builder = b; return this; }

    public Panel select(int index) { selected = index; return this; }

    /** Adds a text box above the list. */
    public Panel input(String hint, String text, boolean address, Submit onSubmit) {
        inputHint = hint;
        inputText = text;
        inputIsAddress = address;
        submit = onSubmit;
        selected = -1;
        return this;
    }

    /** Lets the text box be submitted with nothing in it. */
    public Panel allowEmpty() { emptyAllowed = true; return this; }

    /** Shows dots instead of what is typed. */
    public Panel password() { secret = true; return this; }

    /** Dots, and a keyboard with digits only. */
    Panel pin() { secret = digits = true; return this; }

    /** Called while the user types, to update suggestions. */
    public Panel onTyping(Submit s) { typing = s; return this; }

    public String text() { return input == null ? "" : input.getText().toString().trim(); }

    public void setText(String s) {
        input.setText(s);
        input.setSelection(input.length());
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Context c = getContext();
        int pad = Ui.dp(c, Kind.TOUCH ? 14 : 20);

        box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad / 2);
        box.setClickable(true);

        head = new TextView(c);
        head.setText(title);
        head.setTextSize(22);
        head.setSingleLine();
        head.setEllipsize(TextUtils.TruncateAt.END);
        head.setPadding(pad / 2, 0, 0, pad / 2);
        box.addView(head);

        if (picture != null) {
            android.widget.ImageView v = new android.widget.ImageView(c);
            v.setImageBitmap(picture);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            lp.bottomMargin = pad / 2;
            box.addView(v, lp);
        }

        if (Kind.TOUCH && top != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = pad / 2;
            box.addView(top, lp);
        }

        messageView = new TextView(c);
        messageView.setTextSize(15);
        messageView.setMaxLines(8);
        messageView.setEllipsize(TextUtils.TruncateAt.END);
        messageView.setPadding(pad / 2, 0, pad / 2, pad / 2);
        box.addView(messageView);

        if (submit != null) box.addView(createInput(c, pad));
        paint();

        list = new ListView(c);
        list.setDivider(null);
        if (Kind.TOUCH) list.setDrawSelectorOnTop(true); // shows where a finger is
        else list.setSelector(android.R.color.transparent);
        list.setVerticalScrollBarEnabled(false);
        list.setFocusable(false);
        list.setItemsCanFocus(false);
        list.setAdapter(adapter);
        // A real mouse or a touch screen works too.
        list.setOnItemClickListener((p, v, i, id) -> { selected = i; onExtra = false; activate(); });
        box.addView(list, low ? new LinearLayout.LayoutParams(-1, -2) : new LinearLayout.LayoutParams(-1, 0, 1));

        FrameLayout root = new FrameLayout(c);
        root.addView(box, new FrameLayout.LayoutParams(Ui.dp(c, Kind.TOUCH
                ? Math.min(440, c.getResources().getConfiguration().screenWidthDp - 48) : low ? 300 : 440), low ? -2 : -1, Gravity.END | Gravity.BOTTOM));
        root.setOnClickListener(v -> cancel());
        // The box needs a focus target that is not the text box, or typing would never end.
        box.setFocusable(true);
        box.setFocusableInTouchMode(true);
        setContentView(root);

        Window w = getWindow();
        if (low) w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        Edges.fit(w, root, null);
        refresh();
        if (input != null) {
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            input.requestFocus();
            input.selectAll();
        } else {
            box.requestFocus();
        }
        box.setTranslationX(Ui.dp(c, 60));
        box.setAlpha(0.3f);
        box.animate().translationX(0).alpha(1).setDuration(120);
    }

    /** Puts on the colours of the current theme. The rows follow with {@link #refresh()}. */
    private void paint() {
        box.setBackgroundColor(Ui.panel);
        head.setTextColor(Ui.accentText);
        messageView.setTextColor(Ui.soft);
        if (input == null) return;
        input.setTextColor(Ui.ink);
        input.setHintTextColor(Ui.faint);
        input.setBackground(Ui.round(getContext(), Ui.field, 6));
        int pad = Ui.dp(getContext(), 10);
        input.setPadding(pad, pad, pad, pad);
    }

    /** After the theme changed while this panel is open. */
    void repaint() {
        paint();
        refresh();
    }

    private View createInput(Context c, int pad) {
        input = new EditText(c);
        input.setHint(inputHint);
        input.setText(inputText);
        input.setTextSize(18);
        input.setSingleLine();
        input.setSelectAllOnFocus(true);
        input.setInputType(digits ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD : secret ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD : inputIsAddress
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setOnEditorActionListener((v, action, e) -> {
            if (e == null || e.getAction() == KeyEvent.ACTION_DOWN) submitText();
            return true;
        });
        input.setOnClickListener(v -> focusInput());
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int n) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int n) { }
            @Override public void afterTextChanged(Editable e) {
                if (typing != null) typing.text(text());
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = pad / 2;
        input.setLayoutParams(lp);
        return input;
    }

    /** Runs the text box's action, as if Go had been pressed on the keyboard. */
    public void submitText() {
        String t = text();
        if (t.isEmpty() && !emptyAllowed) {
            Ui.toast(activity, "Type something first");
            return;
        }
        dismiss();
        submit.text(t);
    }

    /** Builds the rows again after something changed, keeping the highlight where it was. */
    public void refresh() {
        rows.clear();
        if (builder != null) builder.build(rows);
        if (selected >= rows.size()) {
            selected = rows.size() - 1;
            onExtra = false;
        }
        if (selected < 0 && input == null && !rows.isEmpty()) selected = 0;
        if (messageView != null) {
            messageView.setText(message);
            messageView.setVisibility(message == null ? View.GONE : View.VISIBLE);
            adapter.notifyDataSetChanged();
            reveal();
        }
    }

    private void focusInput() {
        selected = -1;
        onExtra = false;
        adapter.notifyDataSetChanged();
        input.requestFocus();
        ime().showSoftInput(input, 0);
    }

    private InputMethodManager ime() {
        return (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
    }

    private void leaveInput() {
        ime().hideSoftInputFromWindow(input.getWindowToken(), 0);
        ((View) input.getParent()).requestFocus();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (keys != null && keys.key(e)) return true;
        int key = e.getKeyCode();
        boolean typingNow = selected < 0 && input != null;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (e.getAction() == KeyEvent.ACTION_DOWN) move(key == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1, e.getRepeatCount() > 0);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (typingNow) break;
                if (e.getAction() == KeyEvent.ACTION_DOWN) sideways(key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                return true;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (typingNow) break;
                // fall through
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                // Act on release, and only if the press also happened here.
                if (e.getAction() == KeyEvent.ACTION_DOWN) {
                    if (e.getRepeatCount() == 0) armedKey = key;
                } else if (armedKey == key) {
                    armedKey = 0;
                    if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_MENU
                            || key == KeyEvent.KEYCODE_ESCAPE) {
                        cancel();
                    } else if (typingNow) {
                        focusInput();
                    } else {
                        activate();
                    }
                }
                return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private void move(int by, boolean held) {
        int first = input != null ? -1 : 0;
        if (rows.isEmpty()) return;
        int next = selected + by;
        // A held key stops at the ends. Going round and round would open and close the keyboard
        // each time it passed the text box.
        if (held && (next >= rows.size() || next < 0)) return;
        if (next >= rows.size()) next = first;
        else if (next < first) next = rows.size() - 1;
        if (selected < 0 && next >= 0) leaveInput();
        if (next < 0) {
            focusInput();
            return;
        }
        selected = next;
        onExtra = false;
        adapter.notifyDataSetChanged();
        reveal();
        list.announceForAccessibility(rows.get(next).title);
    }

    private void sideways(int by) {
        if (selected < 0 || selected >= rows.size()) return;
        Row r = rows.get(selected);
        if (r.adjust != null) {
            r.adjust.by(by);
            refresh();
        } else if (r.extra != null) {
            onExtra = by > 0;
            adapter.notifyDataSetChanged();
        }
    }

    private void activate() {
        if (selected < 0 || selected >= rows.size()) return;
        Row r = rows.get(selected);
        if (onExtra && r.extraClick != null) {
            onExtra = false;
            r.extraClick.run();
            if (isShowing()) refresh();
            return;
        }
        if (r.adjust != null && r.click == null) {
            r.adjust.by(1);
            refresh();
            return;
        }
        if (!r.keepOpen) dismiss();
        if (r.click != null) r.click.run();
        if (r.keepOpen && isShowing()) refresh();
    }

    // ---- on a phone ----

    /** What it shows, for the phone's own copy of it. What is typed into a secret box never leaves the TV. */
    org.json.JSONObject describe() throws org.json.JSONException {
        org.json.JSONArray all = new org.json.JSONArray();
        for (Row r : rows) {
            if (all.length() == 300) break;
            all.put(new org.json.JSONObject().put("t", r.title).putOpt("s", r.subtitle)
                    .putOpt("v", r.swatch == null ? r.value : null).putOpt("c", r.swatch == null ? null : Theme.code(r.swatch))
                    .putOpt("x", r.extra).put("a", r.adjust != null));
        }
        org.json.JSONObject o = new org.json.JSONObject().put("title", title).putOpt("message", message).put("rows", all);
        if (input != null) o.put("input", new org.json.JSONObject().put("hint", inputHint).put("secret", secret).put("text", secret ? "" : text()));
        return o;
    }

    /** @param what "row", "extra", "less" or "more". Only if that row is still the one the phone shows. */
    void press(String what, int i, String title) {
        if (i < 0 || i >= rows.size() || !title.equals(rows.get(i).title)) return;
        selected = i;
        onExtra = what.equals("extra");
        if (what.equals("less") || what.equals("more")) {
            onExtra = false;
            if (rows.get(i).adjust != null) sideways(what.equals("less") ? -1 : 1);
        } else activate();
    }

    void submit(String text) {
        if (input == null || secret) return;
        setText(text);
        submitText();
    }

    /** Scrolls only when the highlighted row is near or past an edge. */
    private void reveal() {
        if (selected < 0) return;
        list.post(() -> {
            int first = list.getFirstVisiblePosition(), last = list.getLastVisiblePosition();
            if (Kind.TOUCH ? selected < first || selected > last : selected <= first || selected >= last) {
                int rowHeight = list.getChildCount() > 0 ? list.getChildAt(0).getHeight() : 0;
                int offset = selected <= first ? rowHeight : list.getHeight() - 2 * rowHeight;
                list.setSelectionFromTop(selected, Math.max(0, offset));
            }
        });
    }

    @Override
    public void show() {
        if (!activity.isFinishing()) super.show();
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View old, ViewGroup parent) {
            RowView v = old instanceof RowView ? (RowView) old : new RowView(getContext());
            v.bind(rows.get(i), !Kind.TOUCH && i == selected, onExtra, i);
            return v;
        }
    }

    private final class RowView extends LinearLayout {
        final TextView title = new TextView(getContext());
        final TextView subtitle = new TextView(getContext());
        final TextView value = new TextView(getContext());
        final TextView extra = new TextView(getContext());
        final LinearLayout main = new LinearLayout(getContext());
        android.widget.ImageView picture, icon;
        final TextView less = Kind.TOUCH ? new TextView(getContext()) : null;

        RowView(Context c) {
            super(c);
            int p = Ui.dp(c, 10);
            setPadding(0, Ui.dp(c, 2), 0, Ui.dp(c, 2));
            main.setGravity(Gravity.CENTER_VERTICAL);
            main.setPadding(p, Kind.TOUCH ? p + p / 4 : p, p, Kind.TOUCH ? p + p / 4 : p);
            LinearLayout texts = new LinearLayout(c);
            texts.setOrientation(VERTICAL);
            title.setTextSize(17);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            subtitle.setTextSize(12);
            subtitle.setSingleLine();
            subtitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            texts.addView(title);
            texts.addView(subtitle);
            main.addView(texts, new LayoutParams(0, -2, 1));
            value.setTextSize(16);
            value.setPadding(p, 0, 0, 0);
            main.addView(value);
            addView(main, new LayoutParams(0, -2, 1));
            extra.setTextSize(15);
            extra.setGravity(Gravity.CENTER);
            extra.setPadding(p + p / 2, 0, p + p / 2, 0);
            LayoutParams lp = new LayoutParams(-2, -1);
            lp.leftMargin = Ui.dp(c, 4);
            if (Kind.TOUCH) {
                less.setText("\u2212");
                less.setTextSize(20);
                less.setGravity(Gravity.CENTER);
                less.setPadding(p + p / 2, 0, p + p / 2, 0);
                addView(less, new LayoutParams(lp));
            }
            addView(extra, lp);
        }

        private void show(android.graphics.Bitmap b) {
            if (picture != null && picture.getTag() == b) {
                picture.setVisibility(VISIBLE);
                return;
            }
            if (picture != null) ((ViewGroup) picture.getParent()).removeView(picture);
            picture = new android.widget.ImageView(getContext());
            picture.setImageBitmap(b);
            picture.setTag(b);
            picture.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            picture.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dp(getContext(), 6)); }
            });
            picture.setClipToOutline(true);
            int gap = Ui.dp(getContext(), 10);
            if (b.getWidth() > 3 * b.getHeight()) {
                LayoutParams lp = new LayoutParams(-1, Ui.dp(getContext(), 44));
                lp.topMargin = gap / 2;
                ((LinearLayout) title.getParent()).addView(picture, lp);
            } else {
                LayoutParams lp = new LayoutParams(Ui.dp(getContext(), 128), Ui.dp(getContext(), 72));
                lp.rightMargin = gap;
                main.addView(picture, 0, lp);
            }
        }

        /** The site's own picture, or its first letter until that is there. */
        private void showIcon(Row r) {
            if (icon == null) {
                icon = new android.widget.ImageView(getContext());
                int size = Ui.dp(getContext(), 24);
                LayoutParams lp = new LayoutParams(size, size);
                lp.rightMargin = Ui.dp(getContext(), 10);
                main.addView(icon, 0, lp);
            }
            icon.setVisibility(r.site == null ? GONE : VISIBLE);
            if (r.site == null || r.site.equals(icon.getTag())) return;
            icon.setTag(r.site);
            icon.setImageDrawable(r.icons.letter(getContext(), r.site));
            r.icons.icon(r.site, b -> { if (r.site.equals(icon.getTag())) icon.setImageBitmap(b); });
        }

        void bind(Row r, boolean sel, boolean onExtraNow, int index) {
            if (r.icons != null || icon != null) showIcon(r);
            if (r.picture != null) show(r.picture);
            else if (picture != null) picture.setVisibility(GONE);
            boolean mainSel = sel && !onExtraNow, extraSel = sel && onExtraNow;
            title.setText(r.title);
            subtitle.setText(r.subtitle);
            subtitle.setVisibility(r.subtitle == null ? GONE : VISIBLE);
            value.setText(r.adjust != null && !Kind.TOUCH ? "\u25C2 " + r.value + " \u25B8" : r.value);
            value.setVisibility(r.value == null ? GONE : VISIBLE);
            boolean steps = Kind.TOUCH && r.adjust != null;
            extra.setText(steps ? "+" : r.extra);
            extra.setVisibility(r.extra == null && !steps ? GONE : VISIBLE);
            if (Kind.TOUCH) {
                less.setVisibility(steps ? VISIBLE : GONE);
                less.setTextColor(Ui.ink);
                less.setBackground(Ui.round(getContext(), Ui.rowButton, 6));
                less.setOnClickListener(v -> {
                    r.adjust.by(-1);
                    refresh();
                });
            }
            main.setBackground(Ui.round(getContext(), mainSel ? Ui.accent : Ui.row, 6));
            title.setTextColor(mainSel ? Ui.onAccent : Ui.ink);
            subtitle.setTextColor(mainSel ? Theme.mix(Ui.onAccent, Ui.accent, 0.15f) : Ui.soft);
            value.setTextColor(mainSel ? Ui.onAccent : Ui.accentText);
            android.graphics.drawable.GradientDrawable dot = null;
            if (r.swatch != null) {
                int size = Ui.dp(getContext(), 18);
                dot = new android.graphics.drawable.GradientDrawable();
                dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                dot.setColor(r.swatch);
                dot.setStroke(Ui.dp(getContext(), 1), mainSel ? Ui.onAccent : Ui.faint);
                dot.setBounds(0, 0, size, size);
            }
            value.setCompoundDrawables(null, null, dot, null);
            extra.setBackground(Ui.round(getContext(), extraSel ? Ui.accent : Ui.rowButton, 6));
            extra.setTextColor(extraSel ? Ui.onAccent : Ui.ink);
            extra.setOnTouchListener((v, e) -> {
                if (e.getAction() == MotionEvent.ACTION_UP) {
                    selected = index;
                    onExtra = true;
                    activate();
                }
                return true;
            });
        }
    }

    /** A yes or no question. */
    public static void ask(Activity a, String title, String message, String yes, Runnable onYes) {
        new Panel(a, title).message(message).rows(rows -> {
            rows.add(new Row(yes, onYes));
            rows.add(new Row("Cancel", null));
        }).show();
    }
}
