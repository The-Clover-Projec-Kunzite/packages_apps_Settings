/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settings.clover.playstoredetach;

import android.content.ContentResolver;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.ArraySet;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.SwitchPreferenceCompat;

import com.android.internal.logging.nano.MetricsProto;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

public class PlayStoreDetachSettings extends SettingsPreferenceFragment {

    private static final String KEY_APPS = "play_store_detach_apps";
    private static final String KEY_CATEGORY = "play_store_detach_apps_category";
    private static final String VENDING = "com.android.vending";

    private final ArraySet<String> mSelected = new ArraySet<>();

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.play_store_detach_settings);
        getActivity().setTitle(R.string.play_store_detach_title);

        final ContentResolver resolver = getActivity().getContentResolver();
        final String raw = Settings.Global.getString(resolver, KEY_APPS);
        if (!TextUtils.isEmpty(raw)) {
            mSelected.addAll(Arrays.asList(raw.split(":")));
        }

        final PreferenceCategory category = findPreference(KEY_CATEGORY);
        final PackageManager pm = getActivity().getPackageManager();
        final List<ApplicationInfo> apps =
                new ArrayList<>(pm.getInstalledApplications(0));
        apps.sort(Comparator.comparing(a -> a.loadLabel(pm).toString().toLowerCase()));

        for (ApplicationInfo ai : apps) {
            final boolean isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            final boolean updatedSystem =
                    (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
            if (isSystem && !updatedSystem) continue;
            if (VENDING.equals(ai.packageName)) continue;

            final SwitchPreferenceCompat p = new SwitchPreferenceCompat(getPrefContext());
            p.setKey("detach_" + ai.packageName);
            p.setTitle(ai.loadLabel(pm));
            p.setSummary(ai.packageName);
            p.setIcon(ai.loadIcon(pm));
            p.setPersistent(false);
            p.setChecked(mSelected.contains(ai.packageName));
            p.setOnPreferenceChangeListener((Preference pref, Object value) -> {
                if ((Boolean) value) {
                    mSelected.add(ai.packageName);
                } else {
                    mSelected.remove(ai.packageName);
                }
                Settings.Global.putString(resolver, KEY_APPS,
                        TextUtils.join(":", mSelected));
                return true;
            });
            category.addPreference(p);
        }
    }

    @Override
    public int getMetricsCategory() {
        return MetricsProto.MetricsEvent.CLOVER;
    }
}
