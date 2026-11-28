package com.limelight.workbuddy.bridge;

import android.app.Application;

import com.limelight.workbuddy.bridge.adapters.SharedPreferencesGestureSettings;

public final class BridgeApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        BridgeController.initialize(this,
                new SharedPreferencesGestureSettings(this).load());
    }
}
