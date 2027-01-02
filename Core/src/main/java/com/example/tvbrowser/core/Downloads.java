package com.example.tvbrowser.core;

import android.Manifest;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.format.Formatter;
import android.util.Base64;
import android.util.Log;
import android.webkit.MimeTypeMap;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Saving files, and the Downloads screen. */
public final class Downloads {
    private static final String FOLDER = "PanGalacticMonkey";
    private static final String APK = "application/vnd.android.package-archive";
    static final int PERMISSION_REQUEST = 7;

    /** Lets an engine fetch a file with the page's own cookies. */
    public interface Fetcher { void fetch(String url, Got got) throws Exception; }
    public interface Got { void data(InputStream in, String error); }

    private final Activity activity;
    private final Store store;
    private final DownloadManager system;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<Store.Download, Long> received = new HashMap<>();
    private final Fetcher fetcher;
    private Runnable afterPermission;
    private Panel panel;

    private final BroadcastReceiver finished = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            long id = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
            for (Store.Download d : store.downloads) {
                if (d.id == id && d.status.equals("downloading")) {
                    d.status = systemStatus(d)[0] == DownloadManager.STATUS_SUCCESSFUL ? "complete" : "failed";
                    done(d);
                    return;
                }
            }
        }
    };

    /** @param fetcher null to let Android's download service do the work */
    Downloads(Activity a, Store s, Fetcher fetcher) {
        activity = a;
        store = s;
        this.fetcher = fetcher;
        system = (DownloadManager) a.getSystemService(Context.DOWNLOAD_SERVICE);
        // The download service is another app, so the receiver has to be exported.
        IntentFilter done = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (Build.VERSION.SDK_INT >= 33) a.registerReceiver(finished, done, Context.RECEIVER_EXPORTED);
        else a.registerReceiver(finished, done);
    }

    void close() {
        activity.unregisterReceiver(finished);
        ui.removeCallbacksAndMessages(null);
    }

    void confirm(Tab.DownloadRequest r) {
        if (r.url.startsWith("blob:") && r.body == null) {
            Ui.toast(activity, "This page builds the file itself, which can't be saved here");
            return;
        }
        String name = Urls.fileName(r.url, r.disposition, r.mime);
        Extras extras = ((BrowserActivity) activity).extras;
        boolean named = extras != null && extras.on("ask_name");
        Panel p = new Panel(activity, "Download this file?")
                .message(name + "\n\n" + (r.url.startsWith("data:") ? "(embedded in the page)" : r.url))
                .rows(rows -> {
                    rows.add(new Panel.Row("Download", () -> start(r, name)));
                    rows.add(new Panel.Row("Cancel", () -> drop(r)));
                });
        if (named) {
            p.input(name, name, false, typed -> start(r, named(typed, name)));
            p.rows(rows -> {
                rows.add(new Panel.Row("Download", p::submitText).stay());
                rows.add(new Panel.Row("Cancel", () -> drop(r)));
            });
        }
        p.setOnCancelListener(d -> drop(r));
        p.show();
    }

    /** Only a name, never a way out of the folder. What kind of file it is stays clear. */
    static String named(String typed, String before) {
        String n = typed.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", "_").trim();
        if (n.startsWith(".")) n = "_" + n.substring(1);
        int dot = before.lastIndexOf('.');
        String end = dot > 0 ? before.substring(dot) : "";
        if (!n.toLowerCase(java.util.Locale.ROOT).endsWith(end.toLowerCase(java.util.Locale.ROOT))) n += end;
        return n.length() > 120 ? n.substring(n.length() - 120) : n;
    }

    /** For the app's own updates, which were already agreed to. */
    void get(String url) {
        Tab.DownloadRequest r = new Tab.DownloadRequest();
        r.url = url;
        start(r, Urls.fileName(url, null, null));
    }

    private static void drop(Tab.DownloadRequest r) {
        if (r.body != null) Http.IO.execute(() -> {
            try { r.body.close(); } catch (IOException ignored) { }
        });
    }

    private void start(Tab.DownloadRequest r, String name) { withPermission(() -> begin(r, name)); }

    /** Old Android versions ask before an app may save files. */
    void withPermission(Runnable then) {
        if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT <= 28
                && activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            afterPermission = then;
            activity.requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, PERMISSION_REQUEST);
            return;
        }
        then.run();
    }

    /** Runs either way: without the permission the app's own folder is used. */
    void permissionAnswered() {
        if (afterPermission != null) afterPermission.run();
        afterPermission = null;
    }

    private void begin(Tab.DownloadRequest r, String name) {
        File target = freeFile(folder(), name);
        if (target == null) {
            Ui.toast(activity, "Can't create the download folder");
            return;
        }
        Store.Download d = new Store.Download();
        d.id = -1;
        d.name = target.getName();
        d.path = target.getAbsolutePath();
        d.status = "downloading";
        try {
            if (r.body != null) {
                save(d, r.body);
            } else if (r.url.startsWith("data:")) {
                save(d, dataUrl(r.url));
            } else if (fetcher != null) {
                fetcher.fetch(r.url, (in, error) -> ui.post(() -> {
                    if (in != null) save(d, in);
                    else fail(d, error);
                }));
            } else {
                d.id = enqueue(r, target, name);
            }
        } catch (Exception e) {
            Log.w("Monkey", "download", e);
            Ui.toast(activity, "Download failed to start: " + e.getMessage());
            return;
        }
        store.downloads.add(0, d);
        store.saveDownloads();
        Ui.toast(activity, "Downloading: " + d.name);
    }

    private long enqueue(Tab.DownloadRequest r, File target, String name) {
        DownloadManager.Request q = new DownloadManager.Request(Uri.parse(r.url));
        q.setTitle(name);
        q.setMimeType(mimeOf(name, r.mime));
        q.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        q.setDestinationUri(Uri.fromFile(target));
        if (r.userAgent != null) q.addRequestHeader("User-Agent", r.userAgent);
        if (r.cookies != null) q.addRequestHeader("Cookie", r.cookies);
        return system.enqueue(q);
    }

    private void save(Store.Download d, InputStream body) {
        received.put(d, 0L);
        Http.IO.execute(() -> {
            String error = null;
            try (InputStream in = body; OutputStream out = new FileOutputStream(d.path)) {
                byte[] buf = new byte[65536];
                long total = 0, told = 0;
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    total += n;
                    if (total - told > 262144) {
                        told = total;
                        long t = total;
                        ui.post(() -> received.put(d, t));
                    }
                }
            } catch (Exception e) {
                Log.w("Monkey", "save", e);
                error = String.valueOf(e.getMessage());
            }
            String result = error;
            ui.post(() -> {
                received.remove(d);
                if (result != null) fail(d, result);
                else {
                    d.status = "complete";
                    done(d);
                }
            });
        });
    }

    private void fail(Store.Download d, String why) {
        Log.w("Monkey", "download failed: " + why);
        new File(d.path).delete();
        d.status = "failed";
        done(d);
    }

    /** Keeps data where other apps may read it once they are handed the address. */
    public static Uri share(Context c, String name, byte[] data) throws IOException {
        File dir = new File(c.getExternalFilesDir(null), "shared");
        dir.mkdirs();
        File f = new File(dir, name);
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(data);
        }
        return FileShare.address(c, f);
    }

    public static InputStream dataUrl(String url) throws IOException {
        int comma = url.indexOf(',');
        if (comma < 0) throw new IOException("Bad data address");
        String body = url.substring(comma + 1);
        return new ByteArrayInputStream(url.substring(0, comma).endsWith(";base64")
                ? Base64.decode(Uri.decode(body), Base64.DEFAULT) : Uri.decode(body).getBytes("UTF-8"));
    }

    private void done(Store.Download d) {
        store.saveDownloads();
        boolean ok = d.status.equals("complete");
        if (ok) MediaScannerConnection.scanFile(activity, new String[]{d.path}, null, null);
        if (panel != null && panel.isShowing()) {
            panel.refresh();
            return;
        }
        if (activity.isFinishing()) return;
        new Panel(activity, ok ? "Download complete" : "Download failed")
                .message(ok ? d.path : d.name)
                .rows(rows -> {
                    rows.add(new Panel.Row("Done", null));
                    if (ok) {
                        rows.add(new Panel.Row(isApk(d) ? "Install" : "Open", () -> open(d)));
                        rows.add(new Panel.Row("Delete", () -> delete(d)));
                    }
                }).show();
    }

    // ---- where files go ----

    File folder() {
        File base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File chosen = new File(store.downloadDir != null ? new File(store.downloadDir) : base, FOLDER);
        if (usable(chosen)) return chosen;
        chosen = new File(base, FOLDER);
        if (usable(chosen)) return chosen;
        File own = activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        return own != null && usable(own) ? own : null;
    }

    private static boolean usable(File dir) {
        return (dir.isDirectory() || dir.mkdirs()) && dir.canWrite();
    }

    static File freeFile(File dir, String name) {
        if (dir == null) return null;
        File f = new File(dir, name);
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name, end = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; f.exists(); i++) f = new File(dir, stem + "(" + i + ")" + end);
        return f;
    }

    void chooseFolder() {
        File base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        new Panel(activity, "Download location")
                .message("Now: " + folder())
                .rows(rows -> {
                    rows.add(new Panel.Row("Downloads", () -> setFolder(null)).subtitle(base.getPath()));
                    rows.add(new Panel.Row("A folder inside Downloads\u2026", () ->
                            new Panel(activity, "Folder name").input("For example MyFiles", "", false,
                                    t -> setFolder(new File(base, t.replaceAll("[\\\\/:*?\"<>|]", "_")).getPath()))
                                    .show()));
                    Extras extras = ((BrowserActivity) activity).extras;
                    if (extras != null) extras.addSticks(rows, this::setFolder);
                    if (extras != null) rows.add(new Panel.Row("Ask for a name each time", () -> extras.set("ask_name", !extras.on("ask_name")))
                            .value(BrowserActivity.onOff(extras.on("ask_name"))).stay());
                }).show();
    }

    private void setFolder(String path) {
        store.downloadDir = path;
        store.saveSettings();
        Ui.toast(activity, "Downloads will save to " + folder());
    }

    // ---- the list ----

    void show() {
        if (store.downloads.isEmpty()) {
            Ui.toast(activity, "No downloads yet");
            return;
        }
        panel = new Panel(activity, "Downloads").rows(this::fill);
        panel.show();
        ui.post(tick);
    }

    /** Progress is only polled while somebody is looking at it. */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (panel == null || !panel.isShowing()) return;
            for (Store.Download d : store.downloads) {
                if (d.status.equals("downloading")) {
                    panel.refresh();
                    ui.postDelayed(this, 700);
                    return;
                }
            }
        }
    };

    private void fill(List<Panel.Row> rows) {
        for (Store.Download d : store.downloads) {
            String state = d.status;
            if (state.equals("downloading")) state = progress(d);
            rows.add(new Panel.Row(d.name, () -> actions(d)).subtitle(d.path).value(state).stay());
        }
    }

    private String progress(Store.Download d) {
        long have, all = -1;
        if (d.id >= 0) {
            long[] s = systemStatus(d);
            if (s[0] == DownloadManager.STATUS_SUCCESSFUL) return d.status = "complete";
            if (s[0] == DownloadManager.STATUS_FAILED || s[0] < 0) return d.status = "failed";
            have = s[1];
            all = s[2];
        } else {
            Long r = received.get(d);
            have = r == null ? 0 : r;
        }
        return all > 0 ? have * 100 / all + "%" : Formatter.formatShortFileSize(activity, have);
    }

    /** Status, bytes so far and total size. */
    private long[] systemStatus(Store.Download d) {
        try (Cursor c = system.query(new DownloadManager.Query().setFilterById(d.id))) {
            if (c == null || !c.moveToFirst()) return new long[]{-1, 0, 0};
            return new long[]{
                    c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                    c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                    c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))};
        }
    }

    private void actions(Store.Download d) {
        new Panel(activity, d.name).message(d.path).rows(rows -> {
            if (d.status.equals("complete")) {
                rows.add(new Panel.Row(isApk(d) ? "Install" : "Open", () -> open(d)));
            }
            rows.add(new Panel.Row(d.status.equals("downloading") ? "Cancel download" : "Delete file", () -> delete(d)));
            rows.add(new Panel.Row("Remove from list", () -> forget(d)).subtitle("Keeps the file"));
        }).show();
    }

    private void delete(Store.Download d) {
        if (d.id >= 0) system.remove(d.id);
        new File(d.path).delete();
        forget(d);
        Ui.toast(activity, "Deleted: " + d.name);
    }

    private void forget(Store.Download d) {
        store.downloads.remove(d);
        store.saveDownloads();
        if (panel != null && panel.isShowing()) {
            if (store.downloads.isEmpty()) panel.dismiss();
            else panel.refresh();
        }
    }

    // ---- opening ----

    private static boolean isApk(Store.Download d) {
        return d.name.toLowerCase().endsWith(".apk");
    }

    private static String mimeOf(String name, String given) {
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(Urls.extension("https://x/" + name));
        if (m != null) return m;
        if (name.toLowerCase().endsWith(".apk")) return APK;
        return given != null && !given.isEmpty() ? given : "application/octet-stream";
    }

    private void open(Store.Download d) {
        File f = new File(d.path);
        if (!f.exists()) {
            Ui.toast(activity, "File not found");
            return;
        }
        try {
            if (isApk(d) && Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
                Ui.toast(activity, "Allow this browser to install apps, then try again");
                activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName())));
                return;
            }
            Uri uri = FileShare.address(activity, f);
            activity.startActivity(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, mimeOf(d.name, null))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (ActivityNotFoundException e) {
            Ui.toast(activity, "No app here can open this file");
        } catch (Exception e) {
            Log.w("Monkey", "open", e);
            Ui.toast(activity, "Unable to open the file");
        }
    }
}
