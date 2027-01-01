package com.example.tvbrowser.core;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.HttpURLConnection;

/** Asks GitHub once a day whether a newer version is out. Nothing about the person or the device is sent. */
final class Updates {
    static final String PAGE = "https://github.com/burnSYMBOL/PanGalacticMonkey/releases/latest";
    private static final String API = "https://api.github.com/repos/burnSYMBOL/PanGalacticMonkey/releases/latest";
    private static final String FILES = "https://github.com/burnSYMBOL/PanGalacticMonkey/releases/download/";
    static final long EVERY_MS = 24 * 3600_000L;

    interface Answer { void on(boolean reached); }

    private Updates() {}

    /** Remembers what it found in the store. The answer comes on a background thread. */
    static void check(Store s, String filePrefix, String mine, Answer done) {
        Http.IO.execute(() -> {
            boolean ok = false;
            try {
                HttpURLConnection c = Http.open(API);
                c.setRequestProperty("User-Agent", "PanGalacticMonkey");
                c.setRequestProperty("Accept", "application/vnd.github+json");
                try {
                    if (c.getResponseCode() == 200) {
                        JSONObject o = new JSONObject(new String(Http.bytes(c.getInputStream(), 2_000_000), "UTF-8"));
                        s.saveUpdate(wanted(plain(o.getString("tag_name")), o.optString("body"), filePrefix, mine), fileFor(o, filePrefix));
                        ok = true;
                    }
                } finally {
                    c.disconnect();
                }
            } catch (Exception e) {
                Log.w("Monkey", "update check: " + e);
            }
            done.on(ok);
        });
    }

    /**
     * The newest version, or "0" if nothing changed for this edition since the one it has. All editions come out
     * together under one number, and a hidden line in the release notes says since when each file is the same:
     * <!-- changed Slim=3.4.1 ARM64-Chunky=3.4.0 -->. tools/changed.py writes it.
     */
    static String wanted(String newest, String notes, String prefix, String mine) {
        int i = notes.indexOf("<!-- changed "), at = i < 0 ? i : notes.indexOf(" " + prefix + "=", i);
        if (at >= 0 && !newer(notes.substring(at + prefix.length() + 2).split(" ", 2)[0], mine)) return "0";
        return newest;
    }

    /** The address of this edition's file, or null when the release doesn't have it. */
    static String fileFor(JSONObject release, String prefix) throws JSONException {
        JSONArray files = release.optJSONArray("assets");
        for (int i = 0; files != null && i < files.length(); i++) {
            JSONObject f = files.getJSONObject(i);
            String url = f.optString("browser_download_url");
            if (f.optString("name").startsWith(prefix) && f.optString("name").endsWith(".apk") && url.startsWith(FILES)) return url;
        }
        return null;
    }

    static String plain(String tag) { return tag.replaceAll("^[vV]", ""); }

    /** Compares "2.10.0" with "2.9.1" number by number. */
    static boolean newer(String a, String than) {
        String[] x = a.split("\\."), y = than.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int d = number(x, i) - number(y, i);
            if (d != 0) return d > 0;
        }
        return false;
    }

    private static int number(String[] parts, int i) {
        String digits = i < parts.length ? parts[i].replaceAll("\\D.*", "") : "";
        return digits.isEmpty() || digits.length() > 8 ? 0 : Integer.parseInt(digits);
    }
}
