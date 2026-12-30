package com.example.tvbrowser.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Logins that another app exported: a table (CSV) from Chrome, Edge, Firefox, Apple Passwords, Bitwarden, 1Password,
 * LastPass, Dashlane, NordPass, Proton Pass or KeePass, or Bitwarden's JSON. Columns are found by their names.
 */
final class PasswordFile {
    static final class Login {
        final String site, user, password;

        Login(String site, String user, String password) {
            this.site = site;
            this.user = user;
            this.password = password;
        }
    }

    static final class Locked extends Exception { }

    private PasswordFile() {}

    /** @throws Locked when the file is encrypted with another app's password */
    static List<Login> read(String text) throws Locked {
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        List<Login> out = new ArrayList<>();
        if (text.trim().startsWith("{")) {
            try {
                bitwarden(new JSONObject(text), out);
            } catch (JSONException ignored) { }
            return out;
        }
        List<List<String>> table = table(text);
        if (table.isEmpty()) return out;
        List<String> head = table.get(0);
        int url = column(head, "url|login_uri|uri|web ?site|website address|login_url"), user = column(head, "username|login_username|user ?name|login name|user|login"),
                mail = column(head, "e-?mail"), pass = column(head, "password|login_password");
        if (url < 0 || pass < 0) return out;
        for (List<String> row : table.subList(1, table.size())) {
            String name = cell(row, user);
            // Bitwarden puts several addresses of one login into the same cell.
            for (String address : cell(row, url).split(",(?=[a-z]+://)")) add(out, address, name.isEmpty() ? cell(row, mail) : name, cell(row, pass));
        }
        return out;
    }

    private static void bitwarden(JSONObject o, List<Login> out) throws JSONException, Locked {
        if (o.optBoolean("encrypted")) throw new Locked();
        JSONArray items = o.getJSONArray("items");
        for (int i = 0; i < items.length(); i++) {
            JSONObject login = items.getJSONObject(i).optJSONObject("login");
            JSONArray uris = login == null ? null : login.optJSONArray("uris");
            for (int n = 0; uris != null && n < uris.length(); n++) {
                add(out, text(uris.getJSONObject(n), "uri"), text(login, "username"), text(login, "password"));
            }
        }
    }

    private static String text(JSONObject o, String name) { return o.isNull(name) ? "" : o.optString(name); }

    private static void add(List<Login> out, String address, String user, String password) {
        address = address.trim();
        if (address.isEmpty() || password.isEmpty()) return;
        if (!address.contains("://")) address = "https://" + address;
        String site = Urls.origin(address).toLowerCase(Locale.ROOT); // empty for logins of phone apps
        if (!site.contains(".") && !site.contains("localhost")) return;
        for (Login l : out) if (l.site.equals(site) && l.user.equals(user)) return;
        out.add(new Login(site, user, password));
    }

    private static int column(List<String> head, String names) {
        for (int i = 0; i < head.size(); i++) if (head.get(i).trim().toLowerCase(Locale.ROOT).matches(names)) return i;
        return -1;
    }

    private static String cell(List<String> row, int i) { return i >= 0 && i < row.size() ? row.get(i) : ""; }

    /** Quoted cells may hold commas, line breaks and doubled quotes. */
    static List<List<String>> table(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        int lineEnd = text.indexOf('\n');
        String first = lineEnd < 0 ? text : text.substring(0, lineEnd);
        char between = first.indexOf(',') >= 0 ? ',' : first.indexOf(';') >= 0 ? ';' : '\t';
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c != '"') cell.append(c);
                else if (i + 1 < text.length() && text.charAt(i + 1) == '"') cell.append(text.charAt(++i));
                else quoted = false;
            } else if (c == '"' && cell.length() == 0) quoted = true;
            else if (c == between || c == '\n') {
                row.add(cell.toString());
                cell.setLength(0);
                if (c == '\n') {
                    rows.add(row);
                    row = new ArrayList<>();
                }
            } else if (c != '\r') cell.append(c);
        }
        if (cell.length() > 0 || !row.isEmpty()) {
            row.add(cell.toString());
            rows.add(row);
        }
        return rows;
    }

    // ---- which page may have which login ----

    static final int NO = 0, SAME = 1, BELOW = 2;

    /**
     * SAME: the same address, give or take "www." and with https where http was saved. BELOW: a subdomain of it, which
     * may belong to somebody else, so the person is told.
     */
    static int fits(String saved, String page) {
        if (saved.equals(page)) return SAME;
        if (!page.startsWith("https://")) return NO;
        String a = saved.substring(saved.indexOf("://") + 3), b = page.substring(8);
        if (a.startsWith("www.")) a = a.substring(4);
        if (b.startsWith("www.")) b = b.substring(4);
        return a.equals(b) ? SAME : b.endsWith("." + a) ? BELOW : NO;
    }
}
