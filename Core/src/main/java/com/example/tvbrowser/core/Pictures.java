package com.example.tvbrowser.core;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Pictures on the start page: the ones people choose, and the sites' own icons. */
final class Pictures {
    interface Got { void picture(Bitmap b); }

    private static final int MAX_SIDE = 480, MAX_BYTES = 12_000_000, MEMORY = 24 << 20;

    private final File dir;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> memory = new LruCache<String, Bitmap>(MEMORY) {
        @Override protected int sizeOf(String name, Bitmap b) { return b.getByteCount(); }
    };
    private final Set<String> asked = new HashSet<>(); // sites already asked for an icon since the app started

    Pictures(Context c) {
        dir = new File(c.getFilesDir(), "tiles");
        dir.mkdirs();
    }

    /** They are read from disk again when the start page is next built. */
    void forget() { memory.evictAll(); }

    File file(String name) { return new File(dir, name); }

    /** Answers at once when the picture is in memory, otherwise a little later, or never. */
    void load(Store.Link l, Got got) {
        String name = l.image != null ? l.image : iconName(l.url);
        Bitmap b = memory.get(name);
        if (b != null) {
            got.picture(b);
            return;
        }
        Http.IO.execute(() -> {
            Bitmap read = BitmapFactory.decodeFile(file(name).getPath());
            if (read == null && l.image == null) read = fetchIcon(l.url, name);
            if (read == null) return;
            Bitmap done = read;
            ui.post(() -> {
                memory.put(name, done);
                got.picture(done);
            });
        });
    }

    // ---- icons in lists ----

    private final Set<String> without = new HashSet<>();

    /** Only what is already on this device: looking at a list tells no website anything. */
    void icon(String url, Got got) {
        String name = iconName(url);
        Bitmap b = memory.get(name);
        if (b != null) {
            got.picture(b);
            return;
        }
        if (without.contains(name)) return;
        Http.IO.execute(() -> {
            Bitmap read = BitmapFactory.decodeFile(file(name).getPath());
            ui.post(() -> {
                if (read == null) without.add(name);
                else {
                    memory.put(name, read);
                    got.picture(read);
                }
            });
        });
    }

    Bitmap stored(String url) { return BitmapFactory.decodeFile(file(iconName(url)).getPath()); }

    /** Gets a site's icon while the site is open anyway, so that lists can show it later. */
    void keepIcon(String url) {
        String name = iconName(url);
        if (memory.get(name) != null) return;
        load(new Store.Link("", url), b -> without.remove(name));
    }

    /** The icons tell which sites were visited, so they go with the history. Those of bookmarks stay. */
    void forgetIcons(java.util.List<Store.Link> bookmarks) {
        Set<String> keep = new HashSet<>();
        for (Store.Link l : bookmarks) keep.add(iconName(l.url));
        String[] all = dir.list((d, n) -> n.startsWith("icon-") && !keep.contains(n));
        if (all != null) for (String n : all) delete(n);
        forget();
        synchronized (asked) { asked.clear(); }
    }

    /** A dot with the first letter of the site's name. */
    android.graphics.drawable.Drawable letter(Context c, String url) {
        String site = Store.siteOf(url);
        int size = Ui.dp(c, 24);
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas on = new android.graphics.Canvas(b);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setColor(StartPage.colour(site));
        on.drawCircle(size / 2f, size / 2f, size / 2f, p);
        p.setColor(Ui.WHITE);
        p.setTextAlign(android.graphics.Paint.Align.CENTER);
        p.setTextSize(size * 0.58f);
        on.drawText(site.isEmpty() ? "?" : site.substring(0, 1).toUpperCase(java.util.Locale.ROOT), size / 2f, size * 0.7f, p);
        return new android.graphics.drawable.BitmapDrawable(c.getResources(), b);
    }

    // ---- behind the start page ----

    private static final int WIDEST = 1920;

    File background() { return file("background.jpg"); }

    /** @param data null to take it from the address */
    void setBackground(byte[] data, String address, Tab.Reply done) {
        Http.IO.execute(() -> {
            String ok = null;
            try {
                Bitmap b = shrink(data != null ? data : download(address), WIDEST);
                try (FileOutputStream out = new FileOutputStream(background())) {
                    b.compress(Bitmap.CompressFormat.JPEG, 88, out);
                }
                ok = "ok";
            } catch (IOException e) {
                android.util.Log.w("Monkey", "background", e);
            }
            String said = ok;
            ui.post(() -> done.on(said));
        });
    }

    void readBackground(Got got) {
        Http.IO.execute(() -> {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565; // half the memory
            Bitmap b = BitmapFactory.decodeFile(background().getPath(), o);
            if (b != null) ui.post(() -> got.picture(b));
        });
    }

    private static String iconName(String url) {
        return "icon-" + Integer.toHexString(Urls.origin(url).hashCode()) + ".png";
    }

    private Bitmap fetchIcon(String url, String name) {
        String site = Urls.origin(url);
        synchronized (asked) {
            if (site.isEmpty() || !asked.add(site)) return null;
        }
        for (String path : new String[]{"/apple-touch-icon.png", "/favicon.ico"}) {
            try {
                Bitmap b = shrink(download(site + path));
                if (b != null && blank(b)) continue; // some sites serve an empty picture
                write(b, name);
                return b;
            } catch (IOException ignored) { }
        }
        return null;
    }

    /** Saves a picture and answers with its name, or null when it isn't one. */
    void add(String address, Tab.Reply done) {
        Http.IO.execute(() -> {
            String name;
            try {
                name = save(download(address));
            } catch (IOException e) {
                name = null;
            }
            String result = name;
            ui.post(() -> done.on(result));
        });
    }

    String save(byte[] data) throws IOException {
        String name = UUID.randomUUID() + ".png";
        write(shrink(data), name);
        return name;
    }

    void delete(String name) {
        if (name != null) file(name).delete();
    }

    private static byte[] download(String address) throws IOException {
        if (address.startsWith("data:")) {
            int comma = address.indexOf(',');
            if (comma < 0 || !address.substring(0, comma).contains("base64")) throw new IOException("not base64");
            try {
                return android.util.Base64.decode(address.substring(comma + 1), android.util.Base64.DEFAULT);
            } catch (IllegalArgumentException e) {
                throw new IOException(e);
            }
        }
        HttpURLConnection c = Http.open(address);
        try {
            if (c.getResponseCode() != 200) throw new IOException("Server answered " + c.getResponseCode());
            return limited(c.getInputStream());
        } finally {
            c.disconnect();
        }
    }

    static byte[] limited(InputStream in) throws IOException {
        return Http.bytes(in, MAX_BYTES);
    }

    byte[] read(String name) throws IOException {
        return Http.bytes(new FileInputStream(file(name)));
    }

    private static boolean blank(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        for (int c : px) if (c >>> 24 > 16) return false;
        return true;
    }

    private static Bitmap shrink(byte[] data) throws IOException { return shrink(data, MAX_SIDE); }

    private static Bitmap shrink(byte[] data, int most) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        int side = Math.max(o.outWidth, o.outHeight);
        if (side <= 0) throw new IOException("not a picture");
        o.inJustDecodeBounds = false;
        o.inSampleSize = Integer.highestOneBit(Math.max(1, side / most));
        Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (b == null) throw new IOException("not a picture");
        side = Math.max(b.getWidth(), b.getHeight());
        return side <= most ? b : Bitmap.createScaledBitmap(b, Math.max(1, b.getWidth() * most / side),
                Math.max(1, b.getHeight() * most / side), true);
    }

    private void write(Bitmap b, String name) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file(name))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
