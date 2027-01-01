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
    private static final long BRIDGE_WAIT_MS = 4000;

    private static GeckoRuntime runtime;

    /**
     * Built-in helpers, each a small extension in the folder of that name. Only those that are on are even looked at.
     * The bridge carries the remote control into the pages. Gecko itself remembers whether YouTube's is on.
     */
    static final String BRIDGE = "bridge", YOUTUBE = "youtube", COLORS = "colors", SMOOTH = "smooth", COUNTER = "counter",
            MATCH = "match", SPONSOR = "sponsor", DARK = "dark";
    private static final Map<String, WebExtension> helpers = new HashMap<>();

    private static boolean ready;
    /** What the pages need when a helper was turned on or off behind the scenes. */
    static Runnable changed = () -> { };
    private static final List<Runnable> waiting = new ArrayList<>();

    private Engine() {}

    static GeckoRuntime get(Context c) {
        if (runtime != null) return runtime;
        GeckoRuntimeSettings.Builder settings = new GeckoRuntimeSettings.Builder();
        configure(c, settings);
        Store store = Store.get(c);
        EngineColors.want(c, wants(store, COLORS));
        settings.contentBlocking(blocking(blocksTrackers(c)));
        if (!dns(c).isEmpty()) settings.trustedRecursiveResolverMode(dnsMode(dns(c))).trustedRecursiveResolverUri(dns(c));
        runtime = GeckoRuntime.create(c.getApplicationContext(), settings
                // A remote never double-taps, so every click can act at once.
                .doubleTapZoomingEnabled(com.example.tvbrowser.core.Kind.TOUCH)
                .inputAutoZoomEnabled(com.example.tvbrowser.core.Kind.TOUCH)
                .forceUserScalableEnabled(true)
                .lowMemoryDetection(true)
                .preferredColorScheme(scheme(store.darkPages()))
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
            public void onDisabledProcessSpawning() {
                // It ended six times within half a minute, most likely for want of memory. At once, that would go on forever.
                pause = Math.min(300_000, pause * 2);
                new Handler(Looper.getMainLooper()).postDelayed(x::enableExtensionProcessSpawning, pause);
            }
        });
        // All at once: one after another, they held up the first page for more than a second.
        List<GeckoResult<WebExtension>> needed = new ArrayList<>();
        for (String name : new String[]{BRIDGE, YOUTUBE}) needed.add(find(name));
        for (String name : new String[]{SMOOTH, MATCH, COUNTER, SPONSOR, DARK}) if (wants(store, name)) needed.add(turn(name, true));
        if (wants(store, COLORS)) needed.add(filterIfNeeded(c));
        GeckoResult.allOf(needed).accept(all -> arrived(), error -> arrived());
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

    /** Sites with a dark design of their own show that one. */
    private static int scheme(boolean dark) { return dark ? GeckoRuntimeSettings.COLOR_SCHEME_DARK : GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM; }

    static void darken(boolean on, Runnable done) {
        runtime.getSettings().setPreferredColorScheme(scheme(on));
        turnHelper(DARK, on, done);
    }

    // ---- privacy, off until someone wants it ----

    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences("chunky", 0); }

    /** Cookies are kept apart by site in any case. This also stops the trackers themselves. */
    static boolean blocksTrackers(Context c) { return prefs(c).getBoolean("block_trackers", false); }

    private static ContentBlocking.Settings blocking(boolean trackers) { return tune(new ContentBlocking.Settings.Builder().build(), trackers); }

    private static ContentBlocking.Settings tune(ContentBlocking.Settings b, boolean trackers) {
        return b.setAntiTracking(trackers ? ContentBlocking.AntiTracking.DEFAULT | ContentBlocking.AntiTracking.STP : ContentBlocking.AntiTracking.NONE)
                .setEnhancedTrackingProtectionLevel(trackers ? ContentBlocking.EtpLevel.DEFAULT : ContentBlocking.EtpLevel.NONE)
                .setCookiePurging(trackers);
    }

    static void blockTrackers(Context c, boolean on) {
        prefs(c).edit().putBoolean("block_trackers", on).apply();
        tune(runtime.getSettings().getContentBlocking(), on);
    }

    /** The address of the encrypted name service, or empty. */
    static String dns(Context c) { return prefs(c).getString("dns", ""); }

    /** A service that refuses bad names must have the last word. Otherwise Gecko asks the usual one after a no. */
    static boolean dnsIsStrict(String at) { return at.contains("adguard") || at.contains("quad9"); }

    private static int dnsMode(String at) {
        return at.isEmpty() ? GeckoRuntimeSettings.TRR_MODE_OFF : dnsIsStrict(at) ? GeckoRuntimeSettings.TRR_MODE_ONLY : GeckoRuntimeSettings.TRR_MODE_FIRST;
    }

    static void setDns(Context c, String at) {
        prefs(c).edit().putString("dns", at).apply();
        if (!at.isEmpty()) runtime.getSettings().setTrustedRecursiveResolverUri(at);
        runtime.getSettings().setTrustedRecursiveResolverMode(dnsMode(at));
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

    private static int pause = 7_500;
    private static boolean arrived;
    private static final List<Runnable> late = new ArrayList<>();

    private static void arrived() {
        boolean tooLate = ready;
        arrived = true;
        setReady();
        if (tooLate) for (Runnable r : late) r.run();
        late.clear();
    }

    /** Runs only if the helpers come after the pages stopped waiting for them. */
    static void ifLate(Runnable r) { if (!arrived) late.add(r); }

    private static void setReady() {
        if (ready) return;
        ready = true;
        for (Runnable r : waiting) r.run();
        waiting.clear();
    }

    static boolean isReady() { return ready; }

    /** The first page waits for the helper, which only reaches pages opened after it. */
    static void whenReady(Runnable r) {
        if (ready) r.run();
        else waiting.add(r);
    }

    /** Null while it isn't needed or can't be had. */
    static WebExtension helper(String name) { return helpers.get(name); }

    static boolean isOn(String name) {
        WebExtension e = helpers.get(name);
        return e != null && e.metaData.enabled;
    }

    static void turnHelper(String name, boolean on, Runnable done) {
        turn(name, on).accept(now -> done.run(), e -> Log.e("Monkey", name, e));
    }

    /** What the person chose, or what is given until then. */
    private static boolean wants(Store s, String name) {
        switch (name) {
            case SMOOTH: return s.smootherVideos();
            case MATCH: return s.matchRate();
            case COUNTER: return s.frameCounter();
            case SPONSOR: return s.skipSponsors();
            case DARK: return s.darkPages();
            case COLORS: return fixesVideoColors(s);
            default: return true;
        }
    }

    /**
     * Whether it is part of the app rather than something the person installed. One that an earlier run left on, though
     * nobody wants it, goes off.
     */
    static boolean isOurs(Context c, WebExtension e) {
        String name = e.id.replace("@tvbrowser", "");
        if (name.equals(e.id)) return false;
        if (e.metaData.enabled && !sparing && !wants(Store.get(c), name)) put(e, false);
        return true;
    }

    /** It costs nothing here, so it is on by itself where it is needed. */
    static boolean fixesVideoColors(Store store) { return store.fixVideoColors(VideoColors.deviceSwapsThem()); }

    static void fixVideoColors(Context c, boolean on, Runnable done) {
        EngineColors.want(c, on);
        EngineColors.restartDrawing(c);
        (on ? filterIfNeeded(c) : turn(COLORS, false)).accept(now -> done.run(), e -> Log.e("Monkey", COLORS, e));
    }

    /** Gecko's drawing process puts the colors right by itself. Only where it can't does colors.js. */
    private static GeckoResult<WebExtension> filterIfNeeded(Context c) {
        // Both at once would swap them back to blue.
        return EngineColors.works(c, () -> turnHelper(COLORS, false, () -> changed.run())).then(works -> turn(COLORS, !works));
    }

    private static GeckoResult<WebExtension> turn(String name, boolean on) {
        return find(name).then(e -> put(e, on)).then(e -> remember(name, e));
    }

    /** The first time, Gecko looks whether this version of the app has a newer one. */
    private static GeckoResult<WebExtension> find(String name) {
        WebExtension known = helpers.get(name);
        if (known != null) return GeckoResult.fromValue(known);
        WebExtensionController x = runtime.getWebExtensionController();
        String at = "resource://android/assets/" + name + "/";
        return x.ensureBuiltIn(at, (name.equals(BRIDGE) ? "js-bridge" : name) + "@tvbrowser")
                // When the first start was cut short, Gecko knows it but never runs it again. Then it has no address.
                .then(e -> e != null && e.metaData.enabled && "".equals(e.metaData.baseUrl) ? x.installBuiltIn(at) : GeckoResult.fromValue(e))
                .then(e -> remember(name, e), error -> {
                    Log.e("Monkey", name, error);
                    return remember(name, null); // so that the others still count
                });
    }

    private static GeckoResult<WebExtension> remember(String name, WebExtension e) {
        if (e != null) helpers.put(name, e);
        return GeckoResult.fromValue(e);
    }

    private static GeckoResult<WebExtension> put(WebExtension e, boolean on) {
        if (e == null || e.metaData.enabled == on) return GeckoResult.fromValue(e);
        WebExtensionController x = runtime.getWebExtensionController();
        return on ? x.enable(e, WebExtensionController.EnableSource.USER)
                : x.disable(e, WebExtensionController.EnableSource.USER);
    }
}
