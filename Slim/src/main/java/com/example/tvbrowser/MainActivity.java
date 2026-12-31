package com.example.tvbrowser;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewDatabase;

import com.example.tvbrowser.core.BrowserActivity;
import com.example.tvbrowser.core.Downloads;
import com.example.tvbrowser.core.Http;
import com.example.tvbrowser.core.Kind;
import com.example.tvbrowser.core.Panel;
import com.example.tvbrowser.core.Tab;
import com.example.tvbrowser.core.Ui;
import com.example.tvbrowser.core.Urls;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Slim: Android's own WebView, with ad blocking and userscripts built in. */
public final class MainActivity extends BrowserActivity implements WebTab.Slim {
    private static final int PICK_SCRIPT = 1, PICK_UPLOAD = 2;

    private android.webkit.ValueCallback<Uri[]> upload;

    private AdBlocker ads;
    private UserScripts scripts;

    static boolean isOnScreen() { return onScreen(); }

    /** The timers and cookies of all pages are one, so any of them will do. The one in front may have been given up. */
    private WebView anyPage() {
        for (Tab t : tabs) if (!t.isDiscarded()) return ((WebTab) t).web();
        return null;
    }

    @Override
    protected void onStart() {
        super.onStart();
        WebView w = anyPage();
        if (w != null) w.resumeTimers();
    }

    @Override
    protected void onStop() {
        super.onStop();
        WebView w = anyPage();
        if (w == null) return;
        if (!isOnScreen()) w.pauseTimers();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onCreate(Bundle state) {
        ads = new AdBlocker(this);
        scripts = new UserScripts(this);
        super.onCreate(state);
    }

    @Override public AdBlocker ads() { return ads; }
    @Override public UserScripts scripts() { return scripts; }

    @Override
    protected Tab createTab(boolean isPrivate) {
        if (isPrivate && !profiles()) CookieManager.getInstance().setAcceptCookie(false);
        return new WebTab(this, this, this, isPrivate);
    }

    @Override protected String editionIcon() { return com.example.tvbrowser.core.Icon.CODE; }
    @Override protected String editionLabel() { return "Userscripts"; }
    @Override public void edition() { showScripts(); }
    @Override protected boolean darkens() { return true; }
    @Override public boolean darkPages() { return store.darkPages(); }
    @Override protected Downloads.Fetcher fetcher() { return null; }

    @Override protected String updateFile() { return Kind.TOUCH ? "Mobile-Slim" : "Slim"; }

    @Override
    protected void clearEngine(boolean cookies, boolean cache, Runnable done) {
        if (cache) clearCache();
        if (!cookies) {
            done.run();
            return;
        }
        WebStorage.getInstance().deleteAllData();
        WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword();
        CookieManager.getInstance().removeAllCookies(any -> {
            CookieManager.getInstance().flush();
            done.run();
        });
    }

    @Override
    protected void add(Tab t, String script, Runnable then) { ((WebTab) t).run("bridge/" + script + ".js", then); }

    // ---- private browsing ----

    /** Newer WebViews keep private tabs in a separate profile. Older ones just go without cookies. */
    private static boolean profiles() {
        return Glue.hasProfiles();
    }

    @Override
    protected void onPrivateModeEnded() {
        CookieManager.getInstance().setAcceptCookie(true);
        if (profiles()) Glue.clearProfile(WebTab.PRIVATE_PROFILE);
    }

    // ---- menu ----

    @Override
    protected void addEditionMenu(List<Panel.Row> rows) {
        if (!tab.url.isEmpty()) {
            rows.add(readerRow());
            addGoogle(rows);
        }
        rows.add(new Panel.Row("Skip sponsors on YouTube", () -> {
            store.setSkipSponsors(!store.skipSponsors());
            reloadClean();
        }).subtitle("Asks SponsorBlock (sponsor.ajay.app) where they are").value(onOff(store.skipSponsors())));
        rows.add(new Panel.Row("Ad blocker", this::showAds).value(onOff(ads.isEnabled())));
        String host = Urls.host(tab.url);
        if (!host.isEmpty()) {
            rows.add(new Panel.Row("Allow ads on this site", () -> {
                ads.setTrusted(host, !ads.isTrusted(host));
                reloadClean();
            }).subtitle(host).value(onOff(ads.isTrusted(host))).stay());
        }
        if (!Kind.TOUCH) rows.add(new Panel.Row("Fix blue videos", () -> {
            store.setFixVideoColors(!fixesVideoColors());
            for (Tab t : tabs) ((WebTab) t).videoColorsChanged();
            if (!tab.url.isEmpty()) tab.reload();
        }).subtitle("For Fire TVs that turn faces blue").value(onOff(fixesVideoColors())));
        rows.add(new Panel.Row("Userscripts", this::showScripts).value("" + scripts.scripts.size()));
    }

    @Override public boolean fixesVideoColors() { return store.fixVideoColors(false); }

    private void reloadClean() {
        for (Tab t : tabs) ((WebTab) t).adBlockerChanged();
        if (tab.url.isEmpty()) return;
        clearCache();
        tab.reload();
    }

    private void clearCache() {
        WebView w = anyPage(), other = w != null ? null : new WebView(this);
        (w != null ? w : other).clearCache(true);
        if (other != null) other.destroy();
    }

    @Override
    protected void addLinkActions(List<Panel.Row> rows, String url) {
        if (Urls.extension(url).equals("txt")) {
            rows.add(new Panel.Row("Add as ad filter list", () -> addList(url)));
        }
    }

    // ---- ad blocker ----

    private void showAds() {
        Panel[] p = new Panel[1];
        p[0] = new Panel(this, "Ad blocker").rows(rows -> {
            p[0].message(ads.ruleCount() + " rules loaded, " + ads.blockedCount.get() + " requests blocked");
            rows.add(new Panel.Row("Block ads", () -> {
                ads.setEnabled(!ads.isEnabled());
                reloadClean();
            }).value(onOff(ads.isEnabled())).stay());
            List<String> lists = ads.lists();
            for (String url : lists) {
                rows.add(new Panel.Row(AdBlocker.nameOf(url), () -> { }).subtitle(url).stay()
                        .extra("Remove", () -> ads.removeList(url, () -> {
                            refresh(p[0]);
                            for (Tab t : tabs) ((WebTab) t).adBlockerChanged();
                        })));
            }
            for (String[] preset : AdBlocker.PRESETS) {
                if (!lists.contains(preset[1])) {
                    rows.add(new Panel.Row("+ " + preset[0], () -> {
                        Ui.toast(this, "Getting " + preset[0] + "\u2026");
                        ads.addList(preset[1], () -> {
                            refresh(p[0]);
                            for (Tab t : tabs) ((WebTab) t).adBlockerChanged();
                        });
                    }).subtitle(preset[1]).stay());
                }
            }
            rows.add(new Panel.Row("+ Other list\u2026", () ->
                    new Panel(this, "Filter list address").input("https://example.com/filter.txt", "", true,
                            t -> addList(Urls.asAddress(t))).show()));
            rows.add(new Panel.Row("Sites with ads allowed", this::showTrusted).value("" + ads.trustedSites().size()));
        });
        p[0].show();
    }

    private static void refresh(Panel p) {
        if (p.isShowing()) p.refresh();
    }

    private void addList(String url) {
        Ui.toast(this, "Getting the list\u2026");
        int before = ads.ruleCount();
        ads.addList(url, () -> Ui.toast(this, "Filter list added: " + (ads.ruleCount() - before) + " more rules"));
    }

    private void showTrusted() {
        if (ads.trustedSites().isEmpty()) {
            Ui.toast(this, "No sites yet. Use \"Allow ads on this site\" in the menu.");
            return;
        }
        new Panel(this, "Sites with ads allowed").rows(rows -> {
            for (String host : ads.trustedSites()) {
                rows.add(new Panel.Row(host, () -> {
                    ads.setTrusted(host, false);
                    for (Tab t : tabs) ((WebTab) t).adBlockerChanged();
                }).value("Remove").stay());
            }
            rows.add(new Panel.Row("Close", null));
        }).show();
    }

    // ---- userscripts ----

    private void showScripts() {
        new Panel(this, "Userscripts").rows(rows -> {
            for (UserScripts.Script s : scripts.scripts) {
                rows.add(new Panel.Row(s.name, () -> {
                    scripts.setEnabled(s, !s.enabled);
                    scriptsChanged();
                }).subtitle(s.url).value(onOff(s.enabled)).stay().extra("Remove", () -> {
                    scripts.remove(s);
                    scriptsChanged();
                    Ui.toast(this, "Removed: " + s.name);
                }));
            }
            rows.add(new Panel.Row("+ Install from address\u2026", () ->
                    new Panel(this, "Userscript address").input("https://example.com/script.user.js", "", true,
                            t -> openScript(null, Urls.asAddress(t))).show()));
            rows.add(new Panel.Row("+ Install from this device\u2026", this::pickScript));
        }).show();
    }

    private void scriptsChanged() {
        for (Tab t : tabs) {
            WebTab w = (WebTab) t;
            if (!w.isDiscarded()) scripts.attach(w.web(), w.scriptHandlers);
        }
        if (!tab.url.isEmpty()) tab.reload();
    }

    @Override
    public void openScript(WebTab t, String url) {
        Ui.toast(this, "Getting the script\u2026");
        Http.IO.execute(() -> {
            try {
                String code = Http.text(url);
                runOnUiThread(() -> offerScript(code, url));
            } catch (Exception e) {
                runOnUiThread(() -> Ui.toast(this, "Can't get the script: " + e.getMessage()));
            }
        });
    }

    private void offerScript(String code, String url) {
        if (isFinishing()) return;
        UserScripts.Script s = UserScripts.parse(code, url);
        new Panel(this, "Install userscript?").message(s.name + "\n\n" + url).rows(rows -> {
            rows.add(new Panel.Row("Install", () -> scripts.install(s, this::scriptsChanged)));
            rows.add(new Panel.Row("Cancel", null));
        }).show();
    }

    /** A page asks for files to send. */
    @Override
    public boolean chooseUpload(android.webkit.ValueCallback<Uri[]> answer, Intent picker) {
        if (upload != null) upload.onReceiveValue(null);
        upload = answer;
        try {
            startActivityForResult(picker, PICK_UPLOAD);
        } catch (android.content.ActivityNotFoundException e) {
            upload = null;
            answer.onReceiveValue(null);
        }
        return true;
    }

    private void pickScript() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_SCRIPT);
        } catch (android.content.ActivityNotFoundException e) {
            Ui.toast(this, "This device has no file picker. Install from an address instead.");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (Kind.TOUCH && request == PICK_UPLOAD) {
            if (upload != null) upload.onReceiveValue(android.webkit.WebChromeClient.FileChooserParams.parseResult(result, data));
            upload = null;
        }
        if (request != PICK_SCRIPT || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            offerScript(new String(Http.bytes(getContentResolver().openInputStream(uri)), "UTF-8"), uri.getLastPathSegment());
        } catch (java.io.IOException e) {
            Ui.toast(this, "Can't read that file");
        }
    }

    // ---- backup ----

    @Override
    protected void addToBackup(JSONObject o) throws JSONException {
        o.put("adblock", new JSONObject().put("on", ads.isEnabled())
                .put("lists", new JSONArray(ads.lists())).put("trusted", new JSONArray(ads.trustedSites())));
        JSONArray all = new JSONArray();
        for (UserScripts.Script s : scripts.scripts) {
            all.put(new JSONObject().put("url", s.url).put("code", s.code).put("enabled", s.enabled));
        }
        o.put("userscripts", all);
    }

    @Override
    protected void restoreEdition(JSONObject o) throws JSONException {
        JSONObject a = o.optJSONObject("adblock");
        if (a != null) {
            ads.setEnabled(a.optBoolean("on", true));
            ads.addLists(texts(a.optJSONArray("lists")));
            for (String host : texts(a.optJSONArray("trusted"))) ads.setTrusted(host, true);
        }
        JSONArray all = o.optJSONArray("userscripts");
        for (int i = 0; all != null && i < all.length(); i++) {
            JSONObject s = all.getJSONObject(i);
            UserScripts.Script script = UserScripts.parse(s.getString("code"), s.optString("url"));
            script.enabled = s.optBoolean("enabled", true);
            scripts.install(script, this::scriptsChanged);
        }
    }

    private static List<String> texts(JSONArray a) throws JSONException {
        List<String> out = new ArrayList<>();
        for (int i = 0; a != null && i < a.length(); i++) out.add(a.getString(i));
        return out;
    }

    // ---- pictures and text files ----

    @Override
    public void openFile(WebTab t, String url) {
        offerFile(url, () -> t.showFile(url));
    }
}
