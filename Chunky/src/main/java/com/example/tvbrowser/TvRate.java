package com.example.tvbrowser;

import android.app.Activity;
import android.view.Display;
import android.view.WindowManager;

import com.example.tvbrowser.core.RefreshRate;

import java.util.ArrayList;
import java.util.List;

/** Asks the TV for another refresh rate while a video is full screen. Many TVs go black for a second meanwhile. */
final class TvRate {
    private TvRate() {}

    static void fit(Activity a, float fps) {
        Display d = a.getWindowManager().getDefaultDisplay();
        Display.Mode now = d.getMode();
        List<Display.Mode> same = new ArrayList<>(); // never another resolution
        for (Display.Mode m : d.getSupportedModes()) {
            if (m.getPhysicalWidth() == now.getPhysicalWidth() && m.getPhysicalHeight() == now.getPhysicalHeight()) same.add(m);
        }
        float[] rates = new float[same.size()];
        for (int i = 0; i < rates.length; i++) rates[i] = same.get(i).getRefreshRate();
        int best = RefreshRate.pick(fps, now.getRefreshRate(), rates);
        if (best >= 0) use(a, same.get(best).getModeId());
    }

    static void reset(Activity a) { use(a, 0); }

    private static void use(Activity a, int mode) {
        WindowManager.LayoutParams p = a.getWindow().getAttributes();
        if (p.preferredDisplayModeId == mode) return;
        p.preferredDisplayModeId = mode;
        a.getWindow().setAttributes(p);
    }
}
