package com.example.tvbrowser.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Keeps bookmarks the same on a person's own devices and shows the tabs of the others, straight over the home network.
 *
 * <p>There is no account and no server. Everything that is sent is encrypted with a key made from a code which only
 * ever appears on the devices' own screens, so a device that doesn't know it can neither read nor change anything.
 */
final class Sync {
    static final int PORT = 8766;
    private static final int MAGIC = 0x4D4B5931, MOST = 4_000_000, MOST_TABS = 100;
    private static final long FORGET_MS = 180L * 24 * 3600 * 1000;

    /** What this device holds now, and what to do with what another one sent. Called away from the main thread. */
    interface Browser {
        JSONObject ours() throws JSONException;
        void theirs(JSONObject message) throws JSONException;
    }

    private Sync() {}

    // ---- bookmarks ----

    /**
     * Brings the notes up to date with the bookmarks: "m" holds each with the time of its last change, "x" the removed
     * ones with the time they went. Comparing is enough, so nothing that edits bookmarks has to know about this.
     */
    static JSONObject stamp(JSONObject state, List<Store.Link> bookmarks, long now) throws JSONException {
        JSONObject m = part(state, "m"), x = part(state, "x"), seen = new JSONObject();
        for (Store.Link l : bookmarks) {
            if (!l.url.startsWith("http") || seen.has(l.url)) continue;
            seen.put(l.url, true);
            JSONObject old = m.optJSONObject(l.url);
            String folder = l.folder == null ? "" : l.folder;
            if (old == null || !old.optString("t").equals(l.title) || !old.optString("f").equals(folder)) {
                m.put(l.url, new JSONObject().put("t", l.title).put("f", folder).put("at", now));
            }
            x.remove(l.url);
        }
        for (String url : keys(m)) {
            if (seen.has(url)) continue;
            m.remove(url);
            x.put(url, now);
        }
        for (String url : keys(x)) if (now - x.optLong(url) > FORGET_MS) x.remove(url);
        return state;
    }

    /** The later change counts. */
    static void merge(JSONObject mine, JSONObject theirs) throws JSONException {
        JSONObject m = part(mine, "m"), x = part(mine, "x"), tm = part(theirs, "m"), tx = part(theirs, "x");
        for (String url : keys(tm)) {
            JSONObject t = tm.optJSONObject(url), o = m.optJSONObject(url);
            if (t == null || !url.startsWith("http")) continue;
            long at = t.optLong("at");
            if (o != null ? at > o.optLong("at") : at > x.optLong(url, -1)) {
                m.put(url, t);
                x.remove(url);
            }
        }
        for (String url : keys(tx)) {
            long at = tx.optLong(url);
            JSONObject o = m.optJSONObject(url);
            if (o != null ? at > o.optLong("at") : at > x.optLong(url, -1)) {
                m.remove(url);
                x.put(url, at);
            }
        }
    }

    /** Makes the bookmarks what the notes say. Order and tile pictures stay. True if anything changed. */
    static boolean apply(JSONObject state, List<Store.Link> bookmarks, List<String> folders) throws JSONException {
        JSONObject m = part(state, "m"), x = part(state, "x"), have = new JSONObject();
        boolean changed = false;
        for (Iterator<Store.Link> i = bookmarks.iterator(); i.hasNext(); ) {
            Store.Link l = i.next();
            JSONObject now = m.optJSONObject(l.url);
            if (now == null) {
                if (!x.has(l.url)) continue;
                i.remove();
                changed = true;
                continue;
            }
            if (have.has(l.url)) continue;
            have.put(l.url, true);
            String title = now.optString("t", l.title), folder = now.optString("f");
            if (!title.equals(l.title) || !folder.equals(l.folder == null ? "" : l.folder)) {
                l.title = title;
                l.folder = folder.isEmpty() ? null : folder;
                changed = true;
            }
        }
        for (String url : keys(m)) {
            if (have.has(url)) continue;
            Store.Link l = new Store.Link(m.getJSONObject(url).optString("t"), url);
            String folder = m.getJSONObject(url).optString("f");
            if (!folder.isEmpty()) l.folder = folder;
            bookmarks.add(l);
            changed = true;
        }
        for (Store.Link l : bookmarks) if (l.folder != null && !folders.contains(l.folder)) folders.add(l.folder);
        return changed;
    }

    /** Tabs by device. The newest list of each counts, whoever passed it on. */
    static void mergeTabs(JSONObject mine, JSONObject theirs, String self) throws JSONException {
        for (String id : keys(theirs)) {
            JSONObject t = theirs.optJSONObject(id), o = mine.optJSONObject(id);
            if (id.equals(self) || t == null || o != null && o.optLong("at") >= t.optLong("at")) continue;
            JSONArray in = t.optJSONArray("tabs"), out = new JSONArray();
            for (int i = 0; in != null && i < in.length() && out.length() < MOST_TABS; i++) {
                JSONObject tab = in.optJSONObject(i);
                if (tab != null && tab.optString("url").startsWith("http")) out.put(tab);
            }
            mine.put(id, new JSONObject().put("name", t.optString("name")).put("at", t.optLong("at")).put("tabs", out)
                    .putOpt("addons", t.optJSONArray("addons")));
        }
    }

    // ---- settings ----

    /** The same text for the same value, also after it went over the line, where 12.0 becomes 12. */
    static String plain(Object value) throws JSONException {
        return new JSONObject(new JSONObject().put("v", value).toString()).toString();
    }

    static Object value(String plain) throws JSONException { return new JSONObject(plain).opt("v"); }

    /**
     * Notes what changed since the last time. {@code first} is the time for settings that weren't noted before: now if
     * this device's settings are to count, or 0 if those of the others are.
     */
    static void stampValues(JSONObject state, JSONObject values, long now, long first) throws JSONException {
        for (String k : keys(values)) {
            JSONObject old = state.optJSONObject(k);
            String v = plain(values.get(k));
            if (old == null) state.put(k, new JSONObject().put("v", v).put("at", first));
            else if (!v.equals(old.optString("v"))) old.put("v", v).put("at", now);
        }
    }

    /** The later change counts. Those of other kinds of devices are kept too, and passed on. */
    static void mergeValues(JSONObject mine, JSONObject theirs) throws JSONException {
        for (String k : keys(theirs)) {
            JSONObject t = theirs.optJSONObject(k), o = mine.optJSONObject(k);
            if (t == null || k.length() > 60 || o != null && o.optLong("at") >= t.optLong("at")) continue;
            mine.put(k, new JSONObject().put("v", t.getString("v")).put("at", t.optLong("at")));
        }
    }

    /** What is different from the values this device has. */
    static JSONObject news(JSONObject state, JSONObject values) throws JSONException {
        JSONObject out = new JSONObject();
        for (String k : keys(values)) {
            JSONObject now = state.optJSONObject(k);
            if (now != null && !now.optString("v").equals(plain(values.get(k)))) out.put(k, value(now.getString("v")));
        }
        return out;
    }

    // ---- pages sent to one device ----

    static final long KEEP_SENT_MS = 3L * 24 * 3600 * 1000;

    /**
     * Takes what is for this device out of a message. {@code seen} are the ones it already has, because a page is sent
     * again until the other side has heard that it arrived.
     */
    static List<JSONObject> arrived(JSONObject message, String self, JSONArray seen) throws JSONException {
        List<JSONObject> out = new ArrayList<>();
        JSONArray sent = message.optJSONArray("sent");
        for (int i = 0; sent != null && i < sent.length() && out.size() < 10; i++) {
            JSONObject s = sent.optJSONObject(i);
            if (s == null || !s.optString("to").equals(self) || !s.optString("url").startsWith("http")) continue;
            boolean known = false;
            for (int n = 0; n < seen.length(); n++) known |= seen.optString(n).equals(s.optString("id"));
            if (known) continue;
            seen.put(s.optString("id"));
            out.add(s);
        }
        return out;
    }

    /** What still waits: not arrived, and not too old. */
    static JSONArray waiting(JSONArray sent, JSONObject message, long now) {
        JSONArray left = new JSONArray(), got = message.optJSONArray("got");
        for (int i = 0; i < sent.length(); i++) {
            JSONObject s = sent.optJSONObject(i);
            boolean gone = s == null || now - s.optLong("at") > KEEP_SENT_MS;
            for (int n = 0; !gone && got != null && n < got.length(); n++) gone = got.optString(n).equals(s.optString("id"));
            if (!gone) left.put(s);
        }
        return left;
    }

    private static JSONObject part(JSONObject o, String name) throws JSONException {
        if (o.optJSONObject(name) == null) o.put(name, new JSONObject());
        return o.getJSONObject(name);
    }

    private static List<String> keys(JSONObject o) {
        List<String> all = new ArrayList<>();
        for (Iterator<String> i = o.keys(); i.hasNext(); ) all.add(i.next());
        return all;
    }

    // ---- encryption ----

    /** Takes a moment on purpose, so that guessing codes is hopeless. */
    static byte[] key(String code) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(code.toCharArray(), "PanGalactic Monkey sync".getBytes(java.nio.charset.StandardCharsets.UTF_8), 60_000, 256);
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
    }

    /** @param bound what this message belongs to, so an answer can't be used for another question */
    static byte[] lock(byte[] key, byte[] bound, byte[] text) throws GeneralSecurityException {
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        c.updateAAD(bound);
        byte[] sealed = c.doFinal(text), out = new byte[12 + sealed.length];
        System.arraycopy(iv, 0, out, 0, 12);
        System.arraycopy(sealed, 0, out, 12, sealed.length);
        return out;
    }

    static byte[] open(byte[] key, byte[] bound, byte[] sealed) throws GeneralSecurityException {
        if (sealed.length < 28) throw new GeneralSecurityException("too short");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, sealed, 0, 12));
        c.updateAAD(bound);
        return c.doFinal(sealed, 12, sealed.length - 12);
    }

    // ---- the line ----

    private static final byte[] ASK = {'a', 's', 'k'};

    private static void send(Socket s, byte[] data) throws IOException {
        DataOutputStream out = new DataOutputStream(s.getOutputStream());
        out.writeInt(MAGIC);
        out.writeInt(data.length);
        out.write(data);
        out.flush();
    }

    private static byte[] receive(Socket s) throws IOException {
        DataInputStream in = new DataInputStream(s.getInputStream());
        if (in.readInt() != MAGIC) throw new IOException("something else");
        int length = in.readInt();
        if (length < 28 || length > MOST) throw new IOException("length " + length);
        // Grows with what really arrives, so a made-up length takes no memory.
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        while (out.size() < length) {
            int n = in.read(buf, 0, Math.min(buf.length, length - out.size()));
            if (n < 0) throw new IOException("cut off");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    /** Asks the device at this address. Both end up with the same. False when it isn't one of ours. */
    static boolean exchange(String host, int port, int patienceMs, byte[] key, Browser b) throws JSONException {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), patienceMs);
            s.setSoTimeout(8000);
            byte[] asked = lock(key, ASK, b.ours().toString().getBytes("UTF-8"));
            send(s, asked);
            b.theirs(new JSONObject(new String(open(key, java.util.Arrays.copyOf(asked, 12), receive(s)), "UTF-8")));
            return true;
        } catch (IOException | GeneralSecurityException e) {
            return false;
        }
    }

    /** Answers the other devices. Closed whenever the browser isn't on screen. */
    static final class Server {
        private final ServerSocket socket = new ServerSocket();

        Server(int port, byte[] key, Browser b) throws IOException {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(port), 4);
            Thread t = new Thread(() -> {
                while (!socket.isClosed()) {
                    try (Socket s = socket.accept()) {
                        s.setSoTimeout(5000);
                        byte[] asked = receive(s);
                        JSONObject message = new JSONObject(new String(open(key, ASK, asked), "UTF-8"));
                        b.theirs(message);
                        send(s, lock(key, java.util.Arrays.copyOf(asked, 12), b.ours().toString().getBytes("UTF-8")));
                    } catch (IOException | GeneralSecurityException | JSONException | RuntimeException e) {
                        // Another app, a wrong code, or the socket was closed.
                    }
                }
            }, "monkey-sync");
            t.setDaemon(true);
            t.start();
        }

        int port() { return socket.getLocalPort(); }

        void close() {
            try {
                socket.close();
            } catch (IOException ignored) { }
        }
    }
}
