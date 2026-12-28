package com.example.tvbrowser.core;

import android.net.Uri;

/** Where words typed into the address box are looked up. */
public final class SearchEngines {
    /** Name and address. "%s" is where the words go. */
    public static final String[][] PRESETS = {
            {"Google", "https://www.google.com/search?q=%s"},
            {"DuckDuckGo", "https://duckduckgo.com/?q=%s"},
            {"Bing", "https://www.bing.com/search?q=%s"},
            {"Brave", "https://search.brave.com/search?q=%s"},
            {"Startpage", "https://www.startpage.com/sp/search?query=%s"},
            {"Ecosia", "https://www.ecosia.org/search?q=%s"},
            {"Qwant", "https://www.qwant.com/?q=%s"},
            {"Yahoo", "https://search.yahoo.com/search?p=%s"},
    };
    public static final String DEFAULT = PRESETS[0][1];

    private SearchEngines() {}

    public static String nameOf(String template) {
        for (String[] p : PRESETS) if (p[1].equals(template)) return p[0];
        String host = Urls.host(template);
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    public static boolean isValid(String template) {
        return template != null && template.startsWith("http") && template.contains("%s")
                && !Urls.host(template).isEmpty();
    }

    static String address(String template, String words) {
        return template.replace("%s", Uri.encode(words));
    }
}
