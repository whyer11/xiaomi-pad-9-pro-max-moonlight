package com.limelight.nvstream;

/**
 * startApp() branching for normal launches vs automatic restores.
 * A restore must land on the same app it was started from, and must never
 * quit a session it does not own (another app, or another device).
 */
public final class RestoreModeDecision {
    public enum Action {
        /** Attach to the running session of this app (verb "resume"). */
        RESUME,
        /** No session is running: start this app (verb "launch"). */
        LAUNCH_SAME_APP,
        /** A different app of ours is running: quit it and launch (normal path only). */
        QUIT_AND_LAUNCH,
        /** A session we must not touch is running: abort with a message. */
        ABORT_OTHER_SESSION
    }

    private RestoreModeDecision() {}

    /**
     * @param autoRestore      attempt is an automatic background/lock restore
     * @param sessionExists    host reports getCurrentGame() != 0
     * @param sessionIsThisApp currentGame equals the app we are trying to restore
     */
    public static Action decide(boolean autoRestore, boolean sessionExists, boolean sessionIsThisApp) {
        if (sessionExists) {
            if (sessionIsThisApp) {
                return Action.RESUME;
            }
            return autoRestore ? Action.ABORT_OTHER_SESSION : Action.QUIT_AND_LAUNCH;
        }
        return Action.LAUNCH_SAME_APP;
    }
}
