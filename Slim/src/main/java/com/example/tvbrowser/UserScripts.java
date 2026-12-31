package com.example.tvbrowser;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import com.example.tvbrowser.core.Http;
import com.example.tvbrowser.core.Ui;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Installing and running userscripts.
 *
 * <p>Pages carry no extra weight unless a script is switched on. Each script is registered on its
 * own, so a mistake in one cannot stop the others.
 */
final class UserScripts {

    static final class Script {
        String id, name, url, code, libraries = "";
        boolean enabled = true;
        String version = "";
        boolean atStart, noFrames;
        final JSONArray match = new JSONArray(), exclude = new JSONArray();
        final List<String> require = new ArrayList<>();
        /** Name to address while installing, then name to content as a data: address. */
        JSONObject resources = new JSONObject();
    }

    private static final Pattern HEADER =
            Pattern.compile("//\\s*==UserScript==(.*?)//\\s*==/UserScript==", Pattern.DOTALL);
    private static final Pattern FIELD = Pattern.compile("(?m)^\\s*//\\s*@([\\w:-]+)[ \\t]*(.*?)\\s*$");
    private static final String BRIDGE = "__monkeyGM";

    private final Activity activity;
    private final File dir;
    private final SharedPreferences values;
    private final String secret = UUID.randomUUID().toString();
    private final String callback = "__" + UUID.randomUUID().toString().replace("-", "");
    private final Handler ui = new Handler(Looper.getMainLooper());
    private String wrapper;
    final List<Script> scripts = new ArrayList<>();

    UserScripts(Activity a) {
        activity = a;
        dir = new File(a.getFilesDir(), "scripts");
        values = a.getSharedPreferences("userscript_values", Context.MODE_PRIVATE);
        dir.mkdirs();
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) read(f);
        Collections.sort(scripts, (x, y) -> x.name.compareToIgnoreCase(y.name));
    }

    private void read(File f) {
        try {
            JSONObject o = new JSONObject(new String(Http.bytes(new FileInputStream(f)), "UTF-8"));
            Script s = parse(o.getString("code"), o.optString("url"));
            s.id = f.getName();
            s.enabled = o.optBoolean("enabled", true);
            s.libraries = o.optString("libraries");
            JSONObject saved = o.optJSONObject("resources");
            s.resources = saved == null ? new JSONObject() : saved;
            scripts.add(s);
        } catch (Exception e) {
            Log.w("Monkey", "script " + f, e);
        }
    }

    private void write(Script s) {
        try (FileOutputStream out = new FileOutputStream(new File(dir, s.id))) {
            out.write(new JSONObject().put("url", s.url).put("code", s.code).put("enabled", s.enabled)
                    .put("libraries", s.libraries).put("resources", s.resources).toString().getBytes("UTF-8"));
        } catch (IOException | JSONException e) {
            Log.w("Monkey", "save script", e);
        }
    }

    // ---- reading the header ----

    static Script parse(String code, String url) {
        Script s = new Script();
        s.id = UUID.randomUUID().toString();
        s.code = code;
        s.url = url == null ? "" : url;
        s.name = s.url.substring(s.url.lastIndexOf('/') + 1);
        Matcher h = HEADER.matcher(code);
        if (h.find()) {
            Matcher f = FIELD.matcher(h.group(1));
            while (f.find()) {
                String v = f.group(2);
                if (v.isEmpty() && !f.group(1).equals("noframes")) continue;
                switch (f.group(1)) {
                    case "name": s.name = v; break;
                    case "version": s.version = v; break;
                    case "match": s.match.put(matchPattern(v)); break;
                    case "include": s.match.put(glob(v)); break;
                    case "exclude": s.exclude.put(glob(v)); break;
                    case "exclude-match": s.exclude.put(matchPattern(v)); break;
                    case "run-at": s.atStart = v.equals("document-start"); break;
                    case "noframes": s.noFrames = true; break;
                    case "require": s.require.add(v); break;
                    case "resource":
                        String[] r = v.split("\\s+", 2);
                        try {
                            if (r.length > 1) s.resources.put(r[0], r[1]);
                        } catch (JSONException ignored) { }
                        break;
                }
            }
        }
        return s;
    }

    /** "*://*.example.com/watch*" as a regular expression. */
    static String matchPattern(String p) {
        if (p.equals("<all_urls>") || p.equals("*")) return "^https?://";
        Matcher m = Pattern.compile("^(\\*|https?|file)://([^/]*)(/.*)?$").matcher(p);
        if (!m.find()) return glob(p);
        String scheme = m.group(1).equals("*") ? "https?" : m.group(1), host = m.group(2);
        String h;
        if (host.equals("*")) h = "[^/]*";
        else if (host.startsWith("*.")) h = "([^/]*\\.)?" + escape(host.substring(2));
        else h = escape(host);
        if (!host.contains(":")) h += "(:\\d+)?";
        return "^" + scheme + "://" + h + escape(m.group(3) == null ? "/" : m.group(3)) + "$";
    }

    static String glob(String p) {
        if (p.length() > 2 && p.startsWith("/") && p.endsWith("/")) return p.substring(1, p.length() - 1);
        return "^" + escape(p) + "$";
    }

    private static String escape(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '*') b.append(".*");
            else if ("\\^$.|?+()[]{}/".indexOf(c) >= 0) b.append('\\').append(c);
            else b.append(c);
        }
        return b.toString();
    }

    // ---- changing the list ----

    /** Fetches what the script needs, then saves it. Replaces an older copy with the same name. */
    void install(Script s, Runnable done) {
        Http.IO.execute(() -> {
            StringBuilder libs = new StringBuilder();
            String problem = null;
            for (String r : s.require) {
                try {
                    libs.append(Http.text(r)).append("\n;\n");
                } catch (Exception e) {
                    problem = r;
                }
            }
            s.libraries = libs.toString();
            JSONObject got = new JSONObject();
            for (Iterator<String> i = s.resources.keys(); i.hasNext(); ) {
                String n = i.next(), from = s.resources.optString(n);
                try {
                    HttpURLConnection c = Http.open(from);
                    byte[] b = Http.bytes(c.getInputStream());
                    got.put(n, "data:" + c.getContentType() + ";base64," + Base64.encodeToString(b, Base64.NO_WRAP));
                } catch (Exception e) {
                    problem = from;
                }
            }
            s.resources = got;
            String missing = problem;
            ui.post(() -> {
                for (Script old : new ArrayList<>(scripts)) {
                    if (old.name.equals(s.name)) {
                        s.id = old.id; // keeps its saved values
                        scripts.remove(old);
                    }
                }
                scripts.add(s);
                write(s);
                Ui.toast(activity, missing == null ? "Installed: " + s.name
                        : "Installed, but a library is missing: " + missing);
                done.run();
            });
        });
    }

    void setEnabled(Script s, boolean on) {
        s.enabled = on;
        write(s);
    }

    void remove(Script s) {
        scripts.remove(s);
        new File(dir, s.id).delete();
        SharedPreferences.Editor e = values.edit();
        for (String k : values.getAll().keySet()) if (k.startsWith(s.id + "/")) e.remove(k);
        e.apply();
    }

    // ---- running ----

    /** Called for every new page view, and again after the list of scripts changed. */
    @SuppressLint({"JavascriptInterface", "AddJavascriptInterface"})
    void attach(WebView w, List<Glue.Script> handlers) {
        for (Glue.Script h : handlers) h.remove();
        handlers.clear();
        w.removeJavascriptInterface(BRIDGE);
        boolean any = false;
        for (Script s : scripts) {
            if (!s.enabled) continue;
            any = true;
            if (Glue.startsScripts()) {
                handlers.add(Glue.addScript(w, wrap(s), Collections.singleton("*")));
            }
        }
        if (any) w.addJavascriptInterface(new Bridge(w), BRIDGE);
    }

    /** Older WebViews can't run scripts at the start of a page, so they get them as early as possible. */
    void pageStarted(WebView w) {
        if (!Glue.startsScripts()) for (Script s : scripts) if (s.enabled && s.atStart) w.evaluateJavascript(wrap(s), null);
    }

    void pageFinished(WebView w, String url) {
        if (!Glue.startsScripts()) for (Script s : scripts) if (s.enabled && !s.atStart) w.evaluateJavascript(wrap(s), null);
    }

    private String wrap(Script s) {
        if (wrapper == null) wrapper = Http.asset(activity, "userscript.js");
        // The script goes in last, so nothing inside it can be mistaken for a mark.
        String head = wrapper
                .replace("__SECRET__", JSONObject.quote(secret))
                .replace("__CALLBACK__", JSONObject.quote(callback))
                .replace("__ID__", JSONObject.quote(s.id))
                .replace("__NOFRAMES__", String.valueOf(s.noFrames))
                .replace("__MATCH__", s.match.toString())
                .replace("__EXCLUDE__", s.exclude.toString())
                .replace("__RESOURCES__", s.resources.toString())
                .replace("__AT_START__", String.valueOf(s.atStart))
                .replace("__VERSION__", JSONObject.quote(s.version))
                .replace("__NAME__", JSONObject.quote(s.name));
        int at = head.indexOf("__CODE__");
        return head.substring(0, at) + s.libraries + "\n" + s.code + "\n" + head.substring(at + 8);
    }

    /** What scripts can ask the app for. Every method checks the secret first. */
    private final class Bridge {
        private final WebView web;

        Bridge(WebView w) { web = w; }

        @JavascriptInterface
        public String value(String key, String script, String action, String name, String value) {
            if (!secret.equals(key)) return null;
            String k = script + "/" + name;
            switch (action) {
                case "get": return values.getString(k, null);
                case "set": values.edit().putString(k, value).apply(); return null;
                case "delete": values.edit().remove(k).apply(); return null;
                case "list":
                    JSONArray a = new JSONArray();
                    for (String x : values.getAll().keySet()) {
                        if (x.startsWith(script + "/")) a.put(x.substring(script.length() + 1));
                    }
                    return a.toString();
                default: return null;
            }
        }

        @JavascriptInterface
        public void say(String key, String what, String text) {
            if (!secret.equals(key)) return;
            ui.post(() -> {
                if (what.equals("toast")) Ui.toast(activity, text);
                else ((ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE))
                        .setPrimaryClip(ClipData.newPlainText("Userscript", text));
            });
        }

        @JavascriptInterface
        public void request(String key, String call, String details) {
            if (!secret.equals(key)) return;
            Http.IO.execute(() -> {
                String reply = fetch(details).toString();
                ui.post(() -> web.evaluateJavascript(
                        "window." + callback + "&&" + callback + "(" + JSONObject.quote(call) + "," + reply + ")", null));
            });
        }
    }

    private static JSONObject fetch(String details) {
        JSONObject out = new JSONObject();
        HttpURLConnection c = null;
        try {
            JSONObject d = new JSONObject(details);
            String url = d.getString("url");
            if (!url.startsWith("http://") && !url.startsWith("https://")) throw new IOException("Only web addresses");
            c = Http.open(url);
            c.setRequestMethod(d.getString("method").toUpperCase(java.util.Locale.ROOT));
            c.setReadTimeout(d.getInt("timeout"));
            JSONObject h = d.getJSONObject("headers");
            for (Iterator<String> i = h.keys(); i.hasNext(); ) {
                String k = i.next();
                c.setRequestProperty(k, h.getString(k));
            }
            String data = d.getString("data");
            if (!data.isEmpty() && !c.getRequestMethod().equals("GET")) {
                c.setDoOutput(true);
                c.getOutputStream().write(data.getBytes("UTF-8"));
            }
            int status = c.getResponseCode();
            InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
            byte[] body = in == null ? new byte[0] : Http.bytes(in);
            StringBuilder headers = new StringBuilder();
            for (int i = 0; c.getHeaderField(i) != null; i++) {
                if (c.getHeaderFieldKey(i) != null) {
                    headers.append(c.getHeaderFieldKey(i)).append(": ").append(c.getHeaderField(i)).append("\r\n");
                }
            }
            out.put("ok", true).put("status", status).put("statusText", String.valueOf(c.getResponseMessage()))
                    .put("finalUrl", c.getURL().toString()).put("responseHeaders", headers.toString());
            if (d.getBoolean("binary")) out.put("base64", Base64.encodeToString(body, Base64.NO_WRAP));
            else out.put("responseText", new String(body, "UTF-8"));
        } catch (Exception e) {
            out = new JSONObject();
            try {
                out.put("ok", false).put("error", String.valueOf(e.getMessage()))
                        .put("timeout", e instanceof SocketTimeoutException);
            } catch (JSONException ignored) { }
        } finally {
            if (c != null) c.disconnect();
        }
        return out;
    }
}
