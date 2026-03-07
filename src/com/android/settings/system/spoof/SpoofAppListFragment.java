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
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.provider.Settings;
import android.security.trickystore.TrickyStoreService;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.widget.SearchView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;
import androidx.preference.SwitchPreferenceCompat;

import com.android.internal.util.custom.PixelDeviceRepository;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Package picker for TrickyStore targets and Pixel-prop
 * targets. Each mode writes the setting format its service parses.
 */
public abstract class SpoofAppListFragment extends SettingsPreferenceFragment {

    enum Mode { TRICKY, PIXEL }

    private static final String[] EXCLUDED_SUFFIXES = {
            ".auto_generated", ".appsearch", ".backup", ".carrier",
            ".cellbroadcast", ".cts", ".federated", ".ims", ".overlay",
            ".qti", ".qualcomm", ".resources", ".systemui.clocks",
            ".systemui.plugin", ".theme", ".iconpack",
    };
    private static final String[] TRICKY_MODES = {"", "?", "!", "-"};

    private static final int MENU_SEARCH = 1;
    private static final int MENU_ENABLE_ALL = 2;
    private static final int MENU_DISABLE_ALL = 3;
    private static final int MENU_SHOW_SYSTEM = 4;

    protected abstract Mode mode();

    protected abstract int titleRes();

    private final List<Row> mRows = new ArrayList<>();
    private PreferenceCategory mApps;
    private boolean mShowSystem;
    private String mQuery = "";
    private boolean mLoaded;

    static final class Row {
        final String pkg;
        final String label;
        final boolean system;
        boolean selected;
        String extra;
        Drawable icon;

        Row(String pkg, String label, boolean system, boolean selected, String extra) {
            this.pkg = pkg;
            this.label = label;
            this.system = system;
            this.selected = selected;
            this.extra = extra == null ? "" : extra;
        }
    }

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.DEVELOPMENT;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(requireContext());
        setPreferenceScreen(screen);
        onBuildHeader(screen);

        mApps = new PreferenceCategory(requireContext());
        mApps.setKey("spoof_apps");
        mApps.setTitle(titleRes());
        screen.addPreference(mApps);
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

    protected void onBuildHeader(PreferenceScreen screen) {}

    protected void onRefresh() {}

    @Override
    public void onResume() {
        super.onResume();
        if (getActivity() != null) getActivity().setTitle(titleRes());
        onRefresh();
        if (!mLoaded) load();
    }

    private void load() {
        mLoaded = true;
        ContentResolver cr = requireContext().getContentResolver();
        seedIfUnset(cr);
        Set<String> hidden = Collections.emptySet();
        PackageManager pm = requireContext().getPackageManager();
        new Thread(() -> {
            List<Row> rows = query(pm, cr, hidden);
            android.app.Activity activity = getActivity();
            if (activity == null) return;
            activity.runOnUiThread(() -> {
                mRows.clear();
                mRows.addAll(rows);
                fill();
            });
        }, "spoof-apps").start();
    }

    private void seedIfUnset(ContentResolver cr) {
        if (mode() == Mode.TRICKY) {
            if (SpoofStore.getString(cr, Settings.Secure.SPOOF_TRICKYSTORE_TARGET) == null) {
                SpoofStore.putString(cr, Settings.Secure.SPOOF_TRICKYSTORE_TARGET,
                        TrickyStoreService.DEFAULT_TARGET_LIST);
            }
        }
    }

    private List<Row> query(PackageManager pm, ContentResolver cr, Set<String> hidden) {
        Set<String> selected = new HashSet<>();
        Map<String, String> extras = Collections.emptyMap();
        switch (mode()) {
            case TRICKY:
                extras = SpoofStore.readTargetMap(
                        SpoofStore.getString(cr, Settings.Secure.SPOOF_TRICKYSTORE_TARGET));
                selected.addAll(extras.keySet());
                break;
            case PIXEL:
                List<String> stored = SpoofStore.readCsv(
                        SpoofStore.getString(cr, SpoofStore.PP_TARGETS));
                if (stored.isEmpty()) {
                    selected.addAll(PixelDeviceRepository.DEFAULT_PP_TARGETS);
                } else {
                    selected.addAll(stored);
                }
                break;
            default:
                break;
        }
        List<ApplicationInfo> installed = pm.getInstalledApplications(0);
        List<Row> rows = new ArrayList<>();
        for (ApplicationInfo info : installed) {
            if (info.packageName == null) continue;
            boolean isSystem = (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            boolean isSelected = selected.contains(info.packageName);
            if (mode() == Mode.TRICKY
                    && TrickyStoreService.XPOSED_PACKAGES.contains(info.packageName)) {
                continue;
            }
            if (hidden.contains(info.packageName) && !isSelected) continue;
            if (isSystem && !isSelected && excludedSuffix(info.packageName)) continue;
            String label;
            try {
                label = pm.getApplicationLabel(info).toString();
            } catch (RuntimeException e) {
                label = info.packageName;
            }
            Row row = new Row(info.packageName, label, isSystem, isSelected,
                    extras.getOrDefault(info.packageName, ""));
            row.icon = info.loadIcon(pm);
            rows.add(row);
        }
        rows.sort((a, b) -> {
            if (a.selected != b.selected) return a.selected ? -1 : 1;
            return a.label.compareToIgnoreCase(b.label);
        });
        return rows;
    }

    private static boolean excludedSuffix(String pkg) {
        for (String suffix : EXCLUDED_SUFFIXES) {
            if (pkg.contains(suffix)) return true;
        }
        return false;
    }

    private boolean isVisible(Row row, String query) {
        if (!row.selected && row.system && !mShowSystem) return false;
        if (query.isEmpty()) return true;
        return row.label.toLowerCase(Locale.US).contains(query)
                || row.pkg.toLowerCase(Locale.US).contains(query);
    }

    private void setAllVisible(boolean enable) {
        String query = mQuery.toLowerCase(Locale.US);
        List<String> changed = new ArrayList<>();
        for (Row row : mRows) {
            if (row.system || !isVisible(row, query) || row.selected == enable) continue;
            row.selected = enable;
            if (mode() == Mode.TRICKY) row.extra = "";
            changed.add(row.pkg);
        }
        if (changed.isEmpty()) return;
        save();
        for (String pkg : changed) {
            SpoofStore.stopPackages(requireContext(), pkg);
        }
        fill();
    }

    private void fill() {
        if (mApps == null) return;
        mApps.removeAll();
        String query = mQuery.toLowerCase(Locale.US);
        boolean any = false;
        for (Row row : mRows) {
            if (!isVisible(row, query)) continue;
            any = true;
            mApps.addPreference(rowPreference(row));
        }
        if (!any) {
            Preference empty = new Preference(requireContext());
            empty.setTitle(R.string.spoof_no_apps);
            empty.setSelectable(false);
            empty.setPersistent(false);
            mApps.addPreference(empty);
        }
    }

    private Preference rowPreference(Row row) {
        if (mode() == Mode.PIXEL) {
            SwitchPreferenceCompat pref = new SwitchPreferenceCompat(requireContext());
            pref.setKey("pkg:" + row.pkg);
            pref.setTitle(row.label);
            pref.setIcon(row.icon);
            pref.setIconSpaceReserved(true);
            pref.setPersistent(false);
            pref.setChecked(row.selected);
            pref.setOnPreferenceChangeListener((p, value) -> {
                row.selected = Boolean.TRUE.equals(value);
                save();
                SpoofStore.stopPackages(requireContext(), row.pkg);
                return true;
            });
            return pref;
        }
        Preference pref = new Preference(requireContext());
        pref.setKey("pkg:" + row.pkg);
        pref.setTitle(row.label);
        pref.setIcon(row.icon);
        pref.setIconSpaceReserved(true);
        pref.setSummary(summaryFor(row));
        pref.setPersistent(false);
        pref.setOnPreferenceClickListener(p -> {
            showModeDialog(row, pref);
            return true;
        });
        return pref;
    }

    private String summaryFor(Row row) {
        if (!row.selected) return getString(R.string.ts_mode_off);
        if ("?".equals(row.extra)) return getString(R.string.ts_mode_leaf);
        if ("!".equals(row.extra)) return getString(R.string.ts_mode_cert);
        if ("-".equals(row.extra)) return getString(R.string.ts_mode_skip);
        return getString(R.string.ts_mode_auto);
    }

    private void showModeDialog(Row row, Preference pref) {
        String[] labels = {
                getString(R.string.ts_mode_off),
                getString(R.string.ts_mode_auto),
                getString(R.string.ts_mode_leaf),
                getString(R.string.ts_mode_cert),
                getString(R.string.ts_mode_skip),
        };
        int checked = 0;
        if (row.selected) {
            for (int i = 0; i < TRICKY_MODES.length; i++) {
                if (TRICKY_MODES[i].equals(row.extra)) checked = i + 1;
            }
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ts_choose_mode)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    if (which == 0) {
                        row.selected = false;
                        row.extra = "";
                    } else {
                        row.selected = true;
                        row.extra = TRICKY_MODES[which - 1];
                    }
                    pref.setSummary(summaryFor(row));
                    save();
                    SpoofStore.stopPackages(requireContext(), row.pkg);
                    d.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void save() {
        ContentResolver cr = requireContext().getContentResolver();
        Set<String> visible = new HashSet<>();
        for (Row row : mRows) visible.add(row.pkg);
        switch (mode()) {
            case TRICKY: {
                Map<String, String> out = new LinkedHashMap<>();
                for (Map.Entry<String, String> entry : SpoofStore.readTargetMap(
                        SpoofStore.getString(cr, Settings.Secure.SPOOF_TRICKYSTORE_TARGET))
                        .entrySet()) {
                    if (!visible.contains(entry.getKey())) {
                        out.put(entry.getKey(), entry.getValue());
                    }
                }
                for (Row row : mRows) {
                    if (row.selected) out.put(row.pkg, row.extra);
                }
                SpoofStore.putString(cr, Settings.Secure.SPOOF_TRICKYSTORE_TARGET,
                        SpoofStore.writeTargetMap(out));
                break;
            }
            case PIXEL: {
                String key = SpoofStore.PP_TARGETS;
                List<String> stored = SpoofStore.readCsv(SpoofStore.getString(cr, key));
                // An empty Pixel-prop list means the runtime default set. A save has
                // to keep the defaults that are not installed, or the first edit
                // replaces that set with only the packages on screen.
                if (stored.isEmpty()) {
                    stored = new ArrayList<>(PixelDeviceRepository.DEFAULT_PP_TARGETS);
                }
                List<String> out = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                for (String pkg : stored) {
                    if (!visible.contains(pkg) && seen.add(pkg)) out.add(pkg);
                }
                for (Row row : mRows) {
                    if (row.selected && seen.add(row.pkg)) out.add(row.pkg);
                }
                SpoofStore.putString(cr, key, SpoofStore.writeCsv(out));
                break;
            }
            default:
                break;
        }
    }
}
