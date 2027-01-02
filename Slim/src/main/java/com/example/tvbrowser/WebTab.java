package com.example.tvbrowser;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Message;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.webkit.CookieManager;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.WebBackForwardList;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebHistoryItem;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import com.example.tvbrowser.core.Http;
import com.example.tvbrowser.core.Links;
import com.example.tvbrowser.core.Panel;
import com.example.tvbrowser.core.Store;
import com.example.tvbrowser.core.Kind;
import com.example.tvbrowser.core.Tab;
import com.example.tvbrowser.core.Ui;
import com.example.tvbrowser.core.Urls;
import com.example.tvbrowser.core.UserAgents;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A page shown by Android's WebView. */
final class WebTab extends Tab {
    static final String PRIVATE_PROFILE = "private";
    private static String pageScript;

    /** The parts of Slim that a page needs. */
    interface Slim {
        boolean fixesVideoColors();
        AdBlocker ads();
        UserScripts scripts();
        void openFile(WebTab t, String url);
        void openScript(WebTab t, String url);
        boolean darkPages();
        boolean chooseUpload(ValueCallback<android.net.Uri[]> answer, android.content.Intent picker);
    }

    private final Activity activity;
    private final Slim slim;
    private final float wheelStep;
    final List<Glue.Script> scriptHandlers = new ArrayList<>();

    private WebView web;
    private Bundle saved;
    private FrameLayout stage;
    private View fullscreen;
    private int placeBefore;
    private WebChromeClient.CustomViewCallback fullscreenCallback;
    private Store store;
    private volatile String pageHost = "";
    private String allowedFile; // a picture or text file the user chose to open here

    WebTab(Activity a, Host host, Slim slim, boolean isPrivate) {
        super(host, isPrivate);
        this.activity = a;
        this.slim = slim;
        wheelStep = Build.VERSION.SDK_INT >= 26
                ? ViewConfiguration.get(a).getScaledVerticalScrollFactor() : Ui.dp(a, 64);
        web = createWebView();
    }

    WebView web() { return web; }

    void adBlockerChanged() {
        if (gone()) return;
        youtube = slim.ads().attach(web, youtube);
        popups = slim.ads().hidePopups(web, popups);
    }

    void run(String script, Runnable then) {
        if (!gone()) web.evaluateJavascript(Http.asset(activity, script), r -> then.run());
    }

    @SuppressLint("SetJavaScriptEnabled")
    private WebView createWebView() {
        WebView w = new Page();
        if (isPrivate && Glue.hasProfiles()) {
            Glue.setProfile(w, PRIVATE_PROFILE);
        }
        w.setVisibility(View.GONE);
        w.setFocusable(true);
        w.setFocusableInTouchMode(true);
        WebSettings s = w.getSettings();
        s.setDomStorageEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setSupportMultipleWindows(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        if (isPrivate) s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, !isPrivate);
        if (Build.VERSION.SDK_INT >= 26) {
            // Lets Android take memory from pages nobody is looking at.
            w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true);
        }
        w.setWebViewClient(new Client());
        slim.ads().watchWorkers();
        w.setWebChromeClient(new Chrome());
        w.setDownloadListener((url, agent, disposition, mime, length) -> {
            DownloadRequest r = new DownloadRequest();
            r.url = url;
            r.userAgent = agent;
            r.disposition = disposition;
            r.mime = mime;
            host.onDownload(this, r);
        });
        w.setOnLongClickListener(v -> longPress());
        slim.scripts().attach(w, scriptHandlers);
        youtube = slim.ads().attach(w, null);
        popups = slim.ads().hidePopups(w, null);
        attachColors(w);
        dark = null;
        darken(w);
        if (MainActivity.isOnScreen()) w.resumeTimers(); // they may have been stopped while no page was left to start them
        return w;
    }

    private final class Page extends WebView {
        Page() { super(activity); }

        @Override
        protected void onScrollChanged(int x, int y, int oldX, int oldY) {
            super.onScrollChanged(x, y, oldX, oldY);
            host.onScrolled(WebTab.this, y - oldY);
        }

        @Override
        @SuppressLint("ClickableViewAccessibility")
        public boolean onTouchEvent(MotionEvent e) {
            lastX = e.getX();
            lastY = e.getY();
            return super.onTouchEvent(e);
        }
    }

    private Glue.Script youtube, popups, colors, dark;
    private float lastX, lastY;
    private long crashedAt;
    private boolean keepsCrashing;

    private boolean gone() { return web == null; }

    // ---- Tab ----

    @Override public View view() { return fullscreen != null ? fullscreen : web; }

    @Override
    public void load(String address) {
        if (gone()) revive(false);
        if (route(address)) return;
        url = address;
        useSettingsFor(address);
        web.loadUrl(address);
    }

    @Override
    public void reload() {
        if (gone()) return; // it loads when it is next shown
        if (keepsCrashing) {
            keepsCrashing = false;
            web.loadUrl(url);
        } else web.reload();
    }

    @Override public void stop() { if (!gone()) web.stopLoading(); }
    @Override public boolean canGoBack() { return !gone() && web.canGoBack(); }
    @Override public boolean canGoForward() { return !gone() && web.canGoForward(); }
    @Override public void goBack() { step(-1); }
    @Override public void goForward() { step(1); }

    /** Going back asks nobody first, so the next page's own settings are put in place here. */
    private void step(int by) {
        if (gone()) return;
        WebBackForwardList l = web.copyBackForwardList();
        WebHistoryItem to = l.getItemAtIndex(l.getCurrentIndex() + by);
        if (to != null) useSettingsFor(to.getUrl());
        web.goBackOrForward(by);
    }

    @Override public boolean canScrollUp() { return !gone() && web.canScrollVertically(-1); }

    @Override
    public void show(FrameLayout stage) {
        this.stage = stage;
        if (gone()) revive(true);
        if (web.getParent() == null) stage.addView(web, new FrameLayout.LayoutParams(-1, -1));
        web.setVisibility(View.VISIBLE);
        web.onResume();
    }

    @Override
    public void hide() {
        if (gone()) return;
        web.onPause();
        web.setVisibility(View.GONE);
    }

    @Override
    public void setPaused(boolean paused) {
        if (gone()) return;
        if (paused) web.onPause();
        else web.onResume();
    }

    @Override
    public void destroy() {
        if (gone()) return;
        if (stage != null) stage.removeView(web);
        scriptHandlers.clear();
        web.destroy();
        web = null;
    }

    @Override public boolean isDiscarded() { return gone(); }

    @Override
    public void discard() {
        saved = new Bundle();
        web.saveState(saved);
        destroy();
    }

    @Override
    public void loadLater(String address) {
        url = address;
        destroy();
    }

    @Override
    public String cookies(String address) {
        if (!isPrivate) return CookieManager.getInstance().getCookie(address);
        return !gone() && Glue.hasProfiles()
                ? Glue.cookies(web).getCookie(address) : null;
    }

    private void revive(boolean loadPage) {
        web = createWebView();
        applySettings(store);
        if (loadPage && (saved == null || web.restoreState(saved) == null) && !url.isEmpty()) web.loadUrl(url);
        saved = null;
    }

    @Override
    public void applySettings(Store s) {
        store = s;
        if (gone()) return;
        settings = ""; // so that the next line always acts
        useSettingsFor(url);
    }

    /** Which settings the engine has now. */
    private String settings = "";
    private Store.Look look;
    /** The name was changed for a page that is still on its way; the old one may yet report that it's done. */
    private boolean renaming;

    /** Pages here can't be shown with the settings of the page before them. */
    private boolean isSpecial(String address) {
        return UserAgents.needsTrueName(Urls.host(address)) || store.look(address).own;
    }

    /** The browser's name and other settings for this address. True when they differ from the page before it. */
    private boolean useSettingsFor(String address) {
        boolean trueName = UserAgents.needsTrueName(Urls.host(address));
        look = store.look(address);
        String now = trueName ? "true name|" + look.javascript : look.key();
        if (now.equals(settings)) return false;
        settings = now;
        renaming = true;
        web.getSettings().setJavaScriptEnabled(look.javascript);
        if (trueName) {
            web.getSettings().setUserAgentString(null);
            describeWebView();
        } else {
            String chosen = UserAgents.text(activity, look);
            web.getSettings().setUserAgentString(chosen != null ? chosen : userAgent(look.desktop));
            describeBrowser(look, chosen);
        }
        return true;
    }

    /** What an app's WebView says when nobody changes it. */
    private void describeWebView() {
        if (!Glue.describes()) return;
        String full = UserAgents.chromeVersion(activity), major = full.substring(0, full.indexOf('.'));
        Glue.describe(web.getSettings(), brands(major, full, "Android WebView", full), full, "Android", true);
    }

    /** Newer sites ask for the browser's name separately, so that answer has to match. */
    private void describeBrowser(Store.Look s, String chosen) {
        if (!Glue.describes()) return;
        boolean silk = s.agent.equals(UserAgents.SILK), windows = s.agent.equals("chrome");
        if (chosen != null && !silk && !windows && !s.agent.equals("android")) {
            Glue.describe(web.getSettings(), null, null, null, true);
            return;
        }
        String full = UserAgents.chromeVersion(activity), major = full.substring(0, full.indexOf('.'));
        String[][] brands = silk ? brands(major, full, "Amazon Silk", major + ".1.1") : brands(major, full, "Google Chrome", full);
        boolean computer = windows || s.desktop && !s.agent.equals("android");
        Glue.describe(web.getSettings(), brands, full, windows ? "Windows" : computer ? "Linux" : "Android", !silk && !computer);
    }

    private static String[][] brands(String major, String full, String name, String nameVersion) {
        return new String[][]{{"Not:A-Brand", "99", "99.0.0.0"}, {"Chromium", major, full}, {name, major, nameVersion}};
    }

    /** The real engine version, without the marks that make sites refuse an embedded browser. */
    private String userAgent(boolean desktop) {
        String real = WebSettings.getDefaultUserAgent(activity);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Chrome/(\\d+)").matcher(real);
        String version = m.find() ? m.group(1) : "120";
        return "Mozilla/5.0 (" + (desktop ? "X11; Linux x86_64" : "Linux; Android 10; K")
                + ") AppleWebKit/537.36 (KHTML, like Gecko) Chrome/" + version + ".0.0.0 "
                + (desktop || Kind.TOUCH && activity.getResources().getConfiguration().smallestScreenWidthDp >= 600 ? "" : "Mobile ") + "Safari/537.36";
    }

    // One set of these is reused for every frame of scrolling.
    private final MotionEvent.PointerProperties[] pointer = {new MotionEvent.PointerProperties()};
    private final MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords()};

    /**
     * Sent as a mouse wheel event. The engine scrolls whatever is under the cursor, including
     * lists inside the page and frames from other sites, without running any script.
     */
    @Override
    public void scroll(float x, float y, float dx, float dy) {
        if (fullscreen != null || gone()) return;
        pointer[0].id = 0;
        pointer[0].toolType = MotionEvent.TOOL_TYPE_MOUSE;
        coords[0].x = x;
        coords[0].y = y;
        coords[0].setAxisValue(MotionEvent.AXIS_VSCROLL, -dy / wheelStep);
        coords[0].setAxisValue(MotionEvent.AXIS_HSCROLL, dx / wheelStep);
        long now = SystemClock.uptimeMillis();
        MotionEvent e = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1, pointer, coords,
                0, 0, 1, 1, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        web.onGenericMotionEvent(e);
        e.recycle();
    }

    /** The helper script is only put into a page the first time it is needed there. */
    @Override
    public void page(String call, Reply result) {
        if (gone() || !look.javascript) {
            result.on(null);
            return;
        }
        WebView w = web;
        w.evaluateJavascript("window.__monkey?__monkey." + call + ":0", r -> {
            if ("0".equals(r)) {
                w.evaluateJavascript(pageScript() + ";window.__monkey?__monkey." + call + ":0",
                        again -> result.on(text(again)));
            } else {
                result.on(text(r));
            }
        });
    }

    @Override
    public void find(String text, int step, Reply result) {
        if (gone()) return;
        if (text == null) {
            web.clearMatches();
            return;
        }
        web.setFindListener((at, all, done) -> { if (done) result.on(all == 0 ? "" : at + 1 + " of " + all); });
        if (step == 0) web.findAllAsync(text);
        else web.findNext(step > 0);
    }

    void videoColorsChanged() {
        if (!gone()) attachColors(web);
    }

    /** WebView's own videos are right on the Fire TVs known so far, so here only the person turns this on. */
    private void attachColors(WebView w) {
        if (colors != null) colors.remove();
        colors = slim.fixesVideoColors() && Glue.startsScripts()
                ? Glue.addScript(w, Http.asset(activity, "colors/colors.js"), Collections.singleton("*")) : null;
    }

    @Override
    public void darken() {
        if (gone()) return;
        darken(web);
        if (!Glue.darkens()) web.evaluateJavascript(slim.darkPages() ? Http.asset(activity, "dark.js") : "window.__monkeyDark&&__monkeyDark(false)", null);
    }

    private void darken(WebView w) {
        boolean on = slim.darkPages();
        w.setBackgroundColor(on ? 0xFF161616 : Color.WHITE); // what shows before a page is there
        if (Glue.darkens()) {
            Glue.darken(w.getSettings(), on);
            return;
        }
        if (dark != null) dark.remove();
        dark = on && Glue.startsScripts() ? Glue.addScript(w, Http.asset(activity, "dark.js"), Collections.singleton("*")) : null;
    }

    private String pageScript() {
        if (pageScript == null) pageScript = Http.asset(activity, "bridge/page.js");
        return pageScript;
    }

    private static String text(String json) {
        try {
            Object o = new JSONTokener(json).nextValue();
            return o instanceof String ? (String) o : null;
        } catch (JSONException e) {
            return null;
        }
    }

    @Override
    public void exitFullscreen() {
        if (!filled) fullscreenCallback.onCustomViewHidden();
        leaveFullscreen();
    }

    @Override
    public void fill(String at, Runnable otherwise) {
        page("fill(" + at + ")", r -> {
            if (!"on".equals(r)) {
                otherwise.run();
                return;
            }
            filled = true;
            if (fullscreen != null) {
                fullscreenCallback.onCustomViewHidden();
                stage.removeView(fullscreen);
            } else placeBefore = web.getScrollY();
            fullscreen = web;
            host.onFullscreen(this, true);
        });
    }

    private void leaveFullscreen() {
        if (fullscreen == null) return;
        if (filled) web.evaluateJavascript("__monkey.fill()", null);
        else stage.removeView(fullscreen);
        filled = false;
        fullscreen = null;
        fullscreenCallback = null;
        web.setVisibility(View.VISIBLE);
        host.onFullscreen(this, false);
        // The page jumps to its first link when it gets the keys back.
        web.postDelayed(() -> web.scrollTo(0, placeBefore), 300);
    }

    // ---- holding OK ----

    private boolean longPress() {
        WebView.HitTestResult hit = web.getHitTestResult();
        int type = hit.getType();
        if (type == WebView.HitTestResult.EDIT_TEXT_TYPE) return false; // paste menu
        Target t = new Target();
        String extra = hit.getExtra();
        if (type == WebView.HitTestResult.SRC_ANCHOR_TYPE) t.link = extra;
        else if (type == WebView.HitTestResult.IMAGE_TYPE) t.media = extra;
        else if (type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) t.media = extra;
        if (type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE || type == WebView.HitTestResult.SRC_ANCHOR_TYPE) {
            // The engine knows the link's address and text, even inside a frame.
            Message m = new android.os.Handler(activity.getMainLooper(), msg -> {
                String link = msg.getData().getString("url");
                if (link != null) t.link = link;
                t.text = msg.getData().getString("title");
                host.onLongPress(this, t);
                return true;
            }).obtainMessage();
            web.requestFocusNodeHref(m);
        } else if (t.media != null) {
            host.onLongPress(this, t);
        } else {
            page("at(" + lastX / web.getWidth() + "," + lastY / web.getHeight() + ")", r -> {
                if (r == null) return;
                try {
                    JSONObject o = new JSONObject(r);
                    t.link = o.has("link") ? o.getString("link") : null;
                    t.media = o.has("media") ? o.getString("media") : null;
                    t.text = o.optString("text");
                    t.video = o.has("video");
                    host.onLongPress(this, t);
                } catch (JSONException ignored) { }
            });
        }
        return true;
    }

    // ---- links that are not pages ----

    /** True when the address was handled some other way than by loading it. */
    private boolean route(String address) {
        String e = Urls.extension(address);
        if (e.equals("js")) {
            slim.openScript(this, address);
            return true;
        }
        if (Urls.isDocument(address)) {
            DownloadRequest r = new DownloadRequest();
            r.url = address;
            r.userAgent = web.getSettings().getUserAgentString();
            host.onDownload(this, r);
            return true;
        }
        if (Urls.isViewable(address) && !address.equals(allowedFile)) {
            slim.openFile(this, address);
            return true;
        }
        return false;
    }

    void showFile(String address) {
        allowedFile = address;
        load(address);
    }

    // ---- WebView callbacks ----

    private String renamed;

    private final class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            if (!r.isForMainFrame()) return false;
            return decide(r.getUrl().toString());
        }

        @Override
        @SuppressWarnings("deprecation") // Android 5 and 6
        public boolean shouldOverrideUrlLoading(WebView v, String address) {
            return Build.VERSION.SDK_INT < 24 && decide(address);
        }

        private boolean decide(String address) {
            if (address.startsWith("http")) {
                if (route(address)) return true;
                if (!useSettingsFor(address)) return false;
                web.loadUrl(address); // a new name only counts from the next request on
                return true;
            }
            if (Links.isForBrowser(address)) return false;
            Links.openInApp(activity, address, page -> web.loadUrl(page));
            return true;
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            if (r.isForMainFrame()) {
                pageHost = Urls.host(r.getUrl().toString());
                return null;
            }
            return slim.ads().check(r, pageHost);
        }

        @Override
        public void onPageStarted(WebView v, String address, Bitmap icon) {
            pageHost = Urls.host(address);
            renaming = false;
            // Going back or a form led here, so this page was asked for under the wrong name. Not done on the
            // way out of such a page: a site's answer to signing in may be a form, which can't be sent twice.
            if (isSpecial(address) && !address.equals(renamed) && useSettingsFor(address)) {
                renamed = address;
                v.loadUrl(address);
                return;
            }
            renamed = null;
            if (slim.darkPages() && !Glue.darkens() && !Glue.startsScripts()) darken();
            if (colors == null && slim.fixesVideoColors()) v.evaluateJavascript(Http.asset(activity, "colors/colors.js"), null);
            slim.ads().pageStarted(v, pageHost);
            slim.scripts().pageStarted(v);
        }

        @Override
        public void doUpdateVisitedHistory(WebView v, String address, boolean isReload) {
            url = address;
            host.onChanged(WebTab.this);
        }

        @Override
        public void onPageFinished(WebView v, String address) {
            if (v != web) return;
            url = address;
            title = v.getTitle() == null ? "" : v.getTitle();
            // After signing in. Doing it sooner would load the page twice.
            if (!renaming) useSettingsFor(address);
            slim.scripts().pageFinished(v, address);
            host.onPageDone(WebTab.this);
        }

        @Override
        public void onReceivedSslError(WebView v, SslErrorHandler h, SslError e) {
            h.cancel();
            Ui.toast(activity, "This site's certificate can't be trusted: " + Urls.host(e.getUrl()));
        }

        /** The page ran out of memory or crashed. Without this the whole app would close. */
        @Override
        public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            Log.w("Monkey", "page process gone: " + url);
            if (v != web) return true;
            boolean showing = web.getVisibility() == View.VISIBLE && stage != null;
            leaveFullscreen();
            destroy();
            if (showing) {
                long now = SystemClock.elapsedRealtime();
                keepsCrashing = crashedAt != 0 && now - crashedAt < 30_000;
                crashedAt = now;
                if (keepsCrashing) revive(false);
                Ui.toast(activity, keepsCrashing ? "This page keeps stopping. Press reload to try again."
                        : "The page stopped and was loaded again");
                show(stage);
            }
            return true;
        }
    }

    private final class Chrome extends WebChromeClient {
        @Override
        public boolean onShowFileChooser(WebView v, ValueCallback<android.net.Uri[]> answer, FileChooserParams p) {
            return Kind.TOUCH && slim.chooseUpload(answer, p.createIntent());
        }

        @Override
        public void onProgressChanged(WebView v, int percent) {
            host.onProgress(WebTab.this, percent);
        }

        @Override
        public void onReceivedTitle(WebView v, String t) {
            title = t == null ? "" : t;
        }

        @Override
        public boolean onCreateWindow(WebView v, boolean dialog, boolean userGesture, Message result) {
            if (!userGesture) return false; // pop-up adverts
            WebTab t = (WebTab) host.onNewWindow(WebTab.this, null);
            ((WebView.WebViewTransport) result.obj).setWebView(t.web);
            result.sendToTarget();
            return true;
        }

        @Override public void onCloseWindow(WebView v) { host.onCloseRequest(WebTab.this); }

        @Override
        public void onShowCustomView(View v, CustomViewCallback callback) {
            if (fullscreen != null || stage == null) {
                callback.onCustomViewHidden();
                return;
            }
            placeBefore = web.getScrollY();
            fullscreen = v;
            fullscreenCallback = callback;
            v.setBackgroundColor(Color.BLACK);
            stage.addView(v, new FrameLayout.LayoutParams(-1, -1));
            host.onFullscreen(WebTab.this, true);
            // Some TVs show a bare video black here, so that one moves back into its page. The
            // page only knows what is full screen a moment later.
            web.postDelayed(() -> fill("", () -> { }), 300);
        }

        @Override public void onHideCustomView() { if (!filled) leaveFullscreen(); }

        @Override
        public void onPermissionRequest(PermissionRequest r) {
            // Protected video plays. A TV has no camera or microphone to offer.
            List<String> ok = new ArrayList<>();
            for (String p : r.getResources()) if (p.equals(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)) ok.add(p);
            if (ok.isEmpty()) r.deny();
            else r.grant(ok.toArray(new String[0]));
        }

        @Override
        public boolean onJsAlert(WebView v, String page, String message, JsResult r) {
            Panel p = new Panel(activity, Urls.host(page)).message(message)
                    .rows(rows -> rows.add(new Panel.Row("OK", null)));
            p.setOnDismissListener(d -> r.confirm());
            p.show();
            return true;
        }

        @Override
        public boolean onJsConfirm(WebView v, String page, String message, JsResult r) {
            Panel p = new Panel(activity, Urls.host(page)).message(message).rows(rows -> {
                rows.add(new Panel.Row("OK", r::confirm));
                rows.add(new Panel.Row("Cancel", r::cancel));
            });
            p.setOnCancelListener(d -> r.cancel());
            p.show();
            return true;
        }

        @Override
        public boolean onJsPrompt(WebView v, String page, String message, String value, JsPromptResult r) {
            Panel p = new Panel(activity, Urls.host(page)).message(message);
            p.input("", value, false, r::confirm).allowEmpty();
            p.rows(rows -> {
                rows.add(new Panel.Row("OK", p::submitText).stay());
                rows.add(new Panel.Row("Cancel", r::cancel));
            });
            p.setOnCancelListener(d -> r.cancel());
            p.show();
            return true;
        }
    }
}
