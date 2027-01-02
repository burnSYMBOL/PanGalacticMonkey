package com.example.tvbrowser;

import android.app.Activity;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

import com.example.tvbrowser.core.Links;
import com.example.tvbrowser.core.Panel;
import com.example.tvbrowser.core.Store;
import com.example.tvbrowser.core.Tab;
import com.example.tvbrowser.core.Ui;
import com.example.tvbrowser.core.Urls;
import com.example.tvbrowser.core.UserAgents;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSessionSettings;
import org.mozilla.geckoview.GeckoWebExecutor;
import org.mozilla.geckoview.MediaSession;
import org.mozilla.geckoview.SessionFinder;
import org.mozilla.geckoview.TranslationsController;
import org.mozilla.geckoview.WebExtension;
import org.mozilla.geckoview.WebRequestError;
import org.mozilla.geckoview.WebResponse;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** A page shown by Gecko, the engine of Firefox. All tabs share one view. */
final class GeckoTab extends Tab {

    /** The parts of Chunky that a page needs. */
    interface Chunky {
        void openFile(GeckoTab t, String url);
        void installExtension(String url);
        void tabCreated(GeckoTab t);
        void textChosen(String text, Runnable all, Runnable none);
        void print(GeckoTab t, java.io.InputStream pdf);
    }

    private final Activity activity;
    private final Chunky chunky;
    private final GeckoRuntime runtime;
    private PageView view;
    /** Around the card of a pop-up. */
    private PopupView sheet;
    /** A pop-up floats over this page, which stays as it is. */
    boolean underPopup;
    private final Handler handler = new Handler(Looper.getMainLooper());
    final GeckoSession session;
    /** The tab underneath a pop-up stays the one extensions talk about. */
    private boolean isPopup;

    private GeckoSession.SessionState state;
    private boolean started;    // false while Gecko itself is about to open this tab
    private boolean loading; // the page isn't there yet
    private boolean visible, back, forward, fullscreen, playing, closed;
    private int scrollY;
    private long crashedAt;
    private boolean keepsCrashing;
    private String allowedFile; // a picture or text file the user chose to open here
    private MediaSession media;
    private double position;
    private long positionAt;
    private WebExtension.Port port;
    private final Map<Integer, Reply> replies = new HashMap<>();
    private int nextReply;

    GeckoTab(Activity a, Host host, Chunky chunky, GeckoRuntime runtime, PageView view,
             GeckoSession.PromptDelegate prompts, GeckoSession.PermissionDelegate permissions, boolean isPrivate) {
        super(host, isPrivate);
        activity = a;
        this.chunky = chunky;
        this.runtime = runtime;
        this.view = view;
        session = new GeckoSession(new GeckoSessionSettings.Builder()
                .usePrivateMode(isPrivate)
                .suspendMediaWhenInactive(true)
                .useTrackingProtection(Engine.blocksTrackers(a))
                .build()) {
            @Override
            public void setActive(boolean on) {
                if (on || !view.isSwapping()) super.setActive(on);
            }
        };
        wheelStep = ViewConfiguration.get(a).getScaledVerticalScrollFactor();
        session.getPanZoomController().setScrollFactor(wheelStep);
        session.setContentDelegate(new Content());
        session.setNavigationDelegate(new Navigation());
        session.setProgressDelegate(new Progress());
        session.setPermissionDelegate(permissions);
        session.setPromptDelegate(prompts);
        // Gecko's own little bar floats in a window of its own, where no remote can reach it.
        if (!com.example.tvbrowser.core.Kind.TOUCH) session.setSelectionActionDelegate(new org.mozilla.geckoview.BasicSelectionActionDelegate(a) {
            @Override
            public void onShowActionRequest(GeckoSession s, Selection now) {
                if ((now.flags & FLAG_IS_COLLAPSED) == 0 && now.text != null && !now.text.trim().isEmpty()) {
                    chunky.textChosen(now.text.trim(), () -> now.execute(ACTION_SELECT_ALL), () -> now.execute(ACTION_UNSELECT));
                }
            }
        });
        session.setMediaSessionDelegate(new Media());
        session.setPrintDelegate(new GeckoSession.PrintDelegate() {
            @Override public void onPrint(GeckoSession s) { s.saveAsPdf().accept(pdf -> { if (pdf != null) chunky.print(GeckoTab.this, pdf); }); }
            @Override public void onPrint(java.io.InputStream pdf) { chunky.print(GeckoTab.this, pdf); }
            @Override
            public GeckoResult<Boolean> onPrintWithStatus(java.io.InputStream pdf) {
                chunky.print(GeckoTab.this, pdf);
                return GeckoResult.fromValue(true);
            }
        });
        session.setTranslationsSessionDelegate(new TranslationsController.SessionTranslation.Delegate() {
            @Override
            public void onTranslationStateChange(GeckoSession s, TranslationsController.SessionTranslation.TranslationState now) {
                if (now == null) return;
                if (now.detectedLanguages != null) language = now.detectedLanguages.docLangTag;
                translated = now.requestedTranslationPair != null && now.error == null;
            }
        });
        // No HistoryDelegate: with one, Gecko asks this app about every link on every page. The state has the same list.
        // From Gecko's drawing process. The other delegate has the page itself tell, for every frame of scrolling.
        session.setCompositorScrollDelegate(new GeckoSession.CompositorScrollDelegate() {
            @Override
            public void onScrollChanged(GeckoSession s, GeckoSession.ScrollPositionUpdate now) {
                int y = Math.round(now.scrollY), by = y - scrollY;
                scrollY = y;
                if (by != 0) host.onScrolled(GeckoTab.this, by);
            }
        });
        Runnable hear = () -> {
            hear(Engine.BRIDGE, new Bridge());
            listen();
        };
        Engine.whenReady(hear);
        Engine.ifLate(hear);
        chunky.tabCreated(this);
    }

    /** Again after one of these was turned on for the first time. */
    void listen() {
        hear(Engine.COLORS, new Colors());
        hear(Engine.MATCH, new Rate());
    }

    private void hear(String helper, WebExtension.MessageDelegate d) {
        WebExtension e = Engine.helper(helper);
        if (e != null) session.getWebExtensionController().setMessageDelegate(e, d, "browser");
    }

    // ---- Tab ----

    @Override public View view() { return sheet != null ? sheet : view; }

    @Override
    public void load(String address) {
        if (route(address)) return;
        started = true;
        url = address;
        // Starts the processes for the page while the helpers are still loading. Only the page itself waits.
        useSettingsFor(address);
        connect(address);
        open();
        Engine.whenReady(() -> {
            if (closed || !address.equals(url)) return;
            useSettingsFor(address);
            open();
            session.loadUri(address);
        });
    }

    /** At the start of the app, the way to the site opens while the page still waits. Nothing is asked for yet. */
    private void connect(String address) {
        if (!Engine.isReady() && !isPrivate && address.startsWith("http")) new GeckoWebExecutor(runtime).speculativeConnect(address);
    }

    /** Gets ready for an extension's pop-up, which Gecko only loads into a tab that is open. */
    void becomePopup(PopupView card) {
        isPopup = true;
        sheet = card;
        view = card.page;
        started = true;
        open();
    }

    boolean isPopup() { return isPopup; }

    void blockTrackers(boolean on) { session.getSettings().setUseTrackingProtection(on); }

    boolean canPicture() { return visible && !isPopup && !fullscreen && session.isOpen() && view.getSession() == session && view.isShown(); }

    GeckoResult<android.graphics.Bitmap> picture(int width) { return view.picture(width); }

    private void open() {
        close(); // it was given up a moment ago
        if (!session.isOpen()) {
            session.open(runtime);
            if (visible) attach();
            else if (!isPopup) session.setActive(false); // or its videos would play unseen
        }
    }

    @Override
    public void reload() {
        if (keepsCrashing || !session.isOpen()) {
            keepsCrashing = false;
            open();
            session.loadUri(url);
        } else session.reload();
    }

    @Override public void stop() { session.stop(); }
    @Override public boolean canGoBack() { return back; }
    @Override public boolean canGoForward() { return forward; }
    @Override public void goBack() { step(-1); session.goBack(); }
    @Override public void goForward() { step(1); session.goForward(); }

    /** Gecko asks nobody before going back, so the next page's own settings are put in place here. */
    private void step(int by) {
        GeckoSession.SessionState history = state;
        int to = history == null || history.isEmpty() ? -1 : history.getCurrentIndex() + by;
        if (to >= 0 && to < history.size()) useSettingsFor(history.get(to).getUri());
    }

    @Override public boolean canScrollUp() { return scrollY > 0; }

    @Override
    public void show(FrameLayout stage) {
        visible = true;
        underPopup = false;
        if (sheet != null) {
            if (sheet.getParent() == null) stage.addView(sheet, new FrameLayout.LayoutParams(-1, -1));
        } else if (view.getParent() == null) stage.addView(view, 0, new FrameLayout.LayoutParams(-1, -1));
        if (session.isOpen()) attach();
        else if (started) Engine.whenReady(this::revive);
        else waitForEngine(0);
    }

    /** Gecko opens windows that a page asked for, a moment after it was given this tab. */
    private void waitForEngine(int tries) {
        if (closed || !visible) return;
        if (session.isOpen()) attach();
        else if (tries < 200) handler.postDelayed(() -> waitForEngine(tries + 1), 16);
    }

    private void attach() {
        if (view.getSession() != session) {
            if (view.getSession() != null) view.releaseSession();
            view.coverUntilFirstPaint(isPopup && !store.light() ? 0xFF1F1F1F : Color.WHITE);
            view.setSession(session);
        }
        session.setActive(true);
        session.setPriorityHint(GeckoSession.PRIORITY_HIGH);
        if (!isPopup) runtime.getWebExtensionController().setTabActive(session, true);
    }

    private void detach() {
        if (view.getSession() == session) view.releaseSession();
    }

    @Override
    public void hide() {
        if (underPopup) return;
        if (visible) Recolor.stop(view);
        visible = false;
        detach();
        if (sheet != null && sheet.getParent() != null) ((FrameLayout) sheet.getParent()).removeView(sheet);
        if (!session.isOpen()) return;
        session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT);
        session.setActive(false);
    }

    /** Called when the tab shown over this one is not a pop-up of its own. */
    void notActiveForExtensions() {
        if (session.isOpen()) runtime.getWebExtensionController().setTabActive(session, false);
    }

    @Override
    public void setPaused(boolean paused) {
        if (session.isOpen()) session.setActive(!paused);
    }

    @Override
    public void destroy() {
        closed = true;
        handler.removeCallbacksAndMessages(null);
        detach();
        if (session.isOpen()) session.close();
    }

    @Override public boolean isDiscarded() { return started && (closing || !session.isOpen()); }

    @Override
    public void discard() {
        if (isPopup || underPopup || !started || !session.isOpen()) return;
        dropPort();
        detach();
        // hide() had Gecko send how far the page was scrolled. That takes a moment to arrive.
        closing = true;
        handler.postDelayed(close, 500);
    }

    private boolean closing;
    private final Runnable close = this::close;

    private void close() {
        if (!closing) return;
        closing = false;
        handler.removeCallbacks(close);
        if (session.isOpen()) session.close();
    }

    @Override
    public void loadLater(String address) {
        url = address;
        started = true;
    }

    private void revive() {
        if (closed || !visible || session.isOpen()) return; // show() comes back here
        open();
        if (state != null && !state.isEmpty()) session.restoreState(state);
        else if (!url.isEmpty()) session.loadUri(url);
    }

    @Override
    public void applySettings(Store s) {
        store = s;
        useSettingsFor(url);
    }

    private Store store;

    /**
     * YouTube stops a video after exactly one minute when the browser's name doesn't fit the engine it finds,
     * as Silk's doesn't fit Gecko. So it gets the engine's true name. Another name chosen by the
     * person is still used.
     */
    private String nameFor(String address, Store.Look look) {
        String host = Urls.host(address);
        if (host.equals("addons.mozilla.org")) return STORE_NAME;
        if (UserAgents.needsTrueName(host) || (look.agent.equals(UserAgents.SILK) && isYoutube(host))) return null;
        return UserAgents.text(activity, look);
    }

    /**
     * Mozilla's add-on store sends Android to a small store of its own, without themes and most add-ons. So it is told
     * the engine's true version, but on a computer. That also makes its Install buttons real ones.
     */
    private static final String STORE_NAME = GeckoSession.getDefaultUserAgent().replaceFirst("\\([^)]*rv:", "(Windows NT 10.0; Win64; x64; rv:")
            .replaceFirst("Gecko/\\S+", "Gecko/20100101");

    private static boolean isYoutube(String host) {
        return host.equals("youtu.be") || host.matches("(.+\\.)?youtube(kids|-nocookie)?\\.com");
    }

    /** True when the site at this address has to be told another name than the page before it. */
    private boolean useSettingsFor(String address) {
        Store.Look look = store.look(address);
        String now = nameFor(address, look);
        GeckoSessionSettings g = session.getSettings();
        int mode = look.desktop ? GeckoSessionSettings.USER_AGENT_MODE_DESKTOP : GeckoSessionSettings.USER_AGENT_MODE_MOBILE;
        boolean same = java.util.Objects.equals(now, g.getUserAgentOverride())
                && mode == g.getUserAgentMode() && look.javascript == g.getAllowJavascript();
        if (same) return false;
        g.setUserAgentOverride(now);
        g.setAllowJavascript(look.javascript);
        g.setUserAgentMode(mode);
        g.setViewportMode(look.desktop
                ? GeckoSessionSettings.VIEWPORT_MODE_DESKTOP : GeckoSessionSettings.VIEWPORT_MODE_MOBILE);
        return true;
    }

    /** How far one notch of a mouse wheel goes. It counts for real mice too, so {@link #scroll} divides by it. */
    private final float wheelStep;
    private final MotionEvent.PointerProperties[] pointer = {new MotionEvent.PointerProperties()};
    private final MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords()};

    /** Sent as a mouse wheel event, so whatever is under the cursor scrolls, frames included. */
    @Override
    public void scroll(float x, float y, float dx, float dy) {
        if (fullscreen || !session.isOpen()) return;
        if (sheet != null) {
            if (sheet.pan(dy)) return;
            x = Math.max(1, Math.min(sheet.pageX(x), view.getWidth() - 1));
            y = Math.max(1, Math.min(sheet.pageY(y), view.getHeight() - 1));
        }
        pointer[0].id = 0;
        pointer[0].toolType = MotionEvent.TOOL_TYPE_MOUSE;
        coords[0].x = x;
        coords[0].y = y;
        coords[0].setAxisValue(MotionEvent.AXIS_VSCROLL, -dy / wheelStep);
        coords[0].setAxisValue(MotionEvent.AXIS_HSCROLL, dx / wheelStep);
        long now = SystemClock.uptimeMillis();
        MotionEvent e = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1, pointer, coords,
                0, 0, 1, 1, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        session.getPanZoomController().onMotionEvent(e);
        e.recycle();
    }

    @Override
    public void exitFullscreen() { session.exitFullScreen(); }

    /** A video fills the screen and runs. */
    /** The page's language as Gecko sees it, and whether it is shown in another one. For Translator. */
    String language;
    boolean translated;

    boolean isWatching() { return fullscreen && playing; }

    @Override
    public void find(String text, int step, Reply result) {
        if (!session.isOpen()) return;
        SessionFinder f = session.getFinder();
        if (text == null) {
            f.clear();
            return;
        }
        f.setDisplayFlags(GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL);
        f.find(text, step < 0 ? GeckoSession.FINDER_FIND_BACKWARDS : 0).accept(r ->
                result.on(r == null || !r.found ? "" : r.current + " of " + r.total), e -> result.on(""));
    }

    // ---- page.js ----

    @Override
    public void page(String call, Reply result) {
        int open = call.indexOf('(');
        String fn = call.substring(0, open);
        String args = call.substring(open + 1, call.length() - 1).replace('\'', '"');
        if (fn.equals("media") && media != null) {
            if (args.contains("toggle")) {
                if (playing) media.pause();
                else media.play();
                result.on("ok");
                return;
            }
            // A player inside a frame is out of page.js's reach, but not out of Gecko's.
            Reply asked = result;
            result = r -> {
                if ((r == null || r.equals("none")) && media != null) {
                    double now = position + (playing ? (SystemClock.elapsedRealtime() - positionAt) / 1000.0 : 0);
                    media.seekTo(Math.max(0, now + Double.parseDouble(args)), false);
                }
                asked.on(r);
            };
        }
        if (port == null) {
            // Until a new tab's first page is there, nobody can answer. That's no reason to give up on it.
            result.on(loading ? "" : null);
            return;
        }
        try {
            int id = nextReply++;
            // As text: GeckoView loses values from a list with different kinds of them.
            JSONObject m = new JSONObject().put("id", id).put("fn", fn).put("args", new JSONArray("[" + args + "]").toString());
            replies.put(id, result);
            port.postMessage(m);
        } catch (JSONException e) {
            throw new IllegalArgumentException(call, e);
        }
    }

    private void dropPort() {
        port = null;
        Map<Integer, Reply> lost = new HashMap<>(replies);
        replies.clear();
        for (Reply r : lost.values()) r.on(null);
    }

    private final class Bridge implements WebExtension.MessageDelegate {
        @Override
        public void onConnect(WebExtension.Port p) {
            if (!p.sender.isTopLevel()) return;
            if (port != null) dropPort();
            port = p;
            p.setDelegate(new WebExtension.PortDelegate() {
                @Override
                public void onPortMessage(Object message, WebExtension.Port from) {
                    JSONObject m = (JSONObject) message;
                    Reply r = replies.remove(m.optInt("id", -1));
                    if (r != null) r.on(m.isNull("out") ? null : m.optString("out"));
                }

                @Override
                public void onDisconnect(WebExtension.Port gone) {
                    if (port == gone) dropPort();
                }
            });
        }
    }

    /** colors.js asks for a full-screen video to be recolored by Android, and keeps its own filter if it can't be. */
    private final class Colors implements WebExtension.MessageDelegate {
        @Override
        public GeckoResult<Object> onMessage(String app, Object message, WebExtension.MessageSender from) {
            boolean on = "on".equals(message) && visible && !closed;
            if (on) on = Recolor.start(view);
            else if (visible) Recolor.stop(view);
            return GeckoResult.fromValue(on ? "on" : "off");
        }
    }

    /** match.js counted the frames of a full-screen video. */
    private final class Rate implements WebExtension.MessageDelegate {
        @Override
        public GeckoResult<Object> onMessage(String app, Object message, WebExtension.MessageSender from) {
            if (visible && fullscreen && message instanceof String) {
                try {
                    TvRate.fit(activity, Float.parseFloat((String) message));
                } catch (NumberFormatException ignored) { }
            }
            return null;
        }
    }

    // ---- links that are not pages ----

    /** True when the address was handled some other way than by loading it. */
    private boolean route(String address) {
        if (Urls.extension(address).equals("xpi")) {
            chunky.installExtension(address);
            return true;
        }
        if (address.startsWith("http") && Urls.isViewable(address) && !address.equals(allowedFile)) {
            chunky.openFile(this, address);
            return true;
        }
        return false;
    }

    void showFile(String address) {
        allowedFile = address;
        load(address);
    }

    // ---- Gecko callbacks ----

    private final class Navigation implements GeckoSession.NavigationDelegate {
        @Override
        public void onLocationChange(GeckoSession s, String address,
                                     List<GeckoSession.PermissionDelegate.ContentPermission> perms, Boolean gesture) {
            if (address == null || (address.equals("about:blank") && !url.isEmpty())) return;
            started = true;
            url = address;
            host.onChanged(GeckoTab.this);
        }

        @Override public void onCanGoBack(GeckoSession s, boolean can) { back = can; }
        @Override public void onCanGoForward(GeckoSession s, boolean can) { forward = can; }

        @Override
        public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s, LoadRequest r) {
            boolean renamed = r.uri.startsWith("http") && useSettingsFor(r.uri);
            if (r.isDirectNavigation) return GeckoResult.allow();
            if (renamed && (UserAgents.needsTrueName(Urls.host(r.uri)) || isYoutube(Urls.host(r.uri)) || store.look(r.uri).own)) {
                // This request already carries the other settings, so it is stopped and made again.
                again = r.uri;
                handler.postDelayed(GeckoTab.this::loadAgain, 300);
                return GeckoResult.deny();
            }
            if (!Links.isForBrowser(r.uri)) {
                Links.openInApp(activity, r.uri, page -> load(page));
                return GeckoResult.deny();
            }
            return route(r.uri) ? GeckoResult.deny() : GeckoResult.allow();
        }

        @Override
        public GeckoResult<GeckoSession> onNewSession(GeckoSession s, String address) {
            return GeckoResult.fromValue(((GeckoTab) host.onNewWindow(GeckoTab.this, null)).session);
        }

        @Override
        public GeckoResult<String> onLoadError(GeckoSession s, String address, WebRequestError e) {
            if (again != null) { // stopped on purpose, see onLoadRequest
                handler.post(GeckoTab.this::loadAgain);
                return null;
            }
            Log.w("Monkey", "load error " + e.category + "/" + e.code + " " + address);
            String page = "<!doctype html><meta name=viewport content='width=device-width'><title>Can't open this page</title>"
                    + "<style>body{font:20px sans-serif;background:#111;color:#ddd;padding:12vh 10vw}h1{color:" + Ui.accentOnDark() + "}"
                    + "p{overflow-wrap:anywhere}</style><h1>Can't open this page</h1><p>" + reason(e) + "</p><p>"
                    + android.text.TextUtils.htmlEncode(address == null ? "" : address) + "</p>";
            return GeckoResult.fromValue("data:text/html;charset=utf-8;base64,"
                    + Base64.encodeToString(page.getBytes(java.nio.charset.StandardCharsets.UTF_8), Base64.NO_WRAP));
        }
    }

    private String again;

    private void loadAgain() {
        if (again == null) return;
        String address = again;
        again = null;
        load(address);
    }

    private static String reason(WebRequestError e) {
        switch (e.category) {
            case WebRequestError.ERROR_CATEGORY_NETWORK: return "The site didn't answer. Check the internet connection and try again.";
            case WebRequestError.ERROR_CATEGORY_SECURITY: return "The connection to this site isn't safe, so it was stopped.";
            case WebRequestError.ERROR_CATEGORY_URI: return "This address can't be found.";
            case WebRequestError.ERROR_CATEGORY_SAFEBROWSING: return "This site is on a list of dangerous sites.";
            case WebRequestError.ERROR_CATEGORY_CONTENT: return "The page is damaged or uses something that isn't supported.";
            default: return "Something went wrong while loading it.";
        }
    }

    private final class Progress implements GeckoSession.ProgressDelegate {
        @Override
        public void onPageStart(GeckoSession s, String address) {
            scrollY = 0;
            loading = true;
            language = null;
            translated = false;
            host.onProgress(GeckoTab.this, 5);
        }

        @Override
        public void onProgressChange(GeckoSession s, int percent) { host.onProgress(GeckoTab.this, percent); }

        @Override
        public void onPageStop(GeckoSession s, boolean success) {
            host.onProgress(GeckoTab.this, 100);
            loading = false;
            if (success) host.onPageDone(GeckoTab.this);
        }

        @Override
        public void onSessionStateChange(GeckoSession s, GeckoSession.SessionState now) { state = now; }
    }

    private final class Content implements GeckoSession.ContentDelegate {
        @Override public void onTitleChange(GeckoSession s, String t) { title = t == null ? "" : t; }

        @Override
        public void onFullScreen(GeckoSession s, boolean on) {
            fullscreen = on;
            if (!on && visible) Recolor.stop(view);
            if (!on) TvRate.reset(activity);
            else handler.postDelayed(() -> { if (fullscreen && visible) Engine.tidy(activity); }, 2000);
            host.onFullscreen(GeckoTab.this, on);
        }

        @Override public void onCloseRequest(GeckoSession s) { host.onCloseRequest(GeckoTab.this); }

        @Override
        public void onContextMenu(GeckoSession s, int x, int y, ContextElement e) {
            Target t = new Target();
            t.link = e.linkUri;
            t.media = e.srcUri;
            t.picture = e.type == ContextElement.TYPE_IMAGE;
            t.text = e.linkText != null ? e.linkText.trim() : e.altText;
            host.onLongPress(GeckoTab.this, t);
        }

        /** A file rather than a page. Gecko has already started to fetch it, cookies and all. */
        @Override
        public void onExternalResponse(GeckoSession s, WebResponse r) {
            r.setReadTimeoutMillis(0); // the user may take a while to answer
            DownloadRequest d = new DownloadRequest();
            d.url = r.uri;
            for (Map.Entry<String, String> h : r.headers.entrySet()) {
                String name = h.getKey().toLowerCase(Locale.ROOT);
                if (name.equals("content-disposition")) d.disposition = h.getValue();
                else if (name.equals("content-type")) d.mime = h.getValue();
            }
            d.body = r.body;
            host.onProgress(GeckoTab.this, 100);
            host.onDownload(GeckoTab.this, d);
        }

        @Override public void onCrash(GeckoSession s) { processGone(); }
        @Override public void onKill(GeckoSession s) { processGone(); }
    }

    /** The page ran out of memory or crashed. It loads again when looked at. */
    private void processGone() {
        Log.w("Monkey", "page process gone: " + url);
        dropPort();
        media = null;
        if (fullscreen) {
            fullscreen = false;
            TvRate.reset(activity);
            host.onFullscreen(this, false);
        }
        if (!visible || closed) return;
        Recolor.stop(view);
        detach();
        handler.post(() -> {
            if (!visible || closed) return;
            long now = SystemClock.elapsedRealtime();
            keepsCrashing = crashedAt != 0 && now - crashedAt < 30_000;
            crashedAt = now;
            if (keepsCrashing) {
                open();
                Ui.toast(activity, "This page keeps stopping. Press reload to try again.");
            } else {
                Ui.toast(activity, "The page stopped and was loaded again");
                revive();
            }
        });
    }

    private final class Media implements MediaSession.Delegate {
        @Override public void onActivated(GeckoSession s, MediaSession m) { media = m; }
        @Override public void onDeactivated(GeckoSession s, MediaSession m) { media = null; }
        @Override public void onPlay(GeckoSession s, MediaSession m) { media = m; playing = true; }
        @Override public void onPause(GeckoSession s, MediaSession m) { playing = false; }
        @Override public void onStop(GeckoSession s, MediaSession m) { playing = false; }

        @Override
        public void onPositionState(GeckoSession s, MediaSession m, MediaSession.PositionState p) {
            position = p.position;
            positionAt = SystemClock.elapsedRealtime();
        }
    }
}
