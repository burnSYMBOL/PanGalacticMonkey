package com.example.tvbrowser;

import android.content.Context;
import android.os.Build;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.TextureView;

import org.mozilla.gecko.SurfaceViewWrapper;
import org.mozilla.geckoview.GeckoView;

/**
 * GeckoView, able to go back to its SurfaceView. GeckoView 162 listens only to the first SurfaceView it makes, so
 * after a change of backend and back, Gecko never hears of the new surface and stops drawing for good, in every tab.
 */
class PageView extends GeckoView {
    private boolean swapping;

    PageView(Context c) { super(c); }

    /** True while one surface makes way for another. GeckoView then calls the page hidden, and YouTube would pause. */
    boolean isSwapping() { return swapping; }

    private void swapTo(int backend) {
        swapping = true;
        setViewBackend(backend);
        swapping = false;
    }

    /** The TextureView Gecko draws in now, or null. */
    TextureView texture() { return child(TextureView.class); }

    void useTexture() {
        if (texture() == null) swapTo(BACKEND_TEXTURE_VIEW);
    }

    void useSurface() {
        if (texture() == null) return;
        swapTo(BACKEND_SURFACE_VIEW);
        SurfaceView now = child(SurfaceView.class);
        if (now != null) now.getHolder().addCallback(new Tell(now));
    }

    private <T> T child(Class<T> kind) {
        for (int i = 0; i < getChildCount(); i++) {
            if (kind.isInstance(getChildAt(i))) return kind.cast(getChildAt(i));
        }
        return null;
    }

    /** Does what GeckoView does for its first SurfaceView. */
    private final class Tell implements SurfaceHolder.Callback {
        private final SurfaceView of;
        private final SurfaceViewWrapper.Listener gecko = (SurfaceViewWrapper.Listener) (Object) mDisplay;

        Tell(SurfaceView of) { this.of = of; }

        @Override public void surfaceCreated(SurfaceHolder h) { }

        @Override
        public void surfaceChanged(SurfaceHolder h, int format, int width, int height) {
            if (of.getParent() != PageView.this) return;
            gecko.onSurfaceChanged(h.getSurface(), Build.VERSION.SDK_INT >= 29 ? of.getSurfaceControl() : null, width, height);
        }

        @Override
        public void surfaceDestroyed(SurfaceHolder h) {
            // A SurfaceView already replaced was reported by GeckoView itself, and the new surface may be in use.
            if (of.getParent() == PageView.this) gecko.onSurfaceDestroyed();
        }
    }
}
