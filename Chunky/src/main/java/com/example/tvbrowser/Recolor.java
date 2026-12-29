package com.example.tvbrowser;

import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.view.TextureView;

import com.example.tvbrowser.core.VideoColors;

/**
 * Puts the colors of a full-screen video right while Android draws Gecko's finished picture, so Gecko can show the
 * video without a filter of its own. Everything in the picture changes, so the colored parts of a player's buttons
 * look wrong. White, gray and black stay as they are.
 */
final class Recolor {
    private Recolor() {}

    /** True when the picture is now being recolored. */
    static boolean start(PageView view) {
        if (view.texture() != null) return true;
        view.useTexture();
        TextureView t = view.texture();
        if (t == null) return false;
        t.setSurfaceTextureListener(new Quiet(t.getSurfaceTextureListener()));
        Paint p = new Paint();
        p.setColorFilter(new ColorMatrixColorFilter(VideoColors.matrix()));
        t.setLayerPaint(p);
        return true;
    }

    static void stop(PageView view) { view.useSurface(); }

    /** GeckoView's own listener gives Gecko a new surface, and stops it to do so, after every single frame. */
    private static final class Quiet implements TextureView.SurfaceTextureListener {
        private final TextureView.SurfaceTextureListener gecko;

        Quiet(TextureView.SurfaceTextureListener gecko) { this.gecko = gecko; }

        @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { gecko.onSurfaceTextureAvailable(s, w, h); }
        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { gecko.onSurfaceTextureSizeChanged(s, w, h); }
        @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return gecko.onSurfaceTextureDestroyed(s); }
        @Override public void onSurfaceTextureUpdated(SurfaceTexture s) { }
    }
}
