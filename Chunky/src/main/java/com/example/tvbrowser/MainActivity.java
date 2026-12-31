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
        super.onCreate(state);
        translator = new Translator(this, store);
    }

    @Override
    protected void onDestroy() {
        passwords.close();
        if (Engine.changed == changed) Engine.changed = () -> { };
        super.onDestroy();
    }

    private final Runnable changed = this::helperChanged;

    @Override
    protected void pageDone() {
        passwords.pageDone();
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
        return tab != null && tab.url != null && tab.url.startsWith("moz-extension:");
    }

    @Override
    protected Tab createTab(boolean isPrivate) {
        return new GeckoTab(this, this, this, runtime, view, prompts, isPrivate);
    }

    @Override public void tabCreated(GeckoTab t) { extensions.watch(t); }

    void eachTab(EachTab e) {
        for (Tab t : new ArrayList<>(tabs)) e.on((GeckoTab) t);
    }

    @Override
    protected void switchTo(Tab t) {
        GeckoTab before = (GeckoTab) tab;
        if (before != null && before != t && !((GeckoTab) t).isPopup()) before.notActiveForExtensions();
        super.switchTo(t);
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

    @Override protected void addToBackup(JSONObject o) throws JSONException { o.put("extensions", extensions.list()); }

    @Override
    protected void restoreEdition(JSONObject o) {
        if (store.skipSponsors() != Engine.isOn(Engine.SPONSOR)) Engine.turnHelper(Engine.SPONSOR, store.skipSponsors(), this::helperChanged);
        extensions.offer(o);
    }

    @Override public void installExtension(String url) { extensions.install(url); }

    void openPage(String url) { openTab(url, tab, true); }

    private void helperChanged() {
        eachTab(GeckoTab::listen);
        reloadPage();
    }

    void reloadPage() { if (tab != null && !tab.isDiscarded() && !tab.url.isEmpty()) tab.reload(); }

    /** A tab that Gecko opens and fills by itself. */
    GeckoSession openEmpty(boolean show) { return ((GeckoTab) openTab(null, tab, show)).session; }

    GeckoSession openPopup() {
        GeckoTab t = (GeckoTab) openTab(null, tab, false);
        t.becomePopup();
        switchTo(t);
        return t.session;
    }
}
