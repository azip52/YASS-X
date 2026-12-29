package com.whiteyun.screenshot;

import android.app.Application;

public final class ScreenshotApp extends Application {
    private static ScreenshotApp instance;

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
    }

    static String text(int resource, Object... args) {
        return instance.getString(resource, args);
    }
}
