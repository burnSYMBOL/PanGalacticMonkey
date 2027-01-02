package com.example.tvbrowser.core;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * A very small web server for phones on the same Wi-Fi: type on the phone, or send a link to the TV.
 *
 * <p>It only runs while the browser is on screen and the person has turned it on. Every address
 * starts with a secret code that is shown on the TV, and nothing about the open page is ever sent back.
 */
final class Phone {
    static final int PORT = 8765;
    private static final int MOST_TEXT = 8000, MOST_BOOKMARKS = 8_000_000, MOST_HEAD = 16000;
    private static final String LETTERS = "abcdefghjkmnpqrstuvwxyz23456789"; // none that look alike

    /** What a phone can do. Called on the main thread; the answer is shown on the phone. */
    interface Screen {
        void open(String text, Tab.Reply answer);
        void type(String text, Tab.Reply answer);
        void enter(Tab.Reply answer);
        void bookmarks(java.util.List<Store.Link> found, Tab.Reply answer);
    }

    private final String page;
    /** Can change while the server runs. Phones with the old one are turned away from then on. */
    volatile String code;
    private final Screen screen;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Thread listener;
    private ServerSocket server;
    private ThreadPoolExecutor workers;

    /** Null where the phone can only type. */
    private final Extras pad;

    Phone(String page, String code, Screen screen, Extras pad) {
        this.pad = pad;
        this.page = page;
        this.code = code;
        this.screen = screen;
    }

    static String newCode() {
        SecureRandom r = new SecureRandom();
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 8; i++) s.append(LETTERS.charAt(r.nextInt(LETTERS.length())));
        return s.toString();
    }

    /** "http://192.168.1.20:8765", or null without a home network. */
    static String address() {
        String found = null;
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback() || n.isPointToPoint()) continue; // the last one is a VPN
                for (InetAddress a : Collections.list(n.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    if (found == null || n.getName().startsWith("wlan")) found = a.getHostAddress();
                }
            }
        } catch (IOException | NullPointerException e) {
            Log.w("Monkey", "network", e);
        }
        return found == null ? null : "http://" + found + ":" + PORT;
    }

    static Bitmap picture(String text, int size) {
        boolean[][] code = Qr.encode(text);
        int border = 2, all = code.length + 2 * border, dot = Math.max(1, size / all), left = Math.max(0, (size - code.length * dot) / 2);
        int side = Math.max(size, all);
        int[] dots = new int[side * side];
        for (int i = 0; i < dots.length; i++) {
            int r = (i / side - left) / dot, c = (i % side - left) / dot;
            boolean in = i / side >= left && i % side >= left && r < code.length && c < code.length;
            dots[i] = in && code[r][c] ? 0xFF000000 : 0xFFFFFFFF;
        }
        return Bitmap.createBitmap(dots, side, side, Bitmap.Config.RGB_565);
    }

    boolean start() {
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(PORT), 8);
        } catch (IOException e) {
            Log.w("Monkey", "phone link", e);
            stop();
            return false;
        }
        workers = new ThreadPoolExecutor(4, 4, 10, TimeUnit.SECONDS, new ArrayBlockingQueue<>(8),
                new ThreadPoolExecutor.DiscardPolicy());
        ServerSocket mine = server;
        ThreadPoolExecutor pool = workers;
        listener = new Thread(() -> {
            while (!mine.isClosed()) {
                try {
                    Socket s = mine.accept();
                    if (pool.getQueue().remainingCapacity() == 0) s.close();
                    else pool.execute(() -> serve(s));
                } catch (IOException e) {
                    if (!mine.isClosed()) Log.w("Monkey", "phone link", e);
                }
            }
        }, "monkey-phone");
        listener.start();
        return true;
    }

    void stop() {
        try {
            if (server != null) server.close();
            // The port is only free again once the listener is done, and the next window may want it right away.
            if (listener != null) listener.join(300);
        } catch (IOException | InterruptedException ignored) { }
        listener = null;
        if (workers != null) workers.shutdownNow();
        server = null;
        workers = null;
    }

    private void serve(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(5000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            String[] head = head(in).split("\r?\n");
            String[] first = head[0].split(" ");
            if (first.length < 2) return;
            int length = 0;
            for (String line : head) {
                if (line.regionMatches(true, 0, "Content-Length:", 0, 15)) length = Integer.parseInt(line.substring(15).trim());
            }
            if (pad != null && first[0].equals("POST") && first[1].startsWith("/" + code + "/file?")) {
                s.setSoTimeout(20000);
                String q = first[1].substring(first[1].indexOf('?') + 1); // v or p for what it is, then its name
                answer(s, 200, "text/plain", q.length() < 2 ? "That has no name"
                        : pad.show.receive(URLDecoder.decode(q.substring(1), "UTF-8"), q.charAt(0) == 'v', in, length));
                return;
            }
            // Only someone who knows the code may send much.
            if (length < 0 || length > (first[1].equals("/" + code + "/bookmarks") ? MOST_BOOKMARKS : MOST_TEXT * 4)) {
                answer(s, 413, "text/plain", "That's too long");
                return;
            }
            byte[] body = new byte[length];
            for (int at = 0, n; at < length; at += n) if ((n = in.read(body, at, length - at)) < 0) return;
            respond(s, first[0], first[1], body);
        } catch (IOException | RuntimeException e) {
            Log.i("Monkey", "phone link: " + e);
        }
    }

    private static String head(InputStream in) throws IOException {
        StringBuilder s = new StringBuilder();
        for (int c; (c = in.read()) >= 0; ) {
            s.append((char) c);
            if (c == '\n' && (s.indexOf("\r\n\r\n", s.length() - 4) >= 0 || s.indexOf("\n\n", s.length() - 2) >= 0)) break;
            if (s.length() > MOST_HEAD) throw new IOException("too much");
        }
        return s.toString();
    }

    private void respond(Socket s, String method, String target, byte[] sent) throws IOException {
        int q = target.indexOf('?');
        String path = q < 0 ? target : target.substring(0, q), query = q < 0 ? "" : target.substring(q + 1);
        String[] parts = path.split("/"); // "", code, action
        boolean post = method.equals("POST"), get = method.equals("GET");
        if (get && parts.length < 2) {
            answer(s, 200, "text/html", page); // asks for the code
            return;
        }
        if (parts.length < 2 || !parts[1].equals(code)) {
            if (parts.length > 1 && parts[1].length() == code.length()) {
                try {
                    Thread.sleep(1000); // makes guessing hopeless
                } catch (InterruptedException e) {
                    return;
                }
            }
            answer(s, 404, "text/html", page);
            return;
        }
        String action = parts.length > 2 ? parts[2] : "", body = new String(sent, "UTF-8");
        if (get && action.isEmpty()) answer(s, 200, "text/html", page);
        else if (get && action.equals("send") && query.startsWith("u=")) {
            // From the bookmark, so the person sees this page.
            String said = ask(a -> screen.open(URLDecoder.decode(query.substring(2), "UTF-8"), a));
            answer(s, 200, "text/html", page.replace("<!--said-->", said.replace("&", "&amp;").replace("<", "&lt;")));
        } else if (post && action.equals("open")) answer(s, 200, "text/plain", ask(a -> screen.open(body, a)));
        else if (post && action.equals("type")) answer(s, 200, "text/plain", ask(a -> screen.type(body, a)));
        else if (post && action.equals("enter")) answer(s, 200, "text/plain", ask(screen::enter));
        else if (post && action.equals("bookmarks")) {
            java.util.List<Store.Link> found = BookmarkFile.read(BookmarkFile.text(sent));
            answer(s, 200, "text/plain", ask(a -> screen.bookmarks(found, a)));
        } else if (pad != null && post && action.equals("pad")) answer(s, 200, "text/plain", ask(a -> pad.pad(body, a)));
        else if (pad != null && action.equals("panel")) answer(s, 200, "application/json", ask(a -> pad.panel(body, a)));
        else if (pad != null && post && action.equals("show")) answer(s, 200, "application/json", ask(a -> a.on(pad.show.command(body))));
        else answer(s, 404, "text/plain", "Not found");
    }

    private interface Job { void run(Tab.Reply answer) throws IOException; }

    private String ask(Job job) {
        String[] said = {"The TV didn't answer"};
        CountDownLatch done = new CountDownLatch(1);
        ui.post(() -> {
            try {
                job.run(text -> {
                    said[0] = text;
                    done.countDown();
                });
            } catch (IOException | RuntimeException e) {
                Log.w("Monkey", "phone link", e);
                done.countDown();
            }
        });
        try {
            done.await(4, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return said[0];
    }

    private static void answer(Socket s, int status, String type, String text) throws IOException {
        byte[] body = text.getBytes("UTF-8");
        OutputStream out = s.getOutputStream();
        out.write(("HTTP/1.1 " + status + (status == 200 ? " OK" : " No") + "\r\nContent-Type: " + type
                + "; charset=utf-8\r\nContent-Length: " + body.length + "\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer"
                + "\r\nX-Frame-Options: DENY\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        out.write(body);
        out.flush();
    }
}
