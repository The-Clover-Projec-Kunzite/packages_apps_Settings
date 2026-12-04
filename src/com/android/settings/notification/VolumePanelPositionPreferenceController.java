package com.android.settings.notification;

import android.content.Context;
import android.provider.Settings;

import androidx.preference.ListPreference;
import androidx.preference.Preference;

import com.android.internal.util.VolumePanelPositionSettings;
import com.android.settings.R;
import com.android.settings.core.BasePreferenceController;

public class VolumePanelPositionPreferenceController extends BasePreferenceController
        implements Preference.OnPreferenceChangeListener {

    public VolumePanelPositionPreferenceController(Context context, String key) {
        super(context, key);
    }

    @Override
    public int getAvailabilityStatus() {
        return AVAILABLE;
    }

    @Override
    public void updateState(Preference preference) {
        ListPreference listPreference = (ListPreference) preference;
        String value = String.valueOf(Settings.Secure.getInt(mContext.getContentResolver(),
                VolumePanelPositionSettings.KEY, VolumePanelPositionSettings.DEVICE_DEFAULT));
        listPreference.setValue(value);
        updateSummary(listPreference, value);
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        try {
            Settings.Secure.putInt(mContext.getContentResolver(), VolumePanelPositionSettings.KEY,
                    Integer.parseInt((String) newValue));
        } catch (NumberFormatException e) {
            return false;
        }
        updateSummary((ListPreference) preference, (String) newValue);
        return true;
    }

    @Override
    public int getSliceHighlightMenuRes() {
        return R.string.menu_key_sound;
    }

    private static void updateSummary(ListPreference preference, String value) {
        int index = preference.findIndexOfValue(value);
        if (index >= 0) {
            preference.setSummary(preference.getEntries()[index]);
        }
    }
}
