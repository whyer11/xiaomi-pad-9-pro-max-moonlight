package com.limelight.utils;

/**
 * Decides whether leaving the Game activity should leave a resume request
 * behind. Deliberate exits (back key, quit hotkey, failure dialogs) never
 * auto-restore; only system-driven backgrounding of a live session does.
 */
public final class ResumeDecision {
    private ResumeDecision() {}

    /**
     * @param isFinishing          activity is being finished (user/system deliberate exit)
     * @param attemptedConnection  a connection attempt was started this activity run
     * @param displayedFailureDialog a failure dialog already claimed this session end
     */
    public static boolean shouldPersistResume(boolean isFinishing,
                                              boolean attemptedConnection,
                                              boolean displayedFailureDialog) {
        return !isFinishing && attemptedConnection && !displayedFailureDialog;
    }
}
