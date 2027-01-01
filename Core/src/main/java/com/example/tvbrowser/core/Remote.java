package com.example.tvbrowser.core;

import android.content.pm.ApplicationInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.View;

/**
 * Turns held D-pad keys into smooth cursor movement and edge scrolling.
 *
 * <p>Speed is measured in time, not frames, so it feels the same on a 30 fps stick and a 60 fps
 * box. The frame callback only exists while a key is held.
 */
final class Remote implements Choreographer.FrameCallback {
    interface Screen {
        void scrollPage(float x, float y, float dx, float dy);
        void cursorMoved(float x, float y);
        /** Up was pressed with the cursor already at the top of the screen. */
        void pushedTop();
        void pushedBottom();
    }

    private static final long HIDE_AFTER_MS = 10_000;
    private static final float RAMP_SECONDS = 0.6f, TOP_MULTIPLIER = 3f;
    private static final int UP = 1, DOWN = 2, LEFT = 4, RIGHT = 8;

    private final CursorView cursor;
    private final Screen screen;
    private final Store store;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hide = this::hide;

    /** Test builds report where the cursor stopped, so a script can steer it with key presses. */
    private final boolean report;
    private final float density;

    private int held;
    private boolean running;
    private long lastFrame;
    private float heldFor;
    float x = -1, y = -1;
    private int width, height;

    Remote(CursorView cursor, Screen screen, Store store) {
        this.cursor = cursor;
        this.screen = screen;
        this.store = store;
        density = cursor.getResources().getDisplayMetrics().density;
        report = (cursor.getContext().getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    void setBounds(int w, int h) {
        if (w == 0 || h == 0) return;
        if (x < 0) {
            x = w / 2f;
            y = h / 2f;
        }
        width = w;
        height = h;
        x = Math.min(x, w);
        y = Math.min(y, h);
        cursor.moveTo(x, y);
    }

    private static int bit(int key) {
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_UP: return UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return RIGHT;
            default: return 0;
        }
    }

    void key(KeyEvent e) {
        int b = bit(e.getKeyCode());
        if (e.getAction() == KeyEvent.ACTION_UP) {
            held &= ~b;
            return;
        }
        wake();
        if (e.getRepeatCount() > 0) return;
        if (b == UP && y <= 0) screen.pushedTop();
        if (b == DOWN && y >= height) screen.pushedBottom();
        if (held == 0) heldFor = 0;
        held |= b;
        // The first step happens now, so even the quickest tap moves the cursor.
        step(1 / 60f);
        if (!running) {
            running = true;
            lastFrame = 0;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    /**
     * Forgets held keys. Called whenever the keyboard, a menu or another app takes over, because
     * the key-up event will go there and would never arrive here.
     */
    void stop() {
        held = 0;
    }

    @Override
    public void doFrame(long now) {
        if (held == 0) {
            running = false;
            if (report) Log.d("MonkeyCursor", (int) x + " " + (int) y);
            return;
        }
        // After a stall, move as if one slow frame passed rather than jumping across the screen.
        if (lastFrame != 0) step(Math.min((now - lastFrame) / 1e9f, 0.05f));
        lastFrame = now;
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void step(float dt) {
        heldFor += dt;
        float ramp = Math.min(1, heldFor / RAMP_SECONDS);
        float move = store.cursorSpeed * 60 * (1 + ramp * (TOP_MULTIPLIER - 1)) * dt;
        float scroll = store.scrollSpeed * density * 60 * (0.4f + 0.6f * ramp) * dt;
        float dx = 0, dy = 0, nx = x, ny = y;
        if ((held & UP) != 0) { if (y <= 0) dy = -scroll; else ny = Math.max(0, y - move); }
        if ((held & DOWN) != 0) { if (y >= height) dy = scroll; else ny = Math.min(height, y + move); }
        if ((held & LEFT) != 0) { if (x <= 0) dx = -scroll; else nx = Math.max(0, x - move); }
        if ((held & RIGHT) != 0) { if (x >= width) dx = scroll; else nx = Math.min(width, x + move); }
        if (nx != x || ny != y) {
            x = nx;
            y = ny;
            cursor.moveTo(x, y);
            screen.cursorMoved(x, y);
        }
        if (dx != 0 || dy != 0) screen.scrollPage(x, y, dx, dy);
    }

    /** Moved from a phone. At the edge of the screen it scrolls, as with the remote. */
    void nudge(float dx, float dy) {
        wake();
        float nx = Math.max(0, Math.min(width, x + dx)), ny = Math.max(0, Math.min(height, y + dy));
        float restX = x + dx - nx, restY = y + dy - ny;
        x = nx;
        y = ny;
        cursor.moveTo(x, y);
        screen.cursorMoved(x, y);
        if (y <= 0 && restY < 0) screen.pushedTop();
        if (restX != 0 || restY != 0) screen.scrollPage(x, y, restX, restY);
    }

    /** Shows the cursor and restarts the countdown to hiding it. */
    void wake() {
        if (Kind.TOUCH || !store.cursorMode) return;
        if (cursor.getVisibility() != View.VISIBLE) cursor.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hide);
        if (store.cursorAutoHide) handler.postDelayed(hide, HIDE_AFTER_MS);
    }

    void hide() {
        handler.removeCallbacks(hide);
        cursor.setVisibility(View.INVISIBLE);
    }

    void close() {
        stop();
        handler.removeCallbacksAndMessages(null);
        Choreographer.getInstance().removeFrameCallback(this);
    }
}
