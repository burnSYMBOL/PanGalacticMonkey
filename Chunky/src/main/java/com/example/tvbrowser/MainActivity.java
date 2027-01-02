package com.example.tvbrowser;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.MotionEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import com.example.tvbrowser.core.BrowserActivity;
import com.example.tvbrowser.core.Downloads;
import com.example.tvbrowser.core.Kind;
import com.example.tvbrowser.core.Panel;
import com.example.tvbrowser.core.PasswordKeeper;
import com.example.tvbrowser.core.Tab;
import com.example.tvbrowser.core.VideoColors;

import org.json.JSONException;
import org.json.JSONObject;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoWebExecutor;
import org.mozilla.geckoview.StorageController;
import org.mozilla.geckoview.WebRequest;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Chunky: Firefox's Gecko engine, with real Firefox extensions. */
public final class MainActivity extends BrowserActivity implements GeckoTab.Chunky {
    private GeckoRuntime runtime;
    private PageView view;
    private Prompts prompts;
    private Extensions extensions;
    private PasswordKeeper passwords;
    private Translator translator;
    private Themes themes;
    private TabPictures pictures;
    private Sites sites;
    private PageFiles files;

    interface EachTab { void on(GeckoTab t); }

    @Override
    protected void onCreate(Bundle state) {
        runtime = Engine.get(this);
        Engine.changed = changed;
        view = new PageView(this) {
            @Override
            public InputConnection onCreateInputConnection(EditorInfo info) {
                InputConnection c = super.onCreateInputConnection(info);
                // Extension settings take addresses and rules: uBlock silently drops "Http://...".
                if (onExtensionPage()) info.inputType &= ~(InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                        | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
                return c;
            }
        };
        view.setAutofillEnabled(false);
        prompts = new Prompts(this);
        extensions = new Extensions(this, runtime.getWebExtensionController());
        passwords = new PasswordKeeper(this);
        themes = new Themes(this);
        pictures = new TabPictures(this);
        sites = new Sites(this, runtime);
        files = new PageFiles(this);
        super.onCreate(state);
        translator = new Translator(this, store);
        Engine.whenReady(extensions::updateSoon);
    }

    @Override
    protected void onDestroy() {
        passwords.close();
        sites.close();
        if (Engine.changed == changed) Engine.changed = () -> { };
        super.onDestroy();
    }

    private final Runnable changed = this::helperChanged;

    @Override
    protected void pageDone() {
        passwords.pageDone();
        if (extras().isFree(tab.url)) add(tab, "free", () -> { });
        pictures.pageDone((GeckoTab) tab);
        android.app.ActivityManager.MemoryInfo m = new android.app.ActivityManager.MemoryInfo();
        getSystemService(android.app.ActivityManager.class).getMemoryInfo(m);
        if (m.lowMemory) spare();
    }

    // ---- when memory runs out ----

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level == TRIM_MEMORY_RUNNING_CRITICAL) spare();
    }

    /** Android is about to close apps, so the extras go before this one does. */
    private void spare() {
        if (Engine.sparing || extensions == null || !store.lowPower()) return;
        Engine.spare(this);
        boolean paused = extensions.spare();
        com.example.tvbrowser.core.Ui.toast(this, "Memory is running out, so videos stay lighter"
                + (paused ? " and Dark Reader is paused" : "") + " until the next start");
    }

    @Override protected void pressed() { passwords.pressed(); }
    @Override protected void keyboardChanged(boolean up) { passwords.keyboard(up); }
    @Override protected void passwordsPicked(android.net.Uri file) { passwords.read(file); }

    /** A real mouse. The remote's presses go straight to the page. */
    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) passwords.pressed();
        return super.dispatchTouchEvent(e);
    }

    private boolean onExtensionPage() {
        return tab != null && tab.url != null && (tab.url.startsWith("moz-extension:") || popupShows());
    }

    @Override
    protected Tab createTab(boolean isPrivate) {
        return new GeckoTab(this, this, this, runtime, view, prompts, sites, isPrivate);
    }

    @Override
    public void textChosen(String text, Runnable all, Runnable none) {
        Panel p = new Panel(this, "Selected text").message(text.length() > 300 ? text.substring(0, 300) + "\u2026" : text).rows(rows -> {
            rows.add(new Panel.Row("Copy", () -> {
                copy(text);
                none.run();
            }));
            rows.add(new Panel.Row("Select everything on the page", all));
            if (text.length() < 200) rows.add(new Panel.Row("Search for it", () -> openTab(com.example.tvbrowser.core.Urls.fromInput(text, store.search), tab, true)));
            rows.add(new Panel.Row("Close", none));
        });
        p.setOnCancelListener(d -> none.run());
        p.show();
    }

    @Override public void tabCreated(GeckoTab t) { extensions.watch(t); }

    void eachTab(EachTab e) {
        for (Tab t : new ArrayList<>(tabs)) e.on((GeckoTab) t);
    }

    @Override
    protected void switchTo(Tab t) {
        GeckoTab before = (GeckoTab) tab, popup = before != null && before != t && before.isPopup() ? before : null;
        if (before != null && before != t && !((GeckoTab) t).isPopup()) before.notActiveForExtensions();
        if (popup != null) { // it goes away, and so does the page under it, unless that is the one to see now
            if (t.opener == popup) t.opener = popup.opener;
            GeckoTab under = (GeckoTab) popup.opener;
            if (under != null && under != t) {
                under.underPopup = false;
                under.hide();
                under.notActiveForExtensions();
            }
        }
        super.switchTo(t);
        if (popup != null) closeTab(popup);
        extensions.tabChanged();
    }

    // ---- an add-on's pop-up over the page ----

    private boolean popupShows() { return tab != null && ((GeckoTab) tab).isPopup(); }

    private void closePopup() { if (popupShows()) closeTab(tab); }

    @Override
    protected int popups() {
        int n = 0;
        for (Tab t : tabs) if (((GeckoTab) t).isPopup()) n++;
        return n;
    }

    /** The bar belongs to the page, so it goes on showing that one's address. */
    @Override public void onChanged(Tab t) { if (!((GeckoTab) t).isPopup()) super.onChanged(t); }

    @Override public void address() { closePopup(); super.address(); }
    @Override public void tabs() { closePopup(); pictures.take((GeckoTab) tab, super::tabs); }
    @Override public void menu() { closePopup(); super.menu(); }
    @Override public void home() { closePopup(); super.home(); }
    @Override public void star() { closePopup(); super.star(); }
    @Override public void reload() { closePopup(); super.reload(); }
    @Override public void nextTab(int by) { closePopup(); super.nextTab(by); }
    @Override protected void load(String url) { closePopup(); super.load(url); }

    // ---- looks ----

    @Override protected android.graphics.Bitmap picture(Tab t) { return pictures.of(t); }
    @Override protected void addTabChoices(List<Panel.Row> rows) { rows.add(pictures.choice()); }
    @Override protected void addThemes(List<Panel.Row> rows) { rows.add(themes.row()); }
    @Override protected boolean flipTheme() { return themes.flip(); }
    @Override protected void takeOffTheme() { themes.takeOff(); }
    @Override public void themeChanged(Panel p) { super.themeChanged(p); }
    com.example.tvbrowser.core.PinnedButton pinButton(String label, Runnable r) { return pin(label, r); }
    void unpinAll() { unpin(); }
    com.example.tvbrowser.core.Extras more() { return extras(); }
    Themes themes() { return themes; }
    /** The page on screen, also while a pop-up floats over it. */
    GeckoTab front() { return (GeckoTab) (popupShows() && tab.opener != null ? tab.opener : tab); }
    com.example.tvbrowser.core.Store settings() { return store; }

    @Override protected boolean darkens() { return true; }
    @Override protected boolean full() { return true; }

    // ---- what sites may use ----

    @Override public void print(GeckoTab t, java.io.InputStream pdf) { runOnUiThread(() -> files.paper(t, pdf)); }
    @Override protected void savePage() { if (!front().url.isEmpty()) files.choose(front()); }
    @Override protected void addPageRows(List<Panel.Row> rows) {
        files.addRows(rows, (GeckoTab) tab);
        if (!tab.url.startsWith("http")) return;
        boolean on = extras().isFree(tab.url);
        rows.add(new Panel.Row("Allow copying on this site", () -> {
            extras().free(tab.url, !on);
            if (on) tab.reload();
            else add(tab, "free", () -> com.example.tvbrowser.core.Ui.toast(this, "You can hold and copy text here now"));
        }).subtitle("For sites that block selecting, copying or holding").value(onOff(on)));
    }
    @Override protected void copyPicture(String address) { files.copyPicture(address, fetcher()); }
    @Override protected void addSiteRows(List<Panel.Row> rows, String site) {
        rows.add(new Panel.Row("What it may do\u2026", () -> sites.of(tab.url)).subtitle("Location, notifications and more"));
    }

    void trackersChanged() {
        eachTab(t -> t.blockTrackers(Engine.blocksTrackers(this)));
        reloadPage();
    }

    android.graphics.Bitmap siteIcon(String url) { return storedIcon(url); }

    void showSite(String host) {
        if (com.example.tvbrowser.core.Urls.host(tab.url).equals(host)) return;
        for (Tab t : tabs) if (com.example.tvbrowser.core.Urls.host(t.url).equals(host)) {
            switchTo(t);
            return;
        }
    }

    @Override
    protected void onNewIntent(Intent i) {
        if (!sites.opened(i)) super.onNewIntent(i);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if (code == Sites.ANDROID_REQUEST) sites.answered(names, results);
    }

    private static final int ANDROID_SCREEN = 82;
    private GeckoResult<Intent> androidScreen;

    /** Shows a screen of Android's own, such as the one for passkeys, and hands its answer back to Gecko. */
    GeckoResult<Intent> askAndroid(android.content.IntentSender what) {
        GeckoResult<Intent> r = new GeckoResult<>();
        runOnUiThread(() -> {
            if (androidScreen != null) androidScreen.completeExceptionally(new RuntimeException("another one"));
            androidScreen = r;
            try {
                startIntentSenderForResult(what, ANDROID_SCREEN, null, 0, 0, 0);
            } catch (android.content.IntentSender.SendIntentException e) {
                androidScreen = null;
                r.completeExceptionally(e);
            }
        });
        return r;
    }

    /** With the same script as Slim. It comes in when a page loads, so the page loads again. */
    @Override
    public void dark() {
        closePopup();
        super.dark();
        Engine.darken(store.darkPages(), this::helperChanged);
        if (store.darkPages() && extensions.hasDarkReader()) com.example.tvbrowser.core.Ui.toast(this, "Dark Reader is on as well. One of the two is enough");
    }

    /** Both kinds of Chunky can be installed on a 64-bit device, so this asks which one is running. */
    @Override protected String updateFile() { return (Kind.TOUCH ? "Mobile-" : "") + (android.os.Process.is64Bit() ? "ARM64-Chunky" : "ARM32-Chunky"); }

    @Override
    protected void clearEngine(boolean cookies, boolean cache, Runnable done) {
        long what = (cookies ? StorageController.ClearFlags.COOKIES | StorageController.ClearFlags.DOM_STORAGES
                | StorageController.ClearFlags.AUTH_SESSIONS | StorageController.ClearFlags.PERMISSIONS : 0)
                | (cache ? StorageController.ClearFlags.ALL_CACHES : 0);
        runtime.getStorageController().clearData(what).accept(ok -> done.run(), e -> {
            android.util.Log.e("Monkey", "clear data", e);
            done.run();
        });
    }

    @Override
    protected void lowMemoryChanged() {
        com.example.tvbrowser.core.Ui.toast(this, "Close the browser and open it again to finish");
    }

    @Override
    protected void add(Tab t, String script, Runnable then) {
        String js = com.example.tvbrowser.core.Http.asset(this, "bridge/" + script + ".js");
        t.page("add('" + android.net.Uri.encode(js).replace("'", "%27") + "')", ok -> { if ("ok".equals(ok)) then.run(); });
    }

    // ---- a small window over other apps ----

    private boolean canShrink() { return getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE); }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (!store.smallWindow() || !(tab instanceof GeckoTab) || !((GeckoTab) tab).isWatching() || !canShrink()) return;
        add(tab, "small", () -> { });
        try {
            enterPictureInPictureMode(new android.app.PictureInPictureParams.Builder().setAspectRatio(new android.util.Rational(16, 9)).build());
        } catch (IllegalStateException e) { // turned off for this app in Android's settings
            android.util.Log.w("Monkey", "small window", e);
        }
    }

    // ---- files ----

    /** Downloads go through Gecko, so they carry the page's own cookies. */
    @Override
    protected Downloads.Fetcher fetcher() {
        return (url, got) -> new GeckoWebExecutor(runtime).fetch(new WebRequest(url),
                tab != null && tab.isPrivate ? GeckoWebExecutor.FETCH_FLAGS_PRIVATE : GeckoWebExecutor.FETCH_FLAGS_NONE)
                .accept(r -> {
                    if (r.statusCode >= 200 && r.statusCode < 300 && r.body != null) got.data(r.body, null);
                    else {
                        try {
                            if (r.body != null) r.body.close();
                        } catch (IOException ignored) { }
                        got.data(null, "The site answered " + r.statusCode);
                    }
                }, e -> got.data(null, String.valueOf(e.getMessage())));
    }

    @Override
    public void openFile(GeckoTab t, String url) {
        offerFile(url, () -> t.showFile(url));
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == ANDROID_SCREEN && androidScreen != null) {
            GeckoResult<Intent> r = androidScreen;
            androidScreen = null;
            if (result == RESULT_OK) r.complete(data);
            else r.completeExceptionally(new RuntimeException("canceled"));
            return;
        }
        if (request == Prompts.PICK_FILE) {
            prompts.filePicked(result == RESULT_OK && data != null ? data.getData() : null);
        }
    }

    // ---- extensions ----

    @Override protected String editionIcon() { return com.example.tvbrowser.core.Icon.EXTENSION; }
    @Override protected String editionLabel() { return "Extensions"; }
    @Override public void edition() { extensions.show(); }

    @Override
    protected void addEditionMenu(List<Panel.Row> rows) {
        if (!tab.url.isEmpty()) {
            rows.add(readerRow());
            addGoogle(rows);
            // Mozilla's translator only exists for 64-bit, and Fire TVs run apps as 32-bit.
            if (android.os.Process.is64Bit()) rows.add(translator.row((GeckoTab) tab));
        }
        rows.add(new Panel.Row("Privacy\u2026", sites::privacy).subtitle("Trackers, private DNS, what sites may do"));
        rows.add(new Panel.Row("Passwords and addresses\u2026", passwords::list).value(PasswordKeeper.count()));
        rows.add(new Panel.Row("Block YouTube ads", () ->
                Engine.turnHelper(Engine.YOUTUBE, !Engine.isOn(Engine.YOUTUBE), this::helperChanged)).value(onOff(Engine.isOn(Engine.YOUTUBE))));
        if (!Kind.TOUCH) rows.add(new Panel.Row("Fix blue videos", () -> {
            boolean on = !Engine.fixesVideoColors(store);
            store.setFixVideoColors(on);
            Engine.fixVideoColors(this, on, this::helperChanged);
        })
                .subtitle(VideoColors.deviceSwapsThem() ? "This Fire TV needs it"
                        : "For Fire TVs that turn faces blue").value(onOff(Engine.fixesVideoColors(store))));
        rows.add(new Panel.Row("Smoother videos", () -> {
            boolean on = !Engine.isOn(Engine.SMOOTH);
            store.setSmootherVideos(on);
            Engine.turnHelper(Engine.SMOOTH, on, this::helperChanged);
        }).subtitle("Skips 4K, 60 fps and AV1").value(onOff(Engine.isOn(Engine.SMOOTH))));
        if (!Kind.TOUCH) rows.add(new Panel.Row("Match TV to video", () -> {
            boolean on = !Engine.isOn(Engine.MATCH);
            store.setMatchRate(on);
            Engine.turnHelper(Engine.MATCH, on, this::helperChanged);
        }).subtitle("Full screen uses a fitting refresh rate. The TV may go black for a second").value(onOff(Engine.isOn(Engine.MATCH))));
        rows.add(new Panel.Row("Skip sponsors on YouTube", () -> {
            boolean on = !Engine.isOn(Engine.SPONSOR);
            store.setSkipSponsors(on);
            Engine.turnHelper(Engine.SPONSOR, on, this::helperChanged);
        }).subtitle("Asks SponsorBlock (sponsor.ajay.app) where they are").value(onOff(Engine.isOn(Engine.SPONSOR))));
        if (canShrink()) rows.add(new Panel.Row("Small window", () -> store.setSmallWindow(!store.smallWindow()))
                .subtitle("Home shrinks a full-screen video instead of stopping it").value(onOff(store.smallWindow())).stay());
        rows.add(new Panel.Row("Low-power mode", () -> store.setLowPower(!store.lowPower()))
                .subtitle(Engine.sparing ? "On now, because memory ran out" : "Drops extras by itself when memory runs out")
                .value(store.lowPower() ? "AUTO" : "OFF").stay());
        rows.add(new Panel.Row("Frame counter", () -> {
            boolean on = !Engine.isOn(Engine.COUNTER);
            store.setFrameCounter(on);
            Engine.turnHelper(Engine.COUNTER, on, this::helperChanged);
        }).subtitle("Shows a video's frames a second").value(onOff(Engine.isOn(Engine.COUNTER))));
        rows.add(new Panel.Row("Extensions", extensions::show).value("" + extensions.count()));
    }

    @Override protected void addToBackup(JSONObject o) throws JSONException {
        o.put("extensions", extensions.list());
        extras().save(o.getJSONObject("settings"));
    }

    @Override
    protected void restoreEdition(JSONObject o) {
        if (store.darkPages() != Engine.isOn(Engine.DARK)) dark(store.darkPages());
        if (store.skipSponsors() != Engine.isOn(Engine.SPONSOR)) Engine.turnHelper(Engine.SPONSOR, store.skipSponsors(), this::helperChanged);
        extras().restore(o.optJSONObject("settings"));
        extensions.offer(o);
    }

    @Override protected void addButtonActions(List<String[]> all) { extensions.addButtonActions(all); }

    @Override
    protected boolean runButtonAction(String action) {
        if (!action.startsWith(Extensions.BUTTON)) return false;
        if (popupShows()) closePopup(); // the same button again
        else extensions.press(action);
        return true;
    }

    @Override protected void toured() { extensions.offerBlocker(); }

    @Override protected PasswordKeeper keeper() { return passwords; }
    @Override protected org.json.JSONArray addons() { return extensions.forOthers(); }

    @Override
    protected void offerAddons(org.json.JSONArray theirs) {
        try {
            if (!extensions.offer(new JSONObject().put("extensions", theirs))) com.example.tvbrowser.core.Ui.toast(this, "You have all of them already");
        } catch (JSONException ignored) { }
    }

    @Override
    protected void settingsArrived(JSONObject now) {
        if (store.darkPages() != Engine.isOn(Engine.DARK)) Engine.darken(store.darkPages(), () -> { });
        if (store.skipSponsors() != Engine.isOn(Engine.SPONSOR)) Engine.turnHelper(Engine.SPONSOR, store.skipSponsors(), () -> { });
    }

    @Override public void installExtension(String url) { extensions.install(url); }

    private void dark(boolean on) { Engine.darken(on, this::helperChanged); }

    void openPage(String url) { openTab(url, tab, true); }

    private void helperChanged() {
        eachTab(GeckoTab::listen);
        reloadPage();
    }

    void reloadPage() { if (tab != null && !tab.isDiscarded() && !tab.url.isEmpty()) tab.reload(); }

    /** A tab that Gecko opens and fills by itself. */
    GeckoSession openEmpty(boolean show) { return ((GeckoTab) openTab(null, tab, show)).session; }

    GeckoSession openPopup() {
        closePopup(); // another add-on's
        GeckoTab under = (GeckoTab) tab, t = (GeckoTab) openTab(null, under, false);
        t.becomePopup(new PopupView(this, extras().popupPercent(), !Kind.TOUCH && store.cursorMode, () -> closeTab(t)));
        under.underPopup = true;
        switchTo(t);
        return t.session;
    }
}
