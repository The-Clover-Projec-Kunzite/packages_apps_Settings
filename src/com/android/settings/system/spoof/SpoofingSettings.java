/*
 * Copyright (C) 2026 The PixelOS Project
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

package com.android.settings.system.spoof;

import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.provider.Settings;
import android.security.trickystore.KeyBoxManager;
import android.security.trickystore.TrickyStoreService;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ImageSpan;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settings.R;
import com.android.settings.dashboard.DashboardFragment;
import com.android.settings.search.BaseSearchIndexProvider;
import com.android.settingslib.PrimarySwitchPreference;
import com.android.settingslib.search.SearchIndexable;

import org.json.JSONObject;

@SearchIndexable
public class SpoofingSettings extends DashboardFragment {
    private static final String TAG = "SpoofingSettings";

    // Days remaining at or below which a still-valid keybox is shown as a
    // warning (yellow) instead of healthy (green).
    private static final long WARNING_THRESHOLD_DAYS = 5;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.DEVELOPMENT;
    }

    @Override
    protected String getLogTag() {
        return TAG;
    }

    @Override
    protected int getPreferenceScreenResId() {
        return R.xml.spoofing_settings;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        super.onCreatePreferences(savedInstanceState, rootKey);
        ContentResolver cr = requireContext().getContentResolver();
        bindSystemSwitch(cr, "spoof_trickystore_enabled", SpoofStore.TRICKY_ENABLED);
        bindSystemSwitch(cr, "spoof_pif_enabled", SpoofStore.PIF_ENABLED);
        bindSecureSwitch(cr, "pi_photos_spoof", Settings.Secure.PI_PHOTOS_SPOOF,
                "com.google.android.apps.photos");

        Preference reset = findPreference("spoofing_reset_defaults");
        if (reset != null) {
            reset.setOnPreferenceClickListener(p -> {
                confirmReset();
                return true;
            });
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        ContentResolver cr = requireContext().getContentResolver();
        refreshSystemSwitch("spoof_trickystore_enabled", SpoofStore.TRICKY_ENABLED, 1);
        refreshSystemSwitch("spoof_pif_enabled", SpoofStore.PIF_ENABLED, 1);
        refreshSecureSwitch("pi_photos_spoof", Settings.Secure.PI_PHOTOS_SPOOF, 1);
        updateStatus(cr);
    }

    private void updateStatus(ContentResolver cr) {
        PrimarySwitchPreference pif = findPreference("spoof_pif_enabled");
        if (pif != null) {
            JSONObject config = SpoofStore.readPif(cr);
            String model = config.optString("MODEL", "");
            pif.setSummary(model.isEmpty()
                    ? getString(R.string.pif_no_config)
                    : getString(R.string.pif_active_model, model));
        }
        PrimarySwitchPreference tricky = findPreference("spoof_trickystore_enabled");
        if (tricky != null) {
            String keybox = SpoofStore.getString(cr, Settings.Secure.SPOOF_TRICKYSTORE_KEYBOX);
            boolean present = keybox != null && !keybox.isEmpty();
            tricky.setSummary(keyboxStatusSummary(present));
        }
    }

    /**
     * Builds the keybox status line with a small colored indicator in front:
     * gray "no keybox", red "revoked"/"expired", yellow "valid, expiring soon"
     * or green "valid" — each followed by the day count when known.
     */
    private CharSequence keyboxStatusSummary(boolean present) {
        if (!present) {
            return getString(R.string.ts_no_keybox);
        }
        if (isKeyboxRevoked()) {
            return coloredStatus(R.color.spoof_status_red,
                    getString(R.string.ts_keybox_revoked));
        }
        Long days = keyboxExpiryDays();
        if (days == null) {
            return coloredStatus(R.color.spoof_status_gray,
                    getString(R.string.ts_keybox_unknown));
        }
        if (days <= 0) {
            return coloredStatus(R.color.spoof_status_red,
                    getString(R.string.ts_keybox_invalid));
        }
        String text = getString(R.string.ts_keybox_valid_days, days);
        int colorRes = days <= WARNING_THRESHOLD_DAYS
                ? R.color.spoof_status_yellow
                : R.color.spoof_status_green;
        return coloredStatus(colorRes, text);
    }

    /** Prefixes [text] with a small circle-check icon tinted to [colorRes]. */
    private CharSequence coloredStatus(int colorRes, String text) {
        if (!isAdded()) return text;
        Drawable icon = ContextCompat.getDrawable(
                requireContext(), R.drawable.ic_spoof_status_dot);
        if (icon == null) return text;
        icon = icon.mutate();
        icon.setTint(ContextCompat.getColor(requireContext(), colorRes));
        int size = Math.round(getResources().getDisplayMetrics().density * 16);
        icon.setBounds(0, 0, size, size);

        SpannableString spannable = new SpannableString("  " + text);
        spannable.setSpan(new ImageSpan(icon, ImageSpan.ALIGN_BASELINE), 0, 1,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        return spannable;
    }

    /**
     * Days remaining until the loaded keybox's issuer certificate chain expires
     * (the smaller of the EC and RSA keyboxes), or null if no keybox is loaded
     * or its validity can't be read. Negative once expired.
     */
    private Long keyboxExpiryDays() {
        KeyBoxManager manager = TrickyStoreService.getInstance().getKeyBoxManager();
        if (manager == null || !manager.hasKeyboxes()) {
            return null;
        }
        return manager.getEarliestDaysUntilExpiry();
    }

    /**
     * Whether the loaded keybox was flagged by the service's locally cached
     * revocation check. Read-only; triggers no network request itself.
     */
    private boolean isKeyboxRevoked() {
        try {
            return TrickyStoreService.getInstance().isKeyboxRevoked();
        } catch (Exception e) {
            return false;
        }
    }

    private void bindSystemSwitch(ContentResolver cr, String prefKey, String setting) {
        PrimarySwitchPreference pref = findPreference(prefKey);
        if (pref == null) return;
        pref.setOnPreferenceChangeListener((p, value) -> {
            SpoofStore.putInt(cr, true, setting, Boolean.TRUE.equals(value) ? 1 : 0);
            return true;
        });
    }

    private void bindSecureSwitch(ContentResolver cr, String prefKey, String setting,
            String restartPackage) {
        SwitchPreferenceCompat pref = findPreference(prefKey);
        if (pref == null) return;
        pref.setOnPreferenceChangeListener((p, value) -> {
            boolean on = Boolean.TRUE.equals(value);
            SpoofStore.putInt(cr, false, setting, on ? 1 : 0);
            SpoofStore.stopPackages(requireContext(), restartPackage);
            return true;
        });
    }

    private void refreshSystemSwitch(String prefKey, String setting, int def) {
        PrimarySwitchPreference pref = findPreference(prefKey);
        if (pref == null) return;
        pref.setChecked(SpoofStore.getInt(requireContext().getContentResolver(), true, setting, def)
                != 0);
    }

    private void refreshSecureSwitch(String prefKey, String setting, int def) {
        SwitchPreferenceCompat pref = findPreference(prefKey);
        if (pref == null) return;
        pref.setChecked(SpoofStore.getInt(requireContext().getContentResolver(), false, setting, def)
                != 0);
    }

    private void confirmReset() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.spoofing_reset_defaults_dialog_title)
                .setMessage(R.string.spoofing_reset_defaults_dialog_message)
                .setPositiveButton(R.string.spoofing_reset_defaults_confirm, (d, w) -> {
                    SpoofStore.resetDefaults(requireContext().getContentResolver());
                    SpoofStore.stopGms(requireContext());
                    android.widget.Toast.makeText(requireContext(),
                            R.string.spoofing_reset_defaults_done,
                            android.widget.Toast.LENGTH_SHORT).show();
                    updateStatus(requireContext().getContentResolver());
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    public static final BaseSearchIndexProvider SEARCH_INDEX_DATA_PROVIDER =
            new BaseSearchIndexProvider(R.xml.spoofing_settings);
}
