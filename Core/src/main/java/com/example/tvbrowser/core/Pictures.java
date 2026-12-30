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

    private static Bitmap shrink(byte[] data) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        int side = Math.max(o.outWidth, o.outHeight);
        if (side <= 0) throw new IOException("not a picture");
        o.inJustDecodeBounds = false;
        o.inSampleSize = Integer.highestOneBit(Math.max(1, side / MAX_SIDE));
        Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (b == null) throw new IOException("not a picture");
        side = Math.max(b.getWidth(), b.getHeight());
        return side <= MAX_SIDE ? b : Bitmap.createScaledBitmap(b, Math.max(1, b.getWidth() * MAX_SIDE / side),
                Math.max(1, b.getHeight() * MAX_SIDE / side), true);
    }

    private void write(Bitmap b, String name) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file(name))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
