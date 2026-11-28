package com.limelight.workbuddy.bridge.ports;

import com.limelight.workbuddy.bridge.domain.BridgeEndpointSnapshot;

public interface ComputerBridgeMonitor { BridgeEndpointSnapshot read(String host, int timeoutMs); }
