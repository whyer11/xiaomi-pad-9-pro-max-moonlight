package com.limelight.utils;

/**
 * Persists the interrupted stream session so it can be restored when the
 * user returns to the app (including after process death). Storage is a
 * port so the decision logic is testable without Android.
 */
public final class PendingResumeStore {
    public interface Storage {
        String load();
        /** Empty or null value clears the entry. */
        void save(String value);
    }

    private final Storage storage;

    public PendingResumeStore(Storage storage) {
        this.storage = storage;
    }

    public void save(LaunchSnapshot snapshot) {
        if (snapshot == null) {
            clear();
            return;
        }
        storage.save(snapshot.encode());
    }

    /** Returns null when nothing (or nothing valid) is stored. */
    public LaunchSnapshot peek() {
        return LaunchSnapshot.decode(storage.load());
    }

    public void clear() {
        storage.save("");
    }
}
