package com.example.tvbrowser.core;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.widget.ImageButton;

/** An add-on's own button in the bar. Its picture keeps its colours, and a count can sit in its corner. */
public final class PinnedButton extends ImageButton {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    /** One of the two that an upright phone has room for. The others are in its menu. */
    boolean first;
    private String badge = "";
    private int back, text;

    PinnedButton(Context c) {
        super(c);
        int x = Ui.dp(c, 10), y = Ui.dp(c, Kind.TOUCH ? 9 : 6);
        setPadding(x, y, x, y);
        setScaleType(ScaleType.FIT_CENTER);
        paint.setTextSize(Ui.dp(c, 9));
        paint.setFakeBoldText(true);
        paint.setTextAlign(Paint.Align.CENTER);
    }

    /** The bar colours its own icons this way. An add-on's would become a blot. */
    @Override public void setImageTintList(ColorStateList ignored) { }

    public void badge(String words, int background, int ink) {
        String now = words == null ? "" : words;
        if (now.equals(badge) && background == back && ink == text) return;
        badge = now;
        back = background;
        text = ink;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (badge.isEmpty()) return;
        float high = Ui.dp(getContext(), 12), wide = Math.max(high, paint.measureText(badge) + high / 2);
        float right = getWidth() - Ui.dp(getContext(), 3), bottom = getHeight() - Ui.dp(getContext(), 3);
        box.set(right - wide, bottom - high, right, bottom);
        paint.setColor(back);
        c.drawRoundRect(box, high / 3, high / 3, paint);
        paint.setColor(text);
        c.drawText(badge, box.centerX(), box.centerY() - (paint.ascent() + paint.descent()) / 2, paint);
    }
}
