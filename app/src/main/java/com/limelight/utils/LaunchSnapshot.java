package com.limelight.utils;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Immutable snapshot of the extras that identify one stream launch
 * (see ServerHelper.createStartIntent). Persisted so an interrupted
 * session can be restored to the exact same app (Desktop vs Steam vs
 * a game) after the process dies or the user returns to the app.
 */
public final class LaunchSnapshot {
    public final String host;
    public final int port;
    public final int httpsPort;
    public final int appId;
    public final String appName;
    public final String uniqueId;
    public final String pcUuid;
    public final String pcName;
    public final boolean hdr;
    /** DER-encoded server certificate, may be null. */
    public final byte[] serverCert;
    public final long savedAtMillis;

    public LaunchSnapshot(String host, int port, int httpsPort, int appId, String appName,
                          String uniqueId, String pcUuid, String pcName, boolean hdr,
                          byte[] serverCert, long savedAtMillis) {
        this.host = host;
        this.port = port;
        this.httpsPort = httpsPort;
        this.appId = appId;
        this.appName = appName;
        this.uniqueId = uniqueId;
        this.pcUuid = pcUuid;
        this.pcName = pcName;
        this.hdr = hdr;
        this.serverCert = serverCert == null ? null : serverCert.clone();
        this.savedAtMillis = savedAtMillis;
    }

    private static String enc(String value) {
        if (value == null) {
            return "";
        }
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String dec(String value) {
        if (value.isEmpty()) {
            return null;
        }
        return new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
    }

    private static String encBytes(byte[] value) {
        return value == null ? "" : Base64.getEncoder().encodeToString(value);
    }

    private static byte[] decBytes(String value) {
        return value.isEmpty() ? null : Base64.getDecoder().decode(value);
    }

    /** Deterministic single-line-safe encoding; every field survives encode/decode. */
    public String encode() {
        return enc(host) + ";" + port + ";" + httpsPort + ";" + appId + ";" + enc(appName) + ";"
                + enc(uniqueId) + ";" + enc(pcUuid) + ";" + enc(pcName) + ";" + (hdr ? 1 : 0) + ";"
                + encBytes(serverCert) + ";" + savedAtMillis;
    }

    /** Returns null when the payload is malformed; never throws. */
    public static LaunchSnapshot decode(String payload) {
        if (payload == null || payload.isEmpty()) {
            return null;
        }
        String[] parts = payload.split(";", -1);
        if (parts.length != 11) {
            return null;
        }
        try {
            return new LaunchSnapshot(
                    dec(parts[0]),
                    Integer.parseInt(parts[1]),
                    Integer.parseInt(parts[2]),
                    Integer.parseInt(parts[3]),
                    dec(parts[4]),
                    dec(parts[5]),
                    dec(parts[6]),
                    dec(parts[7]),
                    parts[8].equals("1"),
                    decBytes(parts[9]),
                    Long.parseLong(parts[10]));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
