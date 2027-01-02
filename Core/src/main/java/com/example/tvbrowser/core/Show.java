package com.example.tvbrowser.core;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.media.MediaPlayer;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.VideoView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Photos and videos from a phone, on the whole screen of the TV. The phone holds what was chosen there, however much it
 * is, and sends each one when it is about to be seen. Android's own player shows them, so web pages have nothing to do
 * with it. They are only kept until they are closed, unless someone keeps one.
 */
final class Show {
    /** What differs from browser to browser. */
    interface Host {
        void pausePage(boolean on);
        void say(String text);
        /** Away from the main thread. */
        void work(Runnable job);
        void hideBars(Dialog screen);
        void menu(String[] names, Runnable[] jobs);
        void keep(File file, String name);
    }

    private static final String TAG = "MonkeyShow";
    private static final long ROOM_LEFT = 150_000_000;
    private static final int STEP_MS = 10_000, BAR_MS = 4000;
    private static final float MOST = 8;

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

    /** Fills the screen when asked to, with the edges of the picture outside of it. */
    private final class Film extends VideoView {
        private int wide, high;

        Film(Context c) { super(c); }

        @Override protected void onMeasure(int w, int h) {
            super.onMeasure(w, h);
            int all = View.MeasureSpec.getSize(w), tall = View.MeasureSpec.getSize(h);
            if (!fill || wide <= 0 || high <= 0) return;
            float by = Math.max(all / (float) wide, tall / (float) high);
            setMeasuredDimension(Math.round(wide * by), Math.round(high * by));
        }
    }

    private final Activity a;
    private final Host host;
    private final Map<Integer, Item> have = new ConcurrentHashMap<>();
    /** Which choice on which phone this is. Empty while nothing is shown. */
    private volatile String album = "";
    private int count, number;
    private volatile int at;
    private boolean fill, loop;
    /** How large, and which point of the picture is in the middle: where it should be, and where it is on its way. */
    private float zoom = 1, x = .5f, y = .5f, zoomNow = 1, xNow = .5f, yNow = .5f;
    private boolean moving, sharp;

    private Dialog screen;
    private ImageView photo;
    private Film film;
    private MediaPlayer player;
    private Bitmap bitmap;
    private TextView note, time;
    private View bar;
    private ProgressBar done;
    private final Runnable tick = this::tick, hideBar = () -> { if (bar != null) bar.setVisibility(View.GONE); };
    private final Runnable waiting = () -> { if (note != null && have.get(at) == null) note.setVisibility(View.VISIBLE); };

    Show(Activity activity, Host h) {
        a = activity;
        host = h;
    }

    /** Not in the constructor: this is made with the activity, which can't tell its folders yet. */
    private File folder() { return new File(a.getCacheDir(), "shown"); }

    /** What is left when the browser was closed in the middle. */
    void tidy() {
        if (screen != null) return;
        File[] old = folder().listFiles();
        if (old != null) for (File f : old) if (!f.delete()) Log.w(TAG, "can't delete");
    }

    // ---- from the phone, away from the main thread ----

    /**
     * @param about the album, which one of it, and its name, with a slash in between
     * @return what the phone says about it, or nothing when it worked
     */
    String receive(String about, boolean video, InputStream in, long length) throws IOException {
        String[] w = about.split("/", 3);
        if (w.length < 3 || !w[1].matches("[0-9]{1,6}")) return "That has no name";
        if (length <= 0) return w[2] + " is empty";
        if (!w[0].equals(album)) return "It was closed on the TV";
        int n = Integer.parseInt(w[1]);
        File folder = folder();
        if (!folder.isDirectory() && !folder.mkdirs()) return "Your TV can't keep that";
        while (length > folder.getUsableSpace() - ROOM_LEFT) if (!makeRoom(n)) return "Your TV doesn't have enough room for " + w[2];
        int dot = w[2].lastIndexOf('.');
        String end = dot < 0 ? "" : w[2].substring(dot).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9.]", "");
        File f;
        synchronized (have) {
            f = new File(folder, number++ + end);
        }
        boolean whole = false;
        try (OutputStream out = new FileOutputStream(f)) {
            byte[] part = new byte[65536];
            long left = length;
            for (int got; left > 0 && (got = in.read(part, 0, (int) Math.min(part.length, left))) > 0; left -= got) out.write(part, 0, got);
            whole = left == 0;
        } finally {
            if (!whole && !f.delete()) Log.w(TAG, "can't delete");
        }
        if (!whole) return "The connection was cut off";
        a.runOnUiThread(() -> add(w[0], n, new Item(f, w[2], video)));
        return "";
    }

    /** Lets go of the one that is farthest from what is on screen. The phone can send it again. */
    private boolean makeRoom(int coming) {
        int far = -1;
        for (int k : have.keySet()) if (k != at && (far < 0 || Math.abs(k - at) > Math.abs(far - at))) far = k;
        // Nothing that is nearer makes way for something that is farther.
        if (far < 0 || Math.abs(far - at) < Math.abs(coming - at)) return false;
        Item gone = have.remove(far);
        return gone != null && gone.file.delete();
    }

    private void delete(List<Item> gone) {
        host.work(() -> {
            for (Item i : gone) if (!i.file.delete()) Log.w(TAG, "can't delete");
        });
    }

    private void add(String of, int n, Item i) {
        if (screen == null || !of.equals(album)) {
            delete(java.util.Collections.singletonList(i));
            return;
        }
        Item old = have.put(n, i);
        if (old != null) delete(java.util.Collections.singletonList(old));
        if (n == at) show();
    }

    /**
     * What the phone wants: the album, a word and what goes with it. "new 12 0" begins with 12 of them, "go 3", "zoom 2
     * .5 .5", "fill 1", "loop 1", "play", "pause", "seek 9000", "keep" and "close". Without a word it only asks.
     *
     * @return what is on screen
     */
    String command(String said) {
        String[] w = said.trim().split(" ");
        String what = w.length > 1 ? w[1] : "";
        if (what.equals("new") && w[0].matches("[a-z0-9]{6,20}") && w.length > 3) {
            if (a.isFinishing() || a.isDestroyed()) return "{}";
            forget();
            album = w[0];
            count = Math.max(1, whole(w[2]));
            at = Math.max(0, Math.min(count - 1, whole(w[3])));
            if (screen == null) open();
            show();
        } else if (screen == null || !w[0].equals(album)) return "{}";
        Item i = have.get(at);
        boolean video = i != null && i.video;
        switch (what) {
            case "go": to(whole(w.length > 2 ? w[2] : "")); break;
            case "zoom":
                if (w.length > 4) {
                    zoom = part(w[2], 1, MOST);
                    x = part(w[3], 0, 1);
                    y = part(w[4], 0, 1);
                    move();
                }
                break;
            case "fill": setFill(w.length > 2 && w[2].equals("1")); break;
            case "loop": setLoop(w.length > 2 && w[2].equals("1")); break;
            case "play": if (video) { film.start(); showBar(); } break;
            case "pause": if (video) { film.pause(); showBar(); } break;
            case "seek": if (video && w.length > 2) { film.seekTo(whole(w[2])); showBar(); } break;
            case "keep": keep(); break;
            case "close": close(); return "{}";
            default:
        }
        return state();
    }

    private static int whole(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static float part(String s, float least, float most) {
        try {
            float f = Float.parseFloat(s);
            return f >= least ? Math.min(f, most) : least;
        } catch (NumberFormatException e) {
            return least;
        }
    }

    private String state() {
        Item i = have.get(at);
        JSONArray here = new JSONArray();
        long room = a.getCacheDir().getUsableSpace() - ROOM_LEFT;
        for (Map.Entry<Integer, Item> e : have.entrySet()) {
            here.put(e.getKey());
            room += e.getValue().file.length(); // it can go
        }
        try {
            JSONObject o = new JSONObject().put("open", true).put("at", at).put("n", count).put("have", here).put("room", room).put("fill", fill).put("loop", loop)
                    .put("z", zoom).put("x", x).put("y", y).put("w", photo.getWidth()).put("h", photo.getHeight());
            if (i != null && i.video) {
                o.put("video", true).put("playing", film.isPlaying()).put("pos", film.getCurrentPosition()).put("len", Math.max(0, film.getDuration()));
            }
            return o.toString();
        } catch (JSONException | IllegalStateException e) {
            return "{}";
        }
    }

    // ---- on screen ----

    boolean isOpen() { return screen != null; }

    boolean key(KeyEvent e) { return screen != null && screen.dispatchKeyEvent(e); }

    private int dp(float d) { return Math.round(d * a.getResources().getDisplayMetrics().density); }

    private TextView text(float size) {
        TextView t = new TextView(a);
        t.setTextColor(Color.WHITE);
        t.setTextSize(size);
        t.setShadowLayer(6, 0, 1, Color.BLACK);
        return t;
    }

    private void open() {
        host.pausePage(true);
        screen = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
            @Override public boolean dispatchKeyEvent(KeyEvent e) { return pressed(e) || super.dispatchKeyEvent(e); }
        };
        FrameLayout all = new FrameLayout(a);
        photo = new ImageView(a);
        photo.setScaleType(ImageView.ScaleType.MATRIX);
        photo.addOnLayoutChangeListener((v, l, t, r, b, l2, t2, r2, b2) -> place());
        film = new Film(a);
        all.addView(film, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        all.addView(photo, new FrameLayout.LayoutParams(-1, -1));
        note = text(18);
        note.setText("Getting it from your phone\u2026");
        all.addView(note, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(40), dp(20), dp(40), dp(28));
        line.setBackgroundColor(0x99000000);
        done = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        done.setMax(1000);
        done.setProgressTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        line.addView(done, new LinearLayout.LayoutParams(0, dp(8), 1));
        time = text(16);
        time.setPadding(dp(18), 0, 0, 0);
        line.addView(time);
        bar = line;
        all.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        film.setOnPreparedListener(m -> {
            player = m;
            m.setLooping(loop);
            film.wide = m.getVideoWidth();
            film.high = m.getVideoHeight();
            film.requestLayout();
            showBar();
        });
        film.setOnErrorListener((m, what, more) -> {
            player = null;
            host.say("This device can't play that kind of video");
            return true;
        });
        film.setOnCompletionListener(m -> { if (!loop && at + 1 < count) to(at + 1); else showBar(); });
        screen.setContentView(all);
        screen.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        host.hideBars(screen);
        screen.setOnDismissListener(d -> closed());
        screen.show();
        host.say("Left and Right: more \u00B7 OK: larger \u00B7 Menu: more choices");
    }

    private void forget() {
        List<Item> gone = new ArrayList<>(have.values());
        have.clear();
        if (!gone.isEmpty()) delete(gone);
        zoom = zoomNow = 1;
        x = y = xNow = yNow = .5f;
    }

    private void closed() {
        photo.removeCallbacks(tick);
        photo.removeCallbacks(hideBar);
        photo.removeCallbacks(waiting);
        film.stopPlayback();
        album = "";
        forget();
        screen = null;
        photo = null;
        film = null;
        player = null;
        bitmap = null;
        note = time = null;
        bar = done = null;
        moving = false;
        host.work(this::tidy);
        host.pausePage(false);
    }

    void close() { if (screen != null) screen.dismiss(); }

    private void to(int n) {
        if (n < 0 || n >= count || n == at) return;
        at = n;
        show();
    }

    private void show() {
        Item i = have.get(at);
        film.stopPlayback();
        player = null;
        film.wide = film.high = 0;
        bitmap = null;
        sharp = false;
        zoom = zoomNow = 1;
        x = y = xNow = yNow = .5f;
        photo.setImageDrawable(null);
        photo.removeCallbacks(tick);
        photo.removeCallbacks(waiting);
        note.setVisibility(View.GONE);
        bar.setVisibility(View.GONE);
        boolean video = i != null && i.video;
        // Not gone: it also tells how large the screen is.
        photo.setVisibility(video ? View.INVISIBLE : View.VISIBLE);
        film.setVisibility(video ? View.VISIBLE : View.GONE);
        if (i == null) photo.postDelayed(waiting, 500);
        else if (video) {
            film.setVideoPath(i.file.getPath());
            film.start();
        } else {
            View window = a.getWindow().getDecorView();
            read(i, Math.max(window.getWidth(), window.getHeight()));
        }
    }

    private void read(Item i, int most) {
        host.work(() -> {
            Bitmap b = null;
            try {
                b = ImageReader.read(i.file, most);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Log.w(TAG, "photo", e);
            }
            Bitmap got = b;
            a.runOnUiThread(() -> {
                if (screen == null || have.get(at) != i) return;
                if (got == null) {
                    if (bitmap == null) host.say("This device can't show that kind of picture");
                    return;
                }
                bitmap = got;
                photo.setImageBitmap(got);
                place();
            });
        });
    }

    /** Halves it as long as it stays sharp on a screen whose longer side is this many pixels. */
    static int fit(int w, int h, int most) {
        int by = 1;
        while (most > 0 && Math.max(w, h) / (by * 2) >= most) by *= 2;
        return by;
    }

    // ---- larger and smaller ----

    private float size(float times) {
        float w = photo.getWidth() / (float) bitmap.getWidth(), h = photo.getHeight() / (float) bitmap.getHeight();
        return (fill ? Math.max(w, h) : Math.min(w, h)) * times;
    }

    /** Keeps the edges of the picture at the edges of the screen. */
    private static float inside(float middle, float screen, float picture) {
        if (picture <= screen) return .5f;
        float half = screen / 2 / picture;
        return Math.max(half, Math.min(1 - half, middle));
    }

    private void place() {
        if (bitmap == null || photo.getWidth() == 0) return;
        float s = size(zoomNow), w = bitmap.getWidth() * s, h = bitmap.getHeight() * s, all = photo.getWidth(), tall = photo.getHeight();
        Matrix m = new Matrix();
        m.setScale(s, s);
        m.postTranslate(all / 2 - inside(xNow, all, w) * w, tall / 2 - inside(yNow, tall, h) * h);
        photo.setImageMatrix(m);
    }

    /** Goes there smoothly, however seldom the phone says where. */
    private void move() {
        if (bitmap == null) return;
        float s = size(zoom);
        x = inside(x, photo.getWidth(), bitmap.getWidth() * s);
        y = inside(y, photo.getHeight(), bitmap.getHeight() * s);
        Item i = have.get(at);
        if (zoom > 1.4f && !sharp && i != null) {
            sharp = true; // once, and only for one that is looked at closely
            if (!((ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE)).isLowRamDevice()) read(i, 2100);
        }
        if (moving) return;
        moving = true;
        photo.postOnAnimation(this::step);
    }

    private void step() {
        if (screen == null || bitmap == null) {
            moving = false;
            return;
        }
        zoomNow += (zoom - zoomNow) * .35f;
        xNow += (x - xNow) * .35f;
        yNow += (y - yNow) * .35f;
        moving = Math.abs(zoom - zoomNow) > .002f || Math.abs(x - xNow) > .0005f || Math.abs(y - yNow) > .0005f;
        if (moving) photo.postOnAnimation(this::step);
        else {
            zoomNow = zoom;
            xNow = x;
            yNow = y;
        }
        place();
    }

    private void setFill(boolean on) {
        fill = on;
        film.requestLayout();
        place();
        move();
    }

    private void setLoop(boolean on) {
        loop = on;
        if (player != null) player.setLooping(on);
    }

    /** The whole picture, then the whole screen, then closer and closer, then the whole picture again. */
    private void larger() {
        if (bitmap == null) return;
        float w = photo.getWidth() / (float) bitmap.getWidth(), h = photo.getHeight() / (float) bitmap.getHeight();
        boolean same = Math.abs(w / h - 1) < .02f;
        if (zoom >= 3.9f) {
            zoom = 1;
            setFill(false);
        } else if (zoom > 1.9f) zoom = 4;
        else if (fill || same) zoom = 2;
        else {
            zoom = 1;
            setFill(true);
        }
        move();
    }

    // ---- the line under a video ----

    private void showBar() {
        if (bar == null) return;
        bar.setVisibility(View.VISIBLE);
        photo.removeCallbacks(hideBar);
        photo.removeCallbacks(tick);
        tick();
        if (film.isPlaying() || player == null) photo.postDelayed(hideBar, BAR_MS);
    }

    private void tick() {
        if (bar == null || bar.getVisibility() != View.VISIBLE) return;
        int len = film.getDuration(), pos = film.getCurrentPosition();
        done.setProgress(len > 0 ? (int) (1000L * pos / len) : 0);
        time.setText((film.isPlaying() ? "" : "\u275A\u275A  ") + clock(pos) + " / " + clock(Math.max(0, len)) + (loop ? "  \u21BB" : ""));
        photo.postDelayed(tick, 250);
    }

    static String clock(int ms) {
        int s = ms / 1000;
        return s < 3600 ? String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60) : String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }

    // ---- the remote ----

    private boolean pressed(KeyEvent e) {
        if (film == null) return false;
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        Item i = have.get(at);
        boolean video = i != null && i.video;
        int key = e.getKeyCode();
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT:
                int way = key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1;
                if (!down) return true;
                if (video && count == 1) skip(way);
                else if (zoom > 1.01f && bitmap != null) pan(way, 0);
                else to(at + way);
                return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND: case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                if (down && video) skip(key == KeyEvent.KEYCODE_MEDIA_REWIND ? -1 : 1);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN:
                int side = key == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
                if (down && video) skip(-side);
                else if (down && bitmap != null) pan(0, side);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: case KeyEvent.KEYCODE_MEDIA_PLAY: case KeyEvent.KEYCODE_MEDIA_PAUSE:
                if (!down || e.getRepeatCount() > 0) return true;
                if (!video) larger();
                else {
                    if (film.isPlaying()) film.pause();
                    else film.start();
                    showBar();
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (!down && !e.isCanceled()) menu(i);
                return true;
            case KeyEvent.KEYCODE_BACK: case KeyEvent.KEYCODE_ESCAPE:
                if (down) return true;
                if (zoom > 1.01f) {
                    zoom = 1;
                    move();
                } else close();
                return true;
            default: return false;
        }
    }

    private void skip(int way) {
        film.seekTo(Math.max(0, Math.min(Math.max(0, film.getDuration() - 500), film.getCurrentPosition() + way * STEP_MS)));
        showBar();
    }

    private void pan(int dx, int dy) {
        float s = size(zoom);
        x += dx * .3f * photo.getWidth() / (bitmap.getWidth() * s);
        y += dy * .3f * photo.getHeight() / (bitmap.getHeight() * s);
        move();
    }

    private void menu(Item i) {
        if (i == null) return;
        String full = "Fill the screen: " + (fill ? "On" : "Off"), keep = "Save it on this TV", close = "Close";
        Runnable flip = () -> { if (screen != null) setFill(!fill); };
        if (i.video) {
            host.menu(new String[] {full, "Repeat the video: " + (loop ? "On" : "Off"), "From the beginning", keep, close}, new Runnable[] {flip,
                    () -> { if (screen != null) setLoop(!loop); },
                    () -> {
                        if (screen == null) return;
                        film.seekTo(0);
                        film.start();
                        showBar();
                    }, this::keep, this::close});
        } else host.menu(new String[] {full, keep, close}, new Runnable[] {flip, this::keep, this::close});
    }

    private void keep() {
        Item i = screen == null ? null : have.get(at);
        if (i != null) host.keep(i.file, i.name);
    }

    /** No larger than it has to be, and the right way up. */
    private static final class ImageReader {
        static Bitmap read(File f, int most) throws IOException {
            if (android.os.Build.VERSION.SDK_INT < 28) {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeFile(f.getPath(), o);
                o.inSampleSize = fit(o.outWidth, o.outHeight, most);
                o.inJustDecodeBounds = false;
                Bitmap b = android.graphics.BitmapFactory.decodeFile(f.getPath(), o);
                int way = new android.media.ExifInterface(f.getPath()).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
                int turn = way == 6 ? 90 : way == 3 ? 180 : way == 8 ? 270 : 0;
                if (b == null || turn == 0) return b;
                Matrix m = new Matrix();
                m.postRotate(turn);
                return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            }
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f), (d, info, s) ->
                    d.setTargetSampleSize(fit(info.getSize().getWidth(), info.getSize().getHeight(), most)));
        }
    }
}
