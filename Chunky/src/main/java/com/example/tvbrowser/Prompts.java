package com.example.tvbrowser;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;

import com.example.tvbrowser.core.Panel;
import com.example.tvbrowser.core.Ui;

import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSession.PromptDelegate;

import java.util.ArrayList;
import java.util.List;

/** Everything a page can ask, shown as remote-friendly panels. */
final class Prompts implements PromptDelegate {
    static final int PICK_FILE = 2;

    private final Activity activity;
    private FilePrompt filePrompt;
    private GeckoResult<PromptResponse> fileResult;

    Prompts(Activity a) { activity = a; }

    /** Shows a panel. Leaving it with Back always counts as "dismiss". */
    private GeckoResult<PromptResponse> show(BasePrompt p, Panel panel, GeckoResult<PromptResponse> r) {
        panel.setOnCancelListener(d -> { if (!p.isComplete()) r.complete(p.dismiss()); });
        // The page went away while the question was open.
        p.setDelegate(new PromptInstanceDelegate() {
            @Override public void onPromptDismiss(BasePrompt prompt) { panel.dismiss(); }
        });
        panel.show();
        return r;
    }

    private Panel panel(BasePrompt p, String message) {
        return new Panel(activity, p.title == null || p.title.isEmpty() ? "This page says" : p.title)
                .message(message == null || message.isEmpty() ? null : message);
    }

    private GeckoResult<PromptResponse> yesNo(BasePrompt p, String title, String message, String yes, String no,
                                              Answer onYes, Answer onNo) {
        GeckoResult<PromptResponse> r = new GeckoResult<>();
        return show(p, new Panel(activity, title).message(message).rows(rows -> {
            rows.add(new Panel.Row(yes, () -> r.complete(onYes.get())));
            rows.add(new Panel.Row(no, () -> r.complete(onNo.get())));
        }), r);
    }

    private interface Answer { PromptResponse get(); }

    @Override
    public GeckoResult<PromptResponse> onAlertPrompt(GeckoSession s, AlertPrompt p) {
        GeckoResult<PromptResponse> r = new GeckoResult<>();
        return show(p, panel(p, p.message)
                .rows(rows -> rows.add(new Panel.Row("OK", () -> r.complete(p.dismiss())))), r);
    }

    @Override
    public GeckoResult<PromptResponse> onButtonPrompt(GeckoSession s, ButtonPrompt p) {
        return yesNo(p, p.title == null || p.title.isEmpty() ? "This page asks" : p.title, p.message, "OK", "Cancel",
                () -> p.confirm(ButtonPrompt.Type.POSITIVE), () -> p.confirm(ButtonPrompt.Type.NEGATIVE));
    }

    @Override
    public GeckoResult<PromptResponse> onBeforeUnloadPrompt(GeckoSession s, BeforeUnloadPrompt p) {
        return yesNo(p, "Leave this page?", "What you typed may not be saved.", "Leave", "Stay",
                () -> p.confirm(AllowOrDeny.ALLOW), () -> p.confirm(AllowOrDeny.DENY));
    }

    @Override
    public GeckoResult<PromptResponse> onRepostConfirmPrompt(GeckoSession s, RepostConfirmPrompt p) {
        return yesNo(p, "Send the form again?", null, "Send again", "Cancel",
                () -> p.confirm(AllowOrDeny.ALLOW), () -> p.confirm(AllowOrDeny.DENY));
    }

    @Override
    public GeckoResult<PromptResponse> onPopupPrompt(GeckoSession s, PopupPrompt p) {
        // Only asked for windows the user did not click for, which are nearly always adverts.
        return GeckoResult.fromValue(p.confirm(AllowOrDeny.DENY));
    }

    private GeckoResult<PromptResponse> typed(BasePrompt p, String message, String hint, String value, TextAnswer a) {
        GeckoResult<PromptResponse> r = new GeckoResult<>();
        Panel panel = panel(p, message);
        panel.input(hint, value, false, t -> r.complete(a.get(t))).allowEmpty();
        panel.rows(rows -> {
            rows.add(new Panel.Row("OK", panel::submitText).stay());
            rows.add(new Panel.Row("Cancel", () -> r.complete(p.dismiss())));
        });
        return show(p, panel, r);
    }

    private interface TextAnswer { PromptResponse get(String text); }

    @Override
    public GeckoResult<PromptResponse> onTextPrompt(GeckoSession s, TextPrompt p) {
        return typed(p, p.message, "", p.defaultValue, p::confirm);
    }

    @Override
    public GeckoResult<PromptResponse> onColorPrompt(GeckoSession s, ColorPrompt p) {
        return typed(p, "Color", "#rrggbb", p.defaultValue, p::confirm);
    }

    @Override
    public GeckoResult<PromptResponse> onDateTimePrompt(GeckoSession s, DateTimePrompt p) {
        String hint;
        switch (p.type) {
            case DateTimePrompt.Type.DATE: hint = "2026-12-31"; break;
            case DateTimePrompt.Type.MONTH: hint = "2026-12"; break;
            case DateTimePrompt.Type.WEEK: hint = "2026-W52"; break;
            case DateTimePrompt.Type.TIME: hint = "18:30"; break;
            default: hint = "2026-12-31T18:30";
        }
        return typed(p, "Write it like " + hint, hint, p.defaultValue, p::confirm);
    }

    @Override
    public GeckoResult<PromptResponse> onAuthPrompt(GeckoSession s, AuthPrompt p) {
        GeckoResult<PromptResponse> r = new GeckoResult<>();
        if ((p.authOptions.flags & AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD) != 0) {
            return askPassword(p, r, "Password", p::confirm);
        }
        Panel name = panel(p, p.message);
        name.input("User name", p.authOptions.username, false,
                user -> askPassword(p, r, "Password for " + user, pass -> p.confirm(user, pass)));
        name.rows(rows -> {
            rows.add(new Panel.Row("Next", name::submitText).stay());
            rows.add(new Panel.Row("Cancel", () -> r.complete(p.dismiss())));
        });
        return show(p, name, r);
    }

    private GeckoResult<PromptResponse> askPassword(AuthPrompt p, GeckoResult<PromptResponse> r, String title, TextAnswer a) {
        Panel panel = new Panel(activity, title).message(p.message);
        panel.input("Password", "", false, t -> r.complete(a.get(t))).allowEmpty().password();
        panel.rows(rows -> {
            rows.add(new Panel.Row("Sign in", panel::submitText).stay());
            rows.add(new Panel.Row("Cancel", () -> r.complete(p.dismiss())));
        });
        return show(p, panel, r);
    }

    @Override
    public GeckoResult<PromptResponse> onChoicePrompt(GeckoSession s, ChoicePrompt p) {
        GeckoResult<PromptResponse> r = new GeckoResult<>();
        List<ChoicePrompt.Choice> all = new ArrayList<>(), chosen = new ArrayList<>();
        flatten(p.choices, all);
        int first = 0;
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).selected) {
                chosen.add(0, all.get(i));
                first = i;
            }
        }
        boolean many = p.type == ChoicePrompt.Type.MULTIPLE;
        Panel panel = new Panel(activity, p.title == null || p.title.isEmpty() ? "Choose" : p.title).message(p.message);
        panel.select(first).rows(rows -> {
            for (ChoicePrompt.Choice c : all) {
                if (c.items != null) {
                    rows.add(new Panel.Row("\u2014 " + c.label, null).stay());
                } else if (c.disabled || c.separator) {
                    rows.add(new Panel.Row(c.label, null).value("not available").stay());
                } else if (many) {
                    rows.add(new Panel.Row(c.label, () -> {
                        if (!chosen.remove(c)) chosen.add(c);
                    }).value(chosen.contains(c) ? "\u2713" : " ").stay());
                } else {
                    rows.add(new Panel.Row(c.label, () -> r.complete(p.confirm(c))).value(c.selected ? "\u25CF" : null));
                }
            }
            if (many) rows.add(new Panel.Row("Done", () ->
                    r.complete(p.confirm(chosen.toArray(new ChoicePrompt.Choice[0])))));
        });
        return show(p, panel, r);
    }

    private static void flatten(ChoicePrompt.Choice[] from, List<ChoicePrompt.Choice> to) {
        for (ChoicePrompt.Choice c : from) {
            to.add(c);
            if (c.items != null) flatten(c.items, to);
        }
    }

    @Override
    public GeckoResult<PromptResponse> onFilePrompt(GeckoSession s, FilePrompt p) {
        filePrompt = p;
        fileResult = new GeckoResult<>();
        try {
            activity.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_FILE);
        } catch (ActivityNotFoundException e) {
            Ui.toast(activity, "This device has no file picker");
            return GeckoResult.fromValue(p.dismiss());
        }
        return fileResult;
    }

    void filePicked(Uri uri) {
        if (filePrompt == null) return;
        fileResult.complete(uri == null ? filePrompt.dismiss() : filePrompt.confirm(activity, uri));
        filePrompt = null;
    }
}
