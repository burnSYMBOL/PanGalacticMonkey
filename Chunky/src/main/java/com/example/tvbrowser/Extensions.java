package com.example.tvbrowser;

import android.util.Log;

import com.example.tvbrowser.core.Panel;
import com.example.tvbrowser.core.PinnedButton;
import com.example.tvbrowser.core.Ui;
import com.example.tvbrowser.core.Urls;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.WebExtension;
import org.mozilla.geckoview.WebExtensionController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Firefox extensions: installing, their pop-ups and settings, and the screen that lists them. */
final class Extensions implements WebExtensionController.PromptDelegate, WebExtension.ActionDelegate,
        WebExtension.TabDelegate, WebExtension.SessionTabDelegate, WebExtensionController.AddonManagerDelegate {
    private static final String LATEST = "https://addons.mozilla.org/firefox/downloads/latest/";
    private static final String DARK_READER = "addon@darkreader.org";
    /** Name, id, address and purpose of the suggested ones. */
    private static final String[][] PRESETS = {
            {"uBlock Origin", "uBlock0@raymondhill.net", LATEST + "ublock-origin/latest.xpi", "Blocks ads and trackers. Start with this one"},
            {"Dark Reader", DARK_READER, LATEST + "darkreader/latest.xpi", "Makes every website dark. Asks for a donation, but works without. Slows down small sticks"},
            {"Tampermonkey", "firefox@tampermonkey.net", LATEST + "tampermonkey/latest.xpi", "Runs userscripts, small programs that change websites"},
            {"I still don't care about cookies", "idcac-pub@guus.ninja", LATEST + "istilldontcareaboutcookies/latest.xpi", "Gets rid of cookie pop-ups"},
            {"Privacy Badger", "jid1-MnnxcxisBPnSXQ@jetpack", LATEST + "privacy-badger17/latest.xpi", "Learns which trackers follow you, and stops them"},
    };
    /** Id and settings page of extensions that don't declare one in their manifest. */
    private static final String[][] UNDECLARED_SETTINGS = {
            {DARK_READER, "ui/options/index.html"},
            {"adguardadblocker@adguard.com", "pages/options.html"},
    };

    private final MainActivity activity;
    private final WebExtensionController controller;
    private final List<WebExtension> installed = new ArrayList<>();
    private final Map<String, WebExtension.Action> actions = new HashMap<>();
    private Panel panel;
    private String busy;

    Extensions(MainActivity a, WebExtensionController c) {
        activity = a;
        controller = c;
        c.setPromptDelegate(this);
        c.setAddonManagerDelegate(this);
        pinned.addAll(java.util.Arrays.asList(prefs().getString("toolbar", "").split("\n")));
        pinned.remove("");
        Engine.whenReady(this::refresh);
    }

    int count() { return installed.size(); }

    private void refresh() {
        controller.list().accept(all -> {
            installed.clear();
            for (WebExtension e : all) {
                if (Engine.isOurs(activity, e)) continue;
                installed.add(e);
                e.setActionDelegate(this);
                e.setTabDelegate(this);
                if (!Engine.sparing && !paused && (e.metaData.disabledFlags & WebExtension.DisabledFlags.APP) != 0) {
                    controller.enable(e, WebExtensionController.EnableSource.APP).accept(now -> refresh(), x -> Log.w("Monkey", "wake", x));
                }
                activity.eachTab(t -> watch(e, t));
            }
            showPinned();
            if (panel != null && panel.isShowing()) panel.refresh();
        }, e -> Log.w("Monkey", "extension list", e));
    }

    // ---- buttons of the remote ----

    static final String BUTTON = "addon:";

    void addButtonActions(List<String[]> all) { for (WebExtension e : installed) all.add(new String[]{BUTTON + e.id, "Open " + name(e)}); }

    void press(String action) {
        WebExtension e = find(action.substring(BUTTON.length()));
        if (e == null) Ui.toast(activity, "That add-on isn't installed any more");
        else openPopup(e);
    }

    // ---- without any of them, to see whether one causes trouble ----

    /** Until the browser starts anew. Each one keeps its settings, and whether it was on. */
    private static boolean paused;

    private void pauseAll(boolean on) {
        paused = on;
        if (!on) { // refresh() wakes them
            refresh();
            handler.postDelayed(activity::reloadPage, 1500);
            return;
        }
        List<GeckoResult<WebExtension>> all = new ArrayList<>();
        for (WebExtension e : installed) if (e.metaData.enabled) all.add(controller.disable(e, WebExtensionController.EnableSource.APP));
        GeckoResult.allOf(all).accept(done -> changed("All add-ons are paused"), this::failed);
    }

    // ---- the first start ----

    private String agreed; // to this one just now, so Gecko's own question would be the same again

    void offerBlocker() {
        if (find(PRESETS[0][1]) != null) return;
        new Panel(activity, "Block ads?").message("uBlock Origin blocks ads and trackers on every website. To do that, it can read and change the pages you open."
                + "\n\nIt comes from Mozilla's add-on store and takes about 90 MB of memory, so you only get it if you want it.").rows(rows -> {
            rows.add(new Panel.Row("Block ads", () -> {
                agreed = PRESETS[0][1];
                install(PRESETS[0][2]);
            }));
            rows.add(new Panel.Row("Not now", null).subtitle("Later: Extensions \u2192 Suggested add-ons"));
        }).show();
    }

    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());

    private android.content.SharedPreferences prefs() { return activity.getSharedPreferences("chunky", 0); }

    // ---- their buttons in the bar ----

    private static final int ROOM = 6;
    /** Ids, from left to right. */
    private final List<String> pinned = new ArrayList<>();
    private final Map<String, PinnedButton> buttons = new HashMap<>();
    /** What a button looks like for one page, such as the number of blocked ads. */
    private final Map<GeckoSession, Map<String, WebExtension.Action>> onPage = new java.util.WeakHashMap<>();
    private final Map<String, org.mozilla.geckoview.Image> drawn = new HashMap<>();
    private String fresh; // just installed, so the question about its button is still to come

    private void showPinned() {
        if (buttons.isEmpty() && pinned.isEmpty()) return;
        activity.unpinAll();
        buttons.clear();
        drawn.clear();
        for (String id : pinned) {
            WebExtension e = find(id);
            if (e == null || !e.metaData.enabled) continue;
            buttons.put(id, activity.pinButton(name(e), () -> openPopup(e)));
            draw(id);
        }
    }

    void tabChanged() { for (String id : buttons.keySet()) draw(id); }

    private void draw(String id) {
        PinnedButton b = buttons.get(id);
        WebExtension e = find(id);
        if (b == null || e == null || activity.front() == null) return;
        WebExtension.Action a = actions.get(id);
        Map<String, WebExtension.Action> here = onPage.get(activity.front().session);
        if (here != null && here.get(id) != null) a = a == null ? here.get(id) : here.get(id).withDefault(a);
        b.badge(a == null ? null : a.badgeText, a == null || a.badgeBackgroundColor == null ? 0xFF55555E : a.badgeBackgroundColor,
                a == null || a.badgeTextColor == null ? 0xFFFFFFFF : a.badgeTextColor);
        b.setImageAlpha(a == null || Boolean.FALSE.equals(a.enabled) ? 110 : 255);
        org.mozilla.geckoview.Image icon = a != null && a.icon != null ? a.icon : e.metaData.icon;
        if (icon == null || icon == drawn.get(id)) return;
        drawn.put(id, icon);
        icon.getBitmap(Ui.dp(activity, 24)).accept(p -> { if (p != null && drawn.get(id) == icon) b.setImageBitmap(p); },
                x -> Log.w("Monkey", "button picture", x));
    }

    private void pin(WebExtension e, boolean on) {
        if (on && pinned.size() >= ROOM) {
            Ui.toast(activity, "The toolbar has room for " + ROOM + ". Take one off first");
            return;
        }
        pinned.remove(e.id);
        if (on) pinned.add(e.id);
        keepPinned();
        showPinned();
    }

    private void keepPinned() { prefs().edit().putString("toolbar", android.text.TextUtils.join("\n", pinned)).apply(); }

    private void offerButton(WebExtension e) {
        if (pinned.contains(e.id) || pinned.size() >= ROOM) return;
        new Panel(activity, "Add " + name(e) + " to the toolbar?")
                .message("One press then opens its controls over the page, so you see every change as you make it.").rows(rows -> {
            rows.add(new Panel.Row("Add to the toolbar", () -> {
                pin(e, true);
                if (panel != null) panel.dismiss(); // so that the button can be seen
            }));
            rows.add(new Panel.Row("Not now", null).subtitle("Later: Extensions \u2192 " + name(e)));
        }).show();
    }

    boolean hasDarkReader() {
        WebExtension e = find(DARK_READER);
        return e != null && e.metaData.enabled;
    }

    // ---- news from Gecko, also about what a web page installed ----

    @Override
    public void onInstalled(WebExtension e) {
        if (e.id.endsWith("@tvbrowser") || find(e.id) != null) return; // one of ours, or an update
        fresh = e.id.equals(agreed) ? null : e.id; // one question is enough at the first start
        agreed = null;
        refresh();
    }

    @Override
    public void onInstallationFailed(WebExtension e, WebExtension.InstallException x) {
        // Gecko turns themes down. From the address of the page it can still be had.
        if (x == null || x.code != WebExtension.InstallException.ErrorCodes.ERROR_UNSUPPORTED_ADDON_TYPE || getting != null) return;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("https://addons\\.mozilla\\.org/.*/addon/([^/?#]+)").matcher(activity.front().url);
        if (m.find()) activity.themes().fromStorePage(m.group(1));
    }

    // ---- updates without being asked for ----

    private static final long DAY = 86_400_000;
    private boolean quiet, silent;
    /** Add-ons whose update waits for a yes, because it wants more access. */
    private final java.util.Set<String> wantMore = new java.util.HashSet<>();

    private boolean updates() { return prefs().getBoolean("addon_updates", false); }

    /** Once a day, and not while the first pages load. One after another, so that it never gets in the way. */
    void updateSoon() {
        if (updates() && System.currentTimeMillis() - prefs().getLong("addons_checked", 0) > DAY) {
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> updateAll(null), 60_000);
        }
    }

    /** @param told null to work in silence */
    private void updateAll(java.util.function.Consumer<String> told) {
        if (quiet || activity.isDestroyed()) return;
        quiet = true;
        silent = told == null;
        updateNext(new ArrayList<>(installed), new ArrayList<>(), told);
    }

    private void updateNext(List<WebExtension> left, List<String> done, java.util.function.Consumer<String> told) {
        if (left.isEmpty()) {
            quiet = silent = false;
            prefs().edit().putLong("addons_checked", System.currentTimeMillis()).apply();
            refresh();
            if (told != null) told.accept(done.isEmpty() ? "All add-ons are up to date" : "Updated: " + android.text.TextUtils.join(", ", done));
            return;
        }
        WebExtension e = left.remove(0);
        controller.update(e).accept(now -> {
            if (now != null) done.add(name(now));
            updateNext(left, done, told);
        }, x -> {
            Log.w("Monkey", "add-on update", x);
            updateNext(left, done, told);
        });
    }

    void watch(GeckoTab t) {
        for (WebExtension e : installed) watch(e, t);
    }

    private void watch(WebExtension e, GeckoTab t) {
        t.session.getWebExtensionController().setTabDelegate(e, this);
        t.session.getWebExtensionController().setActionDelegate(e, this);
    }

    // ---- the screen ----

    void show() {
        panel = new Panel(activity, "Extensions").rows(rows -> {
            panel.message(busy);
            for (WebExtension e : installed) {
                rows.add(new Panel.Row(name(e), () -> manage(e))
                        .subtitle("Version " + e.metaData.version + (wantMore.contains(e.id) ? " \u00b7 Its update wants more access" : ""))
                        .value(e.metaData.enabled ? "ON" : paused ? "PAUSED" : "OFF"));
            }
            if (!installed.isEmpty()) {
                rows.add(new Panel.Row("Pause all add-ons", () -> pauseAll(!paused))
                        .subtitle("To see whether one causes trouble. They come back at the next start").value(paused ? "ON" : "OFF"));
                rows.add(activity.more().popupSize());
                rows.add(new Panel.Row("Update add-ons automatically", () -> {
                    prefs().edit().putBoolean("addon_updates", !updates()).apply();
                    updateSoon();
                }).subtitle("Once a day, while you browse").value(updates() ? "ON" : "OFF").stay());
                rows.add(new Panel.Row("Check all for updates now", () -> {
                    Ui.toast(activity, "Looking for updates\u2026");
                    updateAll(news -> Ui.toast(activity, news));
                }).stay());
            }
            rows.add(new Panel.Row("Firefox themes\u2026", activity.themes()::show).subtitle("New colors and pictures for the browser"));
            rows.add(new Panel.Row("Suggested add-ons\u2026", this::suggest).subtitle("Block ads, dark pages, userscripts and more"));
            rows.add(new Panel.Row("+ Other extension\u2026", () ->
                    new Panel(activity, "Extension address").input("https://example.com/extension.xpi", "", true,
                            t -> install(Urls.asAddress(t))).show()));
            rows.add(new Panel.Row("Browse addons.mozilla.org", () ->
                    activity.openPage("https://addons.mozilla.org/firefox/")));
        });
        panel.show();
        refresh();
    }

    /** All of them from Mozilla's own store, checked to work on Android. */
    private void suggest() {
        panel = new Panel(activity, "Suggested add-ons").rows(rows -> {
            panel.message(busy != null ? busy : "They come from Mozilla's add-on store. Press one to get it.");
            for (String[] p : PRESETS) {
                WebExtension e = find(p[1]);
                rows.add(new Panel.Row(p[0], () -> {
                    if (e == null) install(p[2]);
                    else manage(e);
                }).subtitle(p[3]).value(e == null ? "GET" : e.metaData.enabled ? "ON" : "OFF").stay());
            }
            rows.add(new Panel.Row("Back", this::show));
        });
        panel.show();
    }

    // ---- backup ----

    JSONArray list() throws JSONException {
        JSONArray all = new JSONArray();
        for (WebExtension e : installed) all.put(new JSONObject().put("id", e.id).put("name", name(e)).put("toolbar", pinned.contains(e.id)));
        return all;
    }

    /** Offers what the backup had and this device lacks. Slim's own ad blocker and userscripts need an add-on here. */
    boolean offer(JSONObject backup) {
        Map<String, String> missing = new java.util.LinkedHashMap<>();
        JSONObject ads = backup.optJSONObject("adblock");
        JSONArray scripts = backup.optJSONArray("userscripts"), all = backup.optJSONArray("extensions");
        if (ads != null && ads.optBoolean("on")) missing.put(PRESETS[0][1], PRESETS[0][0]);
        if (scripts != null && scripts.length() > 0) missing.put(PRESETS[2][1], PRESETS[2][0]);
        for (int i = 0; all != null && i < all.length(); i++) {
            JSONObject e = all.optJSONObject(i);
            String id = e == null ? "" : e.optString("id");
            if (!id.matches("[\\w.@{}+-]{1,100}")) continue;
            missing.put(id, e.optString("name", id));
            if (e.optBoolean("toolbar") && !pinned.contains(id) && pinned.size() < ROOM) pinned.add(id);
        }
        keepPinned();
        showPinned();
        for (WebExtension e : installed) missing.remove(e.id);
        if (missing.isEmpty()) return false;
        panel = new Panel(activity, backup.has("kind") || backup.has("settings") ? "Add-ons from your backup" : "Add-ons from your other device").rows(rows -> {
            panel.message(busy != null ? busy : "Press one to get it from Mozilla's add-on store. Its own settings are not part of a backup.");
            for (Map.Entry<String, String> m : missing.entrySet()) {
                boolean here = find(m.getKey()) != null;
                rows.add(new Panel.Row(m.getValue(), () -> {
                    if (!here) install(LATEST + android.net.Uri.encode(m.getKey()) + "/latest.xpi");
                }).value(here ? "ON" : "GET").stay());
            }
            rows.add(new Panel.Row("Done", null));
        });
        panel.show();
        return true;
    }

    /** What the other devices may offer to get. */
    JSONArray forOthers() {
        try {
            return installed.isEmpty() ? null : list();
        } catch (JSONException e) {
            return null;
        }
    }

    /** Dark Reader works through every page again and again. It comes back when the browser starts anew. */
    boolean spare() {
        WebExtension e = find(DARK_READER);
        if (e == null || !e.metaData.enabled) return false;
        controller.disable(e, WebExtensionController.EnableSource.APP).accept(now -> refresh(), x -> Log.w("Monkey", "spare", x));
        return true;
    }

    private void manage(WebExtension e) {
        new Panel(activity, name(e)).message(e.metaData.description).rows(rows -> {
            rows.add(new Panel.Row("Open", () -> openPopup(e)).subtitle("What its toolbar button does"));
            if (actions.containsKey(e.id)) rows.add(new Panel.Row("Show in the toolbar", () -> pin(e, !pinned.contains(e.id)))
                    .value(pinned.contains(e.id) ? "ON" : "OFF").stay());
            rows.add(new Panel.Row("Settings", () -> onOpenOptionsPage(e)));
            rows.add(new Panel.Row(e.metaData.enabled ? "Turn off" : "Turn on", () -> toggle(e)));
            rows.add(new Panel.Row("Check for update", () -> {
                silent = false;
                update(e);
            }));
            rows.add(new Panel.Row("Remove", () -> Panel.ask(activity, "Remove " + name(e) + "?", null, "Remove",
                    () -> controller.uninstall(e).accept(v -> changed("Removed: " + name(e)), this::failed))));
            rows.add(new Panel.Row("Back", this::show));
        }).show();
    }

    private WebExtension find(String id) {
        for (WebExtension e : installed) if (e.id.equalsIgnoreCase(id)) return e;
        return null;
    }

    private static String name(WebExtension e) {
        return e.metaData.name == null ? e.id : e.metaData.name;
    }

    private void toggle(WebExtension e) {
        if (paused) {
            Ui.toast(activity, "All add-ons are paused. Start them again first");
            return;
        }
        (e.metaData.enabled ? controller.disable(e, WebExtensionController.EnableSource.USER)
                : controller.enable(e, WebExtensionController.EnableSource.USER))
                .accept(now -> changed(name(e) + (now.metaData.enabled ? " is on" : " is off")), this::failed);
    }

    private void update(WebExtension e) {
        Ui.toast(activity, "Looking for an update\u2026");
        controller.update(e).accept(now -> {
            if (now == null) Ui.toast(activity, name(e) + " is up to date");
            else changed("Updated to version " + now.metaData.version);
        }, this::failed);
    }

    // ---- installing ----

    private String getting;

    void install(String url) {
        getting = url;
        busy = "Getting the extension\u2026";
        Ui.toast(activity, busy);
        controller.install(url).accept(e -> {
            getting = null;
            changed("Installed: " + name(e));
        }, x -> {
            getting = null;
            if (!(x instanceof WebExtension.InstallException)
                    || ((WebExtension.InstallException) x).code != WebExtension.InstallException.ErrorCodes.ERROR_UNSUPPORTED_ADDON_TYPE) failed(x);
            else { // a theme, most likely
                busy = null;
                activity.themes().get(url, null);
            }
        });
    }

    private void changed(String news) {
        busy = null;
        Ui.toast(activity, news);
        refresh();
        activity.reloadPage();
    }

    private void failed(Throwable e) {
        busy = agreed = null;
        Log.w("Monkey", "extension", e);
        if (panel != null && panel.isShowing()) panel.refresh();
        int code = e instanceof WebExtension.InstallException ? ((WebExtension.InstallException) e).code : 0;
        String why;
        switch (code) {
            case WebExtension.InstallException.ErrorCodes.ERROR_USER_CANCELED: return;
            case WebExtension.InstallException.ErrorCodes.ERROR_NETWORK_FAILURE: why = "it could not be downloaded"; break;
            case WebExtension.InstallException.ErrorCodes.ERROR_CORRUPT_FILE: why = "the file is damaged"; break;
            case WebExtension.InstallException.ErrorCodes.ERROR_SIGNEDSTATE_REQUIRED: why = "it isn't signed by Mozilla"; break;
            case WebExtension.InstallException.ErrorCodes.ERROR_INCOMPATIBLE: why = "it doesn't work with this version"; break;
            case WebExtension.InstallException.ErrorCodes.ERROR_BLOCKLISTED: why = "Mozilla has blocked it"; break;
            default: why = String.valueOf(e.getMessage());
        }
        Ui.toast(activity, "That didn't work: " + why);
    }

    @Override
    public GeckoResult<WebExtension.PermissionPromptResponse> onInstallPromptRequest(
            WebExtension e, String[] permissions, String[] origins, String[] data) {
        if (e.id.equals(agreed)) {
            return GeckoResult.fromValue(new WebExtension.PermissionPromptResponse(true, true, false));
        }
        GeckoResult<WebExtension.PermissionPromptResponse> r = new GeckoResult<>();
        ask("Install " + name(e) + "?", wants(permissions, origins), "Install", yes ->
                r.complete(new WebExtension.PermissionPromptResponse(yes, yes, false)));
        return r;
    }

    @Override
    public GeckoResult<AllowOrDeny> onUpdatePrompt(WebExtension e, String[] permissions, String[] origins, String[] data) {
        if (silent) { // nobody asked for it just now, so no question over a film
            wantMore.add(e.id);
            return GeckoResult.fromValue(AllowOrDeny.DENY);
        }
        wantMore.remove(e.id);
        return allow("Update " + name(e) + "?", wants(permissions, origins), "Update");
    }

    @Override
    public GeckoResult<AllowOrDeny> onOptionalPrompt(WebExtension e, String[] permissions, String[] origins, String[] data) {
        return allow(name(e) + " asks for more", wants(permissions, origins), "Allow");
    }

    private GeckoResult<AllowOrDeny> allow(String title, String message, String yes) {
        GeckoResult<AllowOrDeny> r = new GeckoResult<>();
        ask(title, message, yes, ok -> r.complete(ok ? AllowOrDeny.ALLOW : AllowOrDeny.DENY));
        return r;
    }

    private interface Answer { void on(boolean yes); }

    private void ask(String title, String message, String yes, Answer a) {
        Panel p = new Panel(activity, title).message(message).rows(rows -> {
            rows.add(new Panel.Row(yes, () -> a.on(true)));
            rows.add(new Panel.Row("Cancel", () -> a.on(false)));
        });
        p.setOnCancelListener(d -> a.on(false));
        p.show();
    }

    private static String wants(String[] permissions, String[] origins) {
        List<String> all = new ArrayList<>();
        for (String o : origins) {
            all.add(o.contains("<all_urls>") || o.startsWith("*://*/") || o.equals("http://*/*") || o.equals("https://*/*")
                    ? "every website" : o);
        }
        for (String p : permissions) all.add(p.replaceAll("(?<=[a-z])(?=[A-Z])", " ").toLowerCase(Locale.ROOT));
        List<String> once = new ArrayList<>();
        for (String s : all) if (!once.contains(s)) once.add(s);
        return once.isEmpty() ? "It needs no special access." : "It can use: " + android.text.TextUtils.join(", ", once);
    }

    // ---- toolbar buttons and their pop-ups ----

    @Override
    public void onBrowserAction(WebExtension e, GeckoSession s, WebExtension.Action a) {
        // The page's own version (badge, pop-up) wins over the general one when it is clicked.
        if (s == null) actions.put(e.id, a);
        else onPage.computeIfAbsent(s, x -> new HashMap<>()).put(e.id, a);
        if (buttons.containsKey(e.id) && (s == null || activity.front() != null && activity.front().session == s)) draw(e.id);
        if (s == null && e.id.equals(fresh)) {
            fresh = null;
            offerButton(e);
        }
    }

    private void openPopup(WebExtension e) {
        WebExtension.Action a = actions.get(e.id);
        if (a == null || !e.metaData.enabled) {
            Ui.toast(activity, e.metaData.enabled ? "This extension has no button" : "Turn the extension on first");
            return;
        }
        a.click();
    }

    @Override
    public GeckoResult<GeckoSession> onTogglePopup(WebExtension e, WebExtension.Action a) {
        return GeckoResult.fromValue(activity.openPopup());
    }

    @Override
    public GeckoResult<GeckoSession> onOpenPopup(WebExtension e, WebExtension.Action a) {
        return onTogglePopup(e, a);
    }

    // ---- tabs that extensions open ----

    @Override
    public GeckoResult<GeckoSession> onNewTab(WebExtension e, WebExtension.CreateTabDetails d) {
        return GeckoResult.fromValue(activity.openEmpty(!Boolean.FALSE.equals(d.active)));
    }

    /** Some extensions have a settings page but don't declare it, so Gecko doesn't know of it. */
    private static String settingsPage(WebExtension e) {
        String page = e.metaData.optionsPageUrl;
        if (page != null && !page.isEmpty()) return page;
        for (String[] u : UNDECLARED_SETTINGS) {
            if (u[0].equalsIgnoreCase(e.id) && e.metaData.baseUrl != null) return e.metaData.baseUrl + u[1];
        }
        return null;
    }

    @Override
    public void onOpenOptionsPage(WebExtension e) {
        String page = settingsPage(e);
        if (page == null) Ui.toast(activity, name(e) + " has no settings page");
        else if (!e.metaData.enabled) Ui.toast(activity, "Turn the extension on first");
        else activity.openPage(page);
    }

    @Override
    public GeckoResult<AllowOrDeny> onCloseTab(WebExtension e, GeckoSession s) {
        activity.eachTab(t -> { if (t.session == s) activity.onCloseRequest(t); });
        return GeckoResult.allow();
    }

    @Override
    public GeckoResult<AllowOrDeny> onUpdateTab(WebExtension e, GeckoSession s, WebExtension.UpdateTabDetails d) {
        return GeckoResult.allow();
    }
}
