package com.example.tvbrowser;

import android.annotation.SuppressLint;
import android.os.Build;
import android.util.Log;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The few newer WebView functions that Slim needs. Android's androidx.webkit library offers them too, but it and
 * what it brings along would be a sixth of the whole app. This speaks to the same door in WebView: a list of
 * functions that Chromium keeps in place for that library, found by name.
 */
final class Glue {
    /** A script that runs in every new page, until it is removed. */
    interface Script { void remove(); }

    private static final String NAMES = "org.chromium.support_lib_boundary.";
    private static final Class<?> TEXT = String.class;

    private static ClassLoader webView;
    private static InvocationHandler door;
    private static List<String> features = Collections.emptyList();
    private static boolean looked;

    private Glue() {}

    /** Scripts can run before a page's own. */
    static boolean startsScripts() { return has("DOCUMENT_START_SCRIPT:1"); }

    /** Private tabs can keep their cookies apart. */
    static boolean hasProfiles() { return has("MULTI_PROFILE"); }

    /** Android 10 and newer make light pages dark by themselves, when asked. */
    static boolean darkens() { return Build.VERSION.SDK_INT >= 29 && has("ALGORITHMIC_DARKENING"); }

    static void darken(WebSettings s, boolean on) {
        call(settings(s), "WebSettings", "setAlgorithmicDarkeningAllowed", new Class<?>[]{boolean.class}, on);
    }

    private static Object settings(WebSettings s) {
        return call(call(door, "WebViewProviderFactory", "getWebkitToCompatConverter", null),
                "WebkitToCompatConverter", "convertSettings", new Class<?>[]{WebSettings.class}, s);
    }

    static boolean describes() { return has("USER_AGENT_METADATA"); }

    private static boolean has(String feature) {
        if (!looked) look();
        return features.contains(feature);
    }

    @SuppressLint("SoonBlockedPrivateApi")
    private static void look() {
        looked = true;
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                webView = WebView.getWebViewClassLoader();
            } else {
                Method factory = WebView.class.getDeclaredMethod("getFactory");
                factory.setAccessible(true);
                webView = factory.invoke(null).getClass().getClassLoader();
            }
            door = (InvocationHandler) Class.forName("org.chromium.support_lib_glue.SupportLibReflectionUtil", false, webView)
                    .getDeclaredMethod("createWebViewProviderFactory").invoke(null);
            features = Arrays.asList((String[]) call(door, "WebViewProviderFactory", "getSupportedFeatures", null));
        } catch (Exception e) { // a WebView from before 2018
            Log.w("Monkey", "older WebView", e);
        }
    }

    /** Calls one function. */
    private static Object call(Object on, String type, String name, Class<?>[] kinds, Object... with) {
        try {
            Method m = Class.forName(NAMES + type + "BoundaryInterface", false, webView).getMethod(name, kinds);
            return ((InvocationHandler) on).invoke(null, m, with);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(name, e);
        }
    }

    private static Object page(WebView w) {
        return call(door, "WebViewProviderFactory", "createWebView", new Class<?>[]{WebView.class}, w);
    }

    static Script addScript(WebView w, String js, Collection<String> pages) {
        Object script = call(page(w), "WebViewProvider", "addDocumentStartJavaScript", new Class<?>[]{TEXT, String[].class},
                js, pages.toArray(new String[0]));
        return () -> call(script, "ScriptHandler", "remove", null);
    }

    static void setProfile(WebView w, String name) {
        call(page(w), "WebViewProvider", "setProfile", new Class<?>[]{TEXT}, name);
    }

    static CookieManager cookies(WebView w) {
        return (CookieManager) call(call(page(w), "WebViewProvider", "getProfile", null), "Profile", "getCookieManager", null);
    }

    /** Forgets the cookies and stored data of a profile, if it was ever used. */
    static void clearProfile(String name) {
        Object profile = call(call(door, "WebViewProviderFactory", "getProfileStore", null), "ProfileStore", "getProfile",
                new Class<?>[]{TEXT}, name);
        if (profile == null) return;
        ((CookieManager) call(profile, "Profile", "getCookieManager", null)).removeAllCookies(null);
        ((WebStorage) call(profile, "Profile", "getWebStorage", null)).deleteAllData();
    }

    /**
     * What sites hear when they ask for the browser's name the newer way.
     * @param brands name, main version and full version of each, or null to say nothing
     */
    static void describe(WebSettings s, String[][] brands, String version, String system, boolean mobile) {
        Map<String, Object> all = new HashMap<>();
        all.put("BRAND_VERSION_LIST", brands);
        all.put("FULL_VERSION", version);
        all.put("PLATFORM", system);
        all.put("PLATFORM_VERSION", null);
        all.put("ARCHITECTURE", null);
        all.put("MODEL", null);
        all.put("MOBILE", mobile);
        all.put("BITNESS", 0);
        all.put("WOW64", false);
        call(settings(s), "WebSettings", "setUserAgentMetadataFromMap", new Class<?>[]{Map.class}, all);
    }
}
