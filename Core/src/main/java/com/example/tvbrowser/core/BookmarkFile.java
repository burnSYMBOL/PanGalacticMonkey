package com.example.tvbrowser.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Bookmarks from other browsers. All of them write and read the same bookmarks.html; the rest is only read. */
final class BookmarkFile {
    private static final Pattern PART = Pattern.compile("<h3([^>]*)>(.*?)</h3>|<(/?)dl\\b|<a\\s[^>]*?href=\"([^\"]*)\"[^>]*>(.*?)</a>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern LINK = Pattern.compile("<a\\s[^>]*?href=", Pattern.CASE_INSENSITIVE);
    /** A comma ends an address unless a digit follows, as in some news addresses. */
    private static final Pattern ADDRESS = Pattern.compile("https?://(?:[^\\s,;\"<>|]|[,;](?=[0-9]))+", Pattern.CASE_INSENSITIVE);
    private static final Pattern SITE = Pattern.compile("(?:[a-z0-9-]+\\.)+[a-z]{2,}(?::[0-9]+)?(?:/.*)?", Pattern.CASE_INSENSITIVE);
    /** More loose bookmarks than this would bury the start page in tiles, so they get a folder. */
    private static final int MOST_LOOSE = 24;

    private BookmarkFile() {}

    /**
     * The text of a file, taken out of a zip if it is in one: Safari on an iPhone exports that way.
     * Some Windows programs write two bytes for every letter.
     */
    static String text(byte[] file) throws IOException {
        if (file.length > 3 && file[0] == 'P' && file[1] == 'K' && file[2] == 3) {
            ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file));
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                if (e.getName().toLowerCase(Locale.ROOT).matches("(?!__macosx).*bookmark[^/]*\\.html?")) return text(Http.bytes(zip, 60_000_000));
            }
            return "";
        }
        boolean wide = file.length > 1 && (file[0] == -1 && file[1] == -2 || file[0] == -2 && file[1] == -1);
        return new String(file, wide ? "UTF-16" : "UTF-8");
    }

    /** What any of the known kinds of file holds. */
    static List<Store.Link> read(String text) {
        List<Store.Link> out = new ArrayList<>();
        String start = text.trim();
        if (start.startsWith("{")) {
            try {
                json(new JSONObject(start), "", true, out);
            } catch (JSONException ignored) { }
        } else if (LINK.matcher(text).find()) html(text, out);
        else plain(text, out);
        int loose = 0;
        for (Store.Link l : out) if (l.folder == null) loose++;
        if (loose > MOST_LOOSE) for (Store.Link l : out) if (l.folder == null) l.folder = "Imported";
        return out;
    }

    /** Chrome's own Bookmarks file and Firefox's backup. The outermost folders are places in that browser. */
    private static void json(JSONObject o, String path, boolean place, List<Store.Link> out) {
        String title = o.optString("name", o.optString("title")), url = o.optString("url", o.optString("uri"));
        JSONObject roots = o.optJSONObject("roots");
        JSONArray inside = o.optJSONArray("children");
        if (roots != null) {
            for (java.util.Iterator<String> i = roots.keys(); i.hasNext(); ) {
                JSONObject r = roots.optJSONObject(i.next());
                if (r != null) json(r, "", true, out);
            }
        } else if (inside != null) {
            boolean top = o.has("root");
            String here = place || top || title.isEmpty() ? path : path.isEmpty() ? title : path + " / " + title;
            for (int i = 0; i < inside.length(); i++) {
                JSONObject c = inside.optJSONObject(i);
                if (c != null) json(c, here, false, out);
            }
        } else if (url.startsWith("http")) {
            Store.Link l = new Store.Link(title, url);
            if (!path.isEmpty()) l.folder = path;
            out.add(l);
        }
    }

    /** Addresses one per line or with commas between them, with or without names, and Windows' .url files. */
    private static void plain(String text, List<Store.Link> out) {
        for (String line : text.split("[\\r\\n]+")) {
            List<String> found = new ArrayList<>();
            for (Matcher m = ADDRESS.matcher(line); m.find(); ) found.add(m.group());
            String name = found.size() == 1 ? line.replace(found.get(0), " ").replaceAll("^[\\s,;|\"]+|[\\s,;|\":=-]+$", "") : "";
            if (found.isEmpty()) {
                for (String word : line.split("[\\s,;\"]+")) if (SITE.matcher(word).matches()) found.add("https://" + word);
            }
            for (String url : found) {
                String host = Urls.host(url);
                out.add(new Store.Link(name.isEmpty() || name.equals("URL") ? host.startsWith("www.") ? host.substring(4) : host : name, url));
            }
        }
    }

    static String write(List<Store.Link> bookmarks, List<String> folders) {
        StringBuilder s = new StringBuilder("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n"
                + "<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n"
                + "<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n");
        for (String f : folders) {
            s.append("<DT><H3>").append(escape(f)).append("</H3>\n<DL><p>\n");
            for (Store.Link l : bookmarks) if (f.equals(l.folder)) add(s, l);
            s.append("</DL><p>\n");
        }
        for (Store.Link l : bookmarks) if (l.folder == null || !folders.contains(l.folder)) add(s, l);
        return s.append("</DL><p>\n").toString();
    }

    private static void add(StringBuilder s, Store.Link l) {
        s.append("<DT><A HREF=\"").append(escape(l.url)).append("\">").append(escape(l.title)).append("</A>\n");
    }

    /** Folders inside folders become one, named after the way to it: "Shopping / Food". */
    private static void html(String text, List<Store.Link> out) {
        List<String> path = new ArrayList<>();
        String next = "";
        for (Matcher m = PART.matcher(text); m.find(); ) {
            if (m.group(4) != null) {
                String url = unescape(m.group(4));
                if (!url.startsWith("http")) continue;
                Store.Link l = new Store.Link(words(m.group(5)), url);
                StringBuilder folder = new StringBuilder();
                for (String p : path) if (!p.isEmpty()) folder.append(folder.length() == 0 ? "" : " / ").append(p);
                if (folder.length() > 0) l.folder = folder.toString();
                out.add(l);
            } else if (m.group(2) != null) {
                // The bar at the top and the unsorted ones are places in that browser, not folders someone made.
                next = m.group(1).toUpperCase(Locale.ROOT).contains("_FOLDER=\"TRUE\"") ? "" : words(m.group(2));
            } else if (m.group(3).isEmpty()) {
                path.add(next);
                next = "";
            } else if (!path.isEmpty()) {
                path.remove(path.size() - 1);
            }
        }
    }

    private static String words(String html) { return unescape(html.replaceAll("<[^>]*>", "")).trim(); }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String unescape(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&");
    }
}
