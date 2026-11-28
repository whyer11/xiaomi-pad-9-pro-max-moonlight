package com.limelight.workbuddy.bridge.ports;

import com.limelight.workbuddy.bridge.domain.GestureConfig;

public interface GestureSettings {
    GestureConfig load();
    void save(GestureConfig config);
}
