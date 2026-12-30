package com.example.tvbrowser.core;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** One small background pool for the whole app, plus a simple text download. */
public final class Http {
    public static final ThreadPoolExecutor IO;

    static {
        IO = new ThreadPoolExecutor(3, 3, 20, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r ->
                new Thread(() -> {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                    r.run();
                }, "monkey-io"));
        IO.allowCoreThreadTimeOut(true);
    }

    private Http() {}

    public static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        return c;
    }

    public static String text(String url) throws IOException {
        HttpURLConnection c = open(url);
        try {
            if (c.getResponseCode() != 200) throw new IOException("Server answered " + c.getResponseCode());
            return new String(bytes(c.getInputStream()), "UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /** Slim has all its scripts and pages in one small file, called "a". Read once, because each page needs several. */
    private static String all;

    /** A script or page that came with the app. */
    public static String asset(Context c, String name) {
        try {
            try {
                if (all == null) all = new String(bytes(c.getAssets().open("a")), "UTF-8");
                String mark = "\4" + name + "\4";
                int from = all.indexOf(mark) + mark.length();
                return all.substring(from, all.indexOf('\4', from));
            } catch (FileNotFoundException each) {
                return new String(bytes(c.getAssets().open(name)), "UTF-8");
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public static byte[] bytes(InputStream in) throws IOException { return bytes(in, Integer.MAX_VALUE); }

    public static byte[] bytes(InputStream in, int most) throws IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = s.read(buf)) > 0; ) {
                if (out.size() + n > most) throw new IOException("Too big");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}
