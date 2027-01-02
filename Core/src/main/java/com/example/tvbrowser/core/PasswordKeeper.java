package com.example.tvbrowser.core;

import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.security.Key;
import java.util.List;

/** For Chunky. Slim leaves it out to stay small. Offers to save and fill in passwords, asks for the PIN, and shows the list. A password itself is never shown. */
public final class PasswordKeeper {
    private interface WithKey { void run(Key key) throws Exception; }
    private interface Job<T> { T run() throws Exception; }
    private interface Result<T> { void on(T value); }

    private static Passwords store; // one for the whole app, like Store. Null while this is turned off
    private static String script;

    private final BrowserActivity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());

    /** What was typed into a sign-in form, until it is saved, refused or replaced. Only ever in memory. */
    private Tab typedIn;
    private String typedSite, typedUser, typedPassword;
    /** The name from a page that asks for the name first and the password on the next page. */
    private String nameSite = "", name = "";
    private String filledPassword;
    private String offeredFor = "";
    /** This page has a password box, so presses on it are worth a look. */
    private boolean form;

    public PasswordKeeper(BrowserActivity a) {
        activity = a;
        if (prefs().getBoolean("on", false)) open();
    }

    private SharedPreferences prefs() { return activity.getSharedPreferences("passwords", 0); }

    private void open() { if (store == null) store = new Passwords(activity.getApplicationContext()); }

    /** Off until someone wants it: most people don't, and then it never looks at a page. */
    private void turn(boolean on) {
        prefs().edit().putBoolean("on", on).apply();
        close();
        forget();
        form = false;
        filledPassword = null;
        if (on) open();
        else store = null;
    }

    /** Nothing else is being shown or typed that a question would interrupt. */
    private boolean isFree() { return Panel.showing() == null && activity.hasWindowFocus(); }

    public void close() { handler.removeCallbacksAndMessages(null); }

    // ---- watching the page ----

    /** Just before something may send the form. */
    public void pressed() { if (form) look(null); }

    public void keyboard(boolean up) { if (store != null && Panel.showing() == null) look(up ? this::offerToFill : null); }

    public void pageDone() {
        form = false;
        look(this::offerToFill);
    }

    private void look(Runnable whenForm) { look(whenForm, false); }

    private void look(Runnable whenForm, boolean again) {
        Tab t = activity.tab;
        if (store == null || !Passwords.possible() || t == null || t.atStart) return;
        String site = Urls.origin(t.url);
        if (site.isEmpty()) return;
        t.page("login()", r -> {
            if (r == null && !again && store != null) { // passwords.js isn't in this page yet
                t.page("add('" + code(script()) + "')", ok -> { if ("ok".equals(ok)) look(whenForm, true); });
                return;
            }
            if (r == null || store == null || t != activity.tab || !site.equals(Urls.origin(t.url))) return;
            try {
                JSONObject o = new JSONObject(r);
                form = o.getBoolean("form");
                String user = o.optString("user"), password = o.optString("password");
                if (!user.isEmpty()) {
                    nameSite = site;
                    name = user;
                }
                if (!password.isEmpty()) typed(t, site, user.isEmpty() && nameSite.equals(site) ? name : user, password);
                else if (!form && typedIn == t) offerToSave();
                if (form && whenForm != null) whenForm.run();
                else if (whenForm != null && o.optBoolean("address")) offerAddress(t, site);
            } catch (JSONException ignored) { }
        });
    }

    private String script() {
        if (script == null) script = Http.asset(activity, "bridge/passwords.js");
        return script;
    }

    private void typed(Tab t, String site, String user, String password) {
        if (!store.offer || t.isPrivate || store.isNever(site) || password.equals(filledPassword)) return;
        typedIn = t;
        typedSite = site;
        typedUser = user;
        typedPassword = password;
        // Many sites sign in without loading a new page. Once the form is gone, that has worked.
        handler.removeCallbacksAndMessages(null);
        for (int s : new int[]{3, 6, 12, 25}) handler.postDelayed(() -> look(null), s * 1000L);
        handler.postDelayed(this::forget, 300_000);
    }

    private void forget() {
        typedIn = null;
        typedPassword = null;
    }

    // ---- saving ----

    private void offerToSave() {
        if (!isFree()) return; // the next look tries again
        String site = typedSite, user = typedUser, password = typedPassword;
        forget();
        handler.removeCallbacksAndMessages(null);
        boolean known = store.find(site, user) != null;
        new Panel(activity, known ? "Update the password?" : "Save the password?")
                .message(shown(site, user) + "\n\nIt is stored encrypted on this device, and only filled in after your PIN.").rows(rows -> {
            rows.add(new Panel.Row(known ? "Update" : "Save", () -> save(site, user, password)));
            rows.add(new Panel.Row("Not now", null));
            rows.add(new Panel.Row("Never for this site", () -> attempt(() -> {
                store.never(site);
                return true;
            }, null)));
        }).show();
    }

    private void save(String site, String user, String password) {
        Passwords.Entry e = store.find(site, user);
        String lock = e == null ? Passwords.MAIN : e.lock;
        withKey(lock, key -> {
            store.put(site, user, password, lock, key);
            Ui.toast(activity, "Password saved");
        });
    }

    // ---- filling in ----

    private void offerToFill() {
        Tab t = activity.tab;
        String site = Urls.origin(t.url);
        if (typedIn == t || t.url.equals(offeredFor) || store.at(site).isEmpty() || !isFree()) return;
        offeredFor = t.url;
        fill(site);
    }

    private void fill(String site) {
        List<Passwords.Entry> all = store.at(site);
        new Panel(activity, "Fill in your password?").message(site).rows(rows -> {
            for (Passwords.Entry e : all) rows.add(new Panel.Row(e.user.isEmpty() ? "Saved password" : e.user, () -> fill(e, site))
                    .subtitle(PasswordFile.fits(e.site, site) == PasswordFile.BELOW ? "Saved for " + e.site + ". Is this page part of it?" : null));
            rows.add(new Panel.Row("Not now", null));
        }).show();
    }

    private void fill(Passwords.Entry e, String site) {
        withKey(e.lock, key -> {
            Tab t = activity.tab;
            String password = store.password(e, key);
            // The page checks its own address once more, in case another one has just taken its place.
            t.page("fill('" + site.replace("'", "") + "','" + code(e.user) + "','" + code(password) + "')", r -> {
                if ("ok".equals(r)) filledPassword = password;
                else Ui.toast(activity, "There is no password box here to fill in");
            });
        });
    }

    // ---- addresses ----

    private static final String[][] PARTS = {{"name", "Full name"}, {"street", "Street and number"},
            {"more", "Apartment or floor"}, {"city", "City"}, {"state", "State or region"}, {"zip", "ZIP or postal code"},
            {"country", "Country"}, {"phone", "Phone"}, {"email", "E-mail"}};

    private String addressOfferedFor = "";

    private void offerAddress(Tab t, String site) {
        if (store.addresses.isEmpty() || t.url.equals(addressOfferedFor) || !isFree()) return;
        addressOfferedFor = t.url;
        fillAddress(site);
    }

    private void fillAddress(String site) {
        new Panel(activity, "Fill in an address?").message(site).rows(rows -> {
            for (Passwords.Entry e : store.addresses) rows.add(new Panel.Row(e.user, () -> withKey(Passwords.MAIN, key ->
                    activity.tab.page("address('" + site.replace("'", "") + "','" + code(store.password(e, key)) + "')", r -> {
                        if (!"ok".equals(r)) Ui.toast(activity, "There is no address form here to fill in");
                    }))));
            rows.add(new Panel.Row("Not now", null));
        }).show();
    }

    private void addresses(String site) {
        new Panel(activity, "Addresses").message("For checkouts. Encrypted on this device and opened only by PIN.").rows(rows -> {
            if (!site.isEmpty() && !store.addresses.isEmpty()) rows.add(new Panel.Row("Fill in on this page", () -> fillAddress(site)).subtitle(site));
            for (Passwords.Entry e : store.addresses) rows.add(new Panel.Row(e.user, () -> withKey(Passwords.MAIN, key ->
                    address(e, e.user, new JSONObject(store.password(e, key)), key))));
            rows.add(new Panel.Row("+ Add an address\u2026", () -> new Panel(activity, "What do you call it?")
                    .input("Home", "Home", false, name -> address(null, name, new JSONObject(), null)).show()));
        }).show();
    }

    private void address(Passwords.Entry e, String name, JSONObject a, Key key) {
        Panel p = new Panel(activity, name);
        p.rows(rows -> {
            for (String[] part : PARTS) rows.add(new Panel.Row(part[1], () -> new Panel(activity, part[1])
                    .input(part[1], a.optString(part[0]), part[0].equals("email"), text -> {
                        try {
                            a.put(part[0], text);
                        } catch (JSONException ignored) { }
                        p.refresh();
                    }).allowEmpty().show()).subtitle(a.optString(part[0]).isEmpty() ? "\u2013" : a.optString(part[0])).stay());
            WithKey save = k -> {
                store.putAddress(e, name, a.toString(), k);
                Ui.toast(activity, "Address saved");
            };
            rows.add(new Panel.Row("Save", () -> {
                if (key != null) run(save, key);
                else withKey(Passwords.MAIN, save);
            }));
            if (e != null) rows.add(new Panel.Row("Remove", () -> attempt(() -> {
                store.removeAddress(e);
                return true;
            }, null)));
            rows.add(new Panel.Row("Cancel", null));
        });
        p.show();
    }

    /** Percent-encoded, so nothing in the text can be taken for a script. */
    private static String code(String s) { return Uri.encode(s).replace("'", "%27"); }

    // ---- the same ones on other devices ----

    /** Sealed passwords of another device, whose PIN is still needed before they can be used here. */
    private static JSONObject waiting;

    static boolean shares() { return store != null && !store.broken && store.shared() != null && store.hasPin(); }

    static JSONObject forOthers() throws JSONException { return store.forOthers(); }

    static void fromOthers(JSONObject theirs) throws JSONException {
        if (store == null || store.broken) return;
        if (!theirs.optString("id").equals(store.shared())) {
            waiting = theirs;
            return;
        }
        try {
            store.merge(theirs);
        } catch (java.security.GeneralSecurityException | IOException e) {
            Log.w("Monkey", "passwords", e);
        }
    }

    static boolean needsPin() { return waiting != null && !(store != null && waiting.optString("id").equals(store.shared())); }

    static void forgetOthers() { waiting = null; }

    /** Turned on or off from the sync menu. With nobody to join, this device is the first. */
    public void share(boolean on, Runnable done) {
        if (!on) {
            attempt(() -> {
                store.share(false);
                return true;
            }, ok -> done.run());
        } else if (needsPin()) join(done);
        else withKey(Passwords.MAIN, key -> attempt(() -> {
            if (store.shared() == null) store.share(true);
            return true;
        }, ok -> done.run()));
    }

    /** First this device's own PIN, if something is here, then the other one's, which is used on both from now on. */
    private void join(Runnable done) {
        JSONObject theirs = waiting;
        WithKey then = own -> {
            if (store.pauseLeft() > 0) {
                Ui.toast(activity, "Too many wrong PINs. Try again in a while");
                return;
            }
            pinBox("The PIN of your other device", "It opens the passwords here too from now on, in place of a PIN this device had.", pin -> attempt(() -> store.join(theirs, pin, own), ok -> {
                if (ok) {
                    waiting = null;
                    Ui.toast(activity, "Passwords are the same on both now");
                    done.run();
                } else {
                    Ui.toast(activity, "That PIN is wrong");
                    join(done);
                }
            }));
        };
        if (store.hasPin()) askPin(Passwords.MAIN, then);
        else run(then, null);
    }

    static boolean isOn() { return store != null && !store.broken; }

    // ---- PINs ----

    private void withKey(String lock, WithKey then) {
        if (store.hasPin()) askPin(lock, then);
        else newPin("Choose a PIN", null, pin -> attempt(() -> store.setPin(Passwords.MAIN, pin, null), key -> run(then, key)));
    }

    private void run(WithKey then, Key key) {
        try {
            then.run(key);
        } catch (Exception e) {
            failed(e);
        }
    }

    private void askPin(String lock, WithKey then) {
        int wait = store.pauseLeft();
        if (wait > 0) {
            Ui.toast(activity, "Too many wrong PINs. Try again in " + (wait < 90 ? wait + " seconds" : (wait + 59) / 60 + " minutes"));
            return;
        }
        pinBox(lock.equals(Passwords.MAIN) ? "Your PIN" : "This site's PIN", null, pin -> attempt(() -> store.unlock(lock, pin), key -> {
            if (key != null) {
                run(then, key);
                return;
            }
            Ui.toast(activity, "That PIN is wrong");
            askPin(lock, then);
        }));
    }

    private void pinBox(String title, String message, Panel.Submit then) {
        Panel p = new Panel(activity, title).message(message);
        p.input("PIN", "", false, then).pin();
        p.rows(rows -> {
            rows.add(new Panel.Row("OK", p::submitText).stay());
            rows.add(new Panel.Row("Cancel", null));
        });
        p.show();
    }

    private void newPin(String title, String message, Panel.Submit then) {
        pinBox(title, (message == null ? "" : message + "\n\n")
                + "4 digits or more; 6 are safer. Nobody can recover a forgotten PIN: the passwords behind it would be lost.", pin -> {
            if (!pin.matches("[0-9]{4,12}")) {
                Ui.toast(activity, "Use 4 to 12 digits");
                newPin(title, message, then);
            } else pinBox("Type it again", null, again -> {
                if (again.equals(pin)) then.text(pin);
                else {
                    Ui.toast(activity, "Those two weren't the same");
                    newPin(title, message, then);
                }
            });
        });
    }

    /** Does the slow part away from the screen. */
    private <T> void attempt(Job<T> job, Result<T> then) {
        Http.IO.execute(() -> {
            T value = null;
            Exception problem = null;
            try {
                value = job.run();
            } catch (Exception e) {
                problem = e;
            }
            T got = value;
            Exception why = problem;
            handler.post(() -> {
                if (activity.isFinishing()) return;
                if (why != null) failed(why);
                else if (then != null) then.on(got);
            });
        });
    }

    private void failed(Exception e) {
        Log.w("Monkey", "passwords", e);
        Ui.toast(activity, "That didn't work, so nothing was saved or filled in");
    }

    // ---- the list ----

    private static String shown(String site, String user) { return user.isEmpty() ? site : user + "\n" + site; }

    public static String count() { return store == null ? BrowserActivity.onOff(false) : store.entries.isEmpty() ? BrowserActivity.onOff(true) : "" + store.entries.size(); }

    public void list() {
        if (!Passwords.possible()) {
            Ui.toast(activity, "Saving passwords safely needs Android 6 or newer");
            return;
        }
        if (store == null) {
            Panel.ask(activity, "Save passwords?", "The browser can then remember what you sign in with and fill it in after your PIN."
                    + " It can do the same with your address at checkouts. Everything is encrypted on this device, and passwords are never shown.\n\nYou can turn it off again here.", "Turn on", () -> {
                turn(true);
                list();
            });
            return;
        }
        if (store.broken) {
            Panel.ask(activity, "Saved passwords can't be opened", "This device no longer has the key to them. Delete them to start again?",
                    "Delete", store::clear);
            return;
        }
        Tab t = activity.tab;
        String site = t.atStart ? "" : Urls.origin(t.url);
        new Panel(activity, "Passwords")
                .message("Encrypted on this device and opened only by PIN. Not part of backups." + (shares() ? "\n\nSynced with your other devices, except those with a PIN of their own." : "")).rows(rows -> {
            if (!store.at(site).isEmpty()) rows.add(new Panel.Row("Fill in on this page", () -> fill(site)).subtitle(site));
            rows.add(new Panel.Row("Addresses\u2026", () -> addresses(site)).value(store.addresses.isEmpty() ? null : "" + store.addresses.size()));
            if (!site.isEmpty()) rows.add(new Panel.Row("+ Add one for this site\u2026", () -> add(site)).subtitle(site));
            for (Passwords.Entry e : store.entries) {
                rows.add(new Panel.Row(e.user.isEmpty() ? "No name" : e.user, () -> edit(e)).subtitle(e.site)
                        .value(e.lock.equals(Passwords.MAIN) ? null : "Own PIN"));
            }
            rows.add(new Panel.Row("Import from another app\u2026", this::importList).subtitle("Bitwarden, Apple, Chrome, Firefox and others"));
            rows.add(new Panel.Row("Offer to save passwords", () -> attempt(() -> {
                store.offer = !store.offer;
                store.save();
                return true;
            }, null)).value(BrowserActivity.onOff(store.offer)));
            rows.add(new Panel.Row("Turn off", () -> turn(false)).subtitle("Saved passwords stay here, encrypted, until you turn it on again"));
            if (store.hasPin()) {
                rows.add(new Panel.Row("Change the PIN\u2026", () -> askPin(Passwords.MAIN, key ->
                        newPin("New PIN", null, pin -> attempt(() -> store.setPin(Passwords.MAIN, pin, key), k -> Ui.toast(activity, "PIN changed"))))));
                rows.add(new Panel.Row("Forgot the PIN\u2026", () -> Panel.ask(activity, "Delete all saved passwords?",
                        "A PIN can't be recovered. This deletes every saved password, every address and every PIN, so that you can start again.",
                        "Delete all", store::clear)));
            }
        }).show();
    }

    // ---- from other apps ----

    private void importList() {
        new Panel(activity, "Import passwords").message("Export your passwords as a CSV file, or JSON from Bitwarden, without a password on it,"
                + " and put it in the download folder of this device.\n\nThat file isn't encrypted: delete it afterwards, here and everywhere else.").rows(rows -> {
            for (File f : activity.saved(".*(password|login|bitwarden|lastpass|dashlane|proton|keepass|export|chrome|firefox).*\\.(csv|json)")) {
                rows.add(new Panel.Row("Import " + f.getName(), () -> read(Uri.fromFile(f))).subtitle(f.getParent()));
            }
            rows.add(new Panel.Row("Choose a file\u2026", () -> activity.pick("*/*", BrowserActivity.PICK_PASSWORDS)));
        }).show();
    }

    public void read(Uri file) {
        if (store == null) return;
        attempt(() -> {
            try {
                return PasswordFile.read(BookmarkFile.text(Http.bytes(activity.getContentResolver().openInputStream(file), 20_000_000)));
            } catch (PasswordFile.Locked e) {
                return null;
            }
        }, found -> {
            if (found == null) Ui.toast(activity, "That file is encrypted. Export it again without a password.");
            else if (found.isEmpty()) Ui.toast(activity, "There are no website passwords in that file");
            else Panel.ask(activity, "Import " + found.size() + " passwords?", "Passwords you already have here stay as they are."
                    + " The new ones open with your main PIN.", "Import", () -> withKey(Passwords.MAIN, key ->
                            attempt(() -> store.addAll(found, key), added -> imported(added, file))));
        });
    }

    private void imported(int added, Uri file) {
        Panel.ask(activity, added + " passwords imported", "The file they came from can be read by anyone. Delete it from this device now?", "Delete the file", () -> {
            boolean gone = false;
            try {
                gone = "file".equals(file.getScheme()) ? new File(file.getPath()).delete()
                        : android.provider.DocumentsContract.deleteDocument(activity.getContentResolver(), file);
            } catch (Exception e) {
                Log.w("Monkey", "passwords", e);
            }
            Ui.toast(activity, gone ? "File deleted" : "It couldn't be deleted from here. Please delete it yourself.");
        });
    }

    private void add(String site) {
        new Panel(activity, "User name or e-mail").message(site).input("Name", nameSite.equals(site) ? name : "", true, user -> {
            Panel p = new Panel(activity, "Password").message(shown(site, user));
            p.input("Password", "", false, password -> save(site, user, password)).password();
            p.show();
        }).allowEmpty().show();
    }

    private void edit(Passwords.Entry e) {
        boolean own = !e.lock.equals(Passwords.MAIN);
        new Panel(activity, e.user.isEmpty() ? "Password" : e.user).message(e.site).rows(rows -> {
            rows.add(own ? new Panel.Row("Use the main PIN again", () -> relock(e))
                    : new Panel.Row("Give this one its own PIN\u2026", () -> askPin(e.lock, key ->
                            newPin("PIN for this site only", "The main PIN won't open this password any more.", pin -> relock(e, key, pin))))
                    .subtitle("For example, to keep it from children who know the main PIN"));
            rows.add(new Panel.Row("Remove", () -> Panel.ask(activity, "Remove this password?", shown(e.site, e.user), "Remove", () -> attempt(() -> {
                store.remove(e);
                return true;
            }, null))));
            rows.add(new Panel.Row("Close", null));
        }).show();
    }

    private void relock(Passwords.Entry e, Key old, String pin) {
        String lock = "site" + System.currentTimeMillis();
        attempt(() -> {
            String password = store.password(e, old);
            store.put(e.site, e.user, password, lock, store.setPin(lock, pin, null));
            return true;
        }, ok -> Ui.toast(activity, "This password has its own PIN now"));
    }

    /** Back under the main PIN, which takes both. */
    private void relock(Passwords.Entry e) {
        askPin(e.lock, old -> askPin(Passwords.MAIN, main -> {
            store.put(e.site, e.user, store.password(e, old), Passwords.MAIN, main);
            Ui.toast(activity, "The main PIN opens this password again");
        }));
    }
}
