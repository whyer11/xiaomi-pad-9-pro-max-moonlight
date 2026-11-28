package com.limelight.preferences;

import android.app.Activity;
import android.os.Bundle;
import android.preference.Preference;
import android.preference.PreferenceFragment;

import com.limelight.R;
import com.limelight.workbuddy.bridge.BridgeController;
import com.limelight.workbuddy.bridge.adapters.SharedPreferencesGestureSettings;

/**
 * Dedicated screen for every Xiaomi Touch tuning: pointer speed, two-finger
 * scroll, swipe navigation and the three-finger drag bridge parameters.
 * The three-finger values push to the running bridge immediately.
 */
public class XiaomiTouchpadSettings extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (savedInstanceState == null) {
            getFragmentManager().beginTransaction()
                    .replace(android.R.id.content, new SettingsFragment())
                    .commit();
        }
    }

    public static class SettingsFragment extends PreferenceFragment {
        private SharedPreferencesGestureSettings gestureSettings;

        @Override
        public void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            addPreferencesFromResource(R.xml.xiaomi_touchpad_preferences);
            gestureSettings = new SharedPreferencesGestureSettings(getActivity());

            Preference.OnPreferenceChangeListener pushGesture = (preference, newValue) -> {
                // SeekBarPreference persists before invoking this listener, so
                // reloading reads the committed triple.
                BridgeController.setGestureConfig(gestureSettings.load());
                return true;
            };
            findPreference("three_finger_speed_percent").setOnPreferenceChangeListener(pushGesture);
            findPreference("three_finger_continuation_ms").setOnPreferenceChangeListener(pushGesture);
            findPreference("three_finger_reacquire_ms").setOnPreferenceChangeListener(pushGesture);
        }
    }
}
