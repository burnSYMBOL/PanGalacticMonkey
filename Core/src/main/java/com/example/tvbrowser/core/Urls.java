package com.example.tvbrowser.core;

import android.net.Uri;
import android.webkit.URLUtil;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Address handling shared by both editions. */
public final class Urls {
    /** Stands for the built-in start page. */
    public static final String START = "monkey:start";

    private static final Set<String> IMAGE = set("png jpg jpeg gif webp bmp svg avif");
    private static final Set<String> MEDIA = set("mp4 webm mkv mov avi 3gp m4v mp3 wav ogg m4a flac aac");
    private static final Set<String> DOCUMENT =
            set("pdf doc docx xls xlsx ppt pptx zip rar 7z apk gz tar iso exe dmg epub torrent bin");

    private Urls() {}

    private static Set<String> set(String s) {
        return new HashSet<>(Arrays.asList(s.split(" ")));
    }

    /** Turns what was typed into an address, or into a search. */
    public static String fromInput(String typed, String search) {
        String s = typed.trim();
        if (s.isEmpty()) return null;
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")
                || lower.startsWith("about:") || lower.startsWith("moz-extension://")) {
            return s;
        }
        boolean looksLikeHost = !s.contains(" ")
                && (s.matches("[^/]+\\.[^/.]{2,}(:\\d+)?([/?#].*)?")
                || s.matches("(\\d{1,3}\\.){3}\\d{1,3}(:\\d+)?([/?#].*)?")
                || s.matches("localhost(:\\d+)?([/?#].*)?"));
        if (!looksLikeHost) return SearchEngines.address(search, s);
        return withScheme(s);
    }

    /** Boxes on the home network rarely speak https. */
    private static String withScheme(String s) {
        boolean local = s.matches("(localhost|10\\.|127\\.|192\\.168\\.|172\\.(1[6-9]|2\\d|3[01])\\.).*");
        return (local ? "http://" : "https://") + s;
    }

    /** Like {@link #fromInput}, but never a search. For settings that need an address. */
    public static String asAddress(String typed) {
        String s = typed.trim();
        if (s.isEmpty()) return null;
        return s.contains("://") ? s : withScheme(s);
    }

    /** "https://example.com:8080/page" becomes "https://example.com:8080". Empty when it isn't a web page. */
    static String origin(String url) {
        if (url == null || !url.startsWith("http")) return "";
        int start = url.indexOf("://") + 3, end = start;
        while (end < url.length() && "/?#".indexOf(url.charAt(end)) < 0) end++;
        return start < 3 ? "" : url.substring(0, end);
    }

    public static String host(String url) {
        if (url == null) return "";
        int start = url.indexOf("://");
        if (start < 0) return "";
        start += 3;
        int end = start;
        while (end < url.length() && "/?#".indexOf(url.charAt(end)) < 0) end++;
        int at = url.lastIndexOf('@', end - 1);
        if (at >= start) start = at + 1;
        int colon = url.indexOf(':', start);
        if (colon >= start && colon < end && url.charAt(start) != '[') end = colon;
        return url.substring(start, end).toLowerCase(Locale.ROOT);
    }

    /** The page as Google translates it, or null for places Google can't or shouldn't see, such as the home network. */
    static String translated(String url, String language) {
        if (!origin(url).matches("https?://[^:@\\[]*[a-zA-Z][^.:@]*") || !host(url).contains(".") || host(url).endsWith(".local")) return null;
        return "https://translate.google.com/translate?sl=auto&tl=" + language + "&u=" + Uri.encode(url);
    }

    /** The other way round: "https://de-example-org.translate.goog/a?_x_tr_tl=en" becomes "https://de.example.org/a". */
    static String untranslated(String url) {
        String host = host(url);
        if (!host.endsWith(".translate.goog")) return null;
        String rest = url.substring(origin(url).length()).replaceAll("_x_tr_\\w+=[^&#]*&?", "").replaceAll("[?&](?=#|$)", "");
        return (url.contains("_x_tr_sch=http&") || url.endsWith("_x_tr_sch=http") ? "http://" : "https://")
                + host.replace(".translate.goog", "").replace("--", "\n").replace('-', '.').replace('\n', '-') + rest;
    }

    public static String extension(String url) {
        if (url == null) return "";
        int end = url.length();
        int q = url.indexOf('?');
        if (q >= 0) end = q;
        int h = url.indexOf('#');
        if (h >= 0 && h < end) end = h;
        int slash = url.lastIndexOf('/', end - 1);
        int dot = url.lastIndexOf('.', end - 1);
        // "https://example.com" has a dot but no file name.
        if (dot < slash || slash < 8 || dot < 0) return "";
        return url.substring(dot + 1, end).toLowerCase(Locale.ROOT);
    }

    /** Files a browser page cannot show, so they go straight to the download prompt. */
    public static boolean isDocument(String url) {
        return DOCUMENT.contains(extension(url));
    }

    /** Files that can be opened in the browser or saved. */
    public static boolean isViewable(String url) {
        String e = extension(url);
        return IMAGE.contains(e) || MEDIA.contains(e) || e.equals("txt");
    }

    public static String fileName(String url, String disposition, String mime) {
        String name = null;
        if (disposition != null) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("filename\\*?=(?:UTF-8'')?\"?([^\";]+)", java.util.regex.Pattern.CASE_INSENSITIVE)
                    .matcher(disposition);
            if (m.find()) name = Uri.decode(m.group(1).trim());
        }
        if (name == null) {
            Uri u = Uri.parse(url);
            if (u.isHierarchical()) {
                String image = u.getQueryParameter("imgurl"); // Google Images results
                String last = Uri.parse(image != null ? image : url).getLastPathSegment();
                if (last != null && last.lastIndexOf('.') > 0) name = last;
            }
        }
        if (name == null) name = URLUtil.guessFileName(url, disposition, mime);
        name = name.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", "_");
        if (name.startsWith(".")) name = "_" + name.substring(1);
        return name.length() > 120 ? name.substring(name.length() - 120) : name;
    }
}
