package cr.pulso.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.DEFAULT_OPENCODE_GO_MODEL
import cr.pulso.app.core.model.DEFAULT_ZONES
import cr.pulso.app.core.model.HrZone
import cr.pulso.app.core.model.Treadmill
import cr.pulso.app.core.model.Zones
import cr.pulso.app.data.db.DbJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import java.io.IOException

private val Context.pulsoSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pulso_settings",
)

private object PreferencesKeys {
    val ZONES = stringPreferencesKey("zones_json")
    val VOICE_ENABLED = booleanPreferencesKey("voice_enabled")
    val VIBRATION_ENABLED = booleanPreferencesKey("vibration_enabled")
    val REPEAT_INTERVAL_MS = longPreferencesKey("repeat_interval_ms")
    val KM_SPLITS_ENABLED = booleanPreferencesKey("km_splits_enabled")
    val MIN_CADENCE_SPM = intPreferencesKey("min_cadence_spm")
    val TREADMILL_SPEED_KMH = doublePreferencesKey("treadmill_speed_kmh")
    val AUTO_PAUSE = booleanPreferencesKey("auto_pause")
    val STEP_COUNTDOWN = booleanPreferencesKey("step_countdown")
    val START_COUNTDOWN_SEC = intPreferencesKey("start_countdown_sec")
    val METRONOME_SPM = intPreferencesKey("metronome_spm")
    val AUTO_UPLOAD_STRAVA = booleanPreferencesKey("auto_upload_strava")
    val LAST_BACKUP_AT_MS = longPreferencesKey("last_backup_at_ms")
    val BAND_ADDRESS = stringPreferencesKey("band_address")
    val BAND_NAME = stringPreferencesKey("band_name")
    val STRAVA_CLIENT_ID = stringPreferencesKey("strava_client_id")
    val STRAVA_CLIENT_SECRET = stringPreferencesKey("strava_client_secret")
    val STRAVA_ACCESS_TOKEN = stringPreferencesKey("strava_access_token")
    val STRAVA_REFRESH_TOKEN = stringPreferencesKey("strava_refresh_token")
    val STRAVA_EXPIRES_AT_SEC = longPreferencesKey("strava_expires_at_sec")
    val AI_API_KEY = stringPreferencesKey("ai_api_key")
    val AI_MODEL = stringPreferencesKey("ai_model")
    val AGE_YEARS = intPreferencesKey("age_years")
    val WEIGHT_KG = doublePreferencesKey("weight_kg")
    val HEIGHT_CM = intPreferencesKey("height_cm")
    val GENDER = stringPreferencesKey("gender")
    val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
    val TEMPLATES_SEEDED = booleanPreferencesKey("templates_seeded")
}

class SettingsRepository(
    private val dataStore: DataStore<Preferences>,
) {

    constructor(context: Context) : this(context.applicationContext.pulsoSettingsDataStore)

    val settings: Flow<AppSettings> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { it.toAppSettings() }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { preferences ->
            preferences.write(transform(preferences.toAppSettings()))
        }
    }

    suspend fun setZones(zones: List<HrZone>) {
        val errors = Zones.validate(zones)
        require(errors.isEmpty()) { errors.joinToString("; ") }
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.ZONES] = DbJson.encodeToString(zones)
        }
    }

    private fun Preferences.toAppSettings(): AppSettings {
        val zones = this[PreferencesKeys.ZONES]
            ?.let { encoded ->
                runCatching { DbJson.decodeFromString<List<HrZone>>(encoded) }.getOrNull()
            }
            ?: DEFAULT_ZONES
        return AppSettings(
            zones = zones,
            voiceEnabled = this[PreferencesKeys.VOICE_ENABLED] ?: true,
            vibrationEnabled = this[PreferencesKeys.VIBRATION_ENABLED] ?: true,
            repeatIntervalMs = this[PreferencesKeys.REPEAT_INTERVAL_MS] ?: 60_000L,
            kmSplitsEnabled = this[PreferencesKeys.KM_SPLITS_ENABLED] ?: true,
            minCadenceSpm = this[PreferencesKeys.MIN_CADENCE_SPM],
            treadmillSpeedKmh = this[PreferencesKeys.TREADMILL_SPEED_KMH]
                ?: Treadmill.DEFAULT_SPEED_KMH,
            autoPauseEnabled = this[PreferencesKeys.AUTO_PAUSE] ?: true,
            stepCountdownEnabled = this[PreferencesKeys.STEP_COUNTDOWN] ?: true,
            startCountdownSec = this[PreferencesKeys.START_COUNTDOWN_SEC] ?: 5,
            metronomeSpm = this[PreferencesKeys.METRONOME_SPM],
            autoUploadStrava = this[PreferencesKeys.AUTO_UPLOAD_STRAVA] ?: true,
            lastBackupAtMs = this[PreferencesKeys.LAST_BACKUP_AT_MS],
            bandAddress = this[PreferencesKeys.BAND_ADDRESS],
            bandName = this[PreferencesKeys.BAND_NAME],
            stravaClientId = this[PreferencesKeys.STRAVA_CLIENT_ID],
            stravaClientSecret = this[PreferencesKeys.STRAVA_CLIENT_SECRET],
            stravaAccessToken = this[PreferencesKeys.STRAVA_ACCESS_TOKEN],
            stravaRefreshToken = this[PreferencesKeys.STRAVA_REFRESH_TOKEN],
            stravaExpiresAtSec = this[PreferencesKeys.STRAVA_EXPIRES_AT_SEC],
            aiApiKey = this[PreferencesKeys.AI_API_KEY],
            aiModel = this[PreferencesKeys.AI_MODEL] ?: DEFAULT_OPENCODE_GO_MODEL,
            ageYears = this[PreferencesKeys.AGE_YEARS],
            weightKg = this[PreferencesKeys.WEIGHT_KG],
            heightCm = this[PreferencesKeys.HEIGHT_CM],
            gender = this[PreferencesKeys.GENDER],
            onboardingDone = this[PreferencesKeys.ONBOARDING_DONE] ?: false,
            templatesSeeded = this[PreferencesKeys.TEMPLATES_SEEDED] ?: false,
        )
    }

    private fun MutablePreferences.write(settings: AppSettings) {
        this[PreferencesKeys.ZONES] = DbJson.encodeToString(settings.zones)
        this[PreferencesKeys.VOICE_ENABLED] = settings.voiceEnabled
        this[PreferencesKeys.VIBRATION_ENABLED] = settings.vibrationEnabled
        this[PreferencesKeys.REPEAT_INTERVAL_MS] = settings.repeatIntervalMs
        this[PreferencesKeys.KM_SPLITS_ENABLED] = settings.kmSplitsEnabled
        writeNullable(PreferencesKeys.MIN_CADENCE_SPM, settings.minCadenceSpm)
        this[PreferencesKeys.TREADMILL_SPEED_KMH] = settings.treadmillSpeedKmh
        this[PreferencesKeys.AUTO_PAUSE] = settings.autoPauseEnabled
        this[PreferencesKeys.STEP_COUNTDOWN] = settings.stepCountdownEnabled
        this[PreferencesKeys.START_COUNTDOWN_SEC] = settings.startCountdownSec
        writeNullable(PreferencesKeys.METRONOME_SPM, settings.metronomeSpm)
        this[PreferencesKeys.AUTO_UPLOAD_STRAVA] = settings.autoUploadStrava
        writeNullable(PreferencesKeys.LAST_BACKUP_AT_MS, settings.lastBackupAtMs)
        writeNullable(PreferencesKeys.BAND_ADDRESS, settings.bandAddress)
        writeNullable(PreferencesKeys.BAND_NAME, settings.bandName)
        writeNullable(PreferencesKeys.STRAVA_CLIENT_ID, settings.stravaClientId)
        writeNullable(PreferencesKeys.STRAVA_CLIENT_SECRET, settings.stravaClientSecret)
        writeNullable(PreferencesKeys.STRAVA_ACCESS_TOKEN, settings.stravaAccessToken)
        writeNullable(PreferencesKeys.STRAVA_REFRESH_TOKEN, settings.stravaRefreshToken)
        writeNullable(PreferencesKeys.STRAVA_EXPIRES_AT_SEC, settings.stravaExpiresAtSec)
        writeNullable(PreferencesKeys.AI_API_KEY, settings.aiApiKey)
        this[PreferencesKeys.AI_MODEL] = settings.aiModel
        writeNullable(PreferencesKeys.AGE_YEARS, settings.ageYears)
        writeNullable(PreferencesKeys.WEIGHT_KG, settings.weightKg)
        writeNullable(PreferencesKeys.HEIGHT_CM, settings.heightCm)
        writeNullable(PreferencesKeys.GENDER, settings.gender)
        this[PreferencesKeys.ONBOARDING_DONE] = settings.onboardingDone
        this[PreferencesKeys.TEMPLATES_SEEDED] = settings.templatesSeeded
    }

    private fun <T> MutablePreferences.writeNullable(
        key: Preferences.Key<T>,
        value: T?,
    ) {
        if (value == null) remove(key) else this[key] = value
    }
}
