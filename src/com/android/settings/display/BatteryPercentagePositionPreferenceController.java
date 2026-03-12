/*
 * Copyright (C) 2024-2026 The Clover Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.settings.display;

import static android.provider.Settings.System.STATUS_BAR_BATTERY_PERCENT_POSITION;

import android.content.Context;
import android.provider.Settings;

import androidx.preference.ListPreference;
import androidx.preference.Preference;

import com.android.internal.R;
import com.android.settings.Utils;
import com.android.settings.core.BasePreferenceController;

/**
 * Controls where the battery percentage is drawn in the status bar: inside the battery icon (0) or
 * beside it (1). Used by the legacy XML version of the battery screen.
 */
public class BatteryPercentagePositionPreferenceController extends BasePreferenceController
        implements Preference.OnPreferenceChangeListener {

    public BatteryPercentagePositionPreferenceController(Context context, String preferenceKey) {
        super(context, preferenceKey);
    }

    @Override
    public int getAvailabilityStatus() {
        if (!Utils.isBatteryPresent(mContext)) {
            return CONDITIONALLY_UNAVAILABLE;
        }
        return mContext.getResources().getBoolean(
                R.bool.config_battery_percentage_setting_available) ? AVAILABLE
                : UNSUPPORTED_ON_DEVICE;
    }

    @Override
    public void updateState(Preference preference) {
        int position = Settings.System.getInt(mContext.getContentResolver(),
                STATUS_BAR_BATTERY_PERCENT_POSITION, 0);
        ((ListPreference) preference).setValue(String.valueOf(position));
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        Settings.System.putInt(mContext.getContentResolver(),
                STATUS_BAR_BATTERY_PERCENT_POSITION, Integer.parseInt((String) newValue));
        return true;
    }
}
