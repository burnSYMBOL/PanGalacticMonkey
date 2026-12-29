package com.example.tvbrowser;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.example.tvbrowser.core.Store;

import org.mozilla.geckoview.ContentBlocking;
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
    static final String SMOOTH = "smooth", COUNTER = "counter", MATCH = "match";
    private static final Map<String, WebExtension> helpers = new HashMap<>();

    private static WebExtension bridge, youtube, colors;
    private static boolean ready;
    private static final List<Runnable> waiting = new ArrayList<>();

    private Engine() {}

    static GeckoRuntime get(Context c) {
        if (runtime != null) return runtime;
        GeckoRuntimeSettings.Builder settings = new GeckoRuntimeSettings.Builder();
        configure(c, settings);
        runtime = GeckoRuntime.create(c.getApplicationContext(), settings
                // A remote never double-taps, so every click can act at once.
                .doubleTapZoomingEnabled(false)
                .inputAutoZoomEnabled(false)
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
        x.ensureBuiltIn("resource://android/assets/youtube/", YOUTUBE_ID).then(e -> {
            youtube = e;
            return x.ensureBuiltIn("resource://android/assets/bridge/", BRIDGE_ID);
        }, error -> {
            Log.e("Monkey", "YouTube ad blocker", error);
            return x.ensureBuiltIn("resource://android/assets/bridge/", BRIDGE_ID);
        }).then(e -> {
            bridge = e;
            return x.ensureBuiltIn("resource://android/assets/colors/", COLORS_ID);
        }).then(e -> {
            colors = e;
            boolean on = Store.get(c).fixVideoColors();
            return e.metaData.enabled == on ? GeckoResult.fromValue(e) : turn(e, on);
        }).then(e -> {
            colors = e;
            return helper(SMOOTH, Store.get(c).smootherVideos());
        }).then(e -> helper(MATCH, Store.get(c).matchRate())
        ).then(e -> helper(COUNTER, Store.get(c).frameCounter())
        ).accept(e -> {
            setReady();
        }, error -> {
            Log.e("Monkey", "page helper", error);
            setReady();
        });
        // Pages still open if the helper never arrives.
        new Handler(Looper.getMainLooper()).postDelayed(Engine::setReady, BRIDGE_WAIT_MS);
        return runtime;
    }

    /**
     * Gecko's newer way of drawing SVG color filters goes through several more pictures for each frame. With it,
     * colors.js left a video about a quarter of its frames or fewer. The older way gives the same colors.
     */
    private static final String FAST_VIDEO_COLORS = "  gfx.webrender.svg-filter-effects.fecolormatrix: false\n";

    /** One page process, small caches, and no copies of earlier pages kept for Back. */
    private static final String SAVE_MEMORY = "  dom.ipc.processCount: 1\n"
            + "  dom.ipc.processPrelaunch.enabled: false\n"
            + "  browser.sessionhistory.max_total_viewers: 0\n"
            + "  browser.cache.memory.capacity: 4096\n"
            + "  image.mem.surfacecache.max_size_kb: 65536\n"
            + "  media.memory_cache_max_size: 4096\n";

    private static void configure(Context c, GeckoRuntimeSettings.Builder settings) {
        File f = new File(c.getFilesDir(), "engine.yaml");
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(("prefs:\n" + FAST_VIDEO_COLORS + (Store.get(c).lowMemory ? SAVE_MEMORY : "")).getBytes("UTF-8"));
            settings.configFilePath(f.getPath());
        } catch (IOException e) {
            Log.w("Monkey", "engine settings", e);
        }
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
    static boolean isOurs(WebExtension e) { return BRIDGE_ID.equals(e.id) || YOUTUBE_ID.equals(e.id) || COLORS_ID.equals(e.id) || helpers.containsKey(e.id.replace("@tvbrowser", "")); }

    static boolean blocksYoutubeAds() { return youtube != null && youtube.metaData.enabled; }

    static void blockYoutubeAds(boolean on, Runnable done) {
        if (youtube == null) return;
        turn(youtube, on).accept(now -> {
            youtube = now;
            done.run();
        }, e -> Log.e("Monkey", "YouTube ad blocker", e));
    }

    static boolean fixesVideoColors() { return colors != null && colors.metaData.enabled; }

    static void fixVideoColors(boolean on, Runnable done) {
        if (colors == null) return;
        turn(colors, on).accept(now -> {
            colors = now;
            done.run();
        }, e -> Log.e("Monkey", "video colors", e));
    }

    private static GeckoResult<WebExtension> helper(String name, boolean on) {
        return runtime.getWebExtensionController().ensureBuiltIn("resource://android/assets/" + name + "/", name + "@tvbrowser")
                .then(e -> {
                    helpers.put(name, e);
                    return e.metaData.enabled == on ? GeckoResult.fromValue(e) : turn(e, on);
                }).then(e -> {
                    helpers.put(name, e);
                    return GeckoResult.fromValue(e);
                });
    }

    static WebExtension helper(String name) { return helpers.get(name); }

    static boolean isOn(String name) {
        WebExtension e = helpers.get(name);
        return e != null && e.metaData.enabled;
    }

    static void turnHelper(String name, boolean on, Runnable done) {
        WebExtension e = helpers.get(name);
        if (e == null) return;
        turn(e, on).accept(now -> {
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
