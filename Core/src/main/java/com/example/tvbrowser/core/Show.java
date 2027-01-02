package com.example.tvbrowser.core;

import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.os.Build;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.VideoView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Photos and videos from a phone, on the whole screen of the TV. Android's own player shows them, so the page engine has
 * nothing to do with it. They are only kept until they are closed, unless someone keeps one.
 */
final class Show {
    private static final long ROOM_LEFT = 150_000_000;
    private static final int STEP_MS = 10_000;

    private static final class Item {
        final File file;
        final String name;
        final boolean video;

        Item(File f, String n, boolean v) {
            file = f;
            name = n;
            video = v;
        }
    }

    private final BrowserActivity a;
    private final File folder;
    private final List<Item> items = new ArrayList<>();
    private Dialog screen;
    private ImageView photo;
    private VideoView film;
    private int at, number;

    Show(BrowserActivity activity) {
        a = activity;
        folder = new File(a.getCacheDir(), "shown");
    }

    /** What is left when the browser was closed in the middle. */
    void tidy() {
        if (screen != null) return;
        File[] old = folder.listFiles();
        if (old != null) for (File f : old) f.delete();
    }

    // ---- from the phone, away from the main thread ----

    /** @return what the phone says about it */
    String receive(String name, boolean video, InputStream in, int length) throws IOException {
        if (length <= 0) return "That file is empty";
        folder.mkdirs();
        if (length > folder.getUsableSpace() - ROOM_LEFT) return "Your TV doesn't have enough room for that";
        int dot = name.lastIndexOf('.');
        String end = dot > 0 ? name.substring(dot).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9.]", "") : "";
        File f;
        synchronized (this) {
            f = new File(folder, number++ + end);
        }
        if (length > 20_000_000) a.runOnUiThread(() -> Ui.toast(a, "Getting a video from your phone\u2026"));
        boolean whole = false;
        try (OutputStream out = new FileOutputStream(f)) {
            byte[] buf = new byte[65536];
            int left = length;
            for (int n; left > 0 && (n = in.read(buf, 0, Math.min(buf.length, left))) > 0; left -= n) out.write(buf, 0, n);
            whole = left == 0;
        } finally {
            if (!whole) f.delete();
        }
        if (!whole) return "The connection was cut off";
        a.runOnUiThread(() -> add(new Item(f, name, video)));
        return "On your TV: " + name;
    }

    // ---- on screen ----

    boolean isOpen() { return screen != null; }

    boolean key(KeyEvent e) { return screen != null && screen.dispatchKeyEvent(e); }

    private void add(Item i) {
        if (a.isFinishing()) {
            i.file.delete();
            return;
        }
        items.add(i);
        if (screen == null) {
            at = items.size() - 1;
            open();
        } else if (items.size() == at + 2 && !items.get(at).video) Ui.toast(a, "More are coming: Right shows the next");
    }

    private void open() {
        if (Panel.showing() != null) Panel.showing().cancel();
        a.tab.setPaused(true);
        screen = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
            @Override public boolean dispatchKeyEvent(KeyEvent e) { return pressed(e) || super.dispatchKeyEvent(e); }
        };
        FrameLayout all = new FrameLayout(a);
        photo = new ImageView(a);
        film = new VideoView(a);
        all.addView(film, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        all.addView(photo, new FrameLayout.LayoutParams(-1, -1));
        film.setOnErrorListener((m, what, more) -> {
            Ui.toast(a, "This device can't play that kind of video");
            return true;
        });
        film.setOnCompletionListener(m -> { if (at + 1 < items.size()) go(1); });
        screen.setContentView(all);
        screen.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Edges.hideBars(screen.getWindow(), true);
        screen.setOnDismissListener(d -> closed());
        screen.show();
        Ui.toast(a, "Left and Right: more \u00B7 Menu: keep it \u00B7 Back: close");
        show();
    }

    private void closed() {
        film.stopPlayback();
        screen = null;
        photo = null;
        film = null;
        items.clear();
        at = 0;
        Http.IO.execute(this::tidy);
        if (a.tab != null && BrowserActivity.onScreen()) a.tab.setPaused(false);
        a.focusPage();
    }

    void close() { if (screen != null) screen.dismiss(); }

    private void go(int by) {
        int to = at + by;
        if (to < 0 || to >= items.size()) return;
        at = to;
        show();
    }

    private void show() {
        Item i = items.get(at);
        film.stopPlayback();
        photo.setImageDrawable(null);
        photo.setVisibility(i.video ? View.GONE : View.VISIBLE);
        film.setVisibility(i.video ? View.VISIBLE : View.GONE);
        if (i.video) {
            film.setVideoPath(i.file.getPath());
            film.start();
            return;
        }
        int w = a.root.getWidth(), h = a.root.getHeight();
        Http.IO.execute(() -> {
            Bitmap b = null;
            try {
                b = read(i.file, w, h);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Log.w("Monkey", "photo", e);
            }
            Bitmap got = b;
            a.runOnUiThread(() -> {
                if (screen == null || at >= items.size() || items.get(at) != i) return;
                photo.setImageBitmap(got);
                if (got == null) Ui.toast(a, "This device can't show that kind of picture");
            });
        });
    }

    /** No larger than the screen needs, and the right way up. */
    private static Bitmap read(File f, int w, int h) throws IOException {
        if (Build.VERSION.SDK_INT >= 28) {
            return android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(f), (d, info, s) ->
                    d.setTargetSampleSize(fit(info.getSize().getWidth(), info.getSize().getHeight(), w, h)));
        }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        o.inSampleSize = fit(o.outWidth, o.outHeight, w, h);
        o.inJustDecodeBounds = false;
        Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
        if (b == null) return null;
        int way = new ExifInterface(f.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
        int turn = way == 6 ? 90 : way == 3 ? 180 : way == 8 ? 270 : 0;
        if (turn == 0) return b;
        Matrix m = new Matrix();
        m.postRotate(turn);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    /** Halves it as long as it stays sharp on this screen, whichever way up it turns out to be. */
    static int fit(int w, int h, int screenW, int screenH) {
        int by = 1, most = Math.max(screenW, screenH);
        while (most > 0 && Math.max(w, h) / (by * 2) >= most) by *= 2;
        return by;
    }

    private boolean pressed(KeyEvent e) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, video = items.get(at).video;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (down) go(e.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND: case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN:
                boolean on = e.getKeyCode() == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD || e.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP;
                if (down && video) film.seekTo(Math.max(0, film.getCurrentPosition() + (on ? STEP_MS : -STEP_MS)));
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: case KeyEvent.KEYCODE_MEDIA_PLAY: case KeyEvent.KEYCODE_MEDIA_PAUSE:
                if (!down || e.getRepeatCount() > 0) return true;
                if (!video) go(1);
                else if (film.isPlaying()) film.pause();
                else film.start();
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (!down && !e.isCanceled()) a.downloads.withPermission(this::keep);
                return true;
            case KeyEvent.KEYCODE_BACK: case KeyEvent.KEYCODE_ESCAPE:
                if (!down) close();
                return true;
            default: return false;
        }
    }

    private void keep() {
        if (screen == null) return;
        Item i = items.get(at);
        File to = Downloads.freeFile(a.downloads.folder(), Downloads.named(i.name, i.file.getName()));
        Http.IO.execute(() -> {
            boolean ok = false;
            if (to != null) try (InputStream in = new FileInputStream(i.file); OutputStream out = new FileOutputStream(to)) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                ok = true;
            } catch (IOException e) {
                Log.w("Monkey", "keep", e);
            }
            boolean done = ok;
            a.runOnUiThread(() -> Ui.toast(a, done ? "Saved to " + to.getPath() : "It couldn't be saved"));
        });
    }
}
