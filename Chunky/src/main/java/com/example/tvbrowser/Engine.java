package com.example.tvbrowser;

import android.app.Application;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.example.tvbrowser.core.Store;
import com.example.tvbrowser.core.VideoColors;

import org.mozilla.geckoview.ContentBlocking;
import org.mozilla.geckoview.GeckoPreferenceController;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoRuntimeSettings;
import org.mozilla.geckoview.WebExtension;
import org.mozilla.geckoview.WebExtensionController;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The one Gecko engine of this process. It outlives the activity. */
final class Engine {
    private static final String BRIDGE_ID = "js-bridge@tvbrowser";
    private static final long BRIDGE_WAIT_MS = 4000;

    private static GeckoRuntime runtime;
    private static final String YOUTUBE_ID = "youtube@tvbrowser";

    private static final String COLORS_ID = "colors@tvbrowser";

    /** Built-in helpers for video, each with its own switch in the menu. The names are those of their folders. */
    static final String SMOOTH = "smooth", COUNTER = "counter", MATCH = "match", SPONSOR = "sponsor";
    private static final Map<String, WebExtension> helpers = new HashMap<>();

    private static WebExtension bridge, youtube, colors;
    private static boolean ready;
    private static final List<Runnable> waiting = new ArrayList<>();

    private Engine() {}

    static GeckoRuntime get(Context c) {
        if (runtime != null) return runtime;
        GeckoRuntimeSettings.Builder settings = new GeckoRuntimeSettings.Builder();
        configure(c, settings);
        Store store = Store.get(c);
        EngineColors.want(c, fixesVideoColors(store));
        runtime = GeckoRuntime.create(c.getApplicationContext(), settings
                // A remote never double-taps, so every click can act at once.
                .doubleTapZoomingEnabled(com.example.tvbrowser.core.Kind.TOUCH)
                .inputAutoZoomEnabled(com.example.tvbrowser.core.Kind.TOUCH)
                .forceUserScalableEnabled(true)
                .lowMemoryDetection(true)
                .extensionsProcessEnabled(true)
                .extensionsWebAPIEnabled(true) // "Add to Firefox" on addons.mozilla.org
                .remoteDebuggingEnabled((c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0)
                .contentBlocking(new ContentBlocking.Settings.Builder()
                        .antiTracking(ContentBlocking.AntiTracking.DEFAULT)
                        .build())
                .build());
        WebExtensionController x = runtime.getWebExtensionController();
        x.setExtensionProcessDelegate(new WebExtensionController.ExtensionProcessDelegate() {
            @Override
            public void onDisabledProcessSpawning() { x.enableExtensionProcessSpawning(); }
        });
        // All at once: one after another, they held up the first page for more than a second.
        GeckoResult.allOf(
                builtIn("youtube", YOUTUBE_ID).then(e -> keep(youtube = e)),
                builtIn("bridge", BRIDGE_ID).then(e -> keep(bridge = e)),
                builtIn("colors", COLORS_ID).then(e -> filterIfNeeded(c, e, fixesVideoColors(store))),
                helper(SMOOTH, store.smootherVideos()),
                helper(MATCH, store.matchRate()),
                helper(COUNTER, store.frameCounter()),
                // Not even looked at until someone turns it on.
                store.skipSponsors() ? helper(SPONSOR, true) : keep(null)
        ).accept(all -> setReady(), error -> setReady());
        // Pages still open if the helper never arrives.
        new Handler(Looper.getMainLooper()).postDelayed(Engine::setReady, BRIDGE_WAIT_MS);
        return runtime;
    }

    /**
     * Gecko's newer way of drawing SVG color filters goes through several more pictures for each frame. With it,
     * colors.js left a video about a quarter of its frames or fewer. The older way gives the same colors.
     */
    private static final String FAST_VIDEO_COLORS = "  gfx.webrender.svg-filter-effects.fecolormatrix: false\n";

    /** Gecko guesses each page's language to offer a translation, even while nobody wants one. That took 17 MB. */
    private static final String NO_TRANSLATIONS = "  browser.translations.enable: false\n";

    /** One page process and none kept empty, small caches, and no copies of earlier pages kept for Back. */
    private static final String SAVE_MEMORY = "  dom.ipc.processCount: 1\n"
            + "  dom.ipc.keepProcessesAlive.web: 0\n"
            + "  dom.ipc.processPrelaunch.enabled: false\n"
            + "  browser.sessionhistory.max_total_viewers: 0\n"
            + "  browser.cache.memory.capacity: 4096\n"
            + "  image.mem.surfacecache.max_size_kb: 65536\n"
            + "  media.memory_cache_max_size: 4096\n";

    private static void configure(Context c, GeckoRuntimeSettings.Builder settings) {
        File f = new File(c.getFilesDir(), "engine.yaml");
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(("prefs:\n" + FAST_VIDEO_COLORS + (Store.get(c).translates() ? "" : NO_TRANSLATIONS) + (Store.get(c).lowMemory ? SAVE_MEMORY : "")).getBytes("UTF-8"));
            settings.configFilePath(f.getPath());
        } catch (IOException e) {
            Log.w("Monkey", "engine settings", e);
        }
    }

    static GeckoResult<Void> translate(boolean on) {
        return GeckoPreferenceController.setGeckoPref("browser.translations.enable", on, GeckoPreferenceController.PREF_BRANCH_USER);
    }

    /** True from the moment memory ran out until the app starts anew. */
    static boolean sparing;

    /** Turns the helpers that cost something off, and lighter videos on. What people chose is kept for the next start. */
    static void spare(Context c) {
        sparing = true;
        if (isOn(COUNTER)) turnHelper(COUNTER, false, () -> { });
        if (!isOn(SMOOTH)) turnHelper(SMOOTH, true, () -> { });
        ((Application) c.getApplicationContext()).onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL);
    }

    /** Has Gecko drop pictures of the page that a full-screen video covers, about 30 MB. */
    static void tidy(Context c) {
        if (Store.get(c).lowMemory) ((Application) c.getApplicationContext()).onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL);
    }

    private static void setReady() {
        if (ready) return;
        ready = true;
        for (Runnable r : waiting) r.run();
        waiting.clear();
    }

    /** The first page waits for the helper, which only reaches pages opened after it. */
    static void whenReady(Runnable r) {
        if (ready) r.run();
        else waiting.add(r);
    }

    static WebExtension bridge() { return bridge; }

    static WebExtension colors() { return colors; }

    /** Part of the app rather than something the user installed. */
    static boolean isOurs(WebExtension e) { return BRIDGE_ID.equals(e.id) || YOUTUBE_ID.equals(e.id) || COLORS_ID.equals(e.id) || (SPONSOR + "@tvbrowser").equals(e.id) || helpers.containsKey(e.id.replace("@tvbrowser", "")); }

    static boolean blocksYoutubeAds() { return youtube != null && youtube.metaData.enabled; }

    static void blockYoutubeAds(boolean on, Runnable done) {
        if (youtube == null) return;
        turn(youtube, on).accept(now -> {
            youtube = now;
            done.run();
        }, e -> Log.e("Monkey", "YouTube ad blocker", e));
    }

    /** Gecko's drawing process puts the colors right by itself. Only where it can't does colors.js. */
    private static GeckoResult<WebExtension> filterIfNeeded(Context c, WebExtension e, boolean fix) {
        GeckoResult<WebExtension> now = !fix ? put(e, false) : EngineColors.works(c).then(works -> put(e, !works));
        return now.then(x -> keep(colors = x));
    }

    /** It costs nothing here, so it is on by itself where it is needed. */
    static boolean fixesVideoColors(Store store) { return store.fixVideoColors(VideoColors.deviceSwapsThem()); }

    static void fixVideoColors(Context c, boolean on, Runnable done) {
        EngineColors.want(c, on);
        EngineColors.restartDrawing(c);
        filterIfNeeded(c, colors, on).accept(now -> done.run(), e -> Log.e("Monkey", "video colors", e));
    }

    /** Null if it can't be had, so that the others still count. */
    private static GeckoResult<WebExtension> builtIn(String folder, String id) {
        return runtime.getWebExtensionController().ensureBuiltIn("resource://android/assets/" + folder + "/", id)
                .then(Engine::keep, error -> {
                    Log.e("Monkey", folder, error);
                    return keep(null);
                });
    }

    private static GeckoResult<WebExtension> keep(WebExtension e) { return GeckoResult.fromValue(e); }

    private static GeckoResult<WebExtension> put(WebExtension e, boolean on) {
        return e == null || e.metaData.enabled == on ? keep(e) : turn(e, on);
    }

    private static GeckoResult<WebExtension> helper(String name, boolean on) {
        return builtIn(name, name + "@tvbrowser").then(e -> put(e, on)).then(e -> {
            if (e != null) helpers.put(name, e);
            return keep(e);
        });
    }

    static WebExtension helper(String name) { return helpers.get(name); }

    static boolean isOn(String name) {
        WebExtension e = helpers.get(name);
        return e != null && e.metaData.enabled;
    }

    static void turnHelper(String name, boolean on, Runnable done) {
        WebExtension e = helpers.get(name);
        (e == null ? helper(name, on) : turn(e, on)).accept(now -> {
            helpers.put(name, now);
            done.run();
        }, error -> Log.e("Monkey", name, error));
    }

    private static GeckoResult<WebExtension> turn(WebExtension e, boolean on) {
        WebExtensionController x = runtime.getWebExtensionController();
        return on ? x.enable(e, WebExtensionController.EnableSource.USER)
                : x.disable(e, WebExtensionController.EnableSource.USER);
    }
}
