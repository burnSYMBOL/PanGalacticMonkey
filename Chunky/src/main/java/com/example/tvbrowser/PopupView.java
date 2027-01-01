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

    PopupView(Context c, Runnable close) {
        super(c);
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
        lp.width = Math.min(Ui.dp(getContext(), 360), MeasureSpec.getSize(w) - 2 * gap);
        // The bar pushes this view down without making it shorter.
        lp.height = Math.min(Ui.dp(getContext(), 600), MeasureSpec.getSize(h) - Ui.dp(getContext(), 52) - 2 * gap);
        lp.setMargins(gap, gap, gap, gap);
        super.onMeasure(w, h);
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) close.run();
        return true;
    }
}
