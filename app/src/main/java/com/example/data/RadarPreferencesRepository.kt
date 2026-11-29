package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.RadarOrientationMode
import com.example.model.RadioFilter
import com.example.model.WifiBand
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.radarPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "signal_radar_prefs"
)

data class RadarPreferences(
    val orientationMode: RadarOrientationMode = RadarOrientationMode.HEADING_UP,
    val radioFilter: RadioFilter = RadioFilter.ALL,
    val sweepAnimationEnabled: Boolean = true,
    val analyzerBand: WifiBand = WifiBand.BAND_2_4_GHZ,
    val darkTheme: Boolean = true,
    val soundEffectsEnabled: Boolean = true,
)

class RadarPreferencesRepository(private val context: Context) {
    private object Keys {
        val ORIENTATION_MODE = stringPreferencesKey("orientation_mode")
        val RADIO_FILTER = stringPreferencesKey("radio_filter")
        val SWEEP_ANIMATION = booleanPreferencesKey("sweep_animation")
        val ANALYZER_BAND = stringPreferencesKey("analyzer_band")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val SOUND_EFFECTS = booleanPreferencesKey("sound_effects")
    }

    val preferencesFlow: Flow<RadarPreferences> = context.radarPreferencesDataStore.data.map { prefs ->
        RadarPreferences(
            orientationMode = prefs[Keys.ORIENTATION_MODE]?.let {
                runCatching { RadarOrientationMode.valueOf(it) }.getOrNull()
            } ?: RadarOrientationMode.HEADING_UP,
            radioFilter = prefs[Keys.RADIO_FILTER]?.let {
                runCatching { RadioFilter.valueOf(it) }.getOrNull()
            } ?: RadioFilter.ALL,
            sweepAnimationEnabled = prefs[Keys.SWEEP_ANIMATION] ?: true,
            analyzerBand = prefs[Keys.ANALYZER_BAND]?.let {
                runCatching { WifiBand.valueOf(it) }.getOrNull()
            } ?: WifiBand.BAND_2_4_GHZ,
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            soundEffectsEnabled = prefs[Keys.SOUND_EFFECTS] ?: true,
        )
    }

    suspend fun setOrientationMode(mode: RadarOrientationMode) {
        context.radarPreferencesDataStore.edit { it[Keys.ORIENTATION_MODE] = mode.name }
    }

    suspend fun setRadioFilter(filter: RadioFilter) {
        context.radarPreferencesDataStore.edit { it[Keys.RADIO_FILTER] = filter.name }
    }

    suspend fun setSweepAnimationEnabled(enabled: Boolean) {
        context.radarPreferencesDataStore.edit { it[Keys.SWEEP_ANIMATION] = enabled }
    }

    suspend fun setAnalyzerBand(band: WifiBand) {
        context.radarPreferencesDataStore.edit { it[Keys.ANALYZER_BAND] = band.name }
    }

    suspend fun setDarkTheme(dark: Boolean) {
        context.radarPreferencesDataStore.edit { it[Keys.DARK_THEME] = dark }
    }

    suspend fun setSoundEffectsEnabled(enabled: Boolean) {
        context.radarPreferencesDataStore.edit { it[Keys.SOUND_EFFECTS] = enabled }
    }
}
