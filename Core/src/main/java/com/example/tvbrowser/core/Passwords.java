package com.example.tvbrowser.core;

import android.annotation.TargetApi;
import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.KeyGenerator;

/**
 * Saved passwords. Each one is locked with a random key, and that key with a PIN: the main PIN, or a site's own.
 * The file as a whole is locked once more with a key that Android keeps in this device and never hands out, so a
 * copy of the file is of no use anywhere else. A forgotten PIN can't be recovered.
 */
final class Passwords {
    static final String MAIN = "main";
    private static final String KEY = "passwords", UTF8 = "UTF-8";

    static final class Entry {
        /** Where it belongs, such as https://example.com. {@link PasswordFile#fits} says which pages may have it. */
        String site, user;
        /** Whose PIN opens it. */
        String lock;
        private byte[] sealed;
        /** When it last changed, for the other devices. */
        private long at;
    }

    /** Set once passwords are shared between devices, which then all have the same key under their main PIN. */
    private String shared;
    /** Removed ones, with the time they went. */
    private JSONObject gone = new JSONObject();

    private final Context context;
    private final AtomicFile file;
    final List<Entry> entries = new ArrayList<>();
    /** Postal addresses, under the main PIN. {@code user} is what the person calls it. */
    final List<Entry> addresses = new ArrayList<>();
    private JSONObject locks = new JSONObject();
    /** Sites the person never wants to be asked about. */
    private final List<String> never = new ArrayList<>();
    boolean offer = true;
    /** The file is there but this device can't open it. It is left alone until the person deletes it. */
    boolean broken;
    private int wrong, boot;
    private long until;

    /** Older Android can't keep a key to itself. */
    static boolean possible() { return Build.VERSION.SDK_INT >= 23; }

    Passwords(Context c) {
        context = c;
        file = new AtomicFile(new File(c.getNoBackupFilesDir(), "passwords"));
        if (!possible() || !file.getBaseFile().exists()) return;
        try {
            read(new JSONObject(new String(Vault.open(deviceKey(), file.readFully()), UTF8)));
        } catch (GeneralSecurityException | IOException | JSONException e) {
            Log.w("Monkey", "passwords", e);
            broken = true;
        }
    }

    @TargetApi(23)
    private static Key deviceKey() throws GeneralSecurityException, IOException {
        KeyStore s = KeyStore.getInstance("AndroidKeyStore");
        s.load(null);
        Key k = s.getKey(KEY, null);
        if (k != null) return k;
        KeyGenerator g = KeyGenerator.getInstance("AES", "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return g.generateKey();
    }

    private static String text(byte[] b) { return Base64.encodeToString(b, Base64.NO_WRAP); }
    private static byte[] bytes(String s) { return Base64.decode(s, Base64.NO_WRAP); }

    private void read(JSONObject o) throws JSONException {
        locks = o.getJSONObject("locks");
        JSONArray a = o.getJSONArray("entries"), n = o.getJSONArray("never");
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.getJSONObject(i);
            Entry e = new Entry();
            e.site = x.getString("site");
            e.user = x.getString("user");
            e.lock = x.getString("lock");
            e.sealed = bytes(x.getString("password"));
            e.at = x.optLong("at", 1);
            entries.add(e);
        }
        JSONArray more = o.optJSONArray("addresses");
        for (int i = 0; more != null && i < more.length(); i++) {
            Entry e = new Entry();
            e.user = more.getJSONObject(i).getString("name");
            e.sealed = bytes(more.getJSONObject(i).getString("address"));
            addresses.add(e);
        }
        for (int i = 0; i < n.length(); i++) never.add(n.getString(i));
        offer = o.optBoolean("offer", true);
        shared = o.has("shared") ? o.getString("shared") : null;
        if (o.optJSONObject("gone") != null) gone = o.getJSONObject("gone");
        wrong = o.optInt("wrong");
        boot = o.optInt("boot");
        until = o.optLong("until");
    }

    synchronized void save() throws GeneralSecurityException, IOException {
        if (broken) throw new IOException("the file can't be opened");
        FileOutputStream out = null;
        try {
            JSONArray a = new JSONArray();
            for (Entry e : entries) a.put(new JSONObject().put("site", e.site).put("user", e.user).put("lock", e.lock)
                    .put("password", text(e.sealed)).put("at", e.at));
            JSONArray more = new JSONArray();
            for (Entry e : addresses) more.put(new JSONObject().put("name", e.user).put("address", text(e.sealed)));
            byte[] all = Vault.seal(deviceKey(), new JSONObject().put("locks", locks).put("entries", a).put("addresses", more)
                    .put("never", new JSONArray(never)).put("offer", offer).putOpt("shared", shared).put("gone", gone).put("wrong", wrong).put("boot", boot)
                    .put("until", until).toString().getBytes(UTF8));
            out = file.startWrite();
            out.write(all);
            file.finishWrite(out);
        } catch (JSONException e) {
            throw new IOException(e);
        } catch (IOException e) {
            if (out != null) file.failWrite(out);
            throw e;
        }
    }

    // ---- PINs. These take a moment, so never on the main thread. ----

    boolean hasPin() { return locks.has(MAIN); }

    private int boots() { return Settings.Global.getInt(context.getContentResolver(), "boot_count", 0); }

    /** Seconds until the next try. Changing the clock or restarting the device doesn't shorten it. */
    synchronized int pauseLeft() {
        int pause = Vault.pause(wrong);
        if (pause == 0) return 0;
        if (boots() != boot) {
            boot = boots();
            until = SystemClock.elapsedRealtime() + pause * 1000L;
        }
        return (int) Math.max(0, (until - SystemClock.elapsedRealtime() + 999) / 1000);
    }

    /** The key behind this PIN, or null if the PIN is wrong. */
    synchronized Key unlock(String lock, String pin) throws GeneralSecurityException, IOException, JSONException {
        return unlock(locks.getJSONObject(lock), pin);
    }

    private Key unlock(JSONObject l, String pin) throws GeneralSecurityException, IOException, JSONException {
        if (pauseLeft() > 0) return null;
        // Counted before the answer is known, so that closing the app in between gains nothing.
        wrong++;
        boot = boots();
        until = SystemClock.elapsedRealtime() + Vault.pause(wrong) * 1000L;
        save();
        try {
            Key k = Vault.key(Vault.open(Vault.fromPin(pin, bytes(l.getString("salt"))), bytes(l.getString("key"))));
            wrong = 0;
            save();
            return k;
        } catch (GeneralSecurityException e) {
            return null;
        }
    }

    /** Sets a PIN: a new one, or in place of the old one when its key is given. */
    synchronized Key setPin(String lock, String pin, Key key) throws GeneralSecurityException, IOException, JSONException {
        if (key == null) key = Vault.key(Vault.random(32));
        byte[] salt = Vault.random(16);
        locks.put(lock, new JSONObject().put("salt", text(salt))
                .put("key", text(Vault.seal(Vault.fromPin(pin, salt), key.getEncoded()))));
        save();
        return key;
    }

    // ---- passwords ----

    List<Entry> at(String site) {
        List<Entry> out = new ArrayList<>();
        for (int fit = PasswordFile.SAME; fit <= PasswordFile.BELOW; fit++) {
            for (Entry e : entries) if (PasswordFile.fits(e.site, site) == fit) out.add(e);
        }
        return out;
    }

    Entry find(String site, String user) {
        for (Entry e : at(site)) if (e.user.equals(user) && PasswordFile.fits(e.site, site) == PasswordFile.SAME) return e;
        return null;
    }

    String password(Entry e, Key key) throws GeneralSecurityException, IOException {
        return new String(Vault.open(key, e.sealed), UTF8);
    }

    /** Replaces the password of a user that is already there. */
    void put(String site, String user, String password, String lock, Key key) throws GeneralSecurityException, IOException {
        set(site, user, password, lock, key);
        dropUnusedLocks();
        save();
    }

    /** Adds those that aren't there yet, and tells how many that were. */
    int addAll(List<PasswordFile.Login> all, Key key) throws GeneralSecurityException, IOException {
        int before = entries.size();
        for (PasswordFile.Login l : all) if (find(l.site, l.user) == null) set(l.site, l.user, l.password, MAIN, key);
        save();
        return entries.size() - before;
    }

    private void set(String site, String user, String password, String lock, Key key) throws GeneralSecurityException, IOException {
        Entry e = find(site, user);
        byte[] sealed = Vault.seal(key, password.getBytes(UTF8));
        if (e == null) {
            entries.add(e = new Entry());
            e.site = site;
        }
        e.user = user;
        e.lock = lock;
        e.sealed = sealed;
        e.at = System.currentTimeMillis();
        gone.remove(name(e));
    }

    // ---- the same passwords on all of a person's devices ----

    private static String name(Entry e) { return e.site + " " + e.user; }

    String shared() { return shared; }

    /** Needs no PIN to run later: what goes over is sealed already, and stays sealed on the way and on the other side. */
    void share(boolean on) throws GeneralSecurityException, IOException {
        shared = on ? text(Vault.random(12)) : null;
        save();
    }

    /** The sealed passwords under the main PIN, and the key to them, which only that PIN opens. */
    JSONObject forOthers() throws JSONException {
        JSONArray all = new JSONArray();
        for (Entry e : entries) if (e.lock.equals(MAIN)) all.put(new JSONObject().put("site", e.site).put("user", e.user).put("password", text(e.sealed)).put("at", e.at));
        return new JSONObject().put("id", shared).put("lock", locks.getJSONObject(MAIN)).put("entries", all).put("gone", gone);
    }

    /** The later change counts. True if something is different now. */
    boolean merge(JSONObject theirs) throws JSONException, GeneralSecurityException, IOException {
        boolean changed = false;
        JSONArray all = theirs.getJSONArray("entries");
        for (int i = 0; i < all.length(); i++) {
            JSONObject t = all.getJSONObject(i);
            String site = t.getString("site"), user = t.getString("user");
            long at = t.optLong("at");
            Entry e = find(site, user);
            if (e != null ? !e.lock.equals(MAIN) || e.at >= at : gone.optLong(site + " " + user, -1) >= at) continue;
            if (e == null) {
                entries.add(e = new Entry());
                e.site = site;
                e.user = user;
                e.lock = MAIN;
                gone.remove(name(e));
            }
            e.sealed = bytes(t.getString("password"));
            e.at = at;
            changed = true;
        }
        JSONObject x = theirs.optJSONObject("gone");
        for (java.util.Iterator<String> i = x == null ? null : x.keys(); i != null && i.hasNext(); ) {
            String n = i.next();
            long at = x.optLong(n);
            for (Entry e : new ArrayList<>(entries)) if (name(e).equals(n) && e.lock.equals(MAIN) && at > e.at) {
                entries.remove(e);
                changed = true;
            }
            if (at > gone.optLong(n, -1) && !has(n)) {
                gone.put(n, at);
                changed = true;
            }
        }
        if (changed) save();
        return changed;
    }

    private boolean has(String name) {
        for (Entry e : entries) if (name(e).equals(name)) return true;
        return false;
    }

    /**
     * Takes over the key of another device, and with it that device's PIN. What is here already is sealed again with it.
     *
     * @param own the key behind this device's PIN, or null without one
     * @return false if the PIN was wrong
     */
    synchronized boolean join(JSONObject theirs, String pin, Key own) throws GeneralSecurityException, IOException, JSONException {
        Key key = unlock(theirs.getJSONObject("lock"), pin);
        if (key == null) return false;
        List<byte[]> again = new ArrayList<>();
        List<Entry> mine = new ArrayList<>(addresses);
        for (Entry e : entries) if (e.lock.equals(MAIN)) mine.add(e);
        for (Entry e : mine) again.add(Vault.seal(key, Vault.open(own, e.sealed))); // all of them before the first is changed
        for (int i = 0; i < mine.size(); i++) mine.get(i).sealed = again.get(i);
        locks.put(MAIN, new JSONObject(theirs.getJSONObject("lock").toString()));
        shared = theirs.getString("id");
        save();
        merge(theirs);
        return true;
    }

    void remove(Entry e) throws GeneralSecurityException, IOException {
        entries.remove(e);
        try {
            if (shared != null) gone.put(name(e), System.currentTimeMillis());
        } catch (JSONException ignored) { }
        dropUnusedLocks();
        save();
    }

    /** @param e the one to change, or null for a new one */
    void putAddress(Entry e, String name, String address, Key key) throws GeneralSecurityException, IOException {
        byte[] sealed = Vault.seal(key, address.getBytes(UTF8));
        if (e == null) addresses.add(e = new Entry());
        e.user = name;
        e.sealed = sealed;
        save();
    }

    void removeAddress(Entry e) throws GeneralSecurityException, IOException {
        addresses.remove(e);
        save();
    }

    private void dropUnusedLocks() {
        List<String> gone = new ArrayList<>();
        for (java.util.Iterator<String> i = locks.keys(); i.hasNext(); ) {
            String l = i.next();
            boolean used = l.equals(MAIN);
            for (Entry e : entries) used |= e.lock.equals(l);
            if (!used) gone.add(l);
        }
        for (String l : gone) locks.remove(l);
    }

    boolean isNever(String site) { return never.contains(site); }

    void never(String site) throws GeneralSecurityException, IOException {
        never.add(site);
        save();
    }

    /** Everything, the PINs included. */
    void clear() {
        entries.clear();
        addresses.clear();
        never.clear();
        shared = null;
        gone = new JSONObject();
        locks = new JSONObject();
        wrong = 0;
        broken = false;
        file.delete();
    }
}
