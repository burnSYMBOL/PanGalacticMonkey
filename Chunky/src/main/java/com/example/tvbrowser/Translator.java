package com.example.tvbrowser;

import android.util.Log;

import com.example.tvbrowser.core.Panel;
import com.example.tvbrowser.core.Store;
import com.example.tvbrowser.core.Ui;

import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.TranslationsController.Language;
import org.mozilla.geckoview.TranslationsController.RuntimeTranslation;
import org.mozilla.geckoview.TranslationsController.SessionTranslation;
import org.mozilla.geckoview.TranslationsController.SessionTranslation.TranslationOptions;

import java.util.List;
import java.util.Locale;

/**
 * Firefox's own translator. It works on this device and sends no page to anyone; only the languages are downloaded,
 * from Mozilla, once each. Off until someone turns it on, because it takes memory.
 */
final class Translator {
    private final MainActivity activity;
    private final Store store;

    Translator(MainActivity a, Store s) {
        activity = a;
        store = s;
    }

    Panel.Row row(GeckoTab t) {
        if (!store.translates()) {
            return new Panel.Row("Translate on this device", this::offer)
                    .subtitle("Nothing is sent, but it takes memory").value("OFF");
        }
        return new Panel.Row("Translate on this device\u2026", () -> show(t)).value(t.translated ? "ON" : null);
    }

    private void offer() {
        RuntimeTranslation.isTranslationsEngineSupported().accept(can -> {
            if (Boolean.TRUE.equals(can)) Panel.ask(activity, "Turn on translation?",
                    "Pages are translated on this device and sent to nobody. Each language is a download of about 20 to 60 MB, once."
                            + " It needs extra memory, so leave it off on small sticks.", "Turn on", () -> turn(true));
            else new Panel(activity, "Not on this device").message("Firefox's translator needs a 64-bit device and the 64-bit download of Chunky.")
                    .rows(rows -> rows.add(new Panel.Row("OK", null))).show();
        }, e -> failed("support", e));
    }

    private void turn(boolean on) {
        store.setTranslates(on);
        Engine.translate(on).accept(done -> {
            Ui.toast(activity, on ? "Now choose \"Translate on this device\" in the menu" : "Translation is off");
            activity.reloadPage(); // Gecko looks at a page's language while it loads
        }, e -> failed("switch", e));
    }

    private static String mine(Store s) {
        String l = s.translateTo();
        return l == null ? Locale.getDefault().getLanguage() : l;
    }

    private void show(GeckoTab t) {
        RuntimeTranslation.listSupportedLanguages().accept(all -> {
            if (all == null || all.toLanguages == null || all.fromLanguages == null) {
                Ui.toast(activity, "The list of languages can't be loaded right now");
                return;
            }
            String to = mine(store), known = name(all.toLanguages, to) == null ? "en" : to;
            String from = t.language != null && name(all.fromLanguages, t.language) != null ? t.language : null;
            new Panel(activity, "Translate").message(known.equals(from) ? "This page is already in " + name(all.toLanguages, known) : null).rows(rows -> {
                if (t.translated) rows.add(new Panel.Row("Show the original", () -> original(t)));
                if (from == null) {
                    rows.add(new Panel.Row("Choose the page's language\u2026", () -> choose("The page is in", all.fromLanguages,
                            l -> translate(t, l, known, name(all.toLanguages, known)))));
                } else if (!from.equals(known)) {
                    rows.add(new Panel.Row("Translate to " + name(all.toLanguages, known), () ->
                            translate(t, from, known, name(all.toLanguages, known))).subtitle("From " + name(all.fromLanguages, from)));
                }
                rows.add(new Panel.Row("Translate to another language\u2026", () -> choose("Translate to", all.toLanguages, l -> {
                    store.setTranslateTo(l);
                    if (from != null && !from.equals(l)) translate(t, from, l, name(all.toLanguages, l));
                    else show(t);
                })));
                rows.add(new Panel.Row("Turn off", () -> turn(false)).subtitle("Gives the memory back"));
            }).show();
        }, e -> failed("languages", e));
    }

    private interface Chosen { void on(String code); }

    private void choose(String title, List<Language> from, Chosen then) {
        new Panel(activity, title).rows(rows -> {
            for (Language l : from) rows.add(new Panel.Row(l.localizedDisplayName, () -> then.on(l.code)));
        }).show();
    }

    private static String name(List<Language> in, String code) {
        for (Language l : in) if (l.code.equals(code)) return l.localizedDisplayName;
        return null;
    }

    private void translate(GeckoTab t, String from, String to, String name) {
        RuntimeTranslation.checkPairDownloadSize(from, to).accept(bytes -> {
            if (bytes == null || bytes == 0) start(t, from, to, name);
            else Panel.ask(activity, "Download the language?", bytes / 1_000_000 + " MB from Mozilla, only this once.", "Download",
                    () -> start(t, from, to, name));
        }, e -> failed("size", e));
    }

    private void start(GeckoTab t, String from, String to, String name) {
        SessionTranslation s = t.session.getSessionTranslation();
        if (s == null) return;
        Ui.toast(activity, "Translating to " + name + "\u2026");
        s.translate(from, to, new TranslationOptions.Builder().downloadModel(true).build()).accept(done -> t.translated = true, e -> failed("translate", e));
    }

    private void original(GeckoTab t) {
        GeckoResult<Void> r = t.session.getSessionTranslation().restoreOriginalPage();
        r.accept(done -> t.translated = false, e -> failed("original", e));
    }

    private void failed(String what, Throwable e) {
        Log.w("Monkey", "translator: " + what, e);
        Ui.toast(activity, "The translator can't do this right now");
    }
}
