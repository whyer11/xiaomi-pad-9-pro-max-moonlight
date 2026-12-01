package com.limelight.utils;

import android.content.Context;
import android.content.SharedPreferences;

/** SharedPreferences-backed storage for {@link PendingResumeStore}. */
public final class SharedPreferencesResumeStorage implements PendingResumeStore.Storage {
    private static final String PREFS_NAME = "PendingResume";
    private static final String KEY_SNAPSHOT = "snapshot";

    private final SharedPreferences prefs;

    public SharedPreferencesResumeStorage(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    @Override
    public String load() {
        return prefs.getString(KEY_SNAPSHOT, null);
    }

    @Override
    public void save(String value) {
        SharedPreferences.Editor editor = prefs.edit();
        if (value == null || value.isEmpty()) {
            editor.remove(KEY_SNAPSHOT);
        } else {
            editor.putString(KEY_SNAPSHOT, value);
        }
        editor.apply();
    }
}
