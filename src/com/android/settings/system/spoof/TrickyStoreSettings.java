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
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.security.trickystore.KeyBoxManager;
import android.security.trickystore.TrickyStoreService;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ReplacementSpan;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.preference.EditTextPreference;
import androidx.preference.Preference;

import com.android.settings.R;
import com.android.settings.dashboard.DashboardFragment;
import com.android.settings.search.BaseSearchIndexProvider;
import com.android.settingslib.search.SearchIndexable;

import java.nio.charset.StandardCharsets;

@SearchIndexable
public class TrickyStoreSettings extends DashboardFragment {
    private static final String TAG = "TrickyStoreSettings";

    // Days remaining at or below which a still-valid keybox is shown as a
    // warning (yellow) instead of healthy (green).
    private static final long WARNING_THRESHOLD_DAYS = 5;

    private final ActivityResultLauncher<String[]> mKeyboxImport =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onKeybox);
    private final ActivityResultLauncher<String[]> mTargetImport =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onTargets);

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
        return R.xml.trickystore_settings;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        super.onCreatePreferences(savedInstanceState, rootKey);
        click("ts_import_keybox", () ->
                mKeyboxImport.launch(new String[] {"text/*", "application/*"}));
        click("ts_delete_keybox", this::confirmDelete);
        click("ts_import_targets", () ->
                mTargetImport.launch(new String[] {"text/*", "application/*"}));

        EditTextPreference patch = findPreference("ts_patch");
        if (patch != null) {
            patch.setOnBindEditTextListener(edit -> {
                edit.setSingleLine(false);
                edit.setMinLines(3);
            });
            patch.setOnPreferenceChangeListener((p, value) -> {
                String text = value == null ? "" : String.valueOf(value);
                if (!SpoofStore.isValidPatch(text)) {
                    toast(getString(R.string.ts_patch_invalid));
                    return false;
                }
                SpoofStore.putString(requireContext().getContentResolver(),
                        Settings.Secure.SPOOF_TRICKYSTORE_PATCH, text.trim());
                refresh();
                return true;
            });
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        refresh();
    }

    private void click(String key, Runnable action) {
        Preference pref = findPreference(key);
        if (pref != null) {
            pref.setOnPreferenceClickListener(p -> {
                action.run();
                return true;
            });
        }
    }

    private void refresh() {
        if (!isAdded()) return;
        ContentResolver cr = requireContext().getContentResolver();
        Preference status = findPreference("ts_keybox_status");
        String stored = SpoofStore.getString(cr, Settings.Secure.SPOOF_TRICKYSTORE_KEYBOX);
        boolean present = stored != null && !stored.isEmpty();
        if (status != null) {
            status.setSummary(keyboxStatusSummary(present));
        }
        Preference delete = findPreference("ts_delete_keybox");
        if (delete != null) delete.setEnabled(present);
        String patch = SpoofStore.getString(cr, Settings.Secure.SPOOF_TRICKYSTORE_PATCH);
        EditTextPreference patchPref = findPreference("ts_patch");
        if (patchPref != null) {
            String shown = patch == null ? "" : patch.trim();
            patchPref.setText(patch == null ? "" : patch);
            if (shown.isEmpty()) {
                patchPref.setSummary(R.string.ts_patch_summary_unset);
            } else if (shown.indexOf('\n') >= 0) {
                patchPref.setSummary(R.string.ts_patch_custom);
            } else if (TrickyStoreService.isPatchLevelStale(shown)) {
                patchPref.setSummary(getString(R.string.ts_patch_stale, shown));
            } else {
                patchPref.setSummary(shown);
            }
        }
        Preference targets = findPreference("ts_targets");
        if (targets != null) {
            String list = SpoofStore.getString(cr, Settings.Secure.SPOOF_TRICKYSTORE_TARGET);
            if (list == null) list = TrickyStoreService.DEFAULT_TARGET_LIST;
            // Count only installed packages (and skip the ones the picker hides)
            // so the number matches the apps shown as enabled in the picker.
            PackageManager pm = requireContext().getPackageManager();
            int count = 0;
            for (String pkg : SpoofStore.readTargetMap(list).keySet()) {
                if (TrickyStoreService.XPOSED_PACKAGES.contains(pkg)) continue;
                try {
                    pm.getApplicationInfo(pkg, 0);
                    count++;
                } catch (PackageManager.NameNotFoundException ignored) {
                }
            }
            targets.setSummary(getString(R.string.spoof_target_count, count));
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

        float density = getResources().getDisplayMetrics().density;
        int size = Math.round(density * 14);
        int gap = Math.round(density * 4);
        icon.setBounds(0, 0, size, size);

        SpannableString spannable = new SpannableString("\uFFFC" + text);
        spannable.setSpan(new CenteredImageSpan(icon, gap), 0, 1,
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

    private void onKeybox(Uri uri) {
        if (uri == null || !isAdded()) return;
        try {
            byte[] raw = SpoofStore.readUri(requireContext().getContentResolver(), uri);
            String problem = SpoofStore.keyboxProblem(new String(raw, StandardCharsets.UTF_8));
            if (problem != null) {
                toast(getString(R.string.ts_failed, problem));
                return;
            }
            ContentResolver cr = requireContext().getContentResolver();
            SpoofStore.putString(cr, Settings.Secure.SPOOF_TRICKYSTORE_KEYBOX,
                    SpoofStore.encodeKeybox(raw));
            SpoofStore.putString(cr, SpoofStore.KEYBOX_SOURCE, SpoofStore.SOURCE_USER);
            SpoofStore.stopGms(requireContext());
            toast(getString(R.string.ts_keybox_imported));
            SpoofStore.confirmClearPlayStore(requireContext(), R.string.ts_wipe_playstore_message);
            refresh();
        } catch (Exception e) {
            toast(getString(R.string.ts_failed, e.getMessage()));
        }
    }

    private void onTargets(Uri uri) {
        if (uri == null || !isAdded()) return;
        try {
            byte[] raw = SpoofStore.readUri(requireContext().getContentResolver(), uri);
            String text = new String(raw, StandardCharsets.UTF_8);
            String trimmed = text.trim();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                toast(getString(R.string.ts_failed, "not a target list"));
                return;
            }
            SpoofStore.putString(requireContext().getContentResolver(),
                    Settings.Secure.SPOOF_TRICKYSTORE_TARGET, text);
            toast(getString(R.string.ts_targets_imported));
            refresh();
        } catch (Exception e) {
            toast(getString(R.string.ts_failed, e.getMessage()));
        }
    }

    private void confirmDelete() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ts_delete_keybox_title)
                .setMessage(R.string.ts_delete_keybox_message)
                .setPositiveButton(R.string.ts_delete_keybox, (d, w) -> {
                    ContentResolver cr = requireContext().getContentResolver();
                    SpoofStore.putString(cr, Settings.Secure.SPOOF_TRICKYSTORE_KEYBOX, "");
                    SpoofStore.putString(cr, SpoofStore.KEYBOX_SOURCE, "");
                    SpoofStore.stopGms(requireContext());
                    toast(getString(R.string.ts_keybox_deleted));
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void toast(String message) {
        if (!isAdded()) return;
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
    }

    private static final class CenteredImageSpan extends ReplacementSpan {
        private final Drawable mDrawable;
        private final int mGap;

        CenteredImageSpan(Drawable drawable, int gap) {
            mDrawable = drawable;
            mGap = gap;
        }

        @Override
        public int getSize(@NonNull Paint paint, CharSequence text,
                int start, int end, @Nullable Paint.FontMetricsInt fm) {
            if (fm != null) {
                Paint.FontMetricsInt pfm = paint.getFontMetricsInt();
                int iconHeight = mDrawable.getBounds().height();
                int textHeight = pfm.descent - pfm.ascent;
                if (iconHeight > textHeight) {
                    int delta = (iconHeight - textHeight) / 2;
                    fm.ascent = Math.min(fm.ascent, pfm.ascent - delta);
                    fm.top = Math.min(fm.top, pfm.top - delta);
                    fm.descent = Math.max(fm.descent, pfm.descent + delta);
                    fm.bottom = Math.max(fm.bottom, pfm.bottom + delta);
                }
            }
            return mDrawable.getBounds().width() + mGap;
        }

        @Override
        public void draw(@NonNull Canvas canvas, CharSequence text,
                int start, int end, float x, int top, int y, int bottom,
                @NonNull Paint paint) {
            Paint.FontMetricsInt pfm = paint.getFontMetricsInt();
            int centerY = y + (pfm.ascent + pfm.descent) / 2;
            int iconHeight = mDrawable.getBounds().height();
            int drawTop = centerY - iconHeight / 2;

            canvas.save();
            canvas.translate(x, drawTop);
            mDrawable.draw(canvas);
            canvas.restore();
        }
    }

    public static final BaseSearchIndexProvider SEARCH_INDEX_DATA_PROVIDER =
            new BaseSearchIndexProvider(R.xml.trickystore_settings);
}
