package com.example.tvbrowser;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.print.PrintManager;
import android.util.Log;

import com.example.tvbrowser.core.Downloads;
import com.example.tvbrowser.core.Http;
import com.example.tvbrowser.core.Panel;
import com.example.tvbrowser.core.Tab;
import com.example.tvbrowser.core.Ui;
import com.example.tvbrowser.core.Urls;

import org.mozilla.geckoview.GeckoViewPrintDocumentAdapter;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** Takes a page out of the browser: as a PDF, on paper, or onto the home screen. And a picture onto the clipboard. */
final class PageFiles {
    private final MainActivity activity;

    PageFiles(MainActivity a) { activity = a; }

    void addRows(List<Panel.Row> rows, GeckoTab t) {
        if (!t.url.startsWith("http")) return;
        boolean home = shortcuts() != null && shortcuts().isRequestPinShortcutSupported();
        rows.add(new Panel.Row(canPrint() || home ? "Save or print this page\u2026" : "Save as PDF", canPrint() || home ? () -> choose(t) : () -> pdf(t)));
    }

    private ShortcutManager shortcuts() { return activity.getSystemService(ShortcutManager.class); }
    private boolean canPrint() {
        return activity.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PRINTING) && activity.getSystemService(Context.PRINT_SERVICE) != null;
    }

    void choose(GeckoTab t) {
        if (!canPrint() && (shortcuts() == null || !shortcuts().isRequestPinShortcutSupported())) {
            pdf(t);
            return;
        }
        new Panel(activity, t.title.isEmpty() ? "This page" : t.title).rows(rows -> {
            rows.add(new Panel.Row("Save as PDF", () -> pdf(t)));
            if (canPrint()) rows.add(new Panel.Row("Print\u2026", () -> print(t)));
            if (shortcuts() != null && shortcuts().isRequestPinShortcutSupported()) {
                rows.add(new Panel.Row("Put on the home screen\u2026", () -> new Panel(activity, "Name").input("Name", t.title, false, name -> pin(t.url, name)).show()));
            }
            rows.add(new Panel.Row("Close", null));
        }).show();
    }

    private interface Pdf { void on(InputStream in); }

    private void make(GeckoTab t, Pdf then) {
        Ui.toast(activity, "Making the PDF\u2026");
        t.session.saveAsPdf().accept(in -> {
            if (in != null) then.on(in);
            else Ui.toast(activity, "This page can't be saved");
        }, e -> {
            Log.w("Monkey", "pdf", e);
            Ui.toast(activity, "This page can't be saved");
        });
    }

    void pdf(GeckoTab t) { make(t, in -> save(t, in)); }

    private void save(GeckoTab t, InputStream in) {
        Tab.DownloadRequest r = new Tab.DownloadRequest();
        r.url = t.url;
        String name = (t.title.isEmpty() ? Urls.host(t.url) : t.title).replaceAll("[\\\\/:*?\"<>|;\\x00-\\x1f]", " ").replaceAll("\\s+", " ").trim();
        r.disposition = "filename=\"" + Uri.encode(name.length() > 80 ? name.substring(0, 80).trim() : name, " ") + ".pdf\"";
        r.mime = "application/pdf";
        r.body = in;
        activity.onDownload(t, r);
    }

    void print(GeckoTab t) { make(t, in -> paper(t, in)); }

    /** A page asked for it itself, with its own Print button. */
    void paper(GeckoTab t, InputStream in) {
        if (!canPrint()) {
            save(t, in);
            return;
        }
        ((PrintManager) activity.getSystemService(Context.PRINT_SERVICE)).print(t.title.isEmpty() ? "Page" : t.title, new GeckoViewPrintDocumentAdapter(in, activity), null);
    }

    private void pin(String url, String name) {
        Intent open = new Intent(Intent.ACTION_VIEW, Uri.parse(url), activity, MainActivity.class);
        Http.IO.execute(() -> {
            Bitmap b = activity.siteIcon(url);
            ShortcutInfo s = new ShortcutInfo.Builder(activity, "page-" + Integer.toHexString(url.hashCode())).setShortLabel(name).setIntent(open)
                    .setIcon(b != null ? Icon.createWithBitmap(b) : Icon.createWithResource(activity, R.drawable.ic_launcher)).build();
            activity.runOnUiThread(() -> shortcuts().requestPinShortcut(s, null));
        });
    }

    /** With the page's own cookies, like a download. */
    void copyPicture(String address, Downloads.Fetcher fetcher) {
        Downloads.Got got = (in, error) -> {
            if (in == null) {
                failed(error);
                return;
            }
            Http.IO.execute(() -> {
                try {
                    byte[] data = Http.bytes(in, 30_000_000);
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(data, 0, data.length, o);
                    if (o.outWidth <= 0) throw new IOException("not a picture");
                    Uri at = Downloads.share(activity, "copied picture." + String.valueOf(o.outMimeType).replaceAll(".*/", "").replace("jpeg", "jpg"), data);
                    activity.runOnUiThread(() -> {
                        ((ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newUri(activity.getContentResolver(), "Picture", at));
                        Ui.toast(activity, "Picture copied");
                    });
                } catch (IOException | RuntimeException e) {
                    failed(String.valueOf(e.getMessage()));
                }
            });
        };
        try {
            if (address.startsWith("data:")) got.data(Downloads.dataUrl(address), null);
            else fetcher.fetch(address, got);
        } catch (Exception e) {
            failed(String.valueOf(e.getMessage()));
        }
    }

    private void failed(String why) {
        Log.w("Monkey", "copy picture: " + why);
        activity.runOnUiThread(() -> Ui.toast(activity, "That picture can't be copied"));
    }
}
