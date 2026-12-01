package com.limelight.nvstream;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class RestoreModeDecisionTest {
    @Test
    public void normalLaunchBehaviorTable() {
        assertEquals(RestoreModeDecision.Action.LAUNCH_SAME_APP,
                RestoreModeDecision.decide(false, false, false));
        assertEquals(RestoreModeDecision.Action.QUIT_AND_LAUNCH,
                RestoreModeDecision.decide(false, true, false));
        assertEquals(RestoreModeDecision.Action.RESUME,
                RestoreModeDecision.decide(false, true, true));
    }

    @Test
    public void autoRestoreBehaviorTable() {
        // No session: restart the same app (Desktop -> Desktop, Steam -> Steam)
        assertEquals(RestoreModeDecision.Action.LAUNCH_SAME_APP,
                RestoreModeDecision.decide(true, false, false));
        // Our own session of the same app: seamless resume
        assertEquals(RestoreModeDecision.Action.RESUME,
                RestoreModeDecision.decide(true, true, true));
        // Someone else's session (other app or other device): never quit it
        assertEquals(RestoreModeDecision.Action.ABORT_OTHER_SESSION,
                RestoreModeDecision.decide(true, true, false));
    }
}
