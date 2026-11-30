package dev.gritmark.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.gritmark.core.units.UnitSystem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class UserSettings(
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val bodyWeightKg: Double = 75.0,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext context: Context) {
    private val store = context.dataStore

    private object Keys {
        val UNITS = stringPreferencesKey("unit_system")
        val BODY_WEIGHT = doublePreferencesKey("body_weight_kg")
        val THEME = stringPreferencesKey("theme_mode")
    }

    val settings: Flow<UserSettings> = store.data.map { p ->
        UserSettings(
            unitSystem = p[Keys.UNITS].toEnum(UnitSystem.METRIC),
            bodyWeightKg = p[Keys.BODY_WEIGHT] ?: 75.0,
            themeMode = p[Keys.THEME].toEnum(ThemeMode.SYSTEM),
        )
    }

    suspend fun setUnitSystem(v: UnitSystem) = store.edit { it[Keys.UNITS] = v.name }
    suspend fun setBodyWeightKg(v: Double) = store.edit { it[Keys.BODY_WEIGHT] = v }
    suspend fun setThemeMode(v: ThemeMode) = store.edit { it[Keys.THEME] = v.name }

    /** Raw access for feature-specific settings (e.g. nutrient targets) kept in the same store. */
    internal val dataStore get() = store
}

inline fun <reified E : Enum<E>> String?.toEnum(default: E): E =
    this?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: default
