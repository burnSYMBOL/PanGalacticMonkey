package com.example.tvbrowser.core;

import android.view.View;

/** One open page. Slim implements it with WebView, Chunky with GeckoView. */
public abstract class Tab {

    public interface Reply { void on(String text); }

    /** What a page tells the browser around it. */
    public interface Host {
        void onChanged(Tab t);
        void onProgress(Tab t, int percent);
        void onPageDone(Tab t);
        void onScrolled(Tab t, int dy);
        void onFullscreen(Tab t, boolean on);
        void onLongPress(Tab t, Target target);
        void onDownload(Tab t, DownloadRequest request);
        /** Opens a tab for a link that asked for a new window. */
        Tab onNewWindow(Tab opener, String url);
        void onCloseRequest(Tab t);
    }

    /** What is under the cursor when OK is held. */
    public static final class Target {
        /** Set for a video that can be made as large as the window. */
        public boolean video;
        public String link, text, media;
        /** The engine knows that the media is a picture. */
        public boolean picture;
        public boolean isEmpty() { return link == null && media == null; }
    }

    /** A file the page wants to save. {@code body} is set when the engine already has the data. */
    public static final class DownloadRequest {
        public String url, userAgent, disposition, mime, cookies;
        public java.io.InputStream body;
    }

    public final boolean isPrivate;
    public Tab opener;
    public String title = "";
    public String url = "";
    public int progress = 100;
    /** The name of the group it is in, or null. Only Chunky has groups. */
    String group;
    /** The start page is shown in front of this tab's web page, if it has one yet. */
    boolean atStart;
    /** Back on the first web page returns to the start page. */
    boolean cameFromStart;
    protected final Host host;

    protected Tab(Host host, boolean isPrivate) {
        this.host = host;
        this.isPrivate = isPrivate;
    }

    /** The view that shows the page and receives touches. */
    public abstract View view();
    public abstract void load(String url);
    public abstract void reload();
    public abstract void stop();
    public abstract boolean canGoBack();
    public abstract boolean canGoForward();
    public abstract void goBack();
    public abstract void goForward();

    public abstract void show(android.widget.FrameLayout stage);
    public abstract void hide();
    /** The whole app went to the background, or came back. */
    public abstract void setPaused(boolean paused);
    public abstract void destroy();
    /** Frees the page's memory. It loads again when the tab is next shown. */
    public abstract void discard();
    public abstract boolean isDiscarded();
    /** For a new tab: what to load once it is shown. */
    public abstract void loadLater(String url);

    /** Scrolls whatever is under the point, by pixels. Must be cheap: it runs on every frame. */
    public abstract void scroll(float x, float y, float dx, float dy);
    /** Best guess without asking the page. */
    public abstract boolean canScrollUp();
    /** The cookies this tab would send, for Android's download service. */
    public String cookies(String url) { return null; }
    /** Pages get dark, or light again. */
    public void darken() { }

    /** Re-reads the user agent, JavaScript and desktop site settings, normal and per site. */
    public abstract void applySettings(Store s);
    public abstract void exitFullscreen();
    /**
     * Finds words on the page and marks them. {@code step} is 1 for the next place, -1 for the one before and 0 for a
     * new search. The answer is like "3 of 12", or empty. Null as text takes the marks away.
     */
    public abstract void find(String text, int step, Reply result);

    /**
     * Calls a function of page.js, for example {@code move("down")}. The callback gets the
     * function's text result, or null when the page cannot run scripts.
     */
    public abstract void page(String call, Reply result);

    /** A video in the page is as large as the window. */
    public boolean filled;

    /** Does that to the video under a point, if there is one. */
    public void fill(String at, Runnable otherwise) { otherwise.run(); }
}
