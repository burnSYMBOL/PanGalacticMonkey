package com.example.tvbrowser.core;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Settings, bookmarks, history and the download list.
 *
 * <p>Everything is read from disk once and then served from memory. History lives in its own file because it changes
 * on every page. It is read when first needed, and written a while after a page or when the app is left.
 */
public final class Store {
    public static final String DEFAULT_HOME = "https://burnsymbol.com";
    private static final int MAX_HISTORY = 200;

    public static final float CURSOR_MIN = 2, CURSOR_MAX = 60, CURSOR_DEFAULT = 10;
    public static final float SCROLL_MIN = 5, SCROLL_MAX = 200, SCROLL_DEFAULT = 20;

    public static final class Link {
        public String title, url;
        /** Bookmarks only: the folder it is in, and the file name of a picture chosen for its tile. */
        public String folder, image;

        public Link(String title, String url) {
            this.title = title == null || title.isEmpty() ? url : title;
            this.url = url;
        }
    }

    public static final class Download {
        public long id;
        public String name, path, status;
    }

    /** What someone chose for one site only. Null means the same as everywhere else. */
    public static final class Site {
        String agent;
        Boolean desktop, javascript;
        Float zoom;

        boolean isEmpty() { return agent == null && desktop == null && javascript == null && zoom == null; }
    }

    /** The settings that count for one page: the site's own where it has them, the normal ones elsewhere. */
    public static final class Look {
        public String agent, customAgent;
        public boolean desktop, javascript;
        public float zoom;
        /** Someone chose something for this site. */
        public boolean own;

        /** Pages with the same key can follow each other without the engine being told anything. */
        public String key() { return agent + '|' + desktop + '|' + javascript; }
    }

    private static Store instance;

    private final Context context;
    private final SharedPreferences prefs;
    public final List<Link> bookmarks;
    public final List<String> folders = new ArrayList<>();
    private List<Link> history;
    private boolean historyChanged;
    public final List<Download> downloads = new ArrayList<>();

    public String home, search, agent, customAgent;
    public float cursorSpeed, scrollSpeed;
    public boolean javascript, desktop, cursorMode, cursorAutoHide, keepBar;
    /** The buttons of the top bar in their order, see {@link TopBar#arrange}. */
    String bar;
    public float zoom;
    public String downloadDir;
    /** Settings by site, under the host name without "www." */
    final java.util.Map<String, Site> sites = new java.util.TreeMap<>();
    /** Gives up some comfort to stay alive on devices with little memory. On by itself on the smallest. */
    public boolean lowMemory;
    /** Light bars and menus, and the colour of the highlight. */
    boolean light;
    public boolean light() { return light; }
    int accent;
    /** The phone link, its secret code, and the newest version that was found. */
    boolean phone, updates;
    String phoneCode, updateVersion, updateFile, updateShown;
    long updateChecked;

    public static synchronized Store get(Context c) {
        if (instance == null) instance = new Store(c.getApplicationContext());
        return instance;
    }

    private Store(Context c) {
        context = c;
        prefs = c.getSharedPreferences("monkey", Context.MODE_PRIVATE);

        home = prefs.getString("home", DEFAULT_HOME);
        cursorSpeed = clamp(prefs.getFloat("cursor_speed", CURSOR_DEFAULT), CURSOR_MIN, CURSOR_MAX);
        scrollSpeed = clamp(prefs.getFloat("scroll_speed", SCROLL_DEFAULT), SCROLL_MIN, SCROLL_MAX);
        javascript = prefs.getBoolean("javascript", true);
        desktop = prefs.getBoolean("desktop", false);
        cursorMode = prefs.getBoolean("cursor_mode", true);
        cursorAutoHide = prefs.getBoolean("cursor_auto_hide", true);
        keepBar = prefs.getBoolean("keep_bar", Kind.TOUCH);
        bar = prefs.getString("bar", TopBar.ORDER);
        zoom = prefs.getFloat("zoom", 1f);
        light = prefs.getBoolean("light", false);
        accent = Theme.current(prefs.getInt("accent", Theme.DEFAULT_ACCENT));
        search = prefs.getString("search", SearchEngines.DEFAULT);
        agent = prefs.getString("agent", Kind.TOUCH ? UserAgents.OWN : UserAgents.SILK);
        customAgent = prefs.getString("custom_agent", "");
        downloadDir = prefs.getString("download_dir", null);
        // Chunky's engine is the heavy one, so there it is on until the person turns it off.
        lowMemory = prefs.getBoolean("low_memory", c.getPackageName().endsWith(".chunky"));
        phone = prefs.getBoolean("phone", false);
        phoneCode = prefs.getString("phone_code", null);
        updates = prefs.getBoolean("updates", true);
        updateChecked = prefs.getLong("update_checked", 0);
        updateVersion = prefs.getString("update_version", "0");
        updateFile = prefs.getString("update_file", null);
        updateShown = prefs.getString("update_shown", "");
        try {
            readSites(new JSONObject(prefs.getString("sites", "{}")));
        } catch (JSONException ignored) { }
        bookmarks = readLinks(prefs.getString("bookmarks", "[]"));
        try {
            JSONArray a = new JSONArray(prefs.getString("folders", "[]"));
            for (int i = 0; i < a.length(); i++) addFolder(a.getString(i));
        } catch (JSONException ignored) { }
        readDownloads(prefs.getString("downloads", "[]"));
        String old = prefs.getString("carried", null); // up to 3.2.0
        if (old != null) {
            carriedFile().edit().putString("carried", old).apply();
            prefs.edit().remove("carried").apply();
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    public void saveSettings() {
        prefs.edit()
                .putString("home", home)
                .putFloat("cursor_speed", cursorSpeed = clamp(cursorSpeed, CURSOR_MIN, CURSOR_MAX))
                .putFloat("scroll_speed", scrollSpeed = clamp(scrollSpeed, SCROLL_MIN, SCROLL_MAX))
                .putBoolean("javascript", javascript)
                .putBoolean("desktop", desktop)
                .putBoolean("cursor_mode", cursorMode)
                .putBoolean("cursor_auto_hide", cursorAutoHide)
                .putBoolean("keep_bar", keepBar)
                .putString("bar", bar)
                .putFloat("zoom", zoom)
                .putBoolean("light", light)
                .putInt("accent", accent)
                .putString("search", search)
                .putString("agent", agent)
                .putString("custom_agent", customAgent)
                .putString("download_dir", downloadDir)
                .putString("sites", sitesToJson().toString())
                .putBoolean("phone", phone)
                .putString("phone_code", phoneCode)
                .putBoolean("updates", updates)
                .apply();
    }

    /** Whether the tabs of last time come back. Only the one on screen loads, the others when looked at. */
    boolean keepTabs() { return prefs.getBoolean("keep_tabs", Kind.TOUCH); }

    void keepTabs(boolean on) { prefs.edit().putBoolean("keep_tabs", on).remove("open_tabs").apply(); }

    /** What was open when the app was last left. */
    List<Link> openTabs() { return readLinks(prefs.getString("open_tabs", "[]")); }

    void openTabs(List<Link> open) { prefs.edit().putString("open_tabs", linksToJson(open).toString()).apply(); }

    void setLowMemory(boolean on) {
        lowMemory = on;
        prefs.edit().putBoolean("low_memory", on).apply();
    }

    /** Until the person chooses, it is as given. */
    public boolean fixVideoColors(boolean otherwise) { return prefs.getBoolean("fix_video_colors", otherwise); }

    public boolean darkPages() { return prefs.getBoolean("dark_pages", false); }

    void setDarkPages(boolean on) { prefs.edit().putBoolean("dark_pages", on).apply(); }

    /** On until the person turns it off, except on phones: no 4K, no 60 frames a second and no AV1. */
    public boolean smootherVideos() { return prefs.getBoolean("smoother_videos", !Kind.TOUCH); }

    public void setSmootherVideos(boolean on) { prefs.edit().putBoolean("smoother_videos", on).apply(); }

    public boolean matchRate() { return prefs.getBoolean("match_rate", false); }

    public void setMatchRate(boolean on) { prefs.edit().putBoolean("match_rate", on).apply(); }

    public boolean frameCounter() { return prefs.getBoolean("frame_counter", false); }

    public void setFrameCounter(boolean on) { prefs.edit().putBoolean("frame_counter", on).apply(); }

    public boolean skipSponsors() { return prefs.getBoolean("skip_sponsors", false); }

    public void setSkipSponsors(boolean on) { prefs.edit().putBoolean("skip_sponsors", on).apply(); }

    public boolean translates() { return prefs.getBoolean("translate", false); }

    public void setTranslates(boolean on) { prefs.edit().putBoolean("translate", on).apply(); }

    /** The language someone chose to read in, or null for the device's own. */
    public String translateTo() { return prefs.getString("translate_to", null); }

    public void setTranslateTo(String language) { prefs.edit().putString("translate_to", language).apply(); }

    public boolean lowPower() { return prefs.getBoolean("low_power", true); }

    public void setLowPower(boolean on) { prefs.edit().putBoolean("low_power", on).apply(); }

    public boolean smallWindow() { return prefs.getBoolean("small_window", false); }

    public void setSmallWindow(boolean on) { prefs.edit().putBoolean("small_window", on).apply(); }

    /** Phones only. */
    boolean barBelow() { return prefs.getBoolean("bar_below", false); }

    void barBelow(boolean on) { prefs.edit().putBoolean("bar_below", on).apply(); }

    boolean pullReloads() { return prefs.getBoolean("pull_reloads", true); }

    void pullReloads(boolean on) { prefs.edit().putBoolean("pull_reloads", on).apply(); }

    public void setFixVideoColors(boolean on) { prefs.edit().putBoolean("fix_video_colors", on).apply(); }

    synchronized void saveUpdate(String version, String file) {
        updateVersion = version;
        updateFile = file;
        updateChecked = System.currentTimeMillis();
        prefs.edit().putString("update_version", version).putString("update_file", file)
                .putLong("update_checked", updateChecked).apply();
    }

    void updateShown(String version) {
        updateShown = version;
        prefs.edit().putString("update_shown", version).apply();
    }

    // ---- settings per site ----

    static String siteOf(String url) {
        if (url == null || !url.startsWith("http")) return "";
        String host = Urls.host(url);
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    public Look look(String url) {
        Site s = sites.isEmpty() ? null : sites.get(siteOf(url));
        Look l = new Look();
        l.own = s != null;
        l.customAgent = customAgent;
        l.agent = s != null && s.agent != null ? s.agent : agent;
        l.desktop = s != null && s.desktop != null ? s.desktop : desktop;
        l.javascript = s != null && s.javascript != null ? s.javascript : javascript;
        l.zoom = s != null && s.zoom != null ? s.zoom : zoom;
        return l;
    }

    /** Choosing what is already normal takes the site's own setting away again. */
    void setSite(String host, String agent, Boolean desktop, Boolean javascript, Float zoom) {
        Site s = new Site();
        s.agent = agent == null || agent.equals(this.agent) ? null : agent;
        s.desktop = desktop == null || desktop == this.desktop ? null : desktop;
        s.javascript = javascript == null || javascript == this.javascript ? null : javascript;
        s.zoom = zoom == null || zoom == this.zoom ? null : zoom;
        if (s.isEmpty()) sites.remove(host);
        else sites.put(host, s);
        saveSettings();
    }

    private JSONObject sitesToJson() {
        JSONObject all = new JSONObject();
        for (java.util.Map.Entry<String, Site> e : sites.entrySet()) {
            Site s = e.getValue();
            try {
                all.put(e.getKey(), new JSONObject().putOpt("agent", s.agent).putOpt("desktop", s.desktop)
                        .putOpt("javascript", s.javascript).putOpt("zoom", s.zoom));
            } catch (JSONException ignored) { }
        }
        return all;
    }

    private void readSites(JSONObject all) {
        for (java.util.Iterator<String> i = all.keys(); i.hasNext(); ) {
            String host = i.next();
            JSONObject o = all.optJSONObject(host);
            if (o == null) continue;
            Site s = new Site();
            if (o.has("agent")) s.agent = o.optString("agent");
            if (o.has("desktop")) s.desktop = o.optBoolean("desktop");
            if (o.has("javascript")) s.javascript = o.optBoolean("javascript", true);
            if (o.has("zoom")) s.zoom = clamp((float) o.optDouble("zoom", 1), 0.5f, 3f);
            if (!s.isEmpty()) sites.put(host, s);
        }
    }

    /** What the last restored backup held for other editions. */
    JSONObject carried() {
        try {
            return new JSONObject(carriedFile().getString("carried", "{}"));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    void carry(JSONObject o) { carriedFile().edit().putString("carried", o.toString()).apply(); }

    /** Its own, because it can be large, and the settings are read at every start and written whole. */
    private SharedPreferences carriedFile() { return context.getSharedPreferences("monkey_carried", Context.MODE_PRIVATE); }

    /** For the backup file. The download folder stays out: another device may not have it. */
    JSONObject settings() throws JSONException {
        JSONObject o = carried().optJSONObject("settings");
        return (o == null ? new JSONObject() : o).put("home", home).put("search", search).put("agent", agent)
                .put("custom_agent", customAgent).put("cursor_speed", cursorSpeed).put("scroll_speed", scrollSpeed)
                .put("javascript", javascript).put("desktop", desktop).put("cursor_mode", cursorMode)
                .put("cursor_auto_hide", cursorAutoHide).put("keep_bar", keepBar).put("bar", bar).put("zoom", zoom)
                .put("light", light).put("accent", Theme.code(accent))
                .put("keep_tabs", keepTabs()).put("skip_sponsors", skipSponsors()).put("dark_pages", darkPages())
                .put("sites", sitesToJson());
    }

    void applySettings(JSONObject o) {
        String h = o.optString("home", home);
        if (h.equals(Urls.START) || h.startsWith("http")) home = h;
        String s = o.optString("search", search);
        if (SearchEngines.isValid(s)) search = s;
        agent = o.optString("agent", agent);
        customAgent = o.optString("custom_agent", customAgent).replaceAll("[\\r\\n]", "");
        cursorSpeed = (float) o.optDouble("cursor_speed", cursorSpeed);
        scrollSpeed = (float) o.optDouble("scroll_speed", scrollSpeed);
        javascript = o.optBoolean("javascript", javascript);
        desktop = o.optBoolean("desktop", desktop);
        cursorMode = o.optBoolean("cursor_mode", cursorMode);
        cursorAutoHide = o.optBoolean("cursor_auto_hide", cursorAutoHide);
        keepBar = o.optBoolean("keep_bar", keepBar);
        bar = o.optString("bar", bar);
        zoom = clamp((float) o.optDouble("zoom", zoom), 0.5f, 3f);
        light = o.optBoolean("light", light);
        Integer color = Theme.parse(o.optString("accent"));
        if (color != null) accent = Theme.current(color);
        if (o.optBoolean("keep_tabs", keepTabs()) != keepTabs()) keepTabs(!keepTabs());
        setSkipSponsors(o.optBoolean("skip_sponsors", skipSponsors()));
        setDarkPages(o.optBoolean("dark_pages", darkPages()));
        if (o.optJSONObject("sites") != null) readSites(o.optJSONObject("sites"));
        saveSettings();
    }

    // ---- bookmarks ----

    public void addFolder(String name) {
        if (!name.isEmpty() && !folders.contains(name)) folders.add(name);
    }

    List<Link> inFolder(String name) {
        List<Link> out = new ArrayList<>();
        for (Link b : bookmarks) if (name == null ? b.folder == null : name.equals(b.folder)) out.add(b);
        return out;
    }

    public Link bookmark(String url) {
        for (Link b : bookmarks) if (b.url.equals(url)) return b;
        return null;
    }

    public void saveBookmarks() {
        prefs.edit().putString("bookmarks", linksToJson(bookmarks).toString())
                .putString("folders", new JSONArray(folders).toString()).apply();
    }

    // ---- history ----

    private SharedPreferences historyFile() { return context.getSharedPreferences("monkey_history", Context.MODE_PRIVATE); }

    /** The newest first. */
    List<Link> history() {
        if (history == null) history = readLinks(historyFile().getString("history", "[]"));
        return history;
    }

    /** Only in memory. See keepHistory(). */
    void visited(String title, String url) {
        List<Link> history = history();
        if (!history.isEmpty() && history.get(0).url.equals(url)) {
            if (title == null || title.isEmpty() || title.equals(history.get(0).title)) return;
            history.get(0).title = title;
        } else {
            history.add(0, new Link(title, url));
            while (history.size() > MAX_HISTORY) history.remove(history.size() - 1);
        }
        historyChanged = true;
    }

    /** Writes down what visited() added. */
    void keepHistory() { if (historyChanged) saveHistory(); }

    void saveHistory() {
        historyChanged = false;
        historyFile().edit().putString("history", linksToJson(history()).toString()).apply();
    }

    // ---- downloads ----

    public void saveDownloads() {
        JSONArray a = new JSONArray();
        for (Download d : downloads) {
            try {
                a.put(new JSONObject().put("id", d.id).put("name", d.name)
                        .put("path", d.path).put("status", d.status));
            } catch (JSONException ignored) { }
        }
        prefs.edit().putString("downloads", a.toString()).apply();
    }

    private void readDownloads(String json) {
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Download d = new Download();
                d.id = o.optLong("id", -1);
                d.name = o.optString("name", "file");
                d.path = o.optString("path");
                d.status = o.optString("status", "failed");
                // Our own transfers do not survive the app being closed.
                if (d.id < 0 && d.status.equals("downloading")) d.status = "failed";
                downloads.add(d);
            }
        } catch (JSONException ignored) { }
    }

    // ---- json ----

    private static List<Link> readLinks(String json) {
        try {
            return linksFromJson(new JSONArray(json));
        } catch (JSONException e) {
            return new ArrayList<>();
        }
    }

    static List<Link> linksFromJson(JSONArray a) {
        List<Link> out = new ArrayList<>();
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Link l = new Link(o.optString("title", o.optString("name")), o.optString("url"));
            if (o.has("folder")) l.folder = o.optString("folder");
            if (o.has("image")) l.image = o.optString("image");
            out.add(l);
        }
        return out;
    }

    static JSONArray linksToJson(List<Link> links) {
        JSONArray a = new JSONArray();
        for (Link l : links) {
            try {
                a.put(new JSONObject().put("title", l.title).put("url", l.url)
                        .putOpt("folder", l.folder).putOpt("image", l.image));
            } catch (JSONException ignored) { }
        }
        return a;
    }
}
