package com.example.tvbrowser.core;

import android.content.SharedPreferences;
import android.os.Build;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** The screens around {@link Sync}, and when it runs. Off until someone turns it on. */
final class Devices implements Sync.Browser {
    private static final long LOOK_AGAIN_MS = 20L * 3600 * 1000;

    private final BrowserActivity a;
    private final Extras extras;
    private final SharedPreferences prefs;
    private Sync.Server server;
    private boolean visible, busy;

    Devices(BrowserActivity activity, Extras e) {
        a = activity;
        extras = e;
        prefs = a.getSharedPreferences("sync", 0);
    }

    private boolean isOn() { return prefs.getString("code", null) != null; }

    /** Derived once for each code, because that takes a moment. */
    private byte[] key() throws GeneralSecurityException {
        String k = prefs.getString("key", null);
        if (k != null) return Base64.decode(k, Base64.NO_WRAP);
        byte[] made = Sync.key(prefs.getString("code", ""));
        prefs.edit().putString("key", Base64.encodeToString(made, Base64.NO_WRAP)).apply();
        return made;
    }

    private String self() {
        String id = prefs.getString("id", null);
        if (id == null) prefs.edit().putString("id", id = java.util.UUID.randomUUID().toString()).apply();
        return id;
    }

    private JSONObject read(String name) {
        try {
            return new JSONObject(prefs.getString(name, "{}"));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    // ---- when it runs ----

    void start() {
        visible = true;
        if (!isOn()) return;
        Http.IO.execute(() -> {
            listen();
            a.handler.postDelayed(soon, 4000);
        });
    }

    void stop() {
        visible = false;
        a.handler.removeCallbacks(soon);
        hangUp();
    }

    private synchronized void listen() {
        if (!visible || server != null || !isOn()) return;
        try {
            server = new Sync.Server(Sync.PORT, key(), this);
        } catch (IOException | GeneralSecurityException e) {
            Log.w("Monkey", "sync", e);
        }
    }

    private synchronized void hangUp() {
        if (server != null) server.close();
        server = null;
    }

    private final Runnable soon = () -> run(false, n -> { });

    /** Something changed here. Several changes in a row go out together. */
    void changed() {
        if (!isOn() || !visible) return;
        a.handler.removeCallbacks(soon);
        a.handler.postDelayed(soon, 5000);
    }

    interface Found { void on(int devices); }

    /** @param look searches the home network for the others, which takes a few seconds */
    private void run(boolean look, Found done) {
        if (busy || !isOn()) return;
        busy = true;
        Http.IO.execute(() -> {
            int n = 0;
            try {
                byte[] key = key();
                Set<String> known = new LinkedHashSet<>(prefs.getStringSet("at", new LinkedHashSet<>())), working = new LinkedHashSet<>();
                for (String host : known) if (Sync.exchange(host, Sync.PORT, 900, key, this)) working.add(host);
                long since = System.currentTimeMillis() - prefs.getLong("looked", 0);
                // The router may have given them other addresses. By itself it only looks about once a day.
                if (look || working.isEmpty() && (since < 0 || since > LOOK_AGAIN_MS)) {
                    prefs.edit().putLong("looked", System.currentTimeMillis()).apply();
                    for (String host : nearby()) if (!working.contains(host) && Sync.exchange(host, Sync.PORT, 900, key, this)) working.add(host);
                }
                n = working.size();
                known.addAll(working);
                if (n > 0) prefs.edit().putStringSet("at", look ? working : known).putLong("done", System.currentTimeMillis()).apply();
            } catch (GeneralSecurityException | JSONException | RuntimeException e) {
                Log.w("Monkey", "sync", e);
            }
            int found = n;
            a.runOnUiThread(() -> {
                busy = false;
                if (!a.isFinishing()) done.on(found);
            });
        });
    }

    /** Who answers on our port in this home network. */
    private static List<String> nearby() {
        List<String> out = java.util.Collections.synchronizedList(new ArrayList<>());
        String mine = Phone.address();
        if (mine == null) return out;
        mine = mine.substring(7, mine.lastIndexOf(':'));
        String net = mine.substring(0, mine.lastIndexOf('.') + 1);
        ExecutorService many = Executors.newFixedThreadPool(32);
        for (int i = 1; i < 255; i++) {
            String host = net + i;
            if (host.equals(mine)) continue;
            many.execute(() -> {
                try (java.net.Socket s = new java.net.Socket()) {
                    s.connect(new java.net.InetSocketAddress(host, Sync.PORT), 500);
                    out.add(host);
                } catch (IOException ignored) { }
            });
        }
        many.shutdown();
        try {
            many.awaitTermination(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return new ArrayList<>(out);
    }

    // ---- what goes over ----

    private interface Job { void run() throws JSONException; }

    /** Bookmarks belong to the main thread. */
    private void onMain(Job job) throws JSONException {
        JSONException[] wrong = {null};
        CountDownLatch done = new CountDownLatch(1);
        a.handler.post(() -> {
            try {
                job.run();
            } catch (JSONException e) {
                wrong[0] = e;
            }
            done.countDown();
        });
        try {
            if (!done.await(4, TimeUnit.SECONDS)) throw new JSONException("busy");
        } catch (InterruptedException e) {
            throw new JSONException("stopped");
        }
        if (wrong[0] != null) throw wrong[0];
    }

    private JSONObject stamped() throws JSONException {
        JSONObject state = Sync.stamp(read("state"), a.store.bookmarks, System.currentTimeMillis());
        prefs.edit().putString("state", state.toString()).apply();
        return state;
    }

    @Override
    public JSONObject ours() throws JSONException {
        JSONObject out = new JSONObject();
        onMain(() -> {
            out.put("marks", stamped());
            JSONObject tabs = read("tabs");
            if (!extras.on("sync_no_tabs")) {
                List<Store.Link> open = new ArrayList<>();
                for (Tab t : a.tabs) if (!t.isPrivate && !t.atStart && t.url.startsWith("http")) open.add(new Store.Link(t.title, t.url));
                tabs.put(self(), new JSONObject().put("name", name()).put("at", System.currentTimeMillis()).put("tabs", Store.linksToJson(open)));
            } else tabs.put(self(), new JSONObject().put("name", name()).put("at", System.currentTimeMillis()).put("tabs", new JSONArray()));
            out.put("tabs", tabs);
        });
        return out;
    }

    @Override
    public void theirs(JSONObject message) throws JSONException {
        onMain(() -> {
            JSONObject state = stamped();
            if (message.optJSONObject("marks") != null) Sync.merge(state, message.getJSONObject("marks"));
            boolean changed = Sync.apply(state, a.store.bookmarks, a.store.folders);
            JSONObject tabs = read("tabs");
            if (message.optJSONObject("tabs") != null) Sync.mergeTabs(tabs, message.getJSONObject("tabs"), self());
            prefs.edit().putString("state", state.toString()).putString("tabs", tabs.toString()).apply();
            if (changed) a.bookmarksArrived();
        });
    }

    private static String name() {
        String m = Build.MODEL == null ? "Device" : Build.MODEL;
        return Kind.TOUCH ? m : m.startsWith("AFT") ? "Fire TV" : m;
    }

    // ---- screens ----

    void addRow(List<Panel.Row> rows) {
        JSONObject tabs = read("tabs");
        if (isOn() && tabs.length() > 0) rows.add(new Panel.Row("On your other devices\u2026", this::others).value("" + tabs.length()));
    }

    private void others() {
        JSONObject all = read("tabs");
        new Panel(a, "On your other devices").rows(rows -> {
            for (java.util.Iterator<String> i = all.keys(); i.hasNext(); ) {
                JSONObject d = all.optJSONObject(i.next());
                if (d == null) continue;
                List<Store.Link> open = Store.linksFromJson(d.optJSONArray("tabs"));
                rows.add(new Panel.Row(d.optString("name"), () -> show(d.optString("name"), open))
                        .subtitle(android.text.format.DateUtils.getRelativeTimeSpanString(d.optLong("at")).toString()).value("" + open.size()));
            }
        }).show();
    }

    private void show(String name, List<Store.Link> open) {
        new Panel(a, name).rows(rows -> {
            for (Store.Link l : open) rows.add(new Panel.Row(l.title, () -> a.openTab(l.url, null, true)).subtitle(l.url).site(a.pictures, l.url));
            rows.add(new Panel.Row("Close", null));
        }).show();
    }

    Panel.Row menuRow() { return new Panel.Row("Sync with your devices\u2026", this::menu).value(BrowserActivity.onOff(isOn())); }

    private static String spaced(String code) { return code.replaceAll("(.{4})(?=.)", "$1 "); }

    private void menu() {
        if (!isOn()) {
            new Panel(a, "Sync").message("Keeps your bookmarks the same on your devices and shows the tabs of the others. It works over your own Wi-Fi, encrypted, with no account.\n\nUse it on devices with Chunky.").rows(rows -> {
                rows.add(new Panel.Row("This is my first device", () -> turnOn(Phone.newCode() + Phone.newCode().substring(4))).subtitle("Shows a code for the others"));
                rows.add(new Panel.Row("I have a code\u2026", () -> new Panel(a, "Code from your other device").input("abcd efgh jkmn", "", true, t -> {
                    String code = t.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
                    if (code.length() == 12) turnOn(code);
                    else Ui.toast(a, "The code has 12 letters and numbers");
                }).show()));
                rows.add(new Panel.Row("Cancel", null));
            }).show();
            return;
        }
        long done = prefs.getLong("done", 0);
        new Panel(a, "Sync").message("Code for your other devices:\n" + spaced(prefs.getString("code", ""))
                + "\n\nThey sync while the browser is open on both, on the same Wi-Fi.").rows(rows -> {
            rows.add(new Panel.Row("Sync now", this::now).subtitle(done == 0 ? "Not synced yet" : "Last time: " + android.text.format.DateUtils.getRelativeTimeSpanString(done)));
            if (read("tabs").length() > 0) rows.add(new Panel.Row("Tabs on your other devices\u2026", this::others));
            rows.add(new Panel.Row("Show my tabs to them", () -> {
                extras.set("sync_no_tabs", !extras.on("sync_no_tabs"));
                changed();
            }).value(BrowserActivity.onOff(!extras.on("sync_no_tabs"))).stay());
            rows.add(new Panel.Row("Turn off", () -> {
                hangUp();
                prefs.edit().clear().apply();
                Ui.toast(a, "Sync is off. Your bookmarks stay.");
            }));
            rows.add(new Panel.Row("Close", null));
        }).show();
    }

    private void turnOn(String code) {
        prefs.edit().clear().putString("code", code).apply();
        Ui.toast(a, "Sync is on");
        Http.IO.execute(() -> {
            listen();
            a.runOnUiThread(this::now);
        });
        menu();
    }

    private void now() {
        if (busy) {
            Ui.toast(a, "Already looking");
            return;
        }
        Ui.toast(a, "Looking for your devices\u2026");
        run(true, n -> Ui.toast(a, n == 0 ? "No other device found. Open the browser on it and choose Sync now again."
                : n == 1 ? "Synced with 1 device" : "Synced with " + n + " devices"));
    }
}
