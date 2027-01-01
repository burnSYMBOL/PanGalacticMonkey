package com.example.tvbrowser;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;

import com.example.tvbrowser.core.Panel;
import com.example.tvbrowser.core.Tab;

import java.util.Map;
import java.util.WeakHashMap;

/** Small pictures of the open pages, for the list of tabs. Off until someone wants them, in memory only, never on disk. */
final class TabPictures {
    private static final int WIDTH = 320;

    private final MainActivity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());
    /** About 120 KB each. They go when their tab does. */
    private final Map<Tab, Bitmap> pictures = new WeakHashMap<>();

    private Runnable later = () -> { };

    TabPictures(MainActivity a) { activity = a; }

    private android.content.SharedPreferences prefs() { return activity.getSharedPreferences("chunky", 0); }
    private boolean on() { return prefs().getBoolean("tab_pictures", false); }

    Bitmap of(Tab t) { return pictures.get(t); }

    Panel.Row choice() {
        return new Panel.Row("Pictures of the tabs", () -> {
            boolean now = !on();
            prefs().edit().putBoolean("tab_pictures", now).apply();
            pictures.clear();
            if (now) activity.tabs();
        }).subtitle("Shows what each page looks like. Uses a little memory").value(on() ? "ON" : "OFF");
    }

    /** A page that has just come in still changes for a moment. */
    void pageDone(GeckoTab t) {
        if (!on()) return;
        handler.removeCallbacks(later);
        later = () -> { if (activity.front() == t) take(t, () -> { }); };
        handler.postDelayed(later, 1500);
    }

    /** Takes one now, then goes on. Gecko has 400 ms for it. */
    void take(GeckoTab t, Runnable then) {
        if (!on() || !t.canPicture()) {
            then.run();
            return;
        }
        boolean[] gone = {false};
        Runnable once = () -> {
            if (gone[0]) return;
            gone[0] = true;
            then.run();
        };
        t.picture(WIDTH).accept(b -> {
            if (b != null && on()) pictures.put(t, b.copy(Bitmap.Config.RGB_565, false));
            once.run();
        }, e -> once.run());
        handler.postDelayed(once, 400);
    }
}
