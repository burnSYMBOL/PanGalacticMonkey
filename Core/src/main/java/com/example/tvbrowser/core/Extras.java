package com.example.tvbrowser.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Comfort that only Chunky has room for: tab groups, undo, keyboard shortcuts, own remote buttons, pages that open at
 * the start, the looks of the pointer, the menus and the start page, and the welcome tour. Slim leaves it all out.
 */
public final class Extras {
    private final BrowserActivity a;
    private final Store store;
    final SharedPreferences prefs;
    final Devices devices;
    final Show show;

    Extras(BrowserActivity activity) {
        a = activity;
        store = a.store;
        prefs = a.getSharedPreferences("extras", Context.MODE_PRIVATE);
        devices = new Devices(a, this);
        show = new Show(a, new Show.Host() {
            @Override public void pausePage(boolean on) {
                if (on) {
                    if (Panel.showing() != null) Panel.showing().cancel();
                    a.tab.setPaused(true);
                    return;
                }
                if (a.tab != null && BrowserActivity.onScreen()) a.tab.setPaused(false);
                a.focusPage();
            }
            @Override public void say(String text) { Ui.toast(a, text); }
            @Override public void work(Runnable job) { Http.IO.execute(job); }
            @Override public void hideBars(android.app.Dialog screen) { Edges.hideBars(screen.getWindow(), true); }
            @Override public void menu(String[] names, Runnable[] jobs) {
                new Panel(a, "From your phone").rows(rows -> {
                    for (int i = 0; i < names.length; i++) rows.add(new Panel.Row(names[i], jobs[i]));
                }).show();
            }
            @Override public void keep(java.io.File file, String name) { a.downloads.withPermission(() -> save(file, name)); }
        });
        Ui.menuPercent = menuPercent();
        readButtons();
    }

    private void save(java.io.File file, String name) {
        java.io.File to = Downloads.freeFile(a.downloads.folder(), Downloads.named(name, file.getName()));
        Http.IO.execute(() -> {
            boolean ok = false;
            if (to != null) try (java.io.InputStream in = new java.io.FileInputStream(file); java.io.OutputStream out = new java.io.FileOutputStream(to)) {
                byte[] part = new byte[65536];
                for (int n; (n = in.read(part)) > 0; ) out.write(part, 0, n);
                ok = true;
            } catch (java.io.IOException e) {
                android.util.Log.w("Monkey", "keep", e);
            }
            boolean done = ok;
            a.runOnUiThread(() -> Ui.toast(a, done ? "Saved to " + to.getPath() : "It couldn't be saved"));
        });
    }

    boolean on(String name) { return prefs.getBoolean(name, false); }
    void set(String name, boolean on) { prefs.edit().putBoolean(name, on).apply(); }

    private Panel.Row toggle(String title, String name, Runnable then) {
        return new Panel.Row(title, () -> {
            set(name, !on(name));
            then.run();
        }).value(BrowserActivity.onOff(on(name))).stay();
    }

    /** For the backup file, next to the settings every edition has. */
    public void save(JSONObject settings) throws JSONException {
        JSONObject all = new JSONObject();
        for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) if (!e.getKey().equals("toured")) all.put(e.getKey(), e.getValue());
        settings.put("extras", all);
    }

    public void restore(JSONObject settings) {
        JSONObject all = settings == null ? null : settings.optJSONObject("extras");
        if (all == null) return;
        SharedPreferences.Editor e = prefs.edit();
        for (String k : new String[]{"most_visited", "closed_list", "ask_name"}) if (all.has(k)) e.putBoolean(k, all.optBoolean(k));
        for (String k : new String[]{"menu_size", "pointer_size", "pointer_color", "popup_size"}) if (all.has(k)) e.putInt(k, all.optInt(k));
        for (String k : new String[]{"buttons", "start_pages", "hidden_sites", "free_sites"}) if (all.has(k)) e.putString(k, all.optString(k));
        e.apply();
        Ui.menuPercent = menuPercent();
        readButtons();
        showPointer();
    }

    // ---- undo ----

    private TextView pill;
    private Runnable back, gone;
    private final Runnable tooLate = this::dropUndo;

    /** @param gone what to clean up once it can't be undone any more, or null */
    void offerUndo(String what, Runnable undo, Runnable gone) {
        dropUndo();
        back = undo;
        this.gone = gone;
        if (pill == null) {
            pill = new TextView(a);
            pill.setTextSize(16);
            pill.setSingleLine();
            pill.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            pill.setGravity(Gravity.CENTER);
            pill.setMaxWidth(Ui.dp(a, 420));
            int p = Ui.dp(a, 20);
            pill.setPadding(p, p * 2 / 3, p, p * 2 / 3);
            pill.setElevation(Ui.dp(a, 6));
            pill.setOnClickListener(v -> undo());
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            lp.bottomMargin = Ui.dp(a, 72);
            a.root.addView(pill, a.root.indexOfChild(a.cursor), lp);
        }
        pill.setText(what + "  \u00B7  Undo");
        pill.setTextColor(Ui.ink);
        pill.setBackground(Ui.round(a, Ui.button, 24));
        pill.setVisibility(View.VISIBLE);
        a.handler.postDelayed(tooLate, 8000);
    }

    private void undo() {
        Runnable r = back;
        gone = null;
        dropUndo();
        if (r != null) r.run();
    }

    private void dropUndo() {
        a.handler.removeCallbacks(tooLate);
        if (gone != null) gone.run();
        back = gone = null;
        if (pill != null) pill.setVisibility(View.GONE);
    }

    /** The button, if it is under the pointer. */
    View pillAt(float x, float y) {
        return back != null && x >= pill.getLeft() && x < pill.getRight() && y >= pill.getTop() && y < pill.getBottom() ? pill : null;
    }

    /** For remotes without the pointer. */
    void addUndo(List<Panel.Row> rows) {
        if (back == null) return;
        String what = pill.getText().toString();
        rows.add(new Panel.Row("Undo", this::undo).subtitle(what.substring(0, what.lastIndexOf("  \u00B7"))));
    }

    void removeBookmark(Store.Link b) {
        int at = store.bookmarks.indexOf(b);
        store.bookmarks.remove(b);
        a.bookmarksChanged();
        offerUndo("Removed " + b.title, () -> {
            store.bookmarks.add(Math.max(0, Math.min(at, store.bookmarks.size())), b);
            a.bookmarksChanged();
        }, () -> a.pictures.delete(b.image));
    }

    void closeWithUndo(Tab t) {
        boolean again = !t.isPrivate && t.url.startsWith("http");
        String name = t.title.isEmpty() ? t.url : t.title;
        a.closeTab(t);
        if (again) offerUndo("Closed " + name, this::reopen, null);
    }

    private void reopen() { if (!a.closed.isEmpty()) reopen(a.closed.size() - 1); }

    private void reopen(int i) {
        Store.Link l = a.closed.remove(i);
        a.openTab(l.url, null, true).group = l.folder;
    }

    // ---- tabs and their groups ----

    private final Set<String> folded = new HashSet<>();

    void tabs() {
        Panel p = new Panel(a, "Tabs");
        int[] here = {0};
        Panel.Builder b = rows -> {
            Set<String> done = new HashSet<>();
            for (Tab t : a.tabs) {
                if (t.group == null) tabRow(rows, t, here);
                else if (done.add(t.group)) {
                    String g = t.group;
                    List<Tab> in = inGroup(g);
                    rows.add(new Panel.Row((folded.contains(g) ? "\u25B8  " : "\u25BE  ") + g, () -> {
                        if (!folded.remove(g)) folded.add(g);
                    }).subtitle(in.size() + (in.size() == 1 ? " tab" : " tabs")).swatch(StartPage.colour(g)).stay().extra("Edit", () -> editGroup(g)));
                    if (folded.contains(g) && !in.contains(a.tab)) continue;
                    for (Tab each : in) if (!folded.contains(g) || each == a.tab) tabRow(rows, each, here);
                }
            }
            rows.add(new Panel.Row("+ New tab", () -> a.openTab(store.home, null, true)));
            if (a.tabs.size() > 1) rows.add(new Panel.Row("Group tabs\u2026", () -> group(null)));
            if (!a.closed.isEmpty() && !on("closed_list")) rows.add(new Panel.Row("Reopen closed tab", this::reopen).subtitle(a.closed.get(a.closed.size() - 1).title));
            devices.addRow(rows);
            rows.add(new Panel.Row("Keep tabs for next time", () -> store.keepTabs(!store.keepTabs())).value(BrowserActivity.onOff(store.keepTabs())).stay());
            rows.add(toggle("List closed tabs", "closed_list", () -> { }));
            a.addTabChoices(rows);
            if (on("closed_list")) for (int i = a.closed.size() - 1; i >= 0; i--) {
                int n = i;
                Store.Link l = a.closed.get(i);
                rows.add(new Panel.Row(l.title, () -> reopen(n)).subtitle("Closed \u00B7 " + l.url).site(a.pictures, l.url));
            }
        };
        b.build(new ArrayList<>());
        p.select(here[0]).rows(b).show();
    }

    private void tabRow(List<Panel.Row> rows, Tab t, int[] here) {
        if (t == a.tab) here[0] = rows.size();
        String name = t.atStart ? "Start page" : t.title.isEmpty() ? t.url.isEmpty() ? "New tab" : t.url : t.title;
        Panel.Row r = new Panel.Row((t.isPrivate ? "[Private] " : "") + name, () -> {
            a.switchTo(t);
            a.focusPage();
        }).subtitle(t.atStart ? null : t.url).value(t == a.tab ? "\u25CF" : null).picture(a.picture(t)).extra("\u2715", () -> a.closeTab(t));
        if (!t.atStart && t.url.startsWith("http")) r.site(a.pictures, t.url);
        rows.add(r);
    }

    private List<Tab> inGroup(String g) {
        List<Tab> in = new ArrayList<>();
        for (Tab t : a.tabs) if (g.equals(t.group)) in.add(t);
        return in;
    }

    /** Chooses tabs for a new group, or changes which are in this one. */
    private void group(String name) {
        Set<Tab> chosen = new HashSet<>();
        if (name != null) chosen.addAll(inGroup(name));
        else chosen.add(a.tab);
        new Panel(a, name == null ? "Which tabs?" : name).rows(rows -> {
            for (Tab t : a.tabs) {
                if (name != null && t.group != null && !t.group.equals(name)) continue;
                String title = t.atStart ? "Start page" : t.title.isEmpty() ? t.url : t.title;
                Panel.Row r = new Panel.Row(title, () -> { if (!chosen.remove(t)) chosen.add(t); }).value(chosen.contains(t) ? "\u2713" : " ").stay();
                if (t.url.startsWith("http")) r.site(a.pictures, t.url);
                rows.add(r);
            }
            rows.add(new Panel.Row(name == null ? "Next" : "Done", () -> {
                if (name != null) putInGroup(chosen, name);
                else if (!chosen.isEmpty()) askGroupName("", n -> putInGroup(chosen, n));
            }));
        }).show();
    }

    private void putInGroup(Set<Tab> chosen, String name) {
        for (Tab t : a.tabs) {
            if (chosen.contains(t)) t.group = name;
            else if (name.equals(t.group)) t.group = null;
        }
        a.tabs();
    }

    private void askGroupName(String now, Tab.Reply then) {
        new Panel(a, "Name of the group").input("For example News", now, false, then::on).show();
    }

    private void editGroup(String g) {
        new Panel(a, g).rows(rows -> {
            rows.add(new Panel.Row("Choose tabs\u2026", () -> group(g)));
            rows.add(new Panel.Row("Rename", () -> askGroupName(g, now -> {
                for (Tab t : inGroup(g)) t.group = now;
                a.tabs();
            })));
            rows.add(new Panel.Row("Ungroup", () -> {
                for (Tab t : inGroup(g)) t.group = null;
                a.tabs();
            }).subtitle("The tabs stay open"));
            rows.add(new Panel.Row("Close these tabs", () -> {
                List<Tab> in = inGroup(g);
                int before = a.closed.size();
                for (Tab t : in) a.closeTab(t);
                int again = Math.min(10, a.closed.size()) - Math.max(0, Math.min(before, 10 - in.size()));
                if (again > 0) offerUndo("Closed " + g, () -> { for (int i = 0; i < again; i++) reopen(); }, null);
            }));
            rows.add(new Panel.Row("Close", null));
        }).show();
    }

    // ---- pages at the start ----

    private List<Store.Link> startPages() {
        try {
            return Store.linksFromJson(new JSONArray(prefs.getString("start_pages", "[]")));
        } catch (JSONException e) {
            return new ArrayList<>();
        }
    }

    private void startPages(List<Store.Link> l) { prefs.edit().putString("start_pages", Store.linksToJson(l).toString()).apply(); }

    /** Only the first one loads. The others wait until someone looks at them. */
    boolean openStartPages() {
        List<Store.Link> all = startPages();
        if (all.isEmpty()) return false;
        Tab first = a.openTab(all.get(0).url, null, true);
        for (Store.Link l : all.subList(1, all.size())) {
            Tab t = a.openTab(null, first, false);
            t.opener = null;
            t.title = l.title;
            t.loadLater(l.url);
            a.tabs.remove(t);
            a.tabs.add(t);
        }
        return true;
    }

    void editStartPages() {
        new Panel(a, "Open at startup").message("These open instead of the homepage. Only the first one loads right away, so more of them don't make the start slower.").rows(rows -> {
            List<Store.Link> all = startPages();
            for (int i = 0; i < all.size(); i++) {
                int n = i;
                rows.add(new Panel.Row(all.get(i).title, () -> {
                    if (n == 0) return;
                    all.add(0, all.remove(n));
                    startPages(all);
                }).subtitle(all.get(i).url).value(i == 0 ? "First" : null).site(a.pictures, all.get(i).url).stay().extra("Remove", () -> {
                    all.remove(n);
                    startPages(all);
                }));
            }
            if (!a.tab.atStart && a.tab.url.startsWith("http")) rows.add(new Panel.Row("+ This page", () -> {
                all.add(new Store.Link(a.tab.title, a.tab.url));
                startPages(all);
            }).subtitle(a.tab.url).stay());
            rows.add(new Panel.Row("+ All open tabs", () -> {
                for (Tab t : a.tabs) if (!t.isPrivate && !t.atStart && t.url.startsWith("http")) all.add(new Store.Link(t.title, t.url));
                startPages(all);
            }).stay());
            rows.add(new Panel.Row("+ Address\u2026", () -> new Panel(a, "Open at startup").input("example.com", "", true, t -> {
                all.add(new Store.Link(null, Urls.asAddress(t)));
                startPages(all);
                editStartPages();
            }).show()));
            rows.add(new Panel.Row("Close", null));
        }).show();
    }

    // ---- looks ----

    int menuPercent() { return prefs.getInt("menu_size", 100); }

    void addMenuSize(List<Panel.Row> rows, Panel menu) {
        rows.add(new Panel.Row("Menu text size", null).subtitle("The next menu opens with it").value(menuPercent() + "%").adjust(d -> {
            int now = Math.max(80, Math.min(180, menuPercent() + 10 * d));
            prefs.edit().putInt("menu_size", now).apply();
            Ui.menuPercent = now;
        }));
    }

    void showPointer() { a.cursor.look(prefs.getInt("pointer_size", 100), prefs.getInt("pointer_color", 0)); }

    void addPointer(List<Panel.Row> rows) {
        rows.add(new Panel.Row("Cursor size", null).value(prefs.getInt("pointer_size", 100) + "%").adjust(d -> {
            prefs.edit().putInt("pointer_size", Math.max(60, Math.min(300, prefs.getInt("pointer_size", 100) + 20 * d))).apply();
            showPointer();
        }));
        int color = prefs.getInt("pointer_color", 0);
        rows.add(new Panel.Row("Cursor color\u2026", this::pointerColor).swatch(color == 0 ? Ui.WHITE : color));
    }

    private void pointerColor() {
        new Panel(a, "Cursor color").rows(rows -> {
            int now = prefs.getInt("pointer_color", 0);
            for (int i = 0; i < Theme.ACCENTS.length; i++) {
                int c = Theme.ACCENTS[i] == Ui.WHITE ? 0 : Theme.ACCENTS[i];
                Panel.Row r = new Panel.Row(i == 0 ? "Green" : Theme.NAMES[i], () -> {
                    prefs.edit().putInt("pointer_color", c).apply();
                    showPointer();
                }).stay();
                rows.add(c == now ? r.value("\u2713") : r.swatch(Theme.ACCENTS[i]));
            }
            rows.add(new Panel.Row("Done", null));
        }).show();
    }

    // ---- sticks and memory cards ----

    /** Android gives every app a folder of its own on each of them, for which it needs no permission. */
    void addSticks(List<Panel.Row> rows, Tab.Reply choose) {
        File[] all = a.getExternalFilesDirs(null);
        boolean any = false;
        for (int i = 1; i < all.length; i++) {
            File f = all[i];
            if (f == null || !f.canWrite()) continue;
            any = true;
            String name = null;
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                android.os.storage.StorageVolume v = a.getSystemService(android.os.storage.StorageManager.class).getStorageVolume(f);
                if (v != null) name = v.getDescription(a);
            }
            rows.add(new Panel.Row(name == null || name.isEmpty() ? "USB stick or memory card" : name, () -> choose.on(f.getPath()))
                    .subtitle(android.text.format.Formatter.formatShortFileSize(a, f.getFreeSpace()) + " free")
                    .value(f.getPath().equals(store.downloadDir) ? "\u25CF" : null));
        }
        if (!any) rows.add(new Panel.Row("USB stick or memory card", () -> a.downloads.chooseFolder())
                .subtitle("None found. Plug one in and press this to look again"));
    }

    /** How large the pop-ups of add-ons are drawn. */
    public int popupPercent() { return Math.max(100, Math.min(200, prefs.getInt("popup_size", 100))); }

    public Panel.Row popupSize() {
        return new Panel.Row("Size of their pop-ups", null).value(popupPercent() + "%").adjust(d ->
                prefs.edit().putInt("popup_size", Math.max(100, Math.min(200, popupPercent() + 25 * d))).apply());
    }

    // ---- sites that forbid copying ----

    private Set<String> freeSites() { return new java.util.TreeSet<>(java.util.Arrays.asList(prefs.getString("free_sites", "").split(" "))); }

    public boolean isFree(String url) {
        String all = prefs.getString("free_sites", ""); // empty for nearly everyone, and asked after every page
        return !all.isEmpty() && freeSites().contains(Store.siteOf(url));
    }

    public void free(String url, boolean on) {
        Set<String> all = freeSites();
        all.remove("");
        if (on) all.add(Store.siteOf(url));
        else all.remove(Store.siteOf(url));
        prefs.edit().putString("free_sites", android.text.TextUtils.join(" ", all)).apply();
    }

    // ---- the start page ----

    private Bitmap behind;
    private boolean reading;

    private boolean hasPicture() { return a.pictures.background().exists(); }

    int inkOverPicture(int otherwise) { return hasPicture() ? 0xFFE8E8EC : otherwise; }

    /** False when there is no picture. */
    boolean paintStart(StartPage s) {
        if (!hasPicture()) {
            behind = null;
            return false;
        }
        s.setBackgroundColor(0xFF101014);
        if (behind != null) s.setBackground(new Cover(behind));
        else if (!reading) {
            reading = true;
            a.pictures.readBackground(b -> {
                reading = false;
                behind = b;
                if (a.tab != null && a.tab.atStart) s.setBackground(new Cover(b));
            });
        }
        return true;
    }

    void freePicture() { behind = null; }

    /** Fills the whole place without being stretched, a little darker so that words stay readable. */
    private static final class Cover extends Drawable {
        private final Bitmap b;
        private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Matrix m = new Matrix();

        Cover(Bitmap b) { this.b = b; }

        @Override
        public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height(), by = Math.max(w / b.getWidth(), h / b.getHeight());
            m.setScale(by, by);
            m.postTranslate((w - b.getWidth() * by) / 2, (h - b.getHeight() * by) / 2);
            c.drawBitmap(b, m, p);
            c.drawColor(0x66000000);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.OPAQUE; }
    }

    void startPageMenu() {
        new Panel(a, "Start page").rows(rows -> {
            rows.add(toggle("Show most visited sites", "most_visited", a::refreshStart).subtitle("From the history on this device"));
            if (!hiddenSites().isEmpty()) rows.add(new Panel.Row("Show hidden sites again", () -> {
                prefs.edit().putString("hidden_sites", "").apply(); // not removed, so that sync sees the change
                a.refreshStart();
            }).value("" + hiddenSites().size()).stay());
            rows.add(new Panel.Row("Background from an address\u2026", () -> new Panel(a, "Picture address").input("https://example.com/picture.jpg", "", true,
                    t -> useBackground(null, Urls.asAddress(t))).show()));
            rows.add(new Panel.Row("Background from this device\u2026", () -> a.pick("image/*", PICK_BACKGROUND)));
            if (hasPicture()) rows.add(new Panel.Row("Remove the background", () -> {
                a.pictures.background().delete();
                behind = null;
                a.refreshStart();
            }).stay());
            rows.add(new Panel.Row("Close", null));
        }).show();
    }

    static final int PICK_BACKGROUND = 75;

    void useBackground(byte[] data, String address) {
        Ui.toast(a, "Getting the picture\u2026");
        a.pictures.setBackground(data, address, ok -> {
            if (ok != null) behind = null;
            Ui.toast(a, ok == null ? "That isn't a picture that can be used" : "It is behind your start page now");
            a.refreshStart();
        });
    }

    private List<String> hiddenSites() {
        String s = prefs.getString("hidden_sites", "");
        return s.isEmpty() ? new ArrayList<>() : new ArrayList<>(java.util.Arrays.asList(s.split(" ")));
    }

    /** Counted from the history that is there anyway. Sites with a tile of their own are left out. */
    List<Store.Link> mostVisited(int most) {
        List<Store.Link> out = new ArrayList<>();
        if (!on("most_visited")) return out;
        Set<String> skip = new HashSet<>(hiddenSites());
        for (Store.Link b : store.bookmarks) skip.add(Store.siteOf(b.url));
        return mostVisited(store.history(), skip, most);
    }

    static List<Store.Link> mostVisited(List<Store.Link> history, Set<String> skip, int most) {
        Map<String, Integer> times = new java.util.LinkedHashMap<>();
        Map<String, String> address = new java.util.HashMap<>();
        for (Store.Link l : history) {
            String site = Store.siteOf(l.url);
            if (site.isEmpty() || skip.contains(site)) continue;
            Integer n = times.get(site);
            times.put(site, n == null ? 1 : n + 1);
            if (n == null) address.put(site, Urls.origin(l.url) + "/");
        }
        List<String> sites = new ArrayList<>(times.keySet());
        java.util.Collections.sort(sites, (x, y) -> times.get(y) - times.get(x)); // same number: the later visit first
        List<Store.Link> out = new ArrayList<>();
        for (String s : sites) if (out.size() < most) out.add(new Store.Link(s, address.get(s)));
        return out;
    }

    void visitedTile(Store.Link l) {
        new Panel(a, l.title).rows(rows -> {
            rows.add(new Panel.Row("Keep as a tile", () -> {
                store.bookmarks.add(new Store.Link(l.title, l.url));
                a.bookmarksChanged();
            }));
            rows.add(new Panel.Row("Don't show this site", () -> {
                prefs.edit().putString("hidden_sites", (prefs.getString("hidden_sites", "") + " " + Store.siteOf(l.url)).trim()).apply();
                a.refreshStart();
            }));
            rows.add(new Panel.Row("Close", null));
        }).show();
    }

    // ---- what buttons and keys do ----

    private static final String[][] ACTIONS = {{"address", "Address and search"}, {"home", "Homepage"}, {"tabs", "Tabs"}, {"new", "New tab"},
            {"close", "Close this tab"}, {"next", "Next tab"}, {"previous", "Previous tab"}, {"back", "Back"}, {"forward", "Forward"}, {"reload", "Reload"},
            {"star", "Bookmark this page"}, {"bookmarks", "Bookmarks"}, {"history", "History"}, {"downloads", "Downloads"}, {"dark", "Dark pages"},
            {"cursor", "Cursor on or off"}, {"find", "Find on the page"}, {"up", "One screen up"}, {"down", "One screen down"}, {"bigger", "Zoom in"},
            {"smaller", "Zoom out"}, {"play", "Play or pause"}, {"menu", "Menu"}};

    void run(String action) {
        boolean page = !a.tab.atStart;
        switch (action) {
            case "address": a.address(); break;
            case "home": a.home(); break;
            case "tabs": a.tabs(); break;
            case "new": a.openTab(store.home, null, true); break;
            case "close": closeWithUndo(a.tab); break;
            case "next": case "previous":
                int n = a.tabs.size(), i = a.tabs.indexOf(a.tab) + (action.equals("next") ? 1 : n - 1);
                a.switchTo(a.tabs.get(i % n));
                break;
            case "back": a.back(); break;
            case "forward": a.forward(); break;
            case "reload": a.reload(); break;
            case "star": a.star(); break;
            case "bookmarks": a.bookmarks(); break;
            case "history": a.history(); break;
            case "downloads": a.downloads.show(); break;
            case "dark": if (a.darkens()) a.dark(); break;
            case "cursor": if (!Kind.TOUCH) a.cursorMode(); break;
            case "find": if (page) a.find(); break;
            case "up": case "down":
                a.scrollPage(a.stage.getWidth() / 2f, a.stage.getHeight() / 2f, 0, a.stage.getHeight() * (action.equals("up") ? -0.8f : 0.8f));
                break;
            case "bigger": zoom(1); break;
            case "smaller": zoom(-1); break;
            case "play": if (page) a.tab.page("media('toggle')", r -> { }); break;
            case "print": a.savePage(); break;
            case "menu": a.menu(); break;
            default: a.runButtonAction(action);
        }
    }

    private void zoom(int by) {
        store.zoom = by == 0 ? 1 : Math.max(0.5f, Math.min(3f, Math.round(store.zoom * 10 + by) / 10f));
        store.saveSettings();
        if (!a.tab.atStart) a.tab.page("zoom(" + store.look(a.tab.url).zoom + ")", r -> { });
        Ui.toast(a, "Zoom " + Math.round(store.zoom * 100) + "%");
    }

    /** The same ones as on a computer. */
    private static String shortcut(KeyEvent e) {
        int k = e.getKeyCode();
        boolean shift = e.isShiftPressed();
        if (k == KeyEvent.KEYCODE_F5) return "reload";
        if (e.isAltPressed() && !e.isCtrlPressed()) {
            return k == KeyEvent.KEYCODE_DPAD_LEFT ? "back" : k == KeyEvent.KEYCODE_DPAD_RIGHT ? "forward" : k == KeyEvent.KEYCODE_D ? "address" : null;
        }
        if (!e.isCtrlPressed() || e.isAltPressed()) return null;
        switch (k) {
            case KeyEvent.KEYCODE_T: return shift ? "reopen" : "new";
            case KeyEvent.KEYCODE_W: return "close";
            case KeyEvent.KEYCODE_TAB: return shift ? "previous" : "next";
            case KeyEvent.KEYCODE_PAGE_DOWN: return "next";
            case KeyEvent.KEYCODE_PAGE_UP: return "previous";
            case KeyEvent.KEYCODE_L: return "address";
            case KeyEvent.KEYCODE_R: return "reload";
            case KeyEvent.KEYCODE_F: return "find";
            case KeyEvent.KEYCODE_D: return "star";
            case KeyEvent.KEYCODE_H: return "history";
            case KeyEvent.KEYCODE_J: return "downloads";
            case KeyEvent.KEYCODE_P: return "print";
            case KeyEvent.KEYCODE_B: case KeyEvent.KEYCODE_O: return shift ? "bookmarks" : null;
            case KeyEvent.KEYCODE_PLUS: case KeyEvent.KEYCODE_EQUALS: case KeyEvent.KEYCODE_NUMPAD_ADD: return "bigger";
            case KeyEvent.KEYCODE_MINUS: case KeyEvent.KEYCODE_NUMPAD_SUBTRACT: return "smaller";
            case KeyEvent.KEYCODE_0: return "zoom";
            default: return k >= KeyEvent.KEYCODE_1 && k <= KeyEvent.KEYCODE_9 ? "tab" : null;
        }
    }

    private int taken; // its release must not reach the page either

    /** True when the key was one of ours. */
    boolean key(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_UP && taken == e.getKeyCode() && taken != 0) {
            taken = 0;
            return true;
        }
        if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
        String does = shortcut(e);
        if (does == null && e.getMetaState() == 0 && !a.isTyping()) does = buttons.get(e.getKeyCode());
        if (does == null) return false;
        boolean first = e.getRepeatCount() == 0;
        taken = e.getKeyCode();
        if (!first && !does.equals("up") && !does.equals("down")) return true;
        if (does.equals("reopen")) reopen();
        else if (does.equals("zoom")) zoom(0);
        else if (does.equals("tab")) {
            int n = e.getKeyCode() - KeyEvent.KEYCODE_1; // 9 is the last one, however many there are
            if (n == 8 || n < a.tabs.size()) a.switchTo(a.tabs.get(n == 8 ? a.tabs.size() - 1 : n));
        } else run(does);
        return true;
    }

    void showShortcuts() {
        String[][] all = {{"New tab", "Ctrl T"}, {"Close tab", "Ctrl W"}, {"Reopen closed tab", "Ctrl Shift T"}, {"Next or previous tab", "Ctrl (Shift) Tab"},
                {"Tab 1 to 8, last tab", "Ctrl 1 to 9"}, {"Address", "Ctrl L"}, {"Find on the page", "Ctrl F"}, {"Reload", "Ctrl R or F5"}, {"Back or forward", "Alt \u2190 \u2192"},
                {"Bookmark this page", "Ctrl D"}, {"Bookmarks", "Ctrl Shift O"}, {"History", "Ctrl H"}, {"Downloads", "Ctrl J"}, {"Save as PDF or print", "Ctrl P"}, {"Zoom", "Ctrl + \u2212 0"}};
        new Panel(a, "Keyboard shortcuts").rows(rows -> {
            for (String[] s : all) rows.add(new Panel.Row(s[0], null).value(s[1]).stay());
        }).show();
    }

    // ---- own buttons of the remote ----

    private final android.util.SparseArray<String> buttons = new android.util.SparseArray<>();

    private void readButtons() {
        buttons.clear();
        try {
            JSONObject o = new JSONObject(prefs.getString("buttons", "{}"));
            for (java.util.Iterator<String> i = o.keys(); i.hasNext(); ) {
                String k = i.next();
                buttons.put(Integer.parseInt(k), o.getString(k));
            }
        } catch (JSONException | NumberFormatException ignored) { }
    }

    private void saveButtons() {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i < buttons.size(); i++) o.put("" + buttons.keyAt(i), buttons.valueAt(i));
        } catch (JSONException ignored) { }
        prefs.edit().putString("buttons", o.toString()).apply();
    }

    private static String nameOf(int key) {
        String n = KeyEvent.keyCodeToString(key).replace("KEYCODE_", "").replace("PROG_", "").replace('_', ' ').toLowerCase(Locale.ROOT);
        return n.isEmpty() ? "" + key : n.substring(0, 1).toUpperCase(Locale.ROOT) + n.substring(1);
    }

    private List<String[]> actions() {
        List<String[]> all = new ArrayList<>(java.util.Arrays.asList(ACTIONS));
        a.addButtonActions(all);
        return all;
    }

    private String nameOf(String action) {
        for (String[] s : actions()) if (s[0].equals(action)) return s[1];
        return "An add-on that is gone";
    }

    void remoteButtons() {
        new Panel(a, "Remote buttons").message("Gives the spare buttons of your remote something to do, such as the numbers or the colored ones.").rows(rows -> {
            for (int i = 0; i < buttons.size(); i++) {
                int key = buttons.keyAt(i);
                rows.add(new Panel.Row(nameOf(key), () -> chooseAction(key)).value(nameOf(buttons.valueAt(i))).extra("Remove", () -> {
                    buttons.remove(key);
                    saveButtons();
                }));
            }
            rows.add(new Panel.Row("+ Choose a button\u2026", this::learn));
            rows.add(new Panel.Row("Close", null));
        }).show();
    }

    /** The ones that are needed to get around, or out of here again. */
    private static boolean isFixed(int key) {
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_NUMPAD_ENTER: case KeyEvent.KEYCODE_BACK: case KeyEvent.KEYCODE_HOME:
            case KeyEvent.KEYCODE_VOLUME_UP: case KeyEvent.KEYCODE_VOLUME_DOWN: case KeyEvent.KEYCODE_VOLUME_MUTE: case KeyEvent.KEYCODE_POWER: case KeyEvent.KEYCODE_UNKNOWN:
                return true;
            default: return KeyEvent.isModifierKey(key);
        }
    }

    private void learn() {
        Panel p = new Panel(a, "Press the button").message("Press the button you want to use. If nothing happens, your TV keeps it for itself.\n\nBack cancels.");
        p.keys(e -> {
            int key = e.getKeyCode();
            if (isFixed(key)) return false;
            if (e.getAction() == KeyEvent.ACTION_UP) {
                p.dismiss();
                chooseAction(key);
            }
            return true;
        });
        p.show();
    }

    private void chooseAction(int key) {
        new Panel(a, "What should " + nameOf(key) + " do?").rows(rows -> {
            for (String[] s : actions()) rows.add(new Panel.Row(s[1], () -> {
                buttons.put(key, s[0]);
                saveButtons();
                remoteButtons();
            }).value(s[0].equals(buttons.get(key)) ? "\u25CF" : null));
        }).show();
    }

    // ---- the phone as a touchpad ----

    private float padY;

    /** "m 12 -3" moves, "s 0 40" scrolls, "t" presses, "h" holds, "k back" is a button. */
    void pad(String said, Tab.Reply answer) {
        answer.on("");
        String[] w = said.trim().split(" ");
        Panel p = Panel.showing();
        switch (w[0]) {
            case "m": case "s":
                if (w.length < 3) return;
                float dx = number(w[1]), dy = number(w[2]);
                if (p != null) { // a menu has no pointer, so the finger moves its highlight
                    padY += dy;
                    for (int step = Ui.dp(a, 26); Math.abs(padY) >= step; padY -= Math.signum(padY) * step) press(padY < 0 ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN, 0);
                } else if (w[0].equals("m")) {
                    if (!store.cursorMode) a.cursorMode();
                    a.remote.nudge(dx, dy);
                } else a.scrollPage(a.remote.x, a.remote.y, -dx, -dy);
                return;
            case "t": press(KeyEvent.KEYCODE_DPAD_CENTER, 0); return;
            case "h": press(KeyEvent.KEYCODE_DPAD_CENTER, 700); return;
            case "k":
                String k = w.length > 1 ? w[1] : "";
                if (k.equals("back")) press(KeyEvent.KEYCODE_BACK, 0);
                else if (k.equals("menu")) press(KeyEvent.KEYCODE_MENU, 0);
                else if (k.equals("home")) {
                    if (p != null) p.cancel();
                    a.home();
                }
                return;
            default:
        }
    }

    /**
     * The menus of the TV, to read and press on the phone: "" asks what is on screen, "open menu" and "open bookmarks"
     * open one, "row 3 Title" presses, "less" and "more" change a value, "text abc" fills in the box, "close" closes.
     */
    void panel(String said, Tab.Reply answer) {
        JSONObject out = new JSONObject();
        try {
            if (!store.phoneCode.equals(prefs.getString("phone_menus", null))) {
                // Until now nothing of what is on the TV went to a phone, so someone at the TV has to agree.
                if (said.startsWith("open") && Panel.showing() == null) Panel.ask(a, "Show the menus on your phone?",
                        "Your phone can then change settings and edit bookmarks. It shows the same menus as the TV, also your bookmarks and history.", "Allow", () -> {
                            prefs.edit().putString("phone_menus", store.phoneCode).apply();
                            a.menu();
                        });
                answer.on(out.put("ask", true).toString());
                return;
            }
            Panel p = Panel.showing();
            String[] w = said.split(" ", 3);
            if (said.startsWith("open")) {
                if (p != null) p.cancel();
                if (said.endsWith("bookmarks")) a.bookmarks();
                else a.menu();
            } else if (p != null && w[0].equals("close")) p.cancel();
            else if (p != null && w[0].equals("text")) p.submit(said.substring(Math.min(5, said.length())));
            else if (p != null && w.length == 3 && w[1].matches("[0-9]{1,4}")) p.press(w[0], Integer.parseInt(w[1]), w[2]);
            p = Panel.showing();
            answer.on((p == null ? out : p.describe()).toString());
        } catch (JSONException e) {
            answer.on("{}");
        }
    }

    private static float number(String s) {
        try {
            float f = Float.parseFloat(s);
            return f > -3000 && f < 3000 ? f : 0; // also not for "NaN"
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void press(int key, int holdMs) {
        send(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        Runnable up = () -> send(new KeyEvent(KeyEvent.ACTION_UP, key));
        if (holdMs > 0) a.handler.postDelayed(up, holdMs);
        else up.run();
    }

    private void send(KeyEvent e) {
        Panel p = Panel.showing();
        if (show.isOpen()) show.key(e);
        else if (p != null) p.dispatchKeyEvent(e);
        else a.dispatchKeyEvent(e);
    }

    // ---- the first time ----

    /** Once, and only on a new install: whoever updates knows their way around. */
    void tourIfNew() {
        if (on("toured")) return;
        set("toured", true);
        try {
            android.content.pm.PackageInfo i = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            if (i.firstInstallTime != i.lastUpdateTime) return;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return;
        }
        a.handler.postDelayed(() -> { if (!a.isFinishing() && Panel.showing() == null && !a.fullscreen) tour(0); }, 1500);
    }

    private static final String[][] TOUR_TV = {
            {"Welcome", "PanGalactic Monkey turns your remote into a mouse. This takes half a minute."},
            {"Getting around", "The arrows move the cursor, and it scrolls at the edges of the screen.\n\nOK clicks. Hold OK on a link or a picture for more.\n\nPlay/Pause switches to jumping from link to link."},
            {"The bar on top", "Hold Back to type an address or search.\n\nThe Menu button has bookmarks, tabs and every setting."},
            {"Type on your phone", "Your phone can be the keyboard and the touchpad. In the menu, choose Phone and Send to TV."}};
    private static final String[][] TOUR_TOUCH = {
            {"Welcome", "This takes half a minute."},
            {"Getting around", "Slide sideways over the address bar to change tabs.\n\nPull a page down to load it again.\n\nHold a link or a picture for more."},
            {"Make it yours", "The menu has themes, dark pages and Firefox add-ons. It can also put the address bar at the bottom."},
            {"Your devices", "Sync keeps your bookmarks the same on your devices, without an account. It is in the menu."}};

    void tour(int step) {
        String[][] all = Kind.TOUCH ? TOUR_TOUCH : TOUR_TV;
        new Panel(a, all[step][0]).message(all[step][1]).rows(rows -> {
            boolean last = step == all.length - 1;
            rows.add(new Panel.Row(last ? "Start browsing" : "Next", last ? a::toured : () -> tour(step + 1)).value(step + 1 + " of " + all.length));
            if (last) rows.add(new Panel.Row("Theme\u2026", a::theme));
            else rows.add(new Panel.Row("Skip", a::toured));
        }).show();
    }
}
