package com.limelight.binding.input;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import com.limelight.binding.input.HorizontalSwipeDetector.Action;
import com.limelight.binding.input.HorizontalSwipeDetector.Result;

public final class HorizontalSwipeDetectorTest {

    private static Result[] run(HorizontalSwipeDetector detector, short[] deltas, long stepMs, long startMs) {
        Result[] results = new Result[deltas.length];
        long now = startMs;
        for (int i = 0; i < deltas.length; i++) {
            results[i] = detector.observe(deltas[i], now);
            now += stepMs;
        }
        return results;
    }

    @Test
    public void slowDragPassesScrollThroughWithoutClick() {
        HorizontalSwipeDetector detector = new HorizontalSwipeDetector(50, 200, 400);
        Result[] results = run(detector, new short[] {1, 1, 1, 1, 1, 1}, 100, 1000);

        for (Result result : results) {
            assertEquals(Action.NONE, result.action);
        }
        assertEquals(1, results[0].scrollDelta);
        assertEquals(1, results[5].scrollDelta);
    }

    @Test
    public void fastFlickFiresOneClickAndSwallowsTail() {
        HorizontalSwipeDetector detector = new HorizontalSwipeDetector(50, 200, 400);
        Result[] results = run(detector, new short[] {3, 3, 3, 3, 3, 3, 3}, 15, 1000);

        int clicks = 0;
        int passed = 0;
        for (Result result : results) {
            if (result.action != Action.NONE) {
                clicks++;
                assertEquals(Action.BACK, result.action);
                assertEquals(0, result.scrollDelta);
            } else {
                passed += result.scrollDelta;
            }
        }
        assertEquals(1, clicks);
        assertEquals(true, passed > 0 && passed < 21);
    }

    @Test
    public void negativeFlickMapsToForward() {
        HorizontalSwipeDetector detector = new HorizontalSwipeDetector(50, 200, 400);
        Result[] results = run(detector, new short[] {-3, -3, -3, -3}, 15, 1000);

        int clicks = 0;
        for (Result result : results) {
            if (result.action != Action.NONE) {
                clicks++;
                assertEquals(Action.FORWARD, result.action);
            }
        }
        assertEquals(1, clicks);
    }

    @Test
    public void cooldownSwallowsMomentumTail() {
        HorizontalSwipeDetector detector = new HorizontalSwipeDetector(50, 200, 400);
        run(detector, new short[] {3, 3, 3, 3}, 15, 1000);
        long afterFlick = 1000 + 3 * 15;

        Result tailEarly = detector.observe((short) 2, afterFlick + 100);
        assertEquals(Action.NONE, tailEarly.action);
        assertEquals(0, tailEarly.scrollDelta);

        Result tailLate = detector.observe((short) 2, afterFlick + 300);
        assertEquals(Action.NONE, tailLate.action);
        assertEquals(0, tailLate.scrollDelta);

        Result afterCooldown = detector.observe((short) 1, afterFlick + 600);
        assertEquals(Action.NONE, afterCooldown.action);
        assertEquals(1, afterCooldown.scrollDelta);
    }

    @Test
    public void windowExpiryLocksScroll() {
        HorizontalSwipeDetector detector = new HorizontalSwipeDetector(50, 200, 400);
        Result[] results = run(detector, new short[] {2, 2, 2, 2}, 150, 1000);

        for (Result result : results) {
            assertEquals(Action.NONE, result.action);
            assertEquals(2, result.scrollDelta);
        }
    }

    @Test
    public void oneClickPerGestureEvenWithContinuedFlick() {
        HorizontalSwipeDetector detector = new HorizontalSwipeDetector(50, 200, 400);
        Result[] results = run(detector, new short[] {3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3}, 25, 1000);

        int clicks = 0;
        for (Result result : results) {
            if (result.action != Action.NONE) {
                clicks++;
            }
        }
        assertEquals(1, clicks);
    }

    @Test
    public void newGestureAfterIdleAndCooldownCanFireAgain() {
        HorizontalSwipeDetector detector = new HorizontalSwipeDetector(50, 200, 400);
        run(detector, new short[] {3, 3, 3, 3}, 15, 1000);
        long nextGesture = 1000 + 3 * 15 + 400 + 300;
        Result[] second = run(detector, new short[] {-3, -3, -3, -3}, 15, nextGesture);

        int clicks = 0;
        for (Result result : second) {
            if (result.action != Action.NONE) {
                clicks++;
                assertEquals(Action.FORWARD, result.action);
            }
        }
        assertEquals(1, clicks);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNonPositiveThreshold() {
        new HorizontalSwipeDetector(0, 200, 400);
    }
}
