package com.limelight.workbuddy.bridge.adapters;

import com.limelight.workbuddy.bridge.ComputerStatus;
import com.limelight.workbuddy.bridge.ComputerStatusClient;
import com.limelight.workbuddy.bridge.domain.BridgeEndpointSnapshot;
import com.limelight.workbuddy.bridge.ports.ComputerBridgeMonitor;

public final class UdpComputerBridgeMonitor implements ComputerBridgeMonitor {
    private final ComputerStatusClient client = new ComputerStatusClient();
    @Override public BridgeEndpointSnapshot read(String host, int timeoutMs) {
        ComputerStatus status = client.probe(host, timeoutMs);
        return status.reachable()
                ? BridgeEndpointSnapshot.ready(status.hostVersion(), 2, status.ruleIds())
                : BridgeEndpointSnapshot.offline("udp-timeout");
    }
}
