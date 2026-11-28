package com.limelight;

import android.app.Application;

import com.limelight.workbuddy.bridge.BridgeController;
import com.limelight.workbuddy.bridge.adapters.SharedPreferencesGestureSettings;

public class MoonlightApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        BridgeController.initialize(this,
                new SharedPreferencesGestureSettings(this).load());
    }
}
