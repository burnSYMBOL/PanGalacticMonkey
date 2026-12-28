package com.example.tvbrowser.core;

import android.app.Activity;
import android.content.Intent;

import java.net.URISyntaxException;

/** Links that belong to other apps: intent:, market:, mailto: and so on. */
public final class Links {
    private Links() {}

    /** True for addresses the browser engine itself understands. */
    public static boolean isForBrowser(String url) {
        for (String s : new String[]{"http:", "https:", "about:", "data:", "blob:", "javascript:",
                "moz-extension:", "view-source:", "resource:"}) {
            if (url.regionMatches(true, 0, s, 0, s.length())) return true;
        }
        return false;
    }

    /** @param fallback opens the page a link names for when the app is missing */
    public static void openInApp(Activity a, String address, Tab.Reply fallback) {
        Intent i;
        try {
            i = Intent.parseUri(address, Intent.URI_INTENT_SCHEME);
        } catch (URISyntaxException e) {
            Ui.toast(a, "This link can't be opened");
            return;
        }
        String page = i.getStringExtra("browser_fallback_url");
        if (page != null && page.startsWith("http")) {
            fallback.on(page);
            return;
        }
        // Only what any app may open: nothing inside another app that is not meant for links.
        i.addCategory(Intent.CATEGORY_BROWSABLE);
        i.setComponent(null);
        i.setSelector(null);
        Panel.ask(a, "Open in another app?", address, "Open", () -> {
            try {
                a.startActivity(i);
            } catch (Exception e) {
                Ui.toast(a, "No app here can open this link");
            }
        });
    }
}
