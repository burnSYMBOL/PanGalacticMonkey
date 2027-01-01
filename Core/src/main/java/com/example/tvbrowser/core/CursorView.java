package com.example.tvbrowser.core;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * The on-screen pointer. It is a small view that is moved with a translation, so a frame of
 * movement never redraws anything: the GPU just places the same tiny picture somewhere else.
 */
final class CursorView extends View {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int size;

    CursorView(Context c) {
        super(c);
        size = Ui.dp(c, 28);
        fill.setColor(0xA0FFFFFF);
        ring.setColor(0xD0000000);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.dp(c, 1.5f));
        dot.setColor(Ui.BLACK);
        setFocusable(false);
    }

    /** @param color 0 for the usual white */
    void look(int percent, int color) {
        float x = getTranslationX() + size / 2f, y = getTranslationY() + size / 2f;
        size = Ui.dp(getContext(), 28 * percent / 100f);
        fill.setColor(color == 0 ? 0xA0FFFFFF : color & 0xFFFFFF | 0xD0000000);
        ring.setStrokeWidth(Ui.dp(getContext(), 1.5f * percent / 100f));
        requestLayout();
        invalidate();
        moveTo(x, y);
    }

    void moveTo(float x, float y) {
        setTranslationX(x - size / 2f);
        setTranslationY(y - size / 2f);
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float c = size / 2f, r = c - ring.getStrokeWidth();
        canvas.drawCircle(c, c, r, fill);
        canvas.drawCircle(c, c, r, ring);
        canvas.drawCircle(c, c, r / 6f, dot);
    }
}
