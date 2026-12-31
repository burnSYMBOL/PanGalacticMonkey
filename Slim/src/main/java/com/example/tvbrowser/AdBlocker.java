package com.example.tvbrowser;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.webkit.ServiceWorkerClient;
import android.webkit.ServiceWorkerController;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;

import com.example.tvbrowser.core.Http;
import com.example.tvbrowser.core.Store;
import com.example.tvbrowser.core.Urls;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Keeps the filter lists on disk, refreshes them now and then, and answers for every request. */
final class AdBlocker {
    private static final String COOKIES = "https://secure.fanboy.co.nz/fanboy-cookiemonster.txt";
    static final String[][] PRESETS = {
            {"EasyList", "https://easylist.to/easylist/easylist.txt"},
            {"EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt"},
            {"Fanboy Annoyances", "https://easylist.to/easylist/fanboy-annoyance.txt"},
            {"AdGuard Mobile", "https://filters.adtidy.org/extension/chromium/filters/11.txt"},
            {"Cookie pop-ups", COOKIES},
            {"NoCoin", "https://filters.adtidy.org/extension/chromium/filters/242.txt"},
    };
    private static final long REFRESH_MS = 3 * 24 * 3600_000L;
    /** The first page's pictures and scripts wait this long at most for the filters. */
    private static final long WAIT_MS = 1500;

    private final Context context;
    private final SharedPreferences prefs;
    private final File dir;
    private final Set<String> lists;
    private final Set<String> trusted;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicInteger generation = new AtomicInteger();

    // Read from WebView's network threads.
    private volatile FilterEngine engine = new FilterEngine();
    private volatile boolean enabled;
    private volatile Set<String> trustedNow;
    private final CountDownLatch loaded = new CountDownLatch(1);
    final AtomicInteger blockedCount = new AtomicInteger();

    AdBlocker(Context c) {
        context = c;
        prefs = c.getSharedPreferences("adblock_prefs", Context.MODE_PRIVATE);
        dir = new File(c.getFilesDir(), "filters");
        dir.mkdirs();
        enabled = prefs.getBoolean("adblock_enabled", true);
        lists = new HashSet<>(prefs.getStringSet("filter_urls", Collections.singleton(PRESETS[0][1])));
        trusted = new HashSet<>(prefs.getStringSet("whitelist", Collections.emptySet()));
        trustedNow = new HashSet<>(trusted);
        // Its own thread, because the shared ones run at low priority and the first page needs this now.
        List<String> urls = lists();
        int mine = generation.incrementAndGet();
        new Thread(() -> {
            try {
                parse(urls, mine);
            } finally {
                loaded.countDown();
            }
            // Not while the first page loads, unless a list isn't there at all.
            boolean all = true;
            for (String url : urls) all &= fileFor(url).exists();
            ui.postDelayed(() -> Http.IO.execute(() -> refresh(urls, mine)), all ? 60_000 : 0);
        }, "monkey-filters").start();
    }

    boolean isEnabled() { return enabled; }

    void setEnabled(boolean on) {
        enabled = on;
        prefs.edit().putBoolean("adblock_enabled", on).apply();
    }

    List<String> lists() { return sorted(lists); }
    List<String> trustedSites() { return sorted(trusted); }
    int ruleCount() { return engine.size(); }

    private static List<String> sorted(Set<String> s) {
        List<String> l = new ArrayList<>(s);
        Collections.sort(l);
        return l;
    }

    static String nameOf(String url) {
        for (String[] p : PRESETS) if (p[1].equals(url)) return p[0];
        return url.substring(url.lastIndexOf('/') + 1);
    }

    void addList(String url, Runnable done) {
        lists.add(url);
        saveLists(done);
    }

    void addLists(List<String> urls) {
        for (String u : urls) if (u.startsWith("http")) lists.add(u);
        saveLists(null);
    }

    void removeList(String url, Runnable done) {
        lists.remove(url);
        fileFor(url).delete();
        saveLists(done);
    }

    private void saveLists(Runnable done) {
        prefs.edit().putStringSet("filter_urls", new HashSet<>(lists))
                .putBoolean("adblock_initialized", true).apply();
        rebuild(done);
    }

    boolean isTrusted(String host) { return trusted.contains(host); }

    void setTrusted(String host, boolean yes) {
        if (yes) trusted.add(host);
        else trusted.remove(host);
        trustedNow = new HashSet<>(trusted);
        prefs.edit().putStringSet("whitelist", new HashSet<>(trusted)).apply();
    }

    private File fileFor(String url) {
        return new File(dir, Integer.toHexString(url.hashCode()) + ".txt");
    }

    /** Uses the saved copies at once, then downloads what is missing or old. */
    private void rebuild(Runnable done) {
        int mine = generation.incrementAndGet();
        List<String> urls = lists();
        Http.IO.execute(() -> {
            parse(urls, mine);
            refresh(urls, mine);
            if (done != null) ui.post(done);
        });
    }

    private void refresh(List<String> urls, int mine) {
        boolean changed = false;
        for (String url : urls) {
            File f = fileFor(url);
            if (System.currentTimeMillis() - f.lastModified() < REFRESH_MS) continue;
            changed |= download(url, f);
        }
        if (!changed) return;
        parse(urls, mine);
        popups = null;
    }

    /** Different whenever a list was added, removed or downloaded again. */
    private long stampOf(List<String> urls) {
        long h = 17;
        for (String url : urls) {
            File f = fileFor(url);
            h = ((h * 31 + url.hashCode()) * 31 + f.length()) * 31 + f.lastModified();
        }
        return h;
    }

    private synchronized void parse(List<String> urls, int mine) {
        if (mine != generation.get()) return; // the lists changed while this one waited
        long t = System.currentTimeMillis(), stamp = stampOf(urls);
        File prepared = new File(dir, "prepared");
        FilterEngine next = null;
        if (prepared.exists()) {
            try {
                next = FilterEngine.load(Http.bytes(new FileInputStream(prepared)), stamp);
            } catch (IOException e) {
                Log.w("Monkey", "prepared filters", e);
            }
        }
        boolean quick = next != null;
        if (!quick) {
            next = new FilterEngine();
            for (String url : urls) {
                File f = fileFor(url);
                if (!f.exists()) continue;
                try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"), 65536)) {
                    next.read(in);
                } catch (IOException e) {
                    Log.w("Monkey", "filter list", e);
                }
            }
        }
        if (mine == generation.get()) engine = next;
        Log.i("Monkey", "ad filters: " + next.size() + " rules in " + (System.currentTimeMillis() - t) + " ms"
                + (quick ? " (prepared)" : ""));
        if (!quick) save(next, prepared, stamp);
    }

    private static void save(FilterEngine e, File to, long stamp) {
        File part = new File(to.getPath() + ".part");
        try {
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(part), 65536))) {
                e.save(out, stamp);
            }
            if (!part.renameTo(to)) throw new IOException("can't rename");
        } catch (IOException x) {
            Log.w("Monkey", "prepared filters", x);
            part.delete();
        }
    }

    private static boolean download(String url, File to) {
        File part = new File(to.getPath() + ".part");
        try {
            HttpURLConnection c = Http.open(url);
            try {
                if (c.getResponseCode() != 200) return false;
                // Straight to the disk: some lists have several MB.
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
                    byte[] some = new byte[16384];
                    for (int n; (n = in.read(some)) > 0; ) out.write(some, 0, n);
                }
            } finally {
                c.disconnect();
            }
            return part.renameTo(to);
        } catch (Exception e) {
            Log.w("Monkey", "can't fetch " + url + ": " + e);
            return false;
        }
    }

    // ---- YouTube, whose adverts no filter list can stop ----

    private static final String[] YOUTUBE = {"www.youtube.com", "m.youtube.com", "music.youtube.com", "tv.youtube.com",
            "www.youtube-nocookie.com", "www.youtubekids.com"};

    /** Puts youtube.js into YouTube's pages, unless adverts are allowed there. */
    Glue.Script attach(WebView w, Glue.Script old) {
        if (old != null) old.remove();
        if (!Glue.startsScripts()) return null;
        Set<String> pages = new HashSet<>();
        String js = skips();
        for (String host : YOUTUBE) if (cleansYoutube(host) || !js.isEmpty()) pages.add("https://" + host);
        if (pages.isEmpty()) return null;
        return Glue.addScript(w, js + (enabled ? unlessTrusted(youtube()) : ""), pages);
    }

    /** Older WebViews can't run scripts at the start of a page, so they get it as early as possible. */
    void pageStarted(WebView w, String host) {
        if (Glue.startsScripts()) return;
        for (String h : YOUTUBE) if (h.equals(host)) w.evaluateJavascript(skips() + (cleansYoutube(h) ? youtube() : ""), null);
    }

    private String youtube() { return Http.asset(context, "youtube/youtube.js"); }

    /** Off until someone turns it on. */
    private String skips() { return Store.get(context).skipSponsors() ? Http.asset(context, "sponsor/sponsor.js") : ""; }

    private boolean cleansYoutube(String host) { return enabled && !trusted.contains(host); }

    private String unlessTrusted(String js) { return "if(" + new JSONArray(trustedNow) + ".indexOf(location.hostname)<0){" + js + "}"; }

    // ---- cookie pop-ups ----

    /**
     * Requests can be stopped, but most of these pop-ups are part of the page. The list names them, so a style sheet
     * hides them. Only made while someone has that list on.
     */
    Glue.Script hidePopups(WebView w, Glue.Script old) {
        if (old != null) old.remove();
        if (!enabled || !Glue.startsScripts() || !lists.contains(COOKIES)) return null;
        if (popups == null) {
            StringBuilder all = new StringBuilder(), sites = new StringBuilder();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(fileFor(COOKIES)), "UTF-8"), 65536)) {
                for (String line; (line = in.readLine()) != null; ) {
                    int at = line.indexOf('#');
                    if (at < 0) continue;
                    if (line.startsWith("##")) all.append(line, 2, line.length()).append('\n');
                    else if (line.startsWith("##", at) || line.startsWith("#@#", at)) sites.append(line).append('\n');
                }
            } catch (IOException e) { // not downloaded yet
                return null;
            }
            popups = Http.asset(context, "popups.js").replace("__ALL__", JSONObject.quote(all.toString()))
                    .replace("__SITES__", JSONObject.quote(sites.toString()));
        }
        return Glue.addScript(w, unlessTrusted(popups), Collections.singleton("*"));
    }

    private volatile String popups;

    private boolean watching;

    /** Many sites let a service worker of theirs fetch everything. No page hears of those requests, so they are asked about here. */
    void watchWorkers() {
        if (watching || Build.VERSION.SDK_INT < 24) return;
        watching = true;
        ServiceWorkerController.getInstance().setServiceWorkerClient(new ServiceWorkerClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebResourceRequest r) {
                String page = r.getRequestHeaders().get("Referer");
                return page == null ? null : check(r, Urls.host(page));
            }
        });
    }

    /** Null lets the request through. Called on network threads, for every single request. */
    WebResourceResponse check(WebResourceRequest r, String pageHost) {
        if (!enabled || pageHost.isEmpty() || trustedNow.contains(pageHost)) return null;
        String url = r.getUrl().toString();
        if (!url.startsWith("http")) return null;
        Map<String, String> h = r.getRequestHeaders();
        if (loaded.getCount() > 0) {
            try {
                loaded.await(WAIT_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        int type = FilterEngine.typeOf(url, h == null ? null : h.get("Accept"), Urls.extension(url));
        if (!engine.blocks(url, pageHost, type)) return null;
        blockedCount.incrementAndGet();
        return new WebResourceResponse("text/plain", "utf-8", 403, "Blocked",
                Collections.singletonMap("Access-Control-Allow-Origin", "*"), new ByteArrayInputStream(new byte[0]));
    }
}
