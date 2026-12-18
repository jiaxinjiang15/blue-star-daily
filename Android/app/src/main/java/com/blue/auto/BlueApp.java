package com.blue.auto;

import android.app.Application;
import android.content.Context;

public class BlueApp extends Application {
    public static volatile Context appContext;

    @Override
    public void onCreate() {
        super.onCreate();
        appContext = this;
        VirtualDisplayManager.init(this);
    }
}
