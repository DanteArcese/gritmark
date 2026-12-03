package dev.gritmark.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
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
    /** Workouts (strength sessions + runs/rides/walks/hikes) per Monday-based week. 0 = off. */
    val weeklySessionGoal: Int = 3,
    /** Run/ride/walk/hike distance per week, meters. 0 = off. */
    val weeklyDistanceGoalM: Double = 0.0,
    /** Check GitHub Releases in the background and install new builds (GitHub builds only). */
    val autoUpdate: Boolean = true,
    /** Speak step changes and splits during recordings (TextToSpeech, on-device). */
    val voiceCues: Boolean = true,
    /** Announce every km / mile on any recording. */
    val spokenSplits: Boolean = false,
    /** "Speed up" / "ease off" when off a step's pace target for ~20 s (#26). */
    val offPaceAlerts: Boolean = false,
    /** Finish and save a workout run when its last step ends (#35); workouts can override. */
    val autoFinish: Boolean = false,
    /** Asked once whether to turn on off-pace alerts (#35). */
    val offPacePrompted: Boolean = false,
    /** Height in meters (0 = not set) and sex ("M", "F" or ""), for the Navy body-fat estimate. */
    val heightM: Double = 0.0,
    /** Body goal for calorie/protein suggestions (#14). */
    val bodyGoal: dev.gritmark.progress.BodyGoal = dev.gritmark.progress.BodyGoal(),
    /** When suggested targets were last applied (ISO date), or empty. */
    val targetsAppliedOn: String = "",
    /** Bar weight, plates and warm-up scheme (JSON); defaults follow the unit system. */
    val barbell: dev.gritmark.workout.data.BarbellSetup = dev.gritmark.workout.data.BarbellSetup(),
    val sex: String = "",
    /** Reminder settings (JSON, see core/remind/Reminders.kt); all off by default. */
    val reminders: dev.gritmark.core.remind.Reminders = dev.gritmark.core.remind.Reminders(),
    val lastUpdateCheck: Long = 0,
    /** Running goal (issue #5): BestEffortDistance name, target seconds, race date (ISO) or "". */
    val goalDistance: String = "",
    val goalSeconds: Long = 0,
    val goalRaceDate: String = "",
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext context: Context) {
    private val store = context.dataStore

    private object Keys {
        val UNITS = stringPreferencesKey("unit_system")
        val BODY_WEIGHT = doublePreferencesKey("body_weight_kg")
        val THEME = stringPreferencesKey("theme_mode")
        val SESSION_GOAL = intPreferencesKey("weekly_session_goal")
        val DISTANCE_GOAL = doublePreferencesKey("weekly_distance_goal_m")
        val AUTO_UPDATE = booleanPreferencesKey("auto_update")
        val VOICE_CUES = booleanPreferencesKey("voice_cues")
        val SPOKEN_SPLITS = booleanPreferencesKey("spoken_splits")
        val OFF_PACE = booleanPreferencesKey("off_pace_alerts")
        val AUTO_FINISH = booleanPreferencesKey("auto_finish")
        val OFF_PACE_PROMPTED = booleanPreferencesKey("off_pace_prompted")
        val REMINDERS = stringPreferencesKey("reminders")
        val HEIGHT = androidx.datastore.preferences.core.doublePreferencesKey("height_m")
        val SEX = stringPreferencesKey("sex")
        val BARBELL = stringPreferencesKey("barbell")
        val GOAL_DIR = stringPreferencesKey("goal_direction")
        val GOAL_RATE = androidx.datastore.preferences.core.doublePreferencesKey("goal_rate_kg")
        val GOAL_PROTEIN = androidx.datastore.preferences.core.doublePreferencesKey("goal_protein_g_per_kg")
        val TARGETS_APPLIED = stringPreferencesKey("targets_applied_on")
        val LAST_UPDATE_CHECK = longPreferencesKey("last_update_check")
        val GOAL_DISTANCE = stringPreferencesKey("goal_distance")
        val GOAL_SECONDS = longPreferencesKey("goal_seconds")
        val GOAL_RACE_DATE = stringPreferencesKey("goal_race_date")
    }

    val settings: Flow<UserSettings> = store.data.map { p ->
        UserSettings(
            unitSystem = p[Keys.UNITS].toEnum(UnitSystem.METRIC),
            bodyWeightKg = p[Keys.BODY_WEIGHT] ?: 75.0,
            themeMode = p[Keys.THEME].toEnum(ThemeMode.SYSTEM),
            weeklySessionGoal = p[Keys.SESSION_GOAL] ?: 3,
            weeklyDistanceGoalM = p[Keys.DISTANCE_GOAL] ?: 0.0,
            autoUpdate = p[Keys.AUTO_UPDATE] ?: true,
            voiceCues = p[Keys.VOICE_CUES] ?: true,
            spokenSplits = p[Keys.SPOKEN_SPLITS] ?: false,
            offPaceAlerts = p[Keys.OFF_PACE] ?: false,
            autoFinish = p[Keys.AUTO_FINISH] ?: false,
            offPacePrompted = p[Keys.OFF_PACE_PROMPTED] ?: false,
            reminders = dev.gritmark.core.remind.Reminders.decode(p[Keys.REMINDERS]),
            heightM = p[Keys.HEIGHT] ?: 0.0,
            sex = p[Keys.SEX] ?: "",
            barbell = dev.gritmark.workout.data.BarbellSetup.decode(p[Keys.BARBELL]),
            bodyGoal = dev.gritmark.progress.BodyGoal(
                runCatching { dev.gritmark.progress.GoalDirection.valueOf(p[Keys.GOAL_DIR] ?: "") }.getOrDefault(dev.gritmark.progress.GoalDirection.MAINTAIN),
                p[Keys.GOAL_RATE] ?: 0.25, p[Keys.GOAL_PROTEIN] ?: 1.8,
            ),
            targetsAppliedOn = p[Keys.TARGETS_APPLIED] ?: "",
            lastUpdateCheck = p[Keys.LAST_UPDATE_CHECK] ?: 0,
            goalDistance = p[Keys.GOAL_DISTANCE] ?: "",
            goalSeconds = p[Keys.GOAL_SECONDS] ?: 0,
            goalRaceDate = p[Keys.GOAL_RACE_DATE] ?: "",
        )
    }

    suspend fun setUnitSystem(v: UnitSystem) = store.edit { it[Keys.UNITS] = v.name }
    suspend fun setBodyWeightKg(v: Double) = store.edit { it[Keys.BODY_WEIGHT] = v }
    suspend fun setThemeMode(v: ThemeMode) = store.edit { it[Keys.THEME] = v.name }
    suspend fun setWeeklySessionGoal(v: Int) = store.edit { it[Keys.SESSION_GOAL] = v }
    suspend fun setWeeklyDistanceGoalM(v: Double) = store.edit { it[Keys.DISTANCE_GOAL] = v }
    suspend fun setAutoUpdate(v: Boolean) = store.edit { it[Keys.AUTO_UPDATE] = v }
    suspend fun setVoiceCues(v: Boolean) = store.edit { it[Keys.VOICE_CUES] = v }
    suspend fun setSpokenSplits(v: Boolean) = store.edit { it[Keys.SPOKEN_SPLITS] = v }
    suspend fun setOffPaceAlerts(v: Boolean) = store.edit { it[Keys.OFF_PACE] = v; it[Keys.OFF_PACE_PROMPTED] = true }
    suspend fun setAutoFinish(v: Boolean) = store.edit { it[Keys.AUTO_FINISH] = v }
    suspend fun setOffPacePrompted() = store.edit { it[Keys.OFF_PACE_PROMPTED] = true }
    suspend fun setBodyGoal(g: dev.gritmark.progress.BodyGoal) = store.edit {
        it[Keys.GOAL_DIR] = g.direction.name; it[Keys.GOAL_RATE] = g.rateKgPerWeek; it[Keys.GOAL_PROTEIN] = g.proteinGPerKg
    }
    suspend fun setTargetsAppliedOn(date: String) = store.edit { it[Keys.TARGETS_APPLIED] = date }
    suspend fun setBarbell(b: dev.gritmark.workout.data.BarbellSetup) = store.edit { it[Keys.BARBELL] = dev.gritmark.workout.data.BarbellSetup.encode(b) }
    suspend fun setBody(heightM: Double, sex: String) = store.edit { it[Keys.HEIGHT] = heightM; it[Keys.SEX] = sex }
    suspend fun setReminders(r: dev.gritmark.core.remind.Reminders) = store.edit { it[Keys.REMINDERS] = dev.gritmark.core.remind.Reminders.encode(r) }
    suspend fun setLastUpdateCheck(v: Long) = store.edit { it[Keys.LAST_UPDATE_CHECK] = v }
    suspend fun setRunningGoal(distance: String, seconds: Long, raceDate: String) = store.edit {
        it[Keys.GOAL_DISTANCE] = distance; it[Keys.GOAL_SECONDS] = seconds; it[Keys.GOAL_RACE_DATE] = raceDate
    }
}

inline fun <reified E : Enum<E>> String?.toEnum(default: E): E =
    this?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: default
