package com.example.tvbrowser.core;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

/** Which browser the app says it is. Some sites only work, or work better, with certain ones. */
public final class UserAgents {
    public static final String SILK = "silk", OWN = "own", CUSTOM = "custom";

    /** Key, name and explanation, in menu order. */
    static final String[][] CHOICES = {
            {SILK, "Amazon Silk", "The browser that comes with Fire TV"},
            {OWN, "This browser's own", null},
            {"chrome", "Chrome on Windows", "Computer versions of sites"},
            {"android", "Chrome on Android", "Phone versions of sites"},
            {"firefox", "Firefox on Windows", "Computer versions of sites"},
            {"ipad", "Safari on iPad", "Tablet versions of sites"},
    };

    /** Used when Android doesn't say which WebView it has. */
    private static final String CHROME = "145.0.7632.218";
    private static final String[] WEBVIEWS = {"com.amazon.webview.chromium", "com.google.android.webview",
            "com.android.webview", "com.android.chrome"};
    private static String chrome;

    private UserAgents() {}

    static String nameOf(String key) {
        for (String[] c : CHOICES) if (c[0].equals(key)) return c[1];
        return "Custom";
    }

    /**
     * Google only lets people sign in when the browser's name fits everything else it can see about it,
     * and answers "This browser or app may not be secure" to Silk's. So its sign-in pages always get the
     * engine's true name, whatever is chosen for other sites. Mozilla's add-on site only offers its
     * Install buttons to Firefox.
     */
    public static boolean needsTrueName(String host) {
        return host.equals("accounts.google.com") || host.equals("addons.mozilla.org");
    }

    /** The text to send, or null for the engine's own. */
    public static String text(Context c, Store.Look s) {
        switch (s.agent) {
            case SILK: return silk(chromeVersion(c), s.desktop);
            case OWN: return null;
            case "chrome": return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"
                    + major(c) + ".0.0.0 Safari/537.36";
            case "android": return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"
                    + major(c) + ".0.0.0 Mobile Safari/537.36";
            case "firefox": return "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:" + major(c) + ".0) Gecko/20100101 Firefox/"
                    + major(c) + ".0";
            case "ipad": return "Mozilla/5.0 (iPad; CPU OS 18_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) "
                    + "Version/18.6 Mobile/15E148 Safari/604.1";
            default: return s.customAgent.isEmpty() ? null : s.customAgent;
        }
    }

    /**
     * The format Amazon documents for Silk's large-screen and desktop views:
     * docs.aws.amazon.com/silk/latest/developerguide/user-agent.html
     */
    static String silk(String chrome, boolean desktop) {
        boolean amazon = "Amazon".equalsIgnoreCase(Build.MANUFACTURER);
        // On other brands, describe a Fire TV Stick 4K Max.
        String device = desktop ? "X11; Linux x86_64" : amazon
                ? "Linux; Android " + Build.VERSION.RELEASE + "; " + Build.MODEL + " Build/" + Build.ID
                : "Linux; Android 9; AFTKA Build/PS7633";
        String major = chrome.substring(0, chrome.indexOf('.'));
        return "Mozilla/5.0 (" + device + ") AppleWebKit/537.36 (KHTML, like Gecko) Silk/" + major
                + ".1.1 like Chrome/" + chrome + " Safari/537.36";
    }

    private static String major(Context c) {
        String v = chromeVersion(c);
        return v.substring(0, v.indexOf('.'));
    }

    /** The Chrome version this device really has, so sites offer it features that work. */
    public static synchronized String chromeVersion(Context c) {
        if (chrome == null) {
            chrome = CHROME;
            for (String p : WEBVIEWS) {
                try {
                    String v = c.getPackageManager().getPackageInfo(p, 0).versionName;
                    if (v != null && v.matches("\\d+(\\.\\d+){3}")) {
                        chrome = v;
                        break;
                    }
                } catch (PackageManager.NameNotFoundException ignored) { }
            }
        }
        return chrome;
    }
}
