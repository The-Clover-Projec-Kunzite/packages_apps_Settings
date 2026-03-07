/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settings.clover.playstoredetach;

import android.content.ContentResolver;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.ArraySet;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.widget.SearchView;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.SwitchPreferenceCompat;

import com.android.internal.logging.nano.MetricsProto;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class PlayStoreDetachSettings extends SettingsPreferenceFragment {

    private static final String KEY_APPS = "play_store_detach_apps";
    private static final String KEY_CATEGORY = "play_store_detach_apps_category";
    private static final String VENDING = "com.android.vending";

    private static final int MENU_SEARCH = 1;
    private static final int MENU_ENABLE_ALL = 2;
    private static final int MENU_DISABLE_ALL = 3;
    private static final int MENU_SHOW_SYSTEM = 4;

    private final ArraySet<String> mSelected = new ArraySet<>();
    private final List<Row> mRows = new ArrayList<>();
    private PreferenceCategory mCategory;
    private boolean mShowSystem;
    private String mQuery = "";

    private static final class Row {
        final String pkg;
        final String label;
        final Drawable icon;
        final boolean system;

        Row(String pkg, String label, Drawable icon, boolean system) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
            this.system = system;
        }
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
        addPreferencesFromResource(R.xml.play_store_detach_settings);
        getActivity().setTitle(R.string.play_store_detach_title);

        final ContentResolver resolver = getActivity().getContentResolver();
        final String raw = Settings.Global.getString(resolver, KEY_APPS);
        if (!TextUtils.isEmpty(raw)) {
            mSelected.addAll(Arrays.asList(raw.split(":")));
        }

        mCategory = findPreference(KEY_CATEGORY);
        final PackageManager pm = getActivity().getPackageManager();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (VENDING.equals(ai.packageName)) continue;
            final boolean isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            final boolean updatedSystem =
                    (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
            mRows.add(new Row(ai.packageName, ai.loadLabel(pm).toString(),
                    ai.loadIcon(pm), isSystem && !updatedSystem));
        }
        mRows.sort((a, b) -> a.label.compareToIgnoreCase(b.label));
        fill();
    }

    @Override
    public void onCreateOptionsMenu(Menu menu, MenuInflater inflater) {
        super.onCreateOptionsMenu(menu, inflater);

        // Magnifier (search)
        SearchView searchView = new SearchView(requireContext());
        searchView.setMaxWidth(Integer.MAX_VALUE);
        searchView.setQueryHint(getString(R.string.spoof_filter));
        // SearchView prepends a small magnifier to the hint. Set the plain hint
        // on the inner text field so only the text shows, like other Settings pages.
        int srcTextId = searchView.getContext().getResources()
                .getIdentifier("search_src_text", "id", "android");
        TextView srcText = searchView.findViewById(srcTextId);
        if (srcText != null) srcText.setHint(searchView.getQueryHint());
        searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) {
                return true;
            }

            @Override
            public boolean onQueryTextChange(String newText) {
                mQuery = newText == null ? "" : newText.trim();
                fill();
                return true;
            }
        });

        MenuItem search = menu.add(Menu.NONE, MENU_SEARCH, 0, R.string.spoof_filter);
        search.setIcon(R.drawable.ic_find_in_page_24px);
        search.setActionView(searchView);
        search.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM
                | MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW);
        search.setOnActionExpandListener(new MenuItem.OnActionExpandListener() {
            @Override
            public boolean onMenuItemActionExpand(MenuItem item) {
                return true;
            }

            @Override
            public boolean onMenuItemActionCollapse(MenuItem item) {
                mQuery = "";
                fill();
                return true;
            }
        });

        // Three-dot overflow menu
        menu.add(Menu.NONE, MENU_ENABLE_ALL, 1, R.string.menu_turn_on_all_apps)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        menu.add(Menu.NONE, MENU_DISABLE_ALL, 2, R.string.menu_turn_off_all_apps)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);

        // Plain text item whose label flips between "Show system" and "Hide system"
        menu.add(Menu.NONE, MENU_SHOW_SYSTEM, 3, showSystemTitle())
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case MENU_SHOW_SYSTEM:
                mShowSystem = !mShowSystem;
                item.setTitle(showSystemTitle());
                fill();
                return true;
            case MENU_ENABLE_ALL:
                setAllVisible(true);
                return true;
            case MENU_DISABLE_ALL:
                setAllVisible(false);
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    private int showSystemTitle() {
        return mShowSystem ? R.string.menu_hide_system : R.string.menu_show_system;
    }

    private boolean isVisible(Row row, String query) {
        if (row.system && !mShowSystem && !mSelected.contains(row.pkg)) return false;
        if (query.isEmpty()) return true;
        return row.label.toLowerCase(Locale.US).contains(query)
                || row.pkg.toLowerCase(Locale.US).contains(query);
    }

    private void setAllVisible(boolean enable) {
        final String query = mQuery.toLowerCase(Locale.US);
        boolean changed = false;
        for (Row row : mRows) {
            if (row.system || !isVisible(row, query)) continue;
            if (enable ? mSelected.add(row.pkg) : mSelected.remove(row.pkg)) {
                changed = true;
            }
        }
        if (!changed) return;
        save();
        fill();
    }

    private void fill() {
        if (mCategory == null) return;
        mCategory.removeAll();
        final String query = mQuery.toLowerCase(Locale.US);
        boolean any = false;
        for (Row row : mRows) {
            if (!isVisible(row, query)) continue;
            any = true;
            mCategory.addPreference(createPreference(row));
        }
        if (!any) {
            Preference empty = new Preference(getPrefContext());
            empty.setTitle(R.string.spoof_no_apps);
            empty.setSelectable(false);
            empty.setPersistent(false);
            mCategory.addPreference(empty);
        }
    }

    private SwitchPreferenceCompat createPreference(Row row) {
        final SwitchPreferenceCompat p = new SwitchPreferenceCompat(getPrefContext());
        p.setKey("detach_" + row.pkg);
        p.setTitle(row.label);
        p.setIcon(row.icon);
        p.setPersistent(false);
        p.setChecked(mSelected.contains(row.pkg));
        p.setOnPreferenceChangeListener((Preference pref, Object value) -> {
            if ((Boolean) value) {
                mSelected.add(row.pkg);
            } else {
                mSelected.remove(row.pkg);
            }
            save();
            return true;
        });
        return p;
    }

    private void save() {
        Settings.Global.putString(getActivity().getContentResolver(), KEY_APPS,
                TextUtils.join(":", mSelected));
    }

    @Override
    public int getMetricsCategory() {
        return MetricsProto.MetricsEvent.CLOVER;
    }
}
