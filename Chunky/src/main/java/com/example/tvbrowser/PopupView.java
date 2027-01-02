package com.example.tvbrowser;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Outline;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

import com.example.tvbrowser.core.Ui;

/**
 * An add-on's pop-up, as a card over the page it belongs to, so that what it changes can be seen at once. As large as
 * the page itself, because the remote's cursor counts from that corner. A press beside the card closes it.
 */
final class PopupView extends FrameLayout {
    final PageView page;
    private final Runnable close;

    private final float scale;
    private final boolean moves;
    /** How much of the card is below the screen. */
    private float below;

    /** @param moves the cursor can bring up the lower part of a large card; otherwise the add-on's page is made shorter */
    PopupView(Context c, int percent, boolean moves, Runnable close) {
        super(c);
        this.moves = moves;
        scale = percent / 100f;
        this.close = close;
        page = new PageView(c);
        page.setViewBackend(org.mozilla.geckoview.GeckoView.BACKEND_TEXTURE_VIEW); // a second SurfaceView would hide behind the first
        page.setAutofillEnabled(false);
        page.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dp(c, 14)); }
        });
        page.setClipToOutline(true);
        page.setElevation(Ui.dp(c, 12));
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        addView(page, new LayoutParams(-1, -1, Gravity.TOP | Gravity.END));
    }

    @Override
    protected void onMeasure(int w, int h) {
        int gap = Ui.dp(getContext(), 8);
        LayoutParams lp = (LayoutParams) page.getLayoutParams();
        // Add-ons choose their own size, so a larger view alone would only add empty room. It is drawn larger instead.
        lp.width = (int) Math.min(Ui.dp(getContext(), 360), (MeasureSpec.getSize(w) - 2 * gap) / scale);
        // The bar pushes this view down without making it shorter.
        int room = MeasureSpec.getSize(h) - Ui.dp(getContext(), 52) - 2 * gap;
        // Some add-ons cut off what doesn't fit and can't scroll, so they keep the height they have at 100%.
        lp.height = (int) Math.min(Ui.dp(getContext(), 600), moves ? room : room / scale);
        below = Math.max(0, lp.height * scale - room);
        page.setTranslationY(Math.max(-below, page.getTranslationY()));
        page.setPivotX(lp.width);
        page.setPivotY(0);
        page.setScaleX(scale);
        page.setScaleY(scale);
        lp.setMargins(gap, gap, gap, gap);
        super.onMeasure(w, h);
    }

    /** Where a point of this view is on the add-on's own page. */
    float pageX(float x) { return (x - page.getLeft() - page.getWidth() * (1 - scale)) / scale; }
    float pageY(float y) { return (y - page.getTop() - page.getTranslationY()) / scale; }

    /** Moves a card that is taller than the screen. False once it is at its end, then the page in it scrolls. */
    boolean pan(float dy) {
        float from = page.getTranslationY(), to = Math.max(-below, Math.min(0, from - dy));
        page.setTranslationY(to);
        return to != from;
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) close.run();
        return true;
    }
}
