package com.example.tvbrowser.core;

import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;

/**
 * Bookmarks, folders, tile pictures and settings in one file, which Slim, Chunky and Hefty all read. What only another
 * edition uses is carried along, so nothing is lost on the way there and back. History and passwords stay out.
 */
final class Backup {
    private static final String KIND = "PanGalacticMonkey backup";
    private static final String[] OURS = {"kind", "format", "folders", "bookmarks", "pictures"};

    private Backup() {}

    static JSONObject create(Store s, Pictures pictures) throws JSONException {
        JSONObject images = new JSONObject();
        for (Store.Link l : s.bookmarks) {
            if (l.image == null) continue;
            try {
                images.put(l.image, Base64.encodeToString(pictures.read(l.image), Base64.NO_WRAP));
            } catch (IOException e) {
                Log.w("Monkey", "tile picture", e);
            }
        }
        return s.carried().put("kind", KIND).put("format", 1)
                .put("settings", s.settings())
                .put("folders", new JSONArray(s.folders))
                .put("bookmarks", Store.linksToJson(s.bookmarks))
                .put("pictures", images);
    }

    static boolean is(String text) { return text.contains(KIND); }

    /** Reads the file without changing anything, so the person can be asked first. */
    static JSONObject parse(String text) throws JSONException {
        JSONObject o = new JSONObject(text);
        if (!KIND.equals(o.optString("kind"))) throw new JSONException("not a backup");
        return o;
    }

    /** Settings are replaced. Bookmarks are added to the ones already there. */
    static int restore(JSONObject o, Store s, Pictures pictures) throws JSONException {
        JSONObject images = o.optJSONObject("pictures");
        JSONArray folders = o.optJSONArray("folders");
        for (int i = 0; folders != null && i < folders.length(); i++) s.addFolder(folders.getString(i));
        int added = 0;
        for (Store.Link l : Store.linksFromJson(o.optJSONArray("bookmarks"))) {
            if (!l.url.startsWith("http") || s.bookmark(l.url) != null) continue;
            String data = images == null || l.image == null ? "" : images.optString(l.image);
            l.image = null;
            if (!data.isEmpty()) {
                try {
                    l.image = pictures.save(Base64.decode(data, Base64.DEFAULT));
                } catch (IOException | IllegalArgumentException e) {
                    Log.w("Monkey", "tile picture", e);
                }
            }
            if (l.folder != null) s.addFolder(l.folder);
            s.bookmarks.add(l);
            added++;
        }
        s.saveBookmarks();
        for (String name : OURS) o.remove(name);
        s.carry(o);
        if (o.optJSONObject("settings") != null) s.applySettings(o.getJSONObject("settings"));
        return added;
    }
}
