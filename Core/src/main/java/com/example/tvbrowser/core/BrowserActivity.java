package com.example.tvbrowser.core;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.SearchManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognizerIntent;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Everything the two editions share: tabs, remote control, top bar and menus.
 *
 * <p>The page always fills the whole screen. When the top bar shows, the page is slid down with a
 * translation instead of being resized, so showing and hiding the bar never makes a site lay
 * itself out again.
 */
public abstract class BrowserActivity extends Activity implements Tab.Host, Remote.Screen, TopBar.Actions {
    private static final long LONG_PRESS_MS = 500, EXIT_WINDOW_MS = 2000;

    protected Store store;
    protected Downloads downloads;
    protected final List<Tab> tabs = new ArrayList<>();
    protected Tab tab;
    protected boolean privateMode;

    FrameLayout root, stage;
    private TopBar bar;
    private StartPage start;
    Pictures pictures;
    /** Null in Slim, which has no room for any of it. */
    Extras extras;
    private View progress;
    CursorView cursor;
    Remote remote;
    final Handler handler = new Handler(Looper.getMainLooper());
    private int barHeight;
    private boolean barVisible = true, keyboardUp;
    boolean fullscreen;
    private long lastExitPress, moveSentAt;
    private boolean movePending;
    private int roomyTabs;
    private Phone phone;

    // ---- what each edition provides ----

    /** Whether this edition has room for {@link Extras}. In Slim nothing overrides this, so the compiler drops all of it. */
    protected boolean full() { return false; }
    protected final Extras extras() { return extras; }
    /** Saves the page as a PDF, or prints it. */
    protected void savePage() { }
    /** Permissions of one site, and a page that only this edition can offer. */
    protected void addSiteRows(List<Panel.Row> rows, String site) { }
    protected void addPageRows(List<Panel.Row> rows) { }
    /** The icon of a site this device knows, or null. Not for the main thread. */
    protected android.graphics.Bitmap storedIcon(String url) { return pictures.stored(url); }
    /** Puts a picture itself on the clipboard. */
    protected void copyPicture(String address) { }
    protected abstract Tab createTab(boolean isPrivate);
    protected abstract String editionIcon();
    protected abstract String editionLabel();
    /** Whether this edition can make pages dark by itself. */
    protected boolean darkens() { return false; }
    protected abstract void addEditionMenu(List<Panel.Row> rows);
    protected abstract Downloads.Fetcher fetcher();
    /** What a tab looked like, where pictures of tabs are kept, and the choice to keep them. */
    protected android.graphics.Bitmap picture(Tab t) { return null; }
    protected void addTabChoices(List<Panel.Row> rows) { }
    /** Tabs that aren't pages of their own. */
    protected int popups() { return 0; }
    /** Installed themes: the way to them, going from light to dark inside one, and taking it off. */
    protected void addThemes(List<Panel.Row> rows) { }
    protected boolean flipTheme() { return false; }
    protected void takeOffTheme() { }
    protected PinnedButton pin(String label, Runnable r) { return bar.pin(label, r); }
    protected void unpin() { bar.unpin(); }
    /** Extra choices when OK is held on a link. */
    protected void addLinkActions(List<Panel.Row> rows, String url) { }
    protected void onPrivateModeEnded() { }
    /** The page on screen has loaded; OK or Enter is about to reach it; the keyboard came or went. */
    protected void pageDone() { }
    protected void pressed() { }
    protected void keyboardChanged(boolean up) { }
    protected void passwordsPicked(Uri file) { }
    /** What only this edition can do at the press of a button: a key and a name each. True when it was one of these. */
    protected void addButtonActions(List<String[]> all) { }
    protected boolean runButtonAction(String action) { return false; }
    /** Settings came from another device and are in place, but this edition's own parts don't know yet. */
    protected void settingsArrived(JSONObject settings) { }
    /** Add-ons, for the other devices to see and to get as well. Null without any. */
    protected org.json.JSONArray addons() { return null; }
    protected void offerAddons(org.json.JSONArray theirs) { }
    protected PasswordKeeper keeper() { return null; }
    /** The last question of the first start. */
    protected void toured() { }

    // ---- reader view ----

    private Tab reading;

    /** Sends a page one of the scripts that only few pages ever need. */
    protected abstract void add(Tab t, String script, Runnable then);

    protected Panel.Row readerRow() {
        return new Panel.Row("Reader view", () -> reader(false)).subtitle("Only the article, in large type").value(reading == tab ? "ON" : null);
    }

    /** Google fetches the page itself and shows it translated, so this costs the device nothing. */
    protected void addGoogle(List<Panel.Row> rows) {
        String original = Urls.untranslated(tab.url);
        String other = original != null ? original : Urls.translated(tab.url, java.util.Locale.getDefault().toLanguageTag());
        if (other != null) rows.add(new Panel.Row("Translate with Google", () -> tab.load(other))
                .subtitle("Sends this page's address to Google").value(original != null ? "ON" : null));
    }

    private void reader(boolean again) {
        Tab t = tab;
        t.page("reader(" + store.light() + ",'" + highlight() + "'," + Kind.TOUCH + ")", r -> {
            if (r == null && !again) { // reader.js isn't in this page yet
                add(t, "reader", () -> reader(true));
                return;
            }
            reading = "on".equals(r) ? t : null;
            if (r == null || r.equals("none")) Ui.toast(this, "There is no article on this page");
        });
    }

    // ---- lifecycle ----

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = Store.get(this);
        downloads = new Downloads(this, store, fetcher());
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ((ActivityManager) getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(m);
        roomyTabs = m.totalMem < 1_600_000_000L ? 2 : 4;
        pictures = new Pictures(this);
        if (full()) extras = new Extras(this);
        Ui.theme(store.light, store.accent);
        buildScreen();
        if (full()) extras.showPointer();
        reopenTabs(state != null || (getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0);
        handler.postDelayed(this::lookForUpdate, 8000);
        if (full()) extras.tourIfNew();
    }

    /** Phones close apps they need the memory of, so there the tabs come back. On a TV they do if someone wants it. */
    private void reopenTabs(boolean oldIntent) {
        Tab last = null;
        if (store.keepTabs()) for (Store.Link l : store.openTabs()) {
            boolean here = l.url.startsWith("*");
            Tab t = createTab(false);
            t.applySettings(store);
            t.title = l.title.equals(l.url) ? "" : l.title;
            if (full()) t.group = l.folder;
            String url = here ? l.url.substring(1) : l.url;
            if (Urls.START.equals(url)) t.atStart = true;
            else t.loadLater(url);
            tabs.add(t);
            order.add(t);
            if (here) last = t;
        }
        // Coming back from the list of recent apps, Android repeats the link that once started the app.
        if (!oldIntent && openIntent(getIntent())) return;
        if (last != null) switchTo(last);
        else if (!full() || !extras.openStartPages()) openTab(store.home, null, true);
    }

    private void rememberTabs() {
        List<Store.Link> open = new ArrayList<>();
        for (Tab t : tabs) {
            if (t.isPrivate || !t.atStart && !t.url.startsWith("http")) continue;
            Store.Link l = new Store.Link(t.title, (t == tab ? "*" : "") + (t.atStart ? Urls.START : t.url));
            if (full()) l.folder = t.group;
            open.add(l);
        }
        store.openTabs(open);
    }

    /** How many tabs may stay loaded. The others load again when they are looked at. */
    private int liveTabs() { return store.lowMemory ? 1 : roomyTabs; }

    private void buildScreen() {
        barHeight = Ui.dp(this, Kind.TOUCH ? 52 : 48);
        root = new FrameLayout(this);
        stage = new FrameLayout(this);
        root.addView(stage);
        start = new StartPage(this, store, pictures, extras, new StartActions());
        start.setVisibility(View.GONE);
        stage.addView(start, new FrameLayout.LayoutParams(-1, -1));
        bar = new TopBar(this, this, editionIcon(), editionLabel(), darkens());
        if (darkens()) bar.dark.setSelected(store.darkPages());
        store.bar = bar.arrange(store.bar);
        root.addView(bar, new FrameLayout.LayoutParams(-1, barHeight));
        progress = new View(this);
        progress.setBackgroundColor(Ui.accentText);
        progress.setPivotX(0);
        progress.setVisibility(View.INVISIBLE);
        root.addView(progress, new FrameLayout.LayoutParams(-1, Ui.dp(this, 3)));
        cursor = new CursorView(this);
        root.addView(cursor, new FrameLayout.LayoutParams(-2, -2));
        remote = new Remote(cursor, this, store);
        setContentView(root);

        Edges.fit(getWindow(), root, up -> {
            if (up == keyboardUp) return;
            keyboardUp = up;
            remote.stop();
            if (up) remote.hide();
            else remote.wake();
            keyboardChanged(up);
        });
        stage.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> remote.setBounds(r - l, root.getHeight() - root.getPaddingTop() - root.getPaddingBottom()));
        placeBar();
        fitStage();
        showCursorMode();
    }

    // ---- fingers ----

    /** The bar of a phone can be at the bottom, where a thumb reaches it. */
    private boolean isBelow() { return Kind.TOUCH && store.barBelow(); }

    private void placeBar() {
        int side = isBelow() ? android.view.Gravity.BOTTOM : android.view.Gravity.TOP;
        ((FrameLayout.LayoutParams) bar.getLayoutParams()).gravity = side;
        ((FrameLayout.LayoutParams) progress.getLayoutParams()).gravity = side;
        root.requestLayout();
        slide(0);
    }

    private void slide(int ms) {
        int down = isBelow() ? -barHeight : barHeight;
        bar.animate().translationY(barVisible ? 0 : -down).setDuration(ms);
        stage.animate().translationY(barVisible && !isBelow() ? barHeight : 0).setDuration(ms);
        progress.animate().translationY(barVisible ? down : 0).setDuration(ms);
    }

    @Override
    public void nextTab(int by) {
        int i = tabs.indexOf(tab) + by;
        if (i >= 0 && i < tabs.size()) switchTo(tabs.get(i));
    }

    private void share(String title, String url) {
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, url), null));
    }

    /** A finger that pulls down a page which is at its top. The page is only asked once it looks like that. */
    private boolean pulling, pullAsked, pullFits;
    private float pullX, pullY;
    private android.widget.ImageView pullMark;

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (Kind.TOUCH) watchPull(e);
        return super.dispatchTouchEvent(e);
    }

    private void watchPull(MotionEvent e) {
        int far = Ui.dp(this, 150);
        float down = e.getY() - pullY;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pullX = e.getX();
                pullY = e.getY();
                pullAsked = pullFits = false;
                float y = pullY - root.getPaddingTop() - stage.getTranslationY();
                pulling = store.pullReloads() && reading != tab && !fullscreen && !keyboardUp && !tab.atStart && !tab.canScrollUp()
                        && y > 0 && (!barVisible || y < root.getHeight() - root.getPaddingTop() - root.getPaddingBottom() - barHeight);
                return;
            case MotionEvent.ACTION_MOVE:
                if (!pulling) return;
                if (!pullAsked && Math.abs(down) + Math.abs(e.getX() - pullX) > far / 6f) {
                    if (down < Math.abs(e.getX() - pullX) * 2) {
                        pulling = false;
                        return;
                    }
                    pullAsked = true;
                    tab.page("canUp(" + pullX / root.getWidth() + "," + (pullY - root.getPaddingTop() - stage.getTranslationY()) / stage.getHeight() + ",1)",
                            r -> pullFits = "no".equals(r));
                }
                if (pullFits) showPull(down / far);
                return;
            case MotionEvent.ACTION_UP:
                if (pulling && pullFits && down > far) tab.reload();
                // fall through
            default: // another finger, or taken over by the system
                pulling = false;
                if (pullMark != null) pullMark.setVisibility(View.GONE);
        }
    }

    private void showPull(float part) {
        int size = Ui.dp(this, 44);
        if (pullMark == null) {
            pullMark = new android.widget.ImageView(this);
            pullMark.setScaleType(android.widget.ImageView.ScaleType.CENTER);
            root.addView(pullMark, new FrameLayout.LayoutParams(size, size, android.view.Gravity.CENTER_HORIZONTAL));
        }
        boolean ready = part > 1;
        icon(pullMark, Icon.RELOAD);
        if (pullMark.getVisibility() != View.VISIBLE || pullMark.isActivated() != ready) {
            pullMark.setActivated(ready);
            pullMark.setImageTintList(android.content.res.ColorStateList.valueOf(ready ? Ui.onAccent : Ui.ink));
            pullMark.setBackground(Ui.round(this, ready ? Ui.accent : Ui.panel, 22));
        }
        pullMark.setVisibility(part > 0 ? View.VISIBLE : View.GONE);
        pullMark.setTranslationY(stage.getTranslationY() + Math.min(part, 1.3f) * size - size / 2f);
        pullMark.setAlpha(Math.max(0, Math.min(1, part)));
        pullMark.setRotation(part * 270);
    }

    /** Turned, folded or resized. */
    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (!Kind.TOUCH) return;
        bar.fit();
        showTabCount();
        refreshStart();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        openIntent(i);
    }

    private boolean openIntent(Intent i) {
        String url = null;
        if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null
                && "content".equals(i.getData().getScheme())) {
            readBackup(i.getData());
            return false;
        }
        if (Intent.ACTION_VIEW.equals(i.getAction())) url = i.getDataString();
        else if (Intent.ACTION_WEB_SEARCH.equals(i.getAction())) {
            String q = i.getStringExtra(SearchManager.QUERY);
            if (q != null) url = Urls.fromInput(q, store.search);
        }
        if (url == null || !url.toLowerCase(Locale.ROOT).startsWith("http")) return false;
        if (Panel.showing() != null) Panel.showing().dismiss();
        openTab(url, null, true);
        return true;
    }

    /**
     * The one on screen. Opened twice in a row, Android can put a new one there before it stops the old one, which
     * then must not take away what both share: the phone link and, in Slim, the timers of all pages.
     */
    private static BrowserActivity current;

    protected static boolean onScreen() { return current != null; }

    @Override
    protected void onStart() {
        super.onStart();
        if (current != null && current != this) current.stopPhone();
        current = this;
        startPhone();
        if (full()) extras.devices.start();
        if (tab != null) {
            tab.setPaused(false);
            if (tab.atStart) tab.hide();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (current == this) current = null;
        if (store.keepTabs()) rememberTabs();
        store.keepHistory();
        stopPhone();
        if (full()) extras.devices.stop();
        remote.stop();
        if (tab != null) tab.setPaused(true);
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        remote.stop();
        handler.removeCallbacks(longBack);
        backDown = backHeld = false;
        if (has) remote.wake();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW && level != TRIM_MEMORY_UI_HIDDEN) {
            freeTabs(1);
            pictures.forget();
            if (tab != null && !tab.atStart) start.empty();
            if (full()) extras.freePicture();
        }
    }

    @Override
    protected void onDestroy() {
        remote.close();
        if (full()) extras.show.close();
        handler.removeCallbacksAndMessages(null);
        downloads.close();
        for (Tab t : tabs) t.destroy();
        if (privateMode) onPrivateModeEnded();
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if (code == Downloads.PERMISSION_REQUEST) downloads.permissionAnswered();
    }

    // ---- tabs ----

    /** @param url null when the engine will fill the tab itself */
    protected Tab openTab(String url, Tab opener, boolean show) {
        Tab t = createTab(opener != null ? opener.isPrivate : privateMode);
        t.opener = opener;
        if (full() && opener != null) t.group = opener.group;
        t.applySettings(store);
        tabs.add(opener != null && tabs.contains(opener) ? tabs.indexOf(opener) + 1 : tabs.size(), t);
        if (Urls.START.equals(url)) {
            t.atStart = true;
        } else if (url != null) {
            t.url = url;
            t.load(url);
        }
        if (show) switchTo(t);
        else {
            // Right behind the one in front: it is likely the next to be looked at, and older ones make room.
            order.add(Math.max(0, order.size() - 1), t);
            if (url != null) freeTabs(Math.max(2, liveTabs()));
            showTabCount();
        }
        return t;
    }

    protected void switchTo(Tab t) {
        if (tab == t) return;
        if (fullscreen && tab != null) tab.exitFullscreen();
        if (tab != null) tab.hide();
        tab = t;
        if (t.atStart) start.refresh();
        else t.show(stage);
        showStart(t.atStart);
        setBar(true);
        onChanged(t);
        onProgress(t, t.progress);
        showTabCount();
        focusPage();
        if (!store.cursorMode && !t.atStart) t.page("start('" + highlight() + "')", r -> { });
        // Most recently used tabs stay in memory, older ones reload when needed.
        order.remove(t);
        order.add(t);
        freeTabs(liveTabs());
    }

    private final List<Tab> order = new ArrayList<>();
    /** For opening again, the last one first. Never on disk. */
    final List<Store.Link> closed = new ArrayList<>();

    private void freeTabs(int keep) {
        int live = 0;
        for (int i = order.size() - 1; i >= 0; i--) {
            Tab t = order.get(i);
            if (!t.isDiscarded() && ++live > keep && t != tab) t.discard();
        }
    }

    protected void closeTab(Tab t) {
        int i = tabs.indexOf(t);
        if (i < 0) return;
        tabs.remove(i);
        order.remove(t);
        if (!t.isPrivate && t.url.startsWith("http")) {
            Store.Link l = new Store.Link(t.title, t.url);
            if (full()) l.folder = t.group;
            closed.add(l);
        }
        if (closed.size() > 10) closed.remove(0);
        for (Tab other : tabs) if (other.opener == t) other.opener = null;
        if (t == tab) {
            if (fullscreen) t.exitFullscreen();
            t.hide();
            tab = null;
            Tab next = t.opener != null && tabs.contains(t.opener) ? t.opener
                    : tabs.isEmpty() ? null : tabs.get(Math.min(i, tabs.size() - 1));
            if (next != null) switchTo(next);
            else openTab(store.home, null, true);
        }
        t.destroy();
        showTabCount();
    }

    private void showTabCount() {
        bar.tabs.setText("" + (tabs.size() - popups()));
    }

    protected void load(String url) {
        if (Urls.START.equals(url)) {
            goToStart();
            return;
        }
        if (tab.atStart) leaveStart();
        tab.load(url);
        focusPage();
    }

    // ---- the start page ----

    /** It covers the web page of the tab, which waits underneath. */
    private void goToStart() {
        if (tab.atStart) {
            start.smoothScrollTo(0, 0);
            return;
        }
        tab.stop();
        tab.hide();
        tab.atStart = true;
        start.refresh();
        showStart(true);
        setBar(true);
        onChanged(tab);
        onProgress(tab, 100);
        focusPage();
    }

    private void leaveStart() {
        tab.atStart = false;
        tab.cameFromStart = true;
        tab.show(stage);
        showStart(false);
        onChanged(tab);
        focusPage();
    }

    private void showStart(boolean on) {
        start.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            start.bringToFront();
            start.showHighlight(!store.cursorMode);
        }
    }

    /** What the cursor touches: the start page or the web page. */
    private View pageView() { return tab.atStart ? start : tab.view(); }

    private final class StartActions implements StartPage.Actions {
        @Override public void address() { BrowserActivity.this.address(); }
        @Override public void chooseSearch() { searchEngine(); }
        @Override public void open(Store.Link l) { load(l.url); }
        @Override public void openFolder(String name) { folder(name); }
        @Override public void editTile(Store.Link l) { edit(l); }
        @Override public void editFolder(String name) { BrowserActivity.this.editFolder(name); }
        @Override public void addTile() { BrowserActivity.this.addTile(); }
    }

    /** It is built anew whenever it comes to the front, so out of sight it can stay as it is. */
    void refreshStart() { if (tab != null && tab.atStart) start.refresh(); }

    void bookmarksChanged() {
        if (full()) extras.devices.changed();
        bookmarksArrived();
    }

    /** From another device, or after they were changed here. */
    void bookmarksArrived() {
        store.saveBookmarks();
        if (tab == null) return;
        refreshStart();
        onChanged(tab);
    }

    // ---- news from the page ----

    @Override
    public void onChanged(Tab t) {
        if (t != tab) return;
        String shown = (t.isPrivate ? "[Private] " : "") + (t.atStart ? "" : t.url);
        if (!shown.contentEquals(bar.address.getText())) bar.address.setText(shown);
        icon(bar.star, !t.atStart && store.bookmark(t.url) != null ? Icon.STAR : Icon.STAR_OUTLINE);
    }

    /** Draws a new picture only when it is another one: pages report news many times while they load. */
    private void icon(android.widget.ImageView v, String outline) {
        if (outline.equals(v.getTag())) return;
        v.setTag(outline);
        v.setImageDrawable(Icon.of(this, outline));
    }

    @Override
    public void onProgress(Tab t, int percent) {
        t.progress = percent;
        if (t != tab) return;
        boolean loading = percent < 100 && !t.atStart;
        progress.setVisibility(loading ? View.VISIBLE : View.INVISIBLE);
        progress.setScaleX(Math.max(5, percent) / 100f);
        icon(bar.reload, loading ? Icon.STOP : Icon.RELOAD);
    }

    /** Not at once: a page that has just loaded still has a lot to do, and its title often changes again. */
    private final Runnable keepHistory = () -> store.keepHistory();

    @Override
    public void onPageDone(Tab t) {
        if (!t.isPrivate && t.url.startsWith("http")) {
            store.visited(t.title, t.url);
            handler.removeCallbacks(keepHistory);
            handler.postDelayed(keepHistory, 5000);
            if (full()) handler.postDelayed(() -> pictures.keepIcon(t.url), 3000);
        }
        float zoom = store.look(t.url).zoom;
        if (zoom != 1f) t.page("zoom(" + zoom + ")", r -> { });
        if (t != tab) return;
        onChanged(t);
        reading = null;
        pageDone();
        if (!store.cursorMode && !t.atStart) t.page("start('" + highlight() + "')", r -> { });
    }

    @Override
    public void onScrolled(Tab t, int dy) {
        if (t == tab && !t.atStart && dy != 0 && !bar.hasFocus()) setBar(dy < 0);
    }

    @Override
    public void onFullscreen(Tab t, boolean on) {
        fullscreen = on;
        if (touching) touch(MotionEvent.ACTION_CANCEL);
        touching = false;
        remote.stop();
        Edges.hideBars(getWindow(), on);
        if (Kind.TOUCH) setRequestedOrientation(on ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        if (on) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            remote.hide();
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            remote.wake();
        }
        fitStage();
        setBar(!on);
        if (tab != null) tab.view().requestFocus();
    }

    @Override
    public Tab onNewWindow(Tab opener, String url) {
        return openTab(url, opener, true);
    }

    @Override
    public void onCloseRequest(Tab t) {
        handler.post(() -> closeTab(t));
    }

    @Override
    public void onDownload(Tab t, Tab.DownloadRequest r) {
        r.cookies = t.cookies(r.url);
        downloads.confirm(r);
    }

    /** A picture, video or text file was opened directly. */
    protected void offerFile(String url, Runnable open) {
        new Panel(this, Urls.fileName(url, null, null)).message(url).rows(rows -> {
            rows.add(new Panel.Row("Open in the browser", open));
            rows.add(new Panel.Row("Download", () -> save(url)));
            addLinkActions(rows, url);
            rows.add(new Panel.Row("Cancel", null));
        }).show();
    }

    private void save(String url) {
        Tab.DownloadRequest r = new Tab.DownloadRequest();
        r.url = url;
        onDownload(tab, r);
    }

    @Override
    public void onLongPress(Tab t, Tab.Target target) {
        if (t != tab || target.isEmpty()) return;
        String head = target.text != null && !target.text.isEmpty() ? target.text
                : target.link != null ? "Link" : "Media";
        new Panel(this, head).message(target.link != null ? target.link : target.media).rows(rows -> {
            if (target.link != null) {
                rows.add(new Panel.Row("Open in new tab", () -> openTab(target.link, t, true)));
                rows.add(new Panel.Row("Open in background", () -> {
                    openTab(target.link, t, false);
                    Ui.toast(this, "Opened in a new tab");
                }));
                if (full()) rows.add(new Panel.Row("Open in a private tab", () -> openPrivate(target.link)));
                rows.add(new Panel.Row("Copy link", () -> copy(target.link)));
                if (Kind.TOUCH) rows.add(new Panel.Row("Share link\u2026", () -> share(target.text, target.link)));
            }
            if (target.video) rows.add(new Panel.Row("Full screen", () -> t.fill("1", () -> { })));
            if (target.media != null) {
                rows.add(new Panel.Row("Save image or video", () -> save(target.media))
                        .subtitle(target.media.startsWith("data:") ? null : target.media));
                if (full() && target.picture) {
                    rows.add(new Panel.Row("Copy picture", () -> copyPicture(target.media)));
                    rows.add(new Panel.Row("Use behind the start page", () -> extras.useBackground(null, target.media)));
                }
                if (!store.bookmarks.isEmpty()) {
                    rows.add(new Panel.Row("Use as a tile's picture\u2026", () -> pictureForTile(target.media)));
                }
            }
            if (target.link != null) {
                rows.add(new Panel.Row("Save link target", () -> save(target.link)));
                addLinkActions(rows, target.link);
            }
            rows.add(new Panel.Row("Close", null));
        }).show();
    }

    /** Private only for this tab: new ones stay as they were. */
    private void openPrivate(String url) {
        Tab t = createTab(true);
        t.applySettings(store);
        t.opener = tab;
        tabs.add(tabs.indexOf(tab) + 1, t);
        t.url = url;
        t.load(url);
        switchTo(t);
    }

    /** Keys belong to a text box right now. */
    boolean isTyping() { return keyboardUp || !bar.hasFocus() && ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).isAcceptingText(); }

    protected void copy(String text) {
        ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE))
                .setPrimaryClip(ClipData.newPlainText("Link", text));
        Ui.toast(this, "Copied");
    }

    // ---- remote control ----

    // The address box waits for Back to be let go: a keyboard that is already open when the
    // key comes up takes that as "close me". Until then the bar shows what is about to open.
    private final Runnable longBack = () -> {
        backHeld = true;
        setBar(true);
        bar.hover(bar.address);
    };
    private boolean backDown, backHeld;

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (full() && extras.key(e)) return true;
        int key = e.getKeyCode();
        if (tab.filled) key = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER ? KeyEvent.KEYCODE_MEDIA_PLAY
                : key == KeyEvent.KEYCODE_DPAD_LEFT ? KeyEvent.KEYCODE_MEDIA_REWIND
                : key == KeyEvent.KEYCODE_DPAD_RIGHT ? KeyEvent.KEYCODE_MEDIA_FAST_FORWARD : key;
        boolean press = e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0;
        if (Kind.TOUCH && key != KeyEvent.KEYCODE_BACK && key != KeyEvent.KEYCODE_MENU && key != KeyEvent.KEYCODE_SEARCH) {
            if (press && key == KeyEvent.KEYCODE_ENTER) pressed();
            return super.dispatchKeyEvent(e);
        }
        switch (key) {
            case KeyEvent.KEYCODE_BACK:
                if (press) {
                    backDown = true;
                    backHeld = false;
                    handler.postDelayed(longBack, LONG_PRESS_MS);
                } else if (e.getAction() == KeyEvent.ACTION_UP) {
                    handler.removeCallbacks(longBack);
                    if (backHeld) bar.hover(null);
                    if (backDown && !e.isCanceled()) {
                        if (backHeld) address();
                        else goBackOrLeave();
                    }
                    backDown = backHeld = false;
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (press) menu();
                return true;
            case KeyEvent.KEYCODE_SEARCH:
                if (press) address();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                if (press) {
                    if (fullscreen) tab.page("media('toggle')", r -> { });
                    else cursorMode();
                }
                return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                if (e.getAction() == KeyEvent.ACTION_DOWN) {
                    boolean fwd = key == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD;
                    if (fullscreen) tab.page("media(" + (fwd ? 10 : -10) + ")", r -> { });
                    else if (press && fwd) forward();
                    else if (press) back();
                }
                return true;
            case KeyEvent.KEYCODE_CHANNEL_UP:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_PAGE_DOWN:
                if (e.getAction() == KeyEvent.ACTION_DOWN) {
                    boolean up = key == KeyEvent.KEYCODE_CHANNEL_UP || key == KeyEvent.KEYCODE_PAGE_UP;
                    scrollPage(remote.x, remote.y, 0, stage.getHeight() * (up ? -0.8f : 0.8f));
                }
                return true;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                // Enter from a real keyboard while typing in the page belongs to the page.
                if (!bar.hasFocus() && ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).isAcceptingText()) {
                    if (press) pressed();
                    return super.dispatchKeyEvent(e);
                }
                // fall through
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
                if (keyboardUp || bar.hasFocus()) return super.dispatchKeyEvent(e);
                pressOk(e);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (keyboardUp) return super.dispatchKeyEvent(e);
                if (bar.hasFocus()) {
                    if (key == KeyEvent.KEYCODE_DPAD_DOWN) {
                        if (press) focusPage();
                        return true;
                    }
                    return key == KeyEvent.KEYCODE_DPAD_UP || super.dispatchKeyEvent(e);
                }
                if (store.cursorMode) remote.key(e);
                else if (e.getAction() == KeyEvent.ACTION_DOWN) moveHighlight(key);
                return true;
        }
        return super.dispatchKeyEvent(e);
    }

    /** Cursor off: jump to the nearest link or button in that direction. */
    private void moveHighlight(int key) {
        if (tab.atStart) {
            if (!start.move(key)) focusBar();
            else if (key == KeyEvent.KEYCODE_DPAD_DOWN && start.getScrollY() > 0) setBar(false);
            return;
        }
        // One question at a time, so holding a key never builds up a queue on slow pages.
        long now = SystemClock.uptimeMillis();
        if (movePending && now - moveSentAt < 600 || now - moveSentAt < 90) return;
        moveSentAt = now;
        movePending = true;
        boolean up = key == KeyEvent.KEYCODE_DPAD_UP, down = key == KeyEvent.KEYCODE_DPAD_DOWN;
        String dir = up ? "up" : down ? "down" : key == KeyEvent.KEYCODE_DPAD_LEFT ? "left" : "right";
        Tab asked = tab;
        tab.page("move('" + dir + "','" + highlight() + "')", r -> {
            movePending = false;
            if (asked != tab) return;
            if (r == null) {
                Ui.toast(this, "Highlight mode can't run on this page, so the cursor is on");
                store.cursorMode = true;
                showCursorMode();
            } else if (up && r.equals("top")) {
                focusBar();
            } else if (up || down) {
                setBar(up);
            }
        });
    }

    // OK is passed on as a finger: down when pressed, up when released. Holding it is therefore a
    // real long press, and moving the cursor while holding is a real drag.
    private long downTime;
    private float touchX, touchY;
    private boolean touching, wantRelease;
    private View pressedButton;

    private void pressOk(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_UP) {
            if (pressedButton != null) {
                View b = pressedButton;
                pressedButton = null;
                b.performClick();
            } else if (touching) {
                tab.fill(touched() + ",1", () -> {
                    if (touching) touch(MotionEvent.ACTION_UP);
                    touching = false;
                });
            } else {
                wantRelease = true;
            }
            return;
        }
        // For players whose own buttons don't show on a TV: holding OK makes the video large.
        if (e.getRepeatCount() == 1 && touching) tab.fill(touched(), () -> { });
        if (e.getRepeatCount() > 0) return;
        wantRelease = false;
        if (store.cursorMode) {
            remote.wake();
            pressedButton = barVisible ? bar.childAt(remote.x, remote.y) : null;
            if (full() && pressedButton == null) pressedButton = extras.pillAt(remote.x, remote.y);
            if (pressedButton == null && !(barVisible && remote.y < barHeight)) {
                startTouch(remote.x, remote.y - stage.getTranslationY());
            }
        } else if (tab.atStart) {
            float[] p = start.litPoint();
            if (p != null) startTouch(p[0], p[1]);
        } else {
            Tab asked = tab;
            tab.page("point()", r -> {
                int comma = r == null ? -1 : r.indexOf(',');
                if (asked != tab || comma < 0) return;
                View v = tab.view();
                startTouch(Float.parseFloat(r.substring(0, comma)) * v.getWidth(),
                        Float.parseFloat(r.substring(comma + 1)) * v.getHeight());
                if (wantRelease) {
                    touch(MotionEvent.ACTION_UP);
                    touching = false;
                }
            });
        }
    }

    private String touched() { return touchX / stage.getWidth() + "," + touchY / stage.getHeight(); }

    private void startTouch(float x, float y) {
        touchX = Math.max(1, Math.min(x, stage.getWidth() - 1));
        touchY = Math.max(1, Math.min(y, stage.getHeight() - 1));
        downTime = SystemClock.uptimeMillis();
        touching = true;
        touch(MotionEvent.ACTION_DOWN);
    }

    private void touch(int action) {
        if (action == MotionEvent.ACTION_DOWN) pressed();
        // Pages are told what kind of pointer it was, and the short way to make this leaves that empty.
        MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
        p.toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
        c.x = touchX;
        c.y = touchY;
        c.pressure = c.size = 1;
        MotionEvent m = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, 1, new MotionEvent.PointerProperties[]{p},
                new MotionEvent.PointerCoords[]{c}, 0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        pageView().dispatchTouchEvent(m);
        m.recycle();
    }

    @Override
    public void cursorMoved(float x, float y) {
        View button = barVisible ? bar.childAt(x, y) : null;
        bar.hover(button);
        if (tab != null && tab.atStart) start.hover(x, button != null ? -1 : y - stage.getTranslationY());
        if (touching) {
            touchX = Math.max(1, Math.min(x, stage.getWidth() - 1));
            touchY = Math.max(1, Math.min(y - stage.getTranslationY(), stage.getHeight() - 1));
            touch(MotionEvent.ACTION_MOVE);
        }
    }

    @Override
    public void scrollPage(float x, float y, float dx, float dy) {
        if (tab.atStart) {
            // A short start page has nothing to scroll, so the bar stays.
            if (dy != 0 && (dy < 0 || start.canScrollVertically(1))) setBar(dy < 0);
            start.scrollBy(0, Math.round(dy));
            return;
        }
        if (dy != 0) setBar(dy < 0);
        float px = Math.max(2, Math.min(x, stage.getWidth() - 2));
        float py = Math.max(2, Math.min(y - stage.getTranslationY(), stage.getHeight() - 2));
        tab.scroll(px, py, dx, dy);
    }

    @Override
    public void pushedTop() {
        if (fullscreen) return;
        setBar(true);
        if (tab.atStart) {
            if (!start.canScrollVertically(-1)) focusBar();
            return;
        }
        if (tab.canScrollUp()) return;
        // The page itself is at the top, but a list inside it may not be.
        Tab asked = tab;
        tab.page("canUp(" + remote.x / stage.getWidth() + ",0.02)", r -> {
            if (asked == tab && (r == null || r.equals("no"))) focusBar();
        });
    }

    @Override
    public void pushedBottom() {
        if (!tab.atStart || start.canScrollVertically(1)) setBar(false);
    }

    private void focusBar() {
        if (fullscreen) return;
        remote.stop();
        remote.hide();
        setBar(true);
        bar.hover(null);
        View v = store.cursorMode ? bar.childAt(remote.x, 1) : null;
        (v != null ? v : bar.address).requestFocus();
    }

    protected void focusPage() {
        pageView().requestFocus();
        remote.wake();
    }

    /** With a bar that never leaves, the page gets the room under it instead of reaching past the bottom. */
    private void fitStage() {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) stage.getLayoutParams();
        lp.bottomMargin = store.keepBar && !fullscreen ? barHeight : 0;
        stage.setLayoutParams(lp);
    }

    private void setBar(boolean show) {
        show = !fullscreen && (show || store.keepBar);
        if (show == barVisible) return;
        barVisible = show;
        if (!show) {
            bar.hover(null);
            if (bar.hasFocus()) focusPage();
        }
        slide(140);
    }

    private void goBackOrLeave() {
        if (keyboardUp) {
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(root.getWindowToken(), 0);
        } else if (fullscreen) {
            tab.exitFullscreen();
        } else if (bar.hasFocus()) {
            focusPage();
        } else if (reading != null && reading == tab) {
            reader(false);
        } else if (tab.atStart && !tab.url.isEmpty()) {
            leaveStart();
            tab.cameFromStart = false; // or Back would go to and fro between the two
        } else if (!tab.atStart && tab.canGoBack()) {
            tab.goBack();
        } else if (!tab.atStart && tab.cameFromStart) {
            // Starts afresh, so the next Back leaves the app instead of returning to this page.
            Tab old = tab;
            openTab(Urls.START, null, true);
            closeTab(old);
        } else if (tab.opener != null) {
            closeTab(tab);
        } else if (Kind.TOUCH) {
            moveTaskToBack(true);
        } else if (SystemClock.uptimeMillis() - lastExitPress < EXIT_WINDOW_MS) {
            finish();
        } else {
            lastExitPress = SystemClock.uptimeMillis();
            Ui.toast(this, "Press back again to exit");
        }
    }

    // ---- top bar buttons ----

    @Override
    public void dark() {
        store.setDarkPages(!store.darkPages());
        for (Tab t : tabs) t.darken();
        bar.dark.setSelected(store.darkPages());
        Ui.toast(this, "Dark pages: " + onOff(store.darkPages()));
    }

    @Override public void home() { load(store.home); }

    @Override
    public void back() {
        if (tab.canGoBack() || tab.atStart && !tab.url.isEmpty() || !tab.atStart && tab.cameFromStart) goBackOrLeave();
    }

    @Override public void forward() { if (!tab.atStart && tab.canGoForward()) tab.goForward(); }

    @Override
    public void reload() {
        if (tab.atStart) {
            start.refresh();
        } else if (tab.progress < 100) {
            tab.stop();
            onProgress(tab, 100);
        } else {
            tab.reload();
        }
    }

    @Override
    public void star() {
        if (tab.atStart) {
            addTile();
            return;
        }
        Store.Link b = store.bookmark(tab.url);
        if (b != null) {
            if (full()) {
                extras.removeBookmark(b);
                return;
            }
            forget(b);
            Ui.toast(this, "Bookmark removed");
        } else {
            store.bookmarks.add(new Store.Link(tab.title, tab.url));
            Ui.toast(this, "Bookmarked: " + tab.title);
        }
        bookmarksChanged();
    }

    @Override
    public void cursorMode() {
        store.cursorMode = !store.cursorMode;
        store.saveSettings();
        showCursorMode();
        focusPage();
        if (tab.atStart) start.showHighlight(!store.cursorMode);
        else tab.page(store.cursorMode ? "clear()" : "start('" + highlight() + "')", r -> { });
        Ui.toast(this, store.cursorMode ? "Cursor on" : "Cursor off: the D-pad jumps between links");
    }

    private void showCursorMode() {
        if (Kind.TOUCH) {
            remote.hide();
            return;
        }
        bar.cursor.setSelected(store.cursorMode);
        remote.stop();
        if (store.cursorMode) remote.wake();
        else {
            remote.hide();
            bar.hover(null);
        }
    }

    /** The address box, with matching bookmarks and history underneath. */
    @Override
    public void address() {
        remote.stop();
        Panel p = new Panel(this, "Go to");
        String here = tab.atStart ? "" : tab.url;
        boolean canListen = listener().resolveActivity(getPackageManager()) != null;
        p.input("Search or enter address", here, true, t -> load(Urls.fromInput(t, store.search)));
        p.rows(rows -> {
            rows.add(new Panel.Row("Go", p::submitText).stay());
            if (!Kind.TOUCH && (p.text().isEmpty() || p.text().equals(here))) rows.add(new Panel.Row("\uD83D\uDCF1 Type from your phone\u2026", this::phone));
            if (full() && canPaste()) rows.add(new Panel.Row("Paste and go", this::paste));
            if (canListen) rows.add(new Panel.Row("\uD83C\uDFA4 Say it\u2026", this::speak));
            String typed = p.text().toLowerCase(Locale.ROOT);
            boolean all = typed.isEmpty() || typed.equals(here.toLowerCase(Locale.ROOT));
            List<String> seen = new ArrayList<>();
            suggest(rows, store.bookmarks, all ? "" : typed, seen);
            suggest(rows, store.history(), all ? "" : typed, seen);
        });
        p.onTyping(t -> p.refresh());
        p.show();
    }

    /** What is on the clipboard is only read once someone asks for it: Android tells people about every look. */
    private boolean canPaste() {
        ClipboardManager c = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        return c.hasPrimaryClip() && c.getPrimaryClipDescription() != null && c.getPrimaryClipDescription().hasMimeType("text/*");
    }

    private void paste() {
        ClipData c = ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).getPrimaryClip();
        CharSequence text = c == null || c.getItemCount() == 0 ? null : c.getItemAt(0).coerceToText(this);
        String url = text == null ? null : Urls.fromInput(text.toString().trim(), store.search);
        if (url != null) load(url);
    }

    /** Only offered where some app listens, which the TV's own microphone button may keep to itself. */
    private void speak() { startActivityForResult(listener(), SPOKEN); }

    private static Intent listener() {
        return new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH);
    }

    // ---- find on the page ----

    void find() {
        new Panel(this, "Find on this page").input("Words to find", "", false, this::find).show();
    }

    private void find(String words) {
        Tab t = tab;
        Panel p = new Panel(this, words).low();
        Tab.Reply found = n -> {
            p.message(n.isEmpty() ? "Not on this page" : n);
            if (p.isShowing()) p.refresh();
        };
        p.message("\u2026").rows(rows -> {
            rows.add(new Panel.Row("Next", () -> t.find(words, 1, found)).stay());
            rows.add(new Panel.Row("Previous", () -> t.find(words, -1, found)).stay());
            rows.add(new Panel.Row("Done", null));
        });
        p.setOnDismissListener(d -> t.find(null, 0, null));
        p.show();
        t.find(words, 0, found);
    }

    private Panel.Row iconed(Panel.Row r, String url) { return full() ? r.site(pictures, url) : r; }

    private void suggest(List<Panel.Row> rows, List<Store.Link> from, String typed, List<String> seen) {
        for (Store.Link l : from) {
            if (rows.size() > 12) return;
            if (seen.contains(l.url)) continue;
            if (l.url.toLowerCase(Locale.ROOT).contains(typed) || l.title.toLowerCase(Locale.ROOT).contains(typed)) {
                seen.add(l.url);
                rows.add(iconed(new Panel.Row(l.title, () -> load(l.url)).subtitle(l.url), l.url));
            }
        }
    }

    @Override
    public void tabs() {
        if (full()) {
            extras.tabs();
            return;
        }
        Panel[] p = new Panel[1];
        p[0] = new Panel(this, "Tabs").select(tabs.indexOf(tab)).rows(rows -> {
            for (Tab t : tabs) {
                String name = t.atStart ? "Start page" : t.title.isEmpty() ? t.url.isEmpty() ? "New tab" : t.url : t.title;
                rows.add(new Panel.Row((t.isPrivate ? "[Private] " : "") + name, () -> {
                    switchTo(t);
                    focusPage();
                }).subtitle(t.atStart ? null : t.url).value(t == tab ? "\u25CF" : null).picture(picture(t)).extra("\u2715", () -> closeTab(t)));
            }
            rows.add(new Panel.Row("+ New tab", () -> openTab(store.home, null, true)));
            if (!closed.isEmpty()) rows.add(new Panel.Row("Reopen closed tab", () -> openTab(closed.remove(closed.size() - 1).url, null, true))
                    .subtitle(closed.get(closed.size() - 1).title));
            rows.add(new Panel.Row("Keep tabs for next time", () -> store.keepTabs(!store.keepTabs())).value(onOff(store.keepTabs())).stay());
            addTabChoices(rows);
        });
        p[0].show();
    }

    @Override
    public void menu() {
        remote.stop();
        Panel menu = new Panel(this, "Menu");
        if (Kind.TOUCH && bar.small()) menu.top(bar.rest(menu));
        menu.rows(rows -> {
            if (full()) extras.addUndo(rows);
            if (updateReady()) rows.add(new Panel.Row("\u2B06 Update to " + store.updateVersion, this::offerUpdate));
            rows.add(new Panel.Row("Bookmarks", this::bookmarks));
            rows.add(new Panel.Row("History", this::history));
            rows.add(new Panel.Row("Downloads", downloads::show));
            rows.add(new Panel.Row("New tab", () -> openTab(store.home, null, true)));
            if (Kind.TOUCH && !tab.atStart) rows.add(new Panel.Row("Share this page\u2026", () -> share(tab.title, tab.url)));
            if (!tab.atStart) rows.add(new Panel.Row("Find on this page\u2026", this::find));
            if (full() && !tab.atStart) addPageRows(rows);
            addEditionMenu(rows);
            if (full()) extras.devices.addMenuRows(rows);
            rows.add(new Panel.Row("Private browsing", this::togglePrivate).value(onOff(privateMode)));
            if (!Kind.TOUCH) rows.add(new Panel.Row("Phone and Send to TV\u2026", this::phone).value(onOff(store.phone)));
            String site = tab.atStart ? "" : Store.siteOf(tab.url);
            if (!site.isEmpty()) rows.add(new Panel.Row("Settings for this site\u2026", () -> siteSettings(site))
                    .subtitle(site).value(store.sites.containsKey(site) ? "\u25CF" : null));
            rows.add(new Panel.Row("Theme\u2026", this::theme)
                    .value((store.light ? "Light" : "Dark") + ", " + Theme.nameOf(store.accent)));
            rows.add(new Panel.Row("Search engine\u2026", this::searchEngine).value(SearchEngines.nameOf(store.search)));
            rows.add(new Panel.Row("User agent\u2026", this::userAgent).value(UserAgents.nameOf(store.agent)));
            rows.add(new Panel.Row("Request desktop site", () -> {
                store.desktop = !store.desktop;
                applyToTabs();
            }).value(onOff(store.desktop)).stay());
            rows.add(new Panel.Row("Zoom", null).value(Math.round(store.zoom * 100) + "%").adjust(d -> {
                store.zoom = Math.max(0.5f, Math.min(3f, Math.round(store.zoom * 10 + d) / 10f));
                store.saveSettings();
                if (!tab.atStart) tab.page("zoom(" + store.look(tab.url).zoom + ")", r -> { });
            }));
            if (!Kind.TOUCH) {
            rows.add(new Panel.Row("Cursor speed", null).value("" + (int) store.cursorSpeed).adjust(d -> {
                store.cursorSpeed += d;
                store.saveSettings();
            }));
            rows.add(new Panel.Row("Scroll speed", null).value("" + (int) store.scrollSpeed).adjust(d -> {
                store.scrollSpeed += d * 5;
                store.saveSettings();
            }));
            if (full()) {
                extras.addPointer(rows);
                rows.add(new Panel.Row("Remote buttons\u2026", extras::remoteButtons));
            }
            rows.add(new Panel.Row("Hide idle cursor", () -> {
                store.cursorAutoHide = !store.cursorAutoHide;
                store.saveSettings();
                remote.wake();
            }).value(onOff(store.cursorAutoHide)).stay());
            }
            if (Kind.TOUCH) {
                rows.add(new Panel.Row("Address bar at the bottom", () -> {
                    store.barBelow(!store.barBelow());
                    placeBar();
                }).value(onOff(store.barBelow())).stay());
                rows.add(new Panel.Row("Pull down to reload", () -> store.pullReloads(!store.pullReloads())).value(onOff(store.pullReloads())).stay());
            }
            if (full()) extras.addMenuSize(rows, menu);
            rows.add(new Panel.Row("Toolbar buttons\u2026", this::barButtons));
            rows.add(new Panel.Row("Always show the address bar", () -> {
                store.keepBar = !store.keepBar;
                store.saveSettings();
                fitStage();
                setBar(true);
            }).value(onOff(store.keepBar)).stay());
            rows.add(new Panel.Row("JavaScript", () -> {
                store.javascript = !store.javascript;
                applyToTabs();
            }).value(onOff(store.javascript)).stay());
            rows.add(new Panel.Row("Low-memory mode", () -> {
                store.setLowMemory(!store.lowMemory);
                freeTabs(liveTabs());
                lowMemoryChanged();
            }).subtitle("Keeps one page loaded at a time").value(onOff(store.lowMemory)).stay());
            rows.add(new Panel.Row("Clear browsing data\u2026", this::clearData));
            rows.add(new Panel.Row("Homepage\u2026", this::homepage).subtitle(store.home.equals(Urls.START) ? "Start page" : store.home));
            if (full()) {
                rows.add(new Panel.Row("Open at startup\u2026", extras::editStartPages));
                rows.add(new Panel.Row("Start page\u2026", extras::startPageMenu));
            }
            rows.add(new Panel.Row("Download location\u2026", downloads::chooseFolder));
            rows.add(new Panel.Row("Backup and restore\u2026", this::backup));
            rows.add(new Panel.Row("Updates\u2026", this::updates).value(onOff(store.updates)));
            if (full()) {
                if (getResources().getConfiguration().keyboard == android.content.res.Configuration.KEYBOARD_QWERTY) {
                    rows.add(new Panel.Row("Keyboard shortcuts", extras::showShortcuts));
                }
                rows.add(new Panel.Row("Welcome tour", () -> extras.tour(0)));
            }
            rows.add(new Panel.Row("Created by burnSYMBOL.com", () -> load("https://burnsymbol.com"))
                    .subtitle("Version " + version()));
        }).show();
    }

    private void barButtons() {
        Panel[] p = new Panel[1];
        p[0] = new Panel(this, "Toolbar buttons").message(Kind.TOUCH ? "Tap to show or hide. \u2212 and + move it."
                : "OK shows or hides. Left and Right move it.").rows(rows -> {
            for (int i = 0; i < store.bar.length(); i++) {
                int n = i;
                char c = store.bar.charAt(i);
                View v = bar.findViewById(Character.toLowerCase(c));
                if (v == null || Kind.TOUCH && v == bar.cursor) continue;
                rows.add(new Panel.Row(v == bar.address ? "Address" : "" + v.getContentDescription(), () -> barOrder(store.bar.substring(0, n) + (char) (c ^ 32) + store.bar.substring(n + 1)))
                        .value(onOff(!bar.hidden(v))).adjust(d -> {
                            int to = n + d;
                            if (Kind.TOUCH && to > 0 && to < store.bar.length() && store.bar.charAt(to) == 'i') to += d; // no cursor there
                            if (to < 0 || to >= store.bar.length()) return;
                            StringBuilder s = new StringBuilder(store.bar).deleteCharAt(n).insert(to, c);
                            barOrder(s.toString());
                            p[0].select(to);
                        }));
            }
            rows.add(new Panel.Row("As it was at first", () -> barOrder(TopBar.ORDER)).stay());
        });
        p[0].show();
    }

    private void barOrder(String to) {
        store.bar = to;
        store.saveSettings();
        bar.arrange(to);
    }

    // ---- theme ----

    /** The colour of the outline around links, for page.js. */
    protected String highlight() { return Theme.code(Theme.outline(store.accent)); }

    void theme() {
        Panel[] p = new Panel[1];
        p[0] = new Panel(this, "Theme").rows(rows -> {
            rows.add(new Panel.Row("Address bar and menus", () -> {
                if (!flipTheme()) {
                    takeOffTheme();
                    store.light = !store.light;
                }
                themeChanged(p[0]);
            }).value(Ui.light ? "Light" : "Dark").stay());
            addThemes(rows);
            boolean own = true;
            for (int i = 0; i < Theme.ACCENTS.length; i++) {
                int c = Theme.ACCENTS[i];
                boolean on = c == store.accent;
                own &= !on;
                Panel.Row r = new Panel.Row(Theme.NAMES[i], () -> accent(c, p[0])).stay();
                rows.add(on && Ui.skin == null ? r.value("\u2713") : r.swatch(c));
            }
            rows.add(new Panel.Row("Mix your own\u2026", this::mixColor).value(own && Ui.skin == null ? "\u2713" : null));
            rows.add(new Panel.Row("Type a color code\u2026", this::typeColor).subtitle(Theme.code(store.accent)));
        });
        p[0].show();
    }

    private void accent(int color, Panel p) {
        takeOffTheme();
        store.accent = color;
        themeChanged(p);
    }

    /** Hue, strength and brightness, each changed with Left and Right while the screen follows. */
    private void mixColor() {
        float[] hsv = new float[3];
        android.graphics.Color.colorToHSV(store.accent, hsv);
        Panel[] p = new Panel[1];
        Runnable show = () -> accent(android.graphics.Color.HSVToColor(hsv), p[0]);
        p[0] = new Panel(this, "Mix your own").message(Kind.TOUCH ? null : "Left and Right change the color.").rows(rows -> {
            rows.add(new Panel.Row("Color", null).value(Math.round(hsv[0]) + "\u00B0").adjust(d -> {
                hsv[0] = (hsv[0] + 6 * d + 360) % 360;
                if (hsv[1] < 0.05f) hsv[1] = 0.7f; // white has no hue to see
                show.run();
            }));
            rows.add(new Panel.Row("Strength", null).value(Math.round(hsv[1] * 100) + "%").adjust(d -> {
                hsv[1] = Math.max(0, Math.min(1, hsv[1] + d * 0.05f));
                show.run();
            }));
            rows.add(new Panel.Row("Brightness", null).value(Math.round(hsv[2] * 100) + "%").adjust(d -> {
                hsv[2] = Math.max(0.2f, Math.min(1, hsv[2] + d * 0.05f));
                show.run();
            }));
            rows.add(new Panel.Row("Done", null).value(Theme.code(store.accent)));
        });
        p[0].show();
    }

    private void typeColor() {
        new Panel(this, "Color code").message("Six letters and numbers, such as #FF8800.")
                .input("#FF8800", Theme.code(store.accent), true, t -> {
                    Integer c = Theme.parse(t);
                    if (c == null) Ui.toast(this, "That is not a color code");
                    else accent(c, null);
                }).show();
    }

    protected void themeChanged(Panel p) {
        store.saveSettings();
        Ui.theme(store.light, store.accent);
        bar.paint();
        store.bar = bar.arrange(store.bar);
        progress.setBackgroundColor(Ui.accentText);
        refreshStart();
        if (p != null) p.repaint();
        if (phone != null) {
            stopPhone();
            startPhone();
        }
    }

    protected static String onOff(boolean b) { return b ? "ON" : "OFF"; }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return "0";
        }
    }

    /** Pages that are open stay as they are until they load again. */
    void settingsSynced(JSONObject settings) {
        themeChanged(null);
        showCursorMode();
        fitStage();
        for (Tab t : tabs) t.applySettings(store);
        settingsArrived(settings);
        bar.dark.setSelected(store.darkPages());
        if (tab != null && tab.atStart) showStart(true);
    }

    boolean isBusy() { return fullscreen || keyboardUp || Panel.showing() != null; }

    private void applyToTabs() {
        store.saveSettings();
        for (Tab t : tabs) t.applySettings(store);
        if (!tab.url.isEmpty()) tab.reload();
    }

    private void togglePrivate() {
        privateMode = !privateMode;
        if (privateMode) {
            openTab(store.home, null, true);
            Ui.toast(this, "Private browsing on: new tabs leave nothing behind");
            return;
        }
        boolean normalLeft = false;
        for (Tab t : tabs) normalLeft |= !t.isPrivate;
        if (!normalLeft) openTab(store.home, null, false);
        for (Tab t : new ArrayList<>(tabs)) if (t.isPrivate) closeTab(t);
        onPrivateModeEnded();
        Ui.toast(this, "Private browsing off");
    }

    // ---- settings for one site ----

    private void siteSettings(String site) {
        Panel[] p = new Panel[1];
        p[0] = new Panel(this, site).message("These count for this site only. Everything else keeps your normal settings.").rows(rows -> {
            Store.Look now = store.look("https://" + site);
            Store.Site own = store.sites.containsKey(site) ? store.sites.get(site) : new Store.Site();
            rows.add(new Panel.Row("Zoom", null).subtitle(own.zoom == null ? "Normal" : "Only here")
                    .value(Math.round(now.zoom * 100) + "%").adjust(d -> {
                float z = Math.max(0.5f, Math.min(3f, Math.round(now.zoom * 10 + d) / 10f));
                store.setSite(site, own.agent, own.desktop, own.javascript, z);
                if (Store.siteOf(tab.url).equals(site)) tab.page("zoom(" + z + ")", r -> { });
            }));
            rows.add(new Panel.Row("User agent\u2026", () -> siteAgent(site)).subtitle(own.agent == null ? "Normal" : "Only here")
                    .value(UserAgents.nameOf(now.agent)));
            rows.add(new Panel.Row("Request desktop site", () -> {
                store.setSite(site, own.agent, !now.desktop, own.javascript, own.zoom);
                applyToTabs();
            }).subtitle(own.desktop == null ? "Normal" : "Only here").value(onOff(now.desktop)).stay());
            rows.add(new Panel.Row("JavaScript", () -> {
                store.setSite(site, own.agent, own.desktop, !now.javascript, own.zoom);
                applyToTabs();
            }).subtitle(own.javascript == null ? "Normal" : "Only here").value(onOff(now.javascript)).stay());
            if (full()) addSiteRows(rows, site);
            if (!own.isEmpty()) rows.add(new Panel.Row("Back to normal settings", () -> {
                store.sites.remove(site);
                applyToTabs();
            }));
            rows.add(new Panel.Row("Close", null));
        });
        p[0].show();
    }

    private void siteAgent(String site) {
        new Panel(this, "User agent for " + site).rows(rows -> {
            Store.Site own = store.sites.containsKey(site) ? store.sites.get(site) : new Store.Site();
            rows.add(new Panel.Row("Same as other sites", () -> setSiteAgent(site, own, null))
                    .subtitle(UserAgents.nameOf(store.agent)).value(own.agent == null ? "\u25CF" : null));
            for (String[] c : UserAgents.CHOICES) {
                if (!c[0].equals(store.agent)) rows.add(new Panel.Row(c[1], () -> setSiteAgent(site, own, c[0])).subtitle(c[2])
                        .value(c[0].equals(own.agent) ? "\u25CF" : null));
            }
        }).show();
    }

    private void setSiteAgent(String site, Store.Site own, String agent) {
        store.setSite(site, agent, own.desktop, own.javascript, own.zoom);
        applyToTabs();
        Ui.toast(this, site + ": " + UserAgents.nameOf(store.look("https://" + site).agent));
    }

    // ---- clearing ----

    /** Removes what the engine keeps about sites. */
    protected abstract void clearEngine(boolean cookies, boolean cache, Runnable done);
    protected void lowMemoryChanged() { }

    private void clearData() {
        boolean[] on = {true, true, true, false, false};
        String[][] what = {{"History", "The list of pages you visited"},
                {"Cookies and site data", "Signs you out of websites"},
                {"Cached files", "Pictures and scripts kept to load pages faster"},
                {"List of downloads", "The files themselves stay"},
                {"Settings for single sites", null}};
        new Panel(this, "Clear browsing data").message("Bookmarks and your other settings always stay.").rows(rows -> {
            for (int i = 0; i < on.length; i++) {
                int n = i;
                rows.add(new Panel.Row(what[n][0], () -> on[n] = !on[n]).subtitle(what[n][1]).value(onOff(on[n])).stay());
            }
            rows.add(new Panel.Row("Clear now", () -> clear(on)).subtitle("This can't be undone"));
            rows.add(new Panel.Row("Cancel", null));
        }).show();
    }

    private void clear(boolean[] on) {
        if (on[0]) {
            store.history().clear();
            store.saveHistory();
            closed.clear();
            if (full()) pictures.forgetIcons(store.bookmarks);
        }
        if (on[3]) {
            for (int i = store.downloads.size() - 1; i >= 0; i--) {
                if (!store.downloads.get(i).status.equals("downloading")) store.downloads.remove(i);
            }
            store.saveDownloads();
        }
        if (on[4]) {
            store.sites.clear();
            store.saveSettings();
            for (Tab t : tabs) t.applySettings(store);
        }
        if (!on[1] && !on[2]) {
            Ui.toast(this, "Cleared");
            return;
        }
        // Pages that are still open would write their data straight back.
        if (on[1]) freeTabs(1);
        clearEngine(on[1], on[2], () -> {
            if (isFinishing()) return;
            if (!tab.atStart && !tab.url.isEmpty()) tab.reload();
            Ui.toast(this, "Cleared");
        });
    }

    // ---- phone ----

    private void startPhone() {
        if (!store.phone || phone != null) return;
        if (store.phoneCode == null) {
            store.phoneCode = Phone.newCode();
            store.saveSettings();
        }
        int color = Theme.readable(Ui.accent, 0xFF1F1147, 4.5);
        String page = (full() ? Http.asset(this, "phone/index.html").replace("<!--pad-->", Http.asset(this, "phone/pad.html")) : Http.asset(this, "phone/index.html")).replace("#6fcf87", Theme.code(color))
                .replace("#08210f", Theme.code(Theme.inkOn(color)));
        phone = new Phone(page, store.phoneCode, new FromPhone(), full() ? extras : null);
        if (!phone.start()) phone = null;
        else if (full()) Http.IO.execute(extras.show::tidy);
    }

    private void stopPhone() {
        if (phone != null) phone.stop();
        phone = null;
    }

    private void phone() {
        if (!store.phone) {
            store.phone = true;
            store.saveSettings();
        }
        startPhone();
        String address = Phone.address();
        if (phone == null || address == null) {
            Panel.ask(this, "Type from your phone", address == null
                    ? "Connect this device to the same Wi-Fi as your phone and try again."
                    : "Another app is in the way. Restart the device and try again.", "Try again", this::phone);
            return;
        }
        String full = address + "/" + store.phoneCode;
        new Panel(this, "Type from your phone").picture(Phone.picture(full, Ui.dp(this, 170)))
                .message("Point your phone's camera at this, or open " + address.substring(7) + " and type " + store.phoneCode
                        + ".\n\nThen type or send links from your phone, on the same Wi-Fi.").rows(rows -> {
            rows.add(new Panel.Row("Done", null));
            rows.add(new Panel.Row("Make a new code", () -> {
                store.phoneCode = Phone.newCode();
                store.saveSettings();
                if (phone != null) phone.code = store.phoneCode;
                phone();
            }).subtitle("Phones that used the old one can't connect any more"));
            rows.add(new Panel.Row("Turn off", () -> {
                stopPhone();
                store.phone = false;
                store.saveSettings();
                Ui.toast(this, "Phones can't connect any more");
            }));
        }).show();
    }

    private final class FromPhone implements Phone.Screen {
        @Override
        public void open(String text, Tab.Reply answer) {
            String url = Urls.fromInput(text, store.search);
            if (url == null || !url.toLowerCase(Locale.ROOT).startsWith("http")) {
                answer.on("That can't be opened on the TV");
                return;
            }
            if (Panel.showing() != null) Panel.showing().cancel();
            if (tab.atStart || tab.url.isEmpty()) load(url);
            else openTab(url, null, true);
            focusPage();
            answer.on("Opened on your TV");
        }

        @Override
        public void type(String text, Tab.Reply answer) {
            Panel p = Panel.withInput();
            if (p != null) {
                p.setText(text);
                answer.on("Typed into: " + p.title());
                return;
            }
            String none = "First select a text box on your TV";
            if (Panel.showing() != null || tab.atStart) {
                answer.on(none);
                return;
            }
            // Percent-encoded, so nothing in the text can be taken for a script. Uri.encode leaves ' alone.
            tab.page("type('" + Uri.encode(text).replace("'", "%27") + "')", r -> answer.on("ok".equals(r) ? "Typed on your TV"
                    : "frame".equals(r) ? "That text box can't be reached" : none));
        }

        @Override
        public void enter(Tab.Reply answer) {
            Panel p = Panel.withInput();
            if (p != null) p.submitText();
            else if (Panel.showing() != null || tab.atStart) {
                answer.on("First select a text box on your TV");
                return;
            } else {
                for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
                    pageView().dispatchKeyEvent(new KeyEvent(action, KeyEvent.KEYCODE_ENTER));
                }
            }
            answer.on("Pressed Enter");
        }

        /** Nothing is added before someone at the TV says so. */
        @Override
        public void bookmarks(List<Store.Link> found, Tab.Reply answer) {
            if (Panel.showing() != null) Panel.showing().cancel();
            answer.on(offerImport(found) ? "Now choose Import on your TV" : "No new bookmarks in that");
        }
    }

    // ---- updates ----

    /** How the names of this edition's files on GitHub begin. */
    protected abstract String updateFile();

    private boolean updateReady() { return Updates.newer(store.updateVersion, version()); }

    private void lookForUpdate() {
        long since = System.currentTimeMillis() - store.updateChecked;
        if (!store.updates) return;
        if (since >= 0 && since < Updates.EVERY_MS) announceUpdate();
        else Updates.check(store, updateFile(), version(), ok -> runOnUiThread(this::announceUpdate));
    }

    /** Once for each version, and never over a video or while typing. The menu keeps showing it. */
    private void announceUpdate() {
        if (isFinishing() || !updateReady() || store.updateVersion.equals(store.updateShown)) return;
        if (fullscreen || keyboardUp || !hasWindowFocus() || Panel.showing() != null) return;
        store.updateShown(store.updateVersion);
        offerUpdate();
    }

    private void offerUpdate() {
        new Panel(this, "Version " + store.updateVersion + " is out")
                .message("You have " + version() + ". Bookmarks and settings stay when you update.").rows(rows -> {
            if (store.updateFile != null) rows.add(new Panel.Row("Download", () -> downloads.get(store.updateFile))
                    .subtitle("Then choose Install"));
            rows.add(new Panel.Row("What's new", () -> openTab(Updates.PAGE, null, true)));
            rows.add(new Panel.Row("Later", null).subtitle("It stays at the top of the menu"));
        }).show();
    }

    private void updates() {
        new Panel(this, "Updates").message("You have version " + version()
                + ". Checks GitHub once a day. Nothing about you is sent.").rows(rows -> {
            rows.add(new Panel.Row("Check now", () -> {
                Ui.toast(this, "Checking\u2026");
                Updates.check(store, updateFile(), version(), ok -> runOnUiThread(() -> {
                    if (isFinishing()) return;
                    if (!ok) Ui.toast(this, "Can't reach GitHub right now");
                    else if (updateReady()) offerUpdate();
                    else Ui.toast(this, "You have the newest version");
                }));
            }));
            rows.add(new Panel.Row("Look for updates", () -> {
                store.updates = !store.updates;
                store.saveSettings();
            }).value(onOff(store.updates)).stay());
            rows.add(new Panel.Row("Close", null));
        }).show();
    }

    // ---- bookmarks ----

    void bookmarks() {
        new Panel(this, "Bookmarks").rows(rows -> {
            for (String f : store.folders) {
                rows.add(new Panel.Row("\uD83D\uDCC1 " + f, () -> folder(f)).value("" + store.inFolder(f).size())
                        .extra("Edit", () -> editFolder(f)));
            }
            addBookmarkRows(rows, null);
            rows.add(new Panel.Row("+ New folder\u2026", () -> newFolder(name -> folder(name))));
            rows.add(new Panel.Row("Import and export\u2026", this::exchange).subtitle("To and from other browsers"));
        }).show();
    }

    private void exchange() {
        new Panel(this, "Import and export")
                .message("Reads any browser's bookmark file, or a plain list of addresses.")
                .rows(rows -> {
            rows.add(new Panel.Row("Export bookmarks", () -> downloads.withPermission(this::exportBookmarks))
                    .subtitle(store.bookmarks.size() + " bookmarks, " + store.folders.size() + " folders"));
            for (File f : saved(".*(bookmark|favou?rite|safari).*\\.(html?|json|txt|csv|zip|url)")) {
                rows.add(new Panel.Row("Import " + f.getName(), () -> readBackup(Uri.fromFile(f))).subtitle(f.getParent()));
            }
            if (!Kind.TOUCH) rows.add(new Panel.Row("Send from your phone\u2026", this::phone).subtitle("A file, or a list of addresses"));
            rows.add(new Panel.Row("Import from a file\u2026", () -> pick("*/*", PICK_BACKUP)));
            rows.add(new Panel.Row("Import from an address\u2026", () -> askAddress("https://example.com/bookmarks.html")));
        }).show();
    }

    private void askAddress(String example) {
        new Panel(this, "Address of the file").input(example, "", true, t -> {
            String address = Urls.asAddress(t);
            if (address.startsWith("http")) readBackup(Uri.parse(address));
        }).show();
    }

    private void exportBookmarks() {
        write("bookmarks", ".html", "Bookmarks exported", () -> BookmarkFile.write(store.bookmarks, store.folders));
    }

    private boolean offerImport(List<Store.Link> found) {
        int before = store.bookmarks.size();
        List<Store.Link> fresh = new ArrayList<>();
        for (Store.Link l : found) if (store.bookmark(l.url) == null) fresh.add(l);
        if (fresh.isEmpty()) {
            Ui.toast(this, found.isEmpty() ? "There are no bookmarks in that" : "You already have all of them");
            return false;
        }
        Panel.ask(this, "Import bookmarks?", fresh.size() + " new bookmarks"
                + (fresh.size() < found.size() ? ". You already have the other " + (found.size() - fresh.size()) + "." : "."), "Import", () -> {
            for (Store.Link l : fresh) {
                if (store.bookmark(l.url) != null) continue; // twice in the file
                if (l.folder != null) store.addFolder(l.folder);
                store.bookmarks.add(l);
            }
            bookmarksChanged();
            Ui.toast(this, "Imported " + (store.bookmarks.size() - before) + " bookmarks");
        });
        return true;
    }

    private void folder(String name) {
        new Panel(this, name).rows(rows -> {
            addBookmarkRows(rows, name);
            rows.add(new Panel.Row("All bookmarks", this::bookmarks));
        }).show();
    }

    private void addBookmarkRows(List<Panel.Row> rows, String folder) {
        for (Store.Link b : store.inFolder(folder)) {
            rows.add(iconed(new Panel.Row(b.title, () -> load(b.url)).subtitle(b.url).extra("Edit", () -> edit(b)), b.url));
        }
        if (tab.atStart) return;
        rows.add(new Panel.Row("+ Add this page", () ->
                new Panel(this, "Bookmark name").input("Name", tab.title, false, name -> {
                    Store.Link b = new Store.Link(name, tab.url);
                    b.folder = folder;
                    store.bookmarks.add(b);
                    bookmarksChanged();
                    Ui.toast(this, "Bookmarked: " + name);
                }).show()).subtitle(tab.url));
    }

    private void newFolder(Tab.Reply then) {
        new Panel(this, "New folder").input("Folder name", "", false, name -> {
            store.addFolder(name);
            bookmarksChanged();
            then.on(name);
        }).show();
    }

    private void editFolder(String name) {
        new Panel(this, name).rows(rows -> {
            rows.add(new Panel.Row("Open", () -> folder(name)));
            rows.add(new Panel.Row("Rename", () -> new Panel(this, "Folder name").input("Name", name, false, now -> {
                if (now.equals(name)) return;
                if (store.folders.contains(now)) {
                    Ui.toast(this, "There is already a folder with that name");
                    return;
                }
                store.folders.set(store.folders.indexOf(name), now);
                for (Store.Link b : store.inFolder(name)) b.folder = now;
                bookmarksChanged();
            }).show()));
            rows.add(new Panel.Row("Remove folder", () -> {
                for (Store.Link b : store.inFolder(name)) b.folder = null;
                store.folders.remove(name);
                bookmarksChanged();
                Ui.toast(this, "Folder removed. Its bookmarks were kept.");
            }).subtitle("Its bookmarks move out of it"));
            rows.add(new Panel.Row("Cancel", null));
        }).show();
    }

    private void addTile() {
        new Panel(this, "New tile: address").input("example.com", "", true, address -> {
            String url = Urls.asAddress(address);
            String host = Urls.host(url);
            new Panel(this, "New tile: name").input("Name", host.startsWith("www.") ? host.substring(4) : host, false, name -> {
                store.bookmarks.add(new Store.Link(name, url));
                bookmarksChanged();
            }).show();
        }).show();
    }

    private void edit(Store.Link b) {
        new Panel(this, b.title).message(b.url).rows(rows -> {
            rows.add(new Panel.Row("Rename", () ->
                    new Panel(this, "Name").input("Name", b.title, false, name -> {
                        b.title = name;
                        bookmarksChanged();
                    }).show()));
            rows.add(new Panel.Row("Change address", () ->
                    new Panel(this, "Address").input("https://example.com", b.url, true, address -> {
                        b.url = Urls.asAddress(address);
                        bookmarksChanged();
                    }).show()));
            rows.add(new Panel.Row("Picture\u2026", () -> picture(b)).value(b.image == null ? "Site's own" : "Custom"));
            rows.add(new Panel.Row("Move to folder\u2026", () -> moveToFolder(b)).value(b.folder));
            rows.add(new Panel.Row("Move earlier", () -> move(b, -1)).stay());
            rows.add(new Panel.Row("Move later", () -> move(b, 1)).stay());
            rows.add(new Panel.Row("Remove", () -> {
                if (full()) {
                    extras.removeBookmark(b);
                    return;
                }
                forget(b);
                bookmarksChanged();
            }));
            rows.add(new Panel.Row("Close", null));
        }).show();
    }

    private void forget(Store.Link b) {
        store.bookmarks.remove(b);
        pictures.delete(b.image);
    }

    private void move(Store.Link b, int by) {
        List<Store.Link> beside = store.inFolder(b.folder);
        int to = beside.indexOf(b) + by;
        if (to < 0 || to >= beside.size()) return;
        java.util.Collections.swap(store.bookmarks, store.bookmarks.indexOf(b), store.bookmarks.indexOf(beside.get(to)));
        bookmarksChanged();
    }

    private void moveToFolder(Store.Link b) {
        new Panel(this, "Move to").rows(rows -> {
            if (b.folder != null) rows.add(new Panel.Row("No folder", () -> put(b, null)));
            for (String f : store.folders) {
                if (!f.equals(b.folder)) rows.add(new Panel.Row("\uD83D\uDCC1 " + f, () -> put(b, f)));
            }
            rows.add(new Panel.Row("+ New folder\u2026", () -> newFolder(f -> put(b, f))));
        }).show();
    }

    private void put(Store.Link b, String folder) {
        b.folder = folder;
        bookmarksChanged();
        Ui.toast(this, "Moved to " + (folder == null ? "Bookmarks" : folder));
    }

    // ---- tile pictures ----

    private static final int PICK_PICTURE = 71, PICK_BACKUP = 72, SPOKEN = 74;
    static final int PICK_PASSWORDS = 73;
    private Store.Link pictureFor;

    private void picture(Store.Link b) {
        new Panel(this, "Picture for " + b.title)
                .message("You can also hold OK on any picture on a website and use it from there.").rows(rows -> {
            rows.add(new Panel.Row("From an address\u2026", () ->
                    new Panel(this, "Picture address").input("https://example.com/picture.png", "", true,
                            t -> usePicture(b, Urls.asAddress(t))).show()));
            rows.add(new Panel.Row("From this device\u2026", () -> {
                pictureFor = b;
                pick("image/*", PICK_PICTURE);
            }));
            if (b.image != null) rows.add(new Panel.Row("Use the site's own", () -> setPicture(b, null)));
        }).show();
    }

    private void pictureForTile(String address) {
        new Panel(this, "Use on which tile?").rows(rows -> {
            for (Store.Link b : store.bookmarks) {
                rows.add(new Panel.Row(b.title, () -> usePicture(b, address)).subtitle(b.url));
            }
        }).show();
    }

    private void usePicture(Store.Link b, String address) {
        Ui.toast(this, "Getting the picture\u2026");
        pictures.add(address, name -> {
            if (name == null) Ui.toast(this, "That isn't a picture that can be used");
            else setPicture(b, name);
        });
    }

    private void setPicture(Store.Link b, String name) {
        pictures.delete(b.image);
        b.image = name;
        bookmarksChanged();
        Ui.toast(this, "Tile picture changed");
    }

    void pick(String type, int request) {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType(type), request);
        } catch (android.content.ActivityNotFoundException e) {
            Ui.toast(this, "This device has no file picker. Use an address instead.");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == SPOKEN && result == RESULT_OK && data != null) {
            List<String> said = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (said != null && !said.isEmpty()) load(Urls.fromInput(said.get(0), store.search));
            return;
        }
        Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
        if (uri == null) return;
        if (request == PICK_BACKUP) readBackup(uri);
        if (request == PICK_PASSWORDS) passwordsPicked(uri);
        if (full() && request == Extras.PICK_BACKGROUND) Http.IO.execute(() -> {
            try {
                byte[] picture = Http.bytes(getContentResolver().openInputStream(uri), 30_000_000);
                runOnUiThread(() -> extras.useBackground(picture, null));
            } catch (IOException | RuntimeException e) {
                Log.w("Monkey", "background", e);
            }
        });
        if (request == PICK_PICTURE && pictureFor != null) {
            Store.Link b = pictureFor;
            Http.IO.execute(() -> {
                String name = null;
                try {
                    name = pictures.save(Pictures.limited(getContentResolver().openInputStream(uri)));
                } catch (Exception e) {
                    Log.w("Monkey", "picture", e);
                }
                String saved = name;
                runOnUiThread(() -> {
                    if (saved == null) Ui.toast(this, "That picture can't be used");
                    else setPicture(b, saved);
                });
            });
        }
    }

    // ---- backup ----

    /** What only one edition has, such as Slim's userscripts. */
    protected void addToBackup(JSONObject backup) throws JSONException { }
    protected void restoreEdition(JSONObject backup) throws JSONException { }

    private void backup() {
        new Panel(this, "Backup and restore")
                .message("Bookmarks, tile pictures and settings, for Slim, Chunky and Hefty. No history, passwords or sign-ins.")
                .rows(rows -> {
            rows.add(new Panel.Row("Save a backup", () -> downloads.withPermission(this::saveBackup)));
            for (File f : saved("backup.*\\.json")) {
                rows.add(new Panel.Row("Restore " + f.getName(), () -> readBackup(Uri.fromFile(f))).subtitle(f.getParent()));
            }
            rows.add(new Panel.Row("Restore from a file\u2026", () -> pick("*/*", PICK_BACKUP)));
            rows.add(new Panel.Row("Restore from an address\u2026", () ->
                    askAddress("https://example.com/backup.json")));
        }).show();
    }

    List<File> saved(String pattern) {
        List<File> out = new ArrayList<>();
        File chosen = downloads.folder();
        // Newer Androids only show an app the files it made itself, except in the app's own folder.
        File[] places = {chosen, chosen == null ? null : chosen.getParentFile(), getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)};
        for (File dir : places) {
            File[] all = dir == null ? null : dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).matches(pattern));
            if (all != null) for (File f : all) if (f.canRead() && f.isFile() && !out.contains(f)) out.add(f);
        }
        java.util.Collections.sort(out, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
        return out.size() > 5 ? out.subList(0, 5) : out;
    }

    private interface Content { String get() throws JSONException; }

    private void saveBackup() {
        write("backup", ".json", "Backup saved", () -> {
            JSONObject o = Backup.create(store, pictures);
            addToBackup(o);
            return o.toString(1);
        });
    }

    /** Puts a file with today's date into the download folder. */
    private void write(String name, String end, String done, Content content) {
        String day = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new java.util.Date());
        File to = Downloads.freeFile(downloads.folder(), name + "-" + day + end);
        try {
            if (to == null) throw new IOException("no folder");
            try (FileOutputStream out = new FileOutputStream(to)) {
                out.write(content.get().getBytes("UTF-8"));
            }
            new Panel(this, done).message(to.getPath()
                    + "\n\nCopy it to another device before you uninstall the app: a new install may not be able to read it.")
                    .rows(rows -> rows.add(new Panel.Row("OK", null))).show();
        } catch (IOException | JSONException e) {
            Log.w("Monkey", name, e);
            Ui.toast(this, "The file couldn't be saved");
        }
    }

    private void readBackup(Uri from) {
        Http.IO.execute(() -> {
            JSONObject o = null;
            List<Store.Link> links = null;
            try {
                InputStream in = from.getScheme().startsWith("http") ? Http.open(from.toString()).getInputStream()
                        : getContentResolver().openInputStream(from);
                String text = BookmarkFile.text(Http.bytes(in, 60_000_000));
                if (Backup.is(text)) o = Backup.parse(text);
                else links = BookmarkFile.read(text);
            } catch (Exception e) {
                Log.w("Monkey", "backup", e);
            }
            JSONObject found = o;
            List<Store.Link> imported = links;
            runOnUiThread(() -> {
                if (imported != null) offerImport(imported);
                else if (found == null) Ui.toast(this, "That file can't be read");
                else offerRestore(found);
            });
        });
    }

    private void offerRestore(JSONObject o) {
        org.json.JSONArray b = o.optJSONArray("bookmarks"), s = o.optJSONArray("userscripts");
        String what = (b == null ? 0 : b.length()) + " bookmarks"
                + (s == null || s.length() == 0 ? "" : ", " + s.length() + (s.length() == 1 ? " userscript" : " userscripts"));
        Panel.ask(this, "Restore this backup?", "It holds " + what
                + ".\n\nReplaces your settings and adds the bookmarks. Only use your own backups.",
                "Restore", () -> {
            try {
                int added = Backup.restore(o, store, pictures);
                restoreEdition(o);
                themeChanged(null);
                showCursorMode();
                bookmarksChanged();
                if (tab.atStart) showStart(true);
                applyToTabs();
                Ui.toast(this, "Restored: " + added + " bookmarks added");
            } catch (JSONException e) {
                Log.w("Monkey", "restore", e);
                Ui.toast(this, "The backup is damaged");
            }
        });
    }

    // ---- search engine and user agent ----

    private void searchEngine() {
        new Panel(this, "Search engine").rows(rows -> {
            boolean preset = false;
            for (String[] p : SearchEngines.PRESETS) {
                boolean on = p[1].equals(store.search);
                preset |= on;
                rows.add(new Panel.Row(p[0], () -> setSearch(p[1])).value(on ? "\u25CF" : null));
            }
            rows.add(new Panel.Row("Other\u2026", () -> new Panel(this, "Search address")
                    .message("Put %s where the search words go").input("https://example.com/search?q=%s",
                            "https://", true, t -> {
                        String address = Urls.asAddress(t);
                        if (SearchEngines.isValid(address)) setSearch(address);
                        else Ui.toast(this, "The address needs %s in it");
                    }).show()).value(preset ? null : SearchEngines.nameOf(store.search)));
        }).show();
    }

    private void setSearch(String template) {
        store.search = template;
        store.saveSettings();
        refreshStart();
        Ui.toast(this, "Searching with " + SearchEngines.nameOf(template));
    }

    private void userAgent() {
        new Panel(this, "User agent").message("Which browser sites think this is. Try another one if a site acts up.")
                .rows(rows -> {
            for (String[] c : UserAgents.CHOICES) {
                rows.add(new Panel.Row(c[1], () -> setAgent(c[0])).subtitle(c[2])
                        .value(c[0].equals(store.agent) ? "\u25CF" : null));
            }
            rows.add(new Panel.Row("Custom\u2026", () -> new Panel(this, "Custom user agent")
                    .input("Mozilla/5.0 \u2026", store.customAgent, true, t -> {
                        store.customAgent = t;
                        setAgent(UserAgents.CUSTOM);
                    }).show()).subtitle(store.customAgent.isEmpty() ? null : store.customAgent)
                    .value(store.agent.equals(UserAgents.CUSTOM) ? "\u25CF" : null));
        }).show();
    }

    private void setAgent(String key) {
        store.agent = key;
        applyToTabs();
        Ui.toast(this, "User agent: " + UserAgents.nameOf(key));
    }

    void history() {
        if (store.history().isEmpty()) {
            Ui.toast(this, "No history yet");
            return;
        }
        new Panel(this, "History").rows(rows -> {
            for (Store.Link h : store.history()) {
                rows.add(iconed(new Panel.Row(h.title, () -> load(h.url)).subtitle(h.url).extra("\u2715", () -> {
                    store.history().remove(h);
                    store.saveHistory();
                }), h.url));
            }
            rows.add(new Panel.Row("Clear all history", () -> {
                store.history().clear();
                store.saveHistory();
                if (full()) pictures.forgetIcons(store.bookmarks);
                Ui.toast(this, "History cleared");
            }));
        }).show();
    }

    private void homepage() {
        Panel p = new Panel(this, "Homepage");
        p.input("https://example.com", store.home.equals(Urls.START) ? "" : store.home, true, t -> setHome(Urls.asAddress(t)));
        p.rows(rows -> {
            rows.add(new Panel.Row("Save", p::submitText).stay());
            rows.add(new Panel.Row("Start page with search and tiles", () -> {
                setHome(Urls.START);
                goToStart();
            }).subtitle("Your bookmarks as tiles. Works without internet.")
                    .value(store.home.equals(Urls.START) ? "\u25CF" : null));
            rows.add(new Panel.Row("burnSYMBOL.com", () -> setHome(Store.DEFAULT_HOME))
                    .value(store.home.equals(Store.DEFAULT_HOME) ? "\u25CF" : null));
            if (!tab.atStart) rows.add(new Panel.Row("Use this page", () -> setHome(tab.url)).subtitle(tab.url));
        });
        p.show();
    }

    private void setHome(String url) {
        store.home = url;
        store.saveSettings();
        Ui.toast(this, "Homepage: " + (url.equals(Urls.START) ? "start page" : url));
    }
}
