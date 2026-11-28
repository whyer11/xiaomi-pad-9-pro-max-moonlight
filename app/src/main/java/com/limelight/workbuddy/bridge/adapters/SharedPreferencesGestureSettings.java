package com.limelight.workbuddy.bridge.adapters;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import java.util.Objects;

import com.limelight.workbuddy.bridge.domain.GestureConfig;
import com.limelight.workbuddy.bridge.ports.GestureSettings;

public final class SharedPreferencesGestureSettings implements GestureSettings {
    private static final String SPEED_KEY = "three_finger_speed_percent";
    private static final String CONTINUATION_KEY = "three_finger_continuation_ms";
    private static final String REACQUIRE_KEY = "three_finger_reacquire_ms";

    interface Storage {
        int readSpeedPercent(int fallback);
        int readContinuationMs(int fallback);
        int readReacquireMs(int fallback);
        void save(int speedPercent, int continuationMs, int reacquireMs);
    }

    private final Storage storage;

    public SharedPreferencesGestureSettings(Context context) {
        // Default preferences: the Xiaomi touchpad settings screen persists
        // the same keys through its sliders, keeping one source of truth.
        this(new AndroidStorage(PreferenceManager.getDefaultSharedPreferences(
                Objects.requireNonNull(context, "context").getApplicationContext())));
    }

    SharedPreferencesGestureSettings(Storage storage) {
        this.storage = Objects.requireNonNull(storage, "storage");
    }

    @Override
    public GestureConfig load() {
        GestureConfig defaults = GestureConfig.defaults();
        return GestureConfig.normalized(
                storage.readSpeedPercent(defaults.speedPercent()),
                storage.readContinuationMs(defaults.continuationMs()),
                storage.readReacquireMs(defaults.reacquireMs()));
    }

    @Override
    public void save(GestureConfig config) {
        GestureConfig normalized = GestureConfig.normalized(
                config.speedPercent(), config.continuationMs(), config.reacquireMs());
        storage.save(normalized.speedPercent(), normalized.continuationMs(),
                normalized.reacquireMs());
    }

    private static final class AndroidStorage implements Storage {
        private final SharedPreferences preferences;

        AndroidStorage(SharedPreferences preferences) {
            this.preferences = preferences;
        }

        @Override
        public int readSpeedPercent(int fallback) {
            return preferences.getInt(SPEED_KEY, fallback);
        }

        @Override
        public int readContinuationMs(int fallback) {
            return preferences.getInt(CONTINUATION_KEY, fallback);
        }

        @Override
        public int readReacquireMs(int fallback) {
            return preferences.getInt(REACQUIRE_KEY, fallback);
        }

        @Override
        public void save(int speedPercent, int continuationMs, int reacquireMs) {
            preferences.edit()
                    .putInt(SPEED_KEY, speedPercent)
                    .putInt(CONTINUATION_KEY, continuationMs)
                    .putInt(REACQUIRE_KEY, reacquireMs)
                    .apply();
        }
    }
}
