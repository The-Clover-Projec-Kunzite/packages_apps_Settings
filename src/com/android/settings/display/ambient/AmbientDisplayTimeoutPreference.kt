package com.android.settings.display.ambient

import android.content.Context
import android.provider.Settings.Secure.DOZE_ALWAYS_ON
import androidx.preference.ListPreference
import com.android.internal.display.AodTimeoutSettings
import com.android.settings.R
import com.android.settingslib.datastore.KeyValueStore
import com.android.settingslib.datastore.SettingsSecureStore
import com.android.settingslib.metadata.DiscreteStringValue
import com.android.settingslib.metadata.PersistentPreference
import com.android.settingslib.metadata.PreferenceSummaryProvider
import com.android.settingslib.metadata.preferencesapi.preconditions.PreconditionStability
import com.android.settingslib.preference.PreferenceBinding

class AmbientDisplayTimeoutPreference(context: Context) :
    PersistentPreference<String>, DiscreteStringValue, PreferenceBinding, PreferenceSummaryProvider {
    private val aodStorage = AmbientDisplayStorage(context)
    private val timeoutStorage =
        SettingsSecureStore.get(context).apply { setDefaultValue(AodTimeoutSettings.KEY, NEVER) }

    override val key: String
        get() = AodTimeoutSettings.KEY

    override val title: Int
        get() = R.string.clover_aod_timeout_title

    override val purpose: Int
        get() = R.string.clover_aod_timeout_purpose

    override val values: Int
        get() = R.array.clover_aod_timeout_values

    override val valuesDescription: Int
        get() = R.array.clover_aod_timeout_entries

    override val valueType: Class<String>
        get() = String::class.javaObjectType

    override val supportsWrite = true

    override fun createWidget(context: Context) = ListPreference(context)

    override fun storage(context: Context): KeyValueStore = timeoutStorage

    override fun dependencies(context: Context) = arrayOf(AmbientDisplayMainSwitchPreference.KEY)

    override fun getEnabledStability() = PreconditionStability.UNSTABLE

    override fun isEnabled(context: Context) = aodStorage.getBoolean(DOZE_ALWAYS_ON) == true

    override fun getSummary(context: Context): CharSequence {
        val value = timeoutStorage.getString(key) ?: NEVER
        val resources = context.resources
        val index = resources.getStringArray(values).indexOf(value).coerceAtLeast(0)
        return resources.getTextArray(valuesDescription)[index]
    }

    private companion object {
        const val NEVER = "0"
    }
}
