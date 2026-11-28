package com.limelight.binding.input;

/**
 * Classifies two-finger horizontal touchpad motion in real time.
 *
 * A fast flick (accumulated speed above the threshold within the latch
 * window) locks the gesture to a single back/forward click and swallows the
 * remaining horizontal deltas so momentum cannot scroll. A slow drag locks to
 * scroll pass-through. While undecided, deltas pass through immediately, so a
 * late latch to navigation can leak at most the first couple of ticks as
 * horizontal scroll.
 */
public final class HorizontalSwipeDetector {
    public enum Action { NONE, BACK, FORWARD }

    public static final class Result {
        static final Result SWALLOW = new Result(Action.NONE, (short) 0);

        public final Action action;
        public final short scrollDelta;

        private Result(Action action, short scrollDelta) {
            this.action = action;
            this.scrollDelta = scrollDelta;
        }

        static Result pass(short delta) {
            return new Result(Action.NONE, delta);
        }

        static Result click(Action action) {
            return new Result(action, (short) 0);
        }
    }

    // Positive AXIS_HSCROLL tracks fingers moving right on Xiaomi Touch, and
    // macOS Safari maps a right swipe to Back. Flip here if the device
    // reports the opposite sign.
    private static final boolean POSITIVE_IS_BACK = true;

    private static final long GESTURE_IDLE_MS = 250;
    private static final long MIN_LATCH_ELAPSED_MS = 20;

    private final double velocityThresholdPerSec;
    private final long windowMs;
    private final long cooldownMs;

    private long gestureStartMs;
    private long lastEventMs;
    private double signedSum;
    private double absSum;
    private boolean latchScroll;
    private boolean latchNav;
    private long cooldownUntilMs;

    public HorizontalSwipeDetector(double velocityThresholdPerSec, long windowMs, long cooldownMs) {
        if (!(velocityThresholdPerSec > 0) || !Double.isFinite(velocityThresholdPerSec)) {
            throw new IllegalArgumentException("velocityThresholdPerSec must be positive and finite");
        }
        if (windowMs <= 0 || cooldownMs < 0) {
            throw new IllegalArgumentException("windowMs must be positive and cooldownMs non-negative");
        }
        this.velocityThresholdPerSec = velocityThresholdPerSec;
        this.windowMs = windowMs;
        this.cooldownMs = cooldownMs;
    }

    public Result observe(short delta, long nowMs) {
        if (delta == 0 || nowMs < cooldownUntilMs) {
            return Result.SWALLOW;
        }
        if (gestureStartMs == 0 || nowMs - lastEventMs > GESTURE_IDLE_MS) {
            gestureStartMs = nowMs;
            signedSum = 0;
            absSum = 0;
            latchScroll = false;
            latchNav = false;
        }
        lastEventMs = nowMs;

        if (latchNav) {
            return Result.SWALLOW;
        }

        signedSum += delta;
        absSum += Math.abs(delta);

        if (!latchScroll) {
            long elapsed = nowMs - gestureStartMs;
            if (elapsed >= MIN_LATCH_ELAPSED_MS && elapsed <= windowMs) {
                double velocity = absSum / (Math.max(elapsed, MIN_LATCH_ELAPSED_MS) / 1000.0);
                if (velocity >= velocityThresholdPerSec) {
                    latchNav = true;
                    cooldownUntilMs = nowMs + cooldownMs;
                    boolean back = (signedSum > 0) == POSITIVE_IS_BACK;
                    return Result.click(back ? Action.BACK : Action.FORWARD);
                }
            }
            if (elapsed > windowMs) {
                latchScroll = true;
            }
        }
        return Result.pass(delta);
    }
}
