package com.limelight.utils;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class ResumeDecisionTest {
    @Test
    public void backgroundedLiveSessionDeservesResume() {
        assertTrue(ResumeDecision.shouldPersistResume(false, true, false));
    }

    @Test
    public void deliberateExitNeverDeservesResume() {
        assertFalse(ResumeDecision.shouldPersistResume(true, true, false));
        assertFalse(ResumeDecision.shouldPersistResume(true, true, true));
    }

    @Test
    public void noConnectionAttemptNothingToRestore() {
        assertFalse(ResumeDecision.shouldPersistResume(false, false, false));
    }

    @Test
    public void failedSessionEndsDoNotAutoRestore() {
        assertFalse(ResumeDecision.shouldPersistResume(false, true, true));
    }
}
