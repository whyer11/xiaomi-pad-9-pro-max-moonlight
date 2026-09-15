package com.limelight.binding.input;

/**
 * macOS-style coasting for Xiaomi Touch two-finger scroll.
 * Feed normalized high-res scroll amounts while the user scrolls; after idle,
 * {@link #beginCoastIfReady} starts a decay loop driven by {@link #tick}.
 */
public final class ScrollMomentumEngine {
    public static final long DEFAULT_IDLE_TIMEOUT_MS = 40;
    public static final long DEFAULT_MAX_COAST_MS = 900;
    public static final double DEFAULT_FRICTION_PER_SECOND = 0.08;
    public static final double DEFAULT_MIN_VELOCITY = 24.0;
    public static final int MAX_VELOCITY = 12000;

    private final long idleTimeoutMs;
    private final long maxCoastMs;
    private final double frictionPerSecond;
    private final double minVelocity;

    private double velocityV;
    private double velocityH;
    private long lastScrollTimeMs = Long.MIN_VALUE;
    private long coastStartTimeMs = Long.MIN_VALUE;
    private boolean coasting;
    private double coastRemainderV;
    private double coastRemainderH;

    public ScrollMomentumEngine() {
        this(DEFAULT_IDLE_TIMEOUT_MS, DEFAULT_MAX_COAST_MS,
                DEFAULT_FRICTION_PER_SECOND, DEFAULT_MIN_VELOCITY);
    }

    public ScrollMomentumEngine(long idleTimeoutMs, long maxCoastMs,
                                double frictionPerSecond, double minVelocity) {
        this.idleTimeoutMs = Math.max(0, idleTimeoutMs);
        this.maxCoastMs = Math.max(0, maxCoastMs);
        this.frictionPerSecond = frictionPerSecond > 0 ? frictionPerSecond : DEFAULT_FRICTION_PER_SECOND;
        this.minVelocity = minVelocity > 0 ? minVelocity : DEFAULT_MIN_VELOCITY;
    }

    public void observeScroll(short normalizedVertical, short normalizedHorizontal,
                              long nowMs, long eventSpanMs) {
        if (coasting) {
            cancel();
        }
        long span = eventSpanMs > 0 ? eventSpanMs : 16;
        double v = clampVelocity(normalizedVertical * 1000.0 / span);
        double h = clampVelocity(normalizedHorizontal * 1000.0 / span);
        // Light EMA so a single noisy packet does not launch a huge coast.
        final double alpha = 0.55;
        velocityV = velocityV * (1.0 - alpha) + v * alpha;
        velocityH = velocityH * (1.0 - alpha) + h * alpha;
        lastScrollTimeMs = nowMs;
    }

    public boolean beginCoastIfReady(long nowMs) {
        if (coasting) {
            return true;
        }
        if (lastScrollTimeMs == Long.MIN_VALUE) {
            return false;
        }
        if (nowMs - lastScrollTimeMs < idleTimeoutMs) {
            return false;
        }
        if (Math.abs(velocityV) < minVelocity && Math.abs(velocityH) < minVelocity) {
            resetVelocity();
            return false;
        }
        coasting = true;
        coastStartTimeMs = nowMs;
        coastRemainderV = 0;
        coastRemainderH = 0;
        return true;
    }

    /**
     * Advances coasting by {@code dtMs} and returns integer high-res scroll
     * deltas, or null when coasting has finished.
     */
    public int[] tick(long nowMs, long dtMs) {
        if (!coasting) {
            return null;
        }
        long elapsed = nowMs - coastStartTimeMs;
        if (elapsed >= maxCoastMs) {
            stopCoast();
            return new int[] {0, 0};
        }
        double dt = Math.max(1, dtMs) / 1000.0;
        double decay = Math.pow(frictionPerSecond, dt);
        double stepV = velocityV * dt;
        double stepH = velocityH * dt;
        velocityV *= decay;
        velocityH *= decay;

        coastRemainderV += stepV;
        coastRemainderH += stepH;
        int outV = (int) coastRemainderV;
        int outH = (int) coastRemainderH;
        coastRemainderV -= outV;
        coastRemainderH -= outH;

        if (Math.abs(velocityV) < minVelocity && Math.abs(velocityH) < minVelocity
                && Math.abs(coastRemainderV) < 1 && Math.abs(coastRemainderH) < 1) {
            stopCoast();
        }
        return new int[] {outV, outH};
    }

    public void cancel() {
        stopCoast();
        resetVelocity();
    }

    public void reset() {
        cancel();
        lastScrollTimeMs = Long.MIN_VALUE;
    }

    public boolean isCoasting() {
        return coasting;
    }

    public double verticalVelocity() {
        return velocityV;
    }

    public double horizontalVelocity() {
        return velocityH;
    }

    private void stopCoast() {
        coasting = false;
        coastStartTimeMs = Long.MIN_VALUE;
        coastRemainderV = 0;
        coastRemainderH = 0;
        velocityV = 0;
        velocityH = 0;
    }

    private void resetVelocity() {
        velocityV = 0;
        velocityH = 0;
    }

    private static double clampVelocity(double value) {
        if (!Double.isFinite(value)) {
            return 0;
        }
        if (value > MAX_VELOCITY) {
            return MAX_VELOCITY;
        }
        if (value < -MAX_VELOCITY) {
            return -MAX_VELOCITY;
        }
        return value;
    }
}
