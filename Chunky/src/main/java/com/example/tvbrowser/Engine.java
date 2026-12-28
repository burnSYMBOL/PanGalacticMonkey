package com.example.tvbrowser;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.mozilla.geckoview.ContentBlocking;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoRuntimeSettings;
import org.mozilla.geckoview.WebExtension;
import org.mozilla.geckoview.WebExtensionController;

import java.util.ArrayList;
import java.util.List;

/** The one Gecko engine of this process. It outlives the activity. */
final class Engine {
    private static final String BRIDGE_ID = "js-bridge@tvbrowser";
    private static final long BRIDGE_WAIT_MS = 4000;

    private static GeckoRuntime runtime;
    private static WebExtension bridge;
    private static boolean ready;
    private static final List<Runnable> waiting = new ArrayList<>();

    private Engine() {}

    static GeckoRuntime get(Context c) {
        if (runtime != null) return runtime;
        runtime = GeckoRuntime.create(c.getApplicationContext(), new GeckoRuntimeSettings.Builder()
                // A remote never double-taps, so every click can act at once.
                .doubleTapZoomingEnabled(false)
                .inputAutoZoomEnabled(false)
                .forceUserScalableEnabled(true)
                .lowMemoryDetection(true)
                .extensionsProcessEnabled(true)
                .extensionsWebAPIEnabled(true) // "Add to Firefox" on addons.mozilla.org
                .contentBlocking(new ContentBlocking.Settings.Builder()
                        .antiTracking(ContentBlocking.AntiTracking.DEFAULT)
                        .build())
                .build());
        WebExtensionController x = runtime.getWebExtensionController();
        x.setExtensionProcessDelegate(new WebExtensionController.ExtensionProcessDelegate() {
            @Override
            public void onDisabledProcessSpawning() { x.enableExtensionProcessSpawning(); }
        });
        x.ensureBuiltIn("resource://android/assets/bridge/", BRIDGE_ID).accept(e -> {
            bridge = e;
            setReady();
        }, error -> {
            Log.e("Monkey", "page helper", error);
            setReady();
        });
        // Pages still open if the helper never arrives.
        new Handler(Looper.getMainLooper()).postDelayed(Engine::setReady, BRIDGE_WAIT_MS);
        return runtime;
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

    static boolean isBridge(WebExtension e) { return BRIDGE_ID.equals(e.id); }
}
