package com.example.tvbrowser;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import com.example.tvbrowser.core.Kind;
import com.example.tvbrowser.core.Panel;
import com.example.tvbrowser.core.Ui;
import com.example.tvbrowser.core.Urls;

import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSession.PermissionDelegate;
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission;
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.MediaSource;
import org.mozilla.geckoview.StorageController;
import org.mozilla.geckoview.WebNotification;
import org.mozilla.geckoview.WebNotificationDelegate;

import java.util.ArrayList;
import java.util.List;

/**
 * What websites may use: camera, microphone, location, notifications, the home network. Every site has to ask, and
 * Android asks as well the first time.
 */
final class Sites implements PermissionDelegate, WebNotificationDelegate {
    static final int ANDROID_REQUEST = 81;
    private static final String CHANNEL = "websites", EXTRA = "notification";

    private final MainActivity activity;
    private final GeckoRuntime runtime;
    private Callback waiting;
    private Runnable afterNotifications;

    Sites(MainActivity a, GeckoRuntime r) {
        activity = a;
        runtime = r;
        runtime.setWebNotificationDelegate(this);
        // A notification's page may open a tab from behind the scenes.
        runtime.setServiceWorkerDelegate(url -> {
            GeckoResult<GeckoSession> done = new GeckoResult<>();
            activity.runOnUiThread(() -> done.complete(activity.openEmpty(true)));
            return done;
        });
        // Passkeys and security keys are screens of Android's own.
        runtime.setActivityDelegate(intent -> activity.askAndroid(intent.getIntentSender()));
    }

    void close() {
        if (runtime.getWebNotificationDelegate() == this) runtime.setWebNotificationDelegate(null);
    }

    // ---- questions ----

    @Override
    public GeckoResult<Integer> onContentPermissionRequest(GeckoSession s, ContentPermission p) {
        switch (p.permission) {
            case PERMISSION_AUTOPLAY_AUDIBLE:
            case PERMISSION_AUTOPLAY_INAUDIBLE:
            case PERMISSION_MEDIA_KEY_SYSTEM_ACCESS:
            case PERMISSION_PERSISTENT_STORAGE:
                return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW);
            case PERMISSION_STORAGE_ACCESS:
                return ask(Urls.host(p.thirdPartyOrigin) + " wants to use its cookies on " + Urls.host(p.uri));
            case PERMISSION_LOCAL_DEVICE_ACCESS:
            case PERMISSION_LOCAL_NETWORK_ACCESS:
                return ask(Urls.host(p.uri) + " wants to reach devices on your home network");
            case PERMISSION_GEOLOCATION:
                return ask(Urls.host(p.uri) + " wants to know where you are");
            case PERMISSION_DESKTOP_NOTIFICATION:
                GeckoResult<Integer> r = new GeckoResult<>();
                ask(Urls.host(p.uri) + " wants to show notifications.\n\nThey come while the browser is running.").accept(v -> {
                    if (v != null && v == ContentPermission.VALUE_ALLOW) withNotifications(() -> r.complete(v));
                    else r.complete(ContentPermission.VALUE_DENY);
                });
                return r;
            default:
                return GeckoResult.fromValue(ContentPermission.VALUE_DENY);
        }
    }

    private GeckoResult<Integer> ask(String question) {
        GeckoResult<Integer> r = new GeckoResult<>();
        Panel p = new Panel(activity, "Allow this?").message(question).rows(rows -> {
            rows.add(new Panel.Row("Allow", () -> r.complete(ContentPermission.VALUE_ALLOW)));
            rows.add(new Panel.Row("Don't allow", () -> r.complete(ContentPermission.VALUE_DENY)));
        });
        p.setOnCancelListener(d -> r.complete(ContentPermission.VALUE_DENY));
        p.show();
        return r;
    }

    /** The person already said yes to the site. This is Android's own question to the app. */
    @Override
    public void onAndroidPermissionsRequest(GeckoSession s, String[] names, Callback c) {
        List<String> missing = new ArrayList<>();
        for (String n : names) if (activity.checkSelfPermission(n) != PackageManager.PERMISSION_GRANTED) missing.add(n);
        if (missing.isEmpty()) {
            c.grant();
            return;
        }
        if (waiting != null) waiting.reject();
        waiting = c;
        activity.requestPermissions(missing.toArray(new String[0]), ANDROID_REQUEST);
    }

    void answered(String[] names, int[] results) {
        if (afterNotifications != null) {
            afterNotifications.run();
            afterNotifications = null;
            return;
        }
        Callback c = waiting;
        waiting = null;
        if (c == null) return;
        // Roughly where someone is counts too, so one yes is enough for the location.
        boolean all = results.length > 0, place = false;
        for (int i = 0; i < results.length; i++) {
            boolean yes = results[i] == PackageManager.PERMISSION_GRANTED;
            all &= yes;
            place |= yes && names[i].contains("LOCATION");
        }
        if (all || place) c.grant();
        else {
            c.reject();
            Ui.toast(activity, "Android didn't allow it. You can change that in the device's settings.");
        }
    }

    @Override
    public void onMediaPermissionRequest(GeckoSession s, String uri, MediaSource[] video, MediaSource[] audio, MediaCallback c) {
        List<MediaSource> cameras = new ArrayList<>();
        MediaSource microphone = null;
        boolean screen = false;
        if (video != null) for (MediaSource m : video) {
            if (m.source == MediaSource.SOURCE_CAMERA) cameras.add(m);
            else screen = true;
        }
        if (audio != null) for (MediaSource m : audio) if (microphone == null && m.source == MediaSource.SOURCE_MICROPHONE) microphone = m;
        if (cameras.isEmpty() && microphone == null) {
            if (screen) Ui.toast(activity, "Sharing the screen isn't possible here");
            c.reject();
            return;
        }
        MediaSource mic = microphone;
        String what = cameras.isEmpty() ? "your microphone" : mic == null ? "your camera" : "your camera and microphone";
        Panel p = new Panel(activity, "Allow this?").message(Urls.host(uri) + " wants to use " + what).rows(rows -> {
            if (cameras.isEmpty()) rows.add(new Panel.Row("Allow", () -> c.grant((MediaSource) null, mic)));
            for (MediaSource m : cameras) {
                rows.add(new Panel.Row(cameras.size() == 1 ? "Allow" : "Allow: " + nameOf(m, cameras.indexOf(m)), () -> c.grant(m, mic)));
            }
            rows.add(new Panel.Row("Don't allow", c::reject));
        });
        p.setOnCancelListener(d -> c.reject());
        p.show();
    }

    private static String nameOf(MediaSource m, int i) {
        String n = m.name == null ? "" : m.name.toLowerCase(java.util.Locale.ROOT);
        return n.contains("front") ? "front camera" : n.contains("back") || n.contains("rear") ? "back camera" : "camera " + (i + 1);
    }

    // ---- notifications ----

    private NotificationManager system() { return activity.getSystemService(NotificationManager.class); }

    private void withNotifications(Runnable then) {
        if (Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            afterNotifications = then;
            activity.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, ANDROID_REQUEST);
        } else then.run();
    }

    @Override
    public void onShowNotification(WebNotification n) {
        activity.runOnUiThread(() -> {
            system().createNotificationChannel(new NotificationChannel(CHANNEL, "Websites", NotificationManager.IMPORTANCE_DEFAULT));
            String host = Urls.host(n.origin != null ? n.origin : n.source);
            Intent open = new Intent(activity, MainActivity.class).setAction("notification:" + n.tag)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA, n);
            system().notify(n.tag, 1, new Notification.Builder(activity, CHANNEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(n.title).setContentText(n.text).setSubText(host)
                    .setStyle(new Notification.BigTextStyle().bigText(n.text))
                    .setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(activity, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                    .build());
            n.show();
        });
    }

    @Override
    public void onCloseNotification(WebNotification n) { activity.runOnUiThread(() -> system().cancel(n.tag, 1)); }

    /** One was chosen: its site comes to the front, and hears of it. */
    boolean opened(Intent i) {
        if (!String.valueOf(i.getAction()).startsWith("notification:")) return false;
        i.setExtrasClassLoader(WebNotification.class.getClassLoader());
        WebNotification n = i.getParcelableExtra(EXTRA);
        if (n == null) return true;
        activity.showSite(Urls.host(n.origin != null ? n.origin : n.source));
        n.click();
        return true;
    }

    // ---- changing one's mind ----

    private static String nameOf(ContentPermission p) {
        switch (p.permission) {
            case PERMISSION_GEOLOCATION: return "Location";
            case PERMISSION_DESKTOP_NOTIFICATION: return "Notifications";
            case PERMISSION_LOCAL_DEVICE_ACCESS: return "Devices on this TV or phone";
            case PERMISSION_LOCAL_NETWORK_ACCESS: return "Home network";
            case PERMISSION_STORAGE_ACCESS: return "Cookies inside other sites" + (p.thirdPartyOrigin == null ? "" : ": " + Urls.host(p.thirdPartyOrigin));
            case PERMISSION_AUTOPLAY_AUDIBLE: return "Play videos by itself";
            default: return null;
        }
    }

    /** The one place for all sites and what each may do. */
    void all() {
        StorageController c = runtime.getStorageController();
        c.getAllPermissions().accept(found -> show("What sites may do", found, true), e -> show("What sites may do", null, true));
    }

    void of(String url) {
        runtime.getStorageController().getPermissions(url).accept(found -> show(Urls.host(url), found, false), e -> show(Urls.host(url), null, false));
    }

    private void show(String title, List<ContentPermission> found, boolean names) {
        if (activity.isFinishing()) return;
        List<ContentPermission> some = new ArrayList<>();
        int[] now = new int[found == null ? 0 : found.size()];
        for (ContentPermission p : found == null ? new ArrayList<ContentPermission>() : found) {
            if (nameOf(p) == null || p.permission == PERMISSION_AUTOPLAY_AUDIBLE) continue;
            now[some.size()] = p.value;
            some.add(p);
        }
        new Panel(activity, title).message(some.isEmpty() ? "Nothing was asked for yet. Camera and microphone are asked for every time."
                : "Camera and microphone are asked for every time.").rows(rows -> {
            for (int i = 0; i < some.size(); i++) {
                int n = i;
                ContentPermission p = some.get(i);
                rows.add(new Panel.Row(nameOf(p), () -> {
                    now[n] = now[n] == ContentPermission.VALUE_ALLOW ? ContentPermission.VALUE_DENY : ContentPermission.VALUE_ALLOW;
                    runtime.getStorageController().setPermission(p, now[n]);
                }).subtitle(names ? Urls.host(p.uri) : null).value(now[n] == ContentPermission.VALUE_ALLOW ? "Allowed"
                        : now[n] == ContentPermission.VALUE_DENY ? "Blocked" : "Asks").stay().extra("Forget", () -> {
                    now[n] = ContentPermission.VALUE_PROMPT;
                    runtime.getStorageController().setPermission(p, ContentPermission.VALUE_PROMPT);
                }));
            }
            rows.add(new Panel.Row("Close", null));
        }).show();
    }

    // ---- privacy ----

    private static final String[][] DNS = {{"Cloudflare", "https://cloudflare-dns.com/dns-query", null}, {"Quad9", "https://dns.quad9.net/dns-query", "Also stops known dangerous sites"},
            {"AdGuard", "https://dns.adguard-dns.com/dns-query", "Also stops many ads and trackers"}};

    private static String nameOfDns(String at) {
        if (at.isEmpty()) return "OFF";
        for (String[] d : DNS) if (d[1].equals(at)) return d[0];
        return Urls.host(at);
    }

    void privacy() {
        new Panel(activity, "Privacy").rows(rows -> {
            rows.add(new Panel.Row("Block trackers", () -> {
                Engine.blockTrackers(activity, !Engine.blocksTrackers(activity));
                activity.trackersChanged();
            }).subtitle("And their cookies. A few sites may break").value(Engine.blocksTrackers(activity) ? "ON" : "OFF").stay());
            rows.add(new Panel.Row("Private DNS\u2026", this::dns).subtitle("Hides from your internet provider which names you look up").value(nameOfDns(Engine.dns(activity))));
            rows.add(new Panel.Row("What sites may do\u2026", this::all));
            rows.add(new Panel.Row("Close", null));
        }).show();
    }

    private void dns() {
        String now = Engine.dns(activity);
        new Panel(activity, "Private DNS").message("Site names are looked up over an encrypted connection. If the service can't be reached, the usual way is used, but not with Quad9 and AdGuard.").rows(rows -> {
            rows.add(new Panel.Row("Off", () -> setDns("")).value(now.isEmpty() ? "\u25CF" : null));
            boolean own = !now.isEmpty();
            for (String[] d : DNS) {
                own &= !d[1].equals(now);
                rows.add(new Panel.Row(d[0], () -> setDns(d[1])).subtitle(d[2]).value(d[1].equals(now) ? "\u25CF" : null));
            }
            rows.add(new Panel.Row("Other\u2026", () -> new Panel(activity, "Address of the DNS service").input("https://dns.example.com/dns-query", now, true, t -> {
                String at = Urls.asAddress(t);
                if (at.startsWith("https://")) setDns(at);
                else Ui.toast(activity, "It has to start with https://");
            }).show()).value(own ? "\u25CF" : null));
        }).show();
    }

    private void setDns(String at) {
        Engine.setDns(activity, at);
        Ui.toast(activity, "Private DNS: " + nameOfDns(at));
    }
}
