package com.android.settings.display.ambient

import android.content.Context
import android.provider.Settings.Secure
import androidx.preference.ListPreference
import androidx.test.core.app.ApplicationProvider
import com.android.internal.display.AodTimeoutSettings
import com.android.settings.R
import com.android.settings.testutils.SettingsStoreRule
import com.android.settingslib.preference.createAndBindWidget
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AmbientDisplayTimeoutPreferenceTest {
    @get:Rule val settingsStoreRule = SettingsStoreRule()
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun defaultsToNever() {
        val preference = AmbientDisplayTimeoutPreference(context)
        val widget: ListPreference = preference.createAndBindWidget(context)

        assertThat(widget.summary).isEqualTo(context.getString(R.string.clover_aod_timeout_never))
    }

    @Test
    fun selectingADurationStoresItInSecureSettings() {
        Secure.putInt(context.contentResolver, Secure.DOZE_ALWAYS_ON, 1)
        val preference = AmbientDisplayTimeoutPreference(context)
        val widget: ListPreference = preference.createAndBindWidget(context)

        widget.value = "30000"

        assertThat(Secure.getInt(context.contentResolver, AodTimeoutSettings.KEY)).isEqualTo(30_000)
        assertThat(preference.getSummary(context))
            .isEqualTo(context.getString(R.string.clover_aod_timeout_30_seconds))
    }

    @Test
    fun turningAodOffDisablesTheSelectorButKeepsTheDuration() {
        Secure.putInt(context.contentResolver, AodTimeoutSettings.KEY, 30_000)
        val preference = AmbientDisplayTimeoutPreference(context)
        Secure.putInt(context.contentResolver, Secure.DOZE_ALWAYS_ON, 1)
        assertThat(preference.isEnabled(context)).isTrue()

        Secure.putInt(context.contentResolver, Secure.DOZE_ALWAYS_ON, 0)

        assertThat(preference.isEnabled(context)).isFalse()
        assertThat(Secure.getInt(context.contentResolver, AodTimeoutSettings.KEY)).isEqualTo(30_000)
    }

    @Test
    fun allDurationChoicesAreSupportedBySystemUi() {
        val preference = AmbientDisplayTimeoutPreference(context)
        val values = context.resources.getStringArray(preference.values)
        val entries = context.resources.getTextArray(preference.valuesDescription)

        assertThat(values.size).isEqualTo(entries.size)
        assertThat(values.first()).isEqualTo("0")
        assertThat(values.all { AodTimeoutSettings.isSupportedDuration(it.toInt()) }).isTrue()
    }
}
