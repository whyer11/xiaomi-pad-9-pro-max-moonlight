package com.limelight.workbuddy.bridge.adapters;

import android.content.Context;

import com.limelight.workbuddy.bridge.ComputerHostStore;
import com.limelight.workbuddy.bridge.ports.ComputerHostSettings;

public final class SharedPreferencesComputerHostSettings implements ComputerHostSettings {
    private final ComputerHostStore store;
    public SharedPreferencesComputerHostSettings(Context context) { store = new ComputerHostStore(context); }
    @Override public String get() { return store.get(); }
    @Override public void set(String host) { store.set(host); }
}
