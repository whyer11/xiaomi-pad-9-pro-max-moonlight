package com.limelight.utils;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public final class LaunchSnapshotTest {
    @Test
    public void desktopRoundTripsExactly() {
        LaunchSnapshot original = new LaunchSnapshot(
                "192.168.0.115", 47989, 47984, 881448767, "Desktop",
                "f7d7efd9681cd5b5", "PC-UUID", "Stream-PC", false,
                new byte[] {1, 2, 3}, 1764566400000L);

        LaunchSnapshot decoded = LaunchSnapshot.decode(original.encode());

        assertEquals(original.host, decoded.host);
        assertEquals(original.port, decoded.port);
        assertEquals(original.httpsPort, decoded.httpsPort);
        assertEquals(original.appId, decoded.appId);
        assertEquals(original.appName, decoded.appName);
        assertEquals(original.uniqueId, decoded.uniqueId);
        assertEquals(original.pcUuid, decoded.pcUuid);
        assertEquals(original.pcName, decoded.pcName);
        assertEquals(original.hdr, decoded.hdr);
        assertArrayEquals(original.serverCert, decoded.serverCert);
        assertEquals(original.savedAtMillis, decoded.savedAtMillis);
    }

    @Test
    public void steamRoundTripsToTheSameAppIdentity() {
        LaunchSnapshot steam = new LaunchSnapshot(
                "100.81.73.56", 47989, 47984, 1093255277, "Steam Big Picture",
                "id", "uuid", "pc", true, null, 0L);

        LaunchSnapshot decoded = LaunchSnapshot.decode(steam.encode());

        assertEquals(1093255277, decoded.appId);
        assertEquals("Steam Big Picture", decoded.appName);
        assertEquals(true, decoded.hdr);
        assertNull(decoded.serverCert);
    }

    @Test
    public void valuesWithSeparatorsSurviveEncoding() {
        LaunchSnapshot tricky = new LaunchSnapshot(
                "ho;st=with;stuff", 1, 2, 3, "Na;me=4;5",
                "u=id", "pc;uuid", "pc=name", false,
                new byte[] {(byte) 0xFF, 0x00, 0x3B}, 42L);

        LaunchSnapshot decoded = LaunchSnapshot.decode(tricky.encode());

        assertEquals(tricky.host, decoded.host);
        assertEquals(tricky.appName, decoded.appName);
        assertEquals(tricky.uniqueId, decoded.uniqueId);
        assertArrayEquals(tricky.serverCert, decoded.serverCert);
    }

    @Test
    public void malformedPayloadsDecodeToNull() {
        assertNull(LaunchSnapshot.decode(null));
        assertNull(LaunchSnapshot.decode(""));
        assertNull(LaunchSnapshot.decode("not-a-payload"));
        assertNull(LaunchSnapshot.decode("a;b;c"));
        assertNull(LaunchSnapshot.decode(";;;;;;1;;;;"));   // wrong field count
        assertNull(LaunchSnapshot.decode(";;;;;;1;;;;;;")); // non-numeric fields
    }
}
