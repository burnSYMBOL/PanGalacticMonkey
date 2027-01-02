package com.example.tvbrowser;

import android.app.Application;

/** Gecko starts several processes of this app, and this runs first in each. */
public final class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        EngineColors.onProcessStart(this);
        com.example.tvbrowser.core.FileShare.sticks = true;
    }
}
