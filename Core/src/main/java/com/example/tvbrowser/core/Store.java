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
 * <p>Everything is read from disk once and then served from memory. History lives in its own file
 * because it changes on every page.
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

    private static Store instance;

    private final SharedPreferences prefs;
    private final SharedPreferences historyPrefs;
    public final List<Link> bookmarks;
    public final List<String> folders = new ArrayList<>();
    public final List<Link> history;
    public final List<Download> downloads = new ArrayList<>();

    public String home, search, agent, customAgent;
    public float cursorSpeed, scrollSpeed;
    public boolean javascript, desktop, cursorMode, cursorAutoHide;
    public float zoom;
    public String downloadDir;

    public static synchronized Store get(Context c) {
        if (instance == null) instance = new Store(c.getApplicationContext());
        return instance;
    }

    private Store(Context c) {
        prefs = c.getSharedPreferences("monkey", Context.MODE_PRIVATE);
        historyPrefs = c.getSharedPreferences("monkey_history", Context.MODE_PRIVATE);

        home = prefs.getString("home", DEFAULT_HOME);
        cursorSpeed = clamp(prefs.getFloat("cursor_speed", CURSOR_DEFAULT), CURSOR_MIN, CURSOR_MAX);
        scrollSpeed = clamp(prefs.getFloat("scroll_speed", SCROLL_DEFAULT), SCROLL_MIN, SCROLL_MAX);
        javascript = prefs.getBoolean("javascript", true);
        desktop = prefs.getBoolean("desktop", false);
        cursorMode = prefs.getBoolean("cursor_mode", true);
        cursorAutoHide = prefs.getBoolean("cursor_auto_hide", true);
        zoom = prefs.getFloat("zoom", 1f);
        search = prefs.getString("search", SearchEngines.DEFAULT);
        agent = prefs.getString("agent", UserAgents.SILK);
        customAgent = prefs.getString("custom_agent", "");
        downloadDir = prefs.getString("download_dir", null);
        bookmarks = readLinks(prefs.getString("bookmarks", "[]"));
        try {
            JSONArray a = new JSONArray(prefs.getString("folders", "[]"));
            for (int i = 0; i < a.length(); i++) addFolder(a.getString(i));
        } catch (JSONException ignored) { }
        history = readLinks(historyPrefs.getString("history", "[]"));
        readDownloads(prefs.getString("downloads", "[]"));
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
                .putFloat("zoom", zoom)
                .putString("search", search)
                .putString("agent", agent)
                .putString("custom_agent", customAgent)
                .putString("download_dir", downloadDir)
                .apply();
    }

    /** For the backup file. The download folder stays out: another device may not have it. */
    JSONObject settings() throws JSONException {
        return new JSONObject().put("home", home).put("search", search).put("agent", agent)
                .put("custom_agent", customAgent).put("cursor_speed", cursorSpeed).put("scroll_speed", scrollSpeed)
                .put("javascript", javascript).put("desktop", desktop).put("cursor_mode", cursorMode)
                .put("cursor_auto_hide", cursorAutoHide).put("zoom", zoom);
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
        zoom = clamp((float) o.optDouble("zoom", zoom), 0.5f, 3f);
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

    public void visited(String title, String url) {
        if (url == null || !url.startsWith("http")) return;
        if (!history.isEmpty() && history.get(0).url.equals(url)) {
            if (title == null || title.isEmpty() || title.equals(history.get(0).title)) return;
            history.get(0).title = title;
        } else {
            history.add(0, new Link(title, url));
            while (history.size() > MAX_HISTORY) history.remove(history.size() - 1);
        }
        saveHistory();
    }

    public void saveHistory() {
        historyPrefs.edit().putString("history", linksToJson(history).toString()).apply();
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
