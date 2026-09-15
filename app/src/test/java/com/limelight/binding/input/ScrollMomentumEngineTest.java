package com.limelight.binding.input;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class ScrollMomentumEngineTest {

    @Test
    public void doesNotCoastBeforeIdleTimeout() {
        ScrollMomentumEngine engine = new ScrollMomentumEngine(40, 900, 0.08, 24);
        engine.observeScroll((short) 200, (short) 0, 1000, 16);
        assertFalse(engine.beginCoastIfReady(1020));
        assertFalse(engine.isCoasting());
    }

    @Test
    public void coastsAfterIdleAndDecaysToStop() {
        ScrollMomentumEngine engine = new ScrollMomentumEngine(40, 900, 0.08, 24);
        engine.observeScroll((short) 400, (short) 0, 1000, 16);
        assertTrue("vel=" + engine.verticalVelocity(), engine.verticalVelocity() > 24);
        assertTrue(engine.beginCoastIfReady(1050));
        assertTrue(engine.isCoasting());

        long now = 1050;
        int frames = 0;
        int emitted = 0;
        while (engine.isCoasting() && frames < 200) {
            int[] delta = engine.tick(now, 16);
            assertNotNull("frame=" + frames, delta);
            if (delta[0] != 0 || delta[1] != 0) {
                emitted++;
            }
            now += 16;
            frames++;
        }
        assertFalse(engine.isCoasting());
        assertTrue("frames=" + frames + " emitted=" + emitted, frames > 1);
        assertTrue(emitted > 0);
    }

    @Test
    public void newScrollCancelsActiveCoast() {
        ScrollMomentumEngine engine = new ScrollMomentumEngine(40, 900, 0.08, 24);
        engine.observeScroll((short) 400, (short) 0, 1000, 16);
        assertTrue(engine.beginCoastIfReady(1050));
        engine.observeScroll((short) 100, (short) 0, 1060, 16);
        assertFalse(engine.isCoasting());
    }

    @Test
    public void slowScrollDoesNotLaunchCoast() {
        ScrollMomentumEngine engine = new ScrollMomentumEngine(40, 900, 0.08, 24);
        engine.observeScroll((short) 1, (short) 0, 1000, 100);
        assertFalse(engine.beginCoastIfReady(1100));
        assertNull(engine.tick(1116, 16));
    }

    @Test
    public void horizontalCoastEmitsHorizontalOnly() {
        ScrollMomentumEngine engine = new ScrollMomentumEngine(40, 900, 0.08, 24);
        engine.observeScroll((short) 0, (short) 500, 1000, 16);
        assertTrue(engine.beginCoastIfReady(1050));
        int[] delta = engine.tick(1050, 16);
        assertNotNull(delta);
        assertTrue(delta[0] == 0);
        assertTrue(delta[1] != 0);
    }
}
