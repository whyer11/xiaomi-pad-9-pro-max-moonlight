package com.limelight.workbuddy.bridge.adapters;

import com.limelight.workbuddy.bridge.BridgeController;
import com.limelight.workbuddy.bridge.domain.BridgeEndpointSnapshot;
import com.limelight.workbuddy.bridge.ports.PadBridgeMonitor;

public final class ShizukuPadBridgeMonitor implements PadBridgeMonitor {
    @Override public BridgeEndpointSnapshot read() { return BridgeController.endpointSnapshot(); }
}
