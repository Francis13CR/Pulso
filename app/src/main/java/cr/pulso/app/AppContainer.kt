package cr.pulso.app

import android.app.Application
import cr.pulso.app.alerts.AndroidSpeaker
import cr.pulso.app.alerts.AndroidVibration
import cr.pulso.app.alerts.Speaker
import cr.pulso.app.ai.OpenCodeGoClient
import cr.pulso.app.alerts.Vibration
import cr.pulso.app.ble.AndroidBandManager
import cr.pulso.app.ble.BandManager
import cr.pulso.app.data.SessionRepository
import cr.pulso.app.data.SettingsRepository
import cr.pulso.app.data.TemplateRepository
import cr.pulso.app.data.db.PulsoDatabase
import cr.pulso.app.location.FusedLocationSampler
import cr.pulso.app.location.LocationSampler
import cr.pulso.app.strava.StravaAuth
import cr.pulso.app.strava.StravaClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

class AppContainer(application: Application) {

    val application: Application = application
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: PulsoDatabase = PulsoDatabase.get(application)
    val settingsRepository: SettingsRepository = SettingsRepository(application)
    val templateRepository: TemplateRepository = TemplateRepository(database)
    val sessionRepository: SessionRepository = SessionRepository(database)

    private val httpClient: OkHttpClient = OkHttpClient()
    val stravaAuth: StravaAuth = StravaAuth(httpClient)
    val stravaClient: StravaClient = StravaClient(httpClient)
    val openCodeGoClient: OpenCodeGoClient = OpenCodeGoClient(
        userAgent = "Pulso-Android/${BuildConfig.VERSION_NAME}",
    )

    val bandManager: BandManager by lazy {
        AndroidBandManager(application, appScope)
    }

    fun createBandManager(): BandManager = AndroidBandManager(application, appScope)

    fun createSpeaker(): Speaker = AndroidSpeaker(application)

    fun createVibration(): Vibration = AndroidVibration(application)

    fun createLocationSampler(): LocationSampler = FusedLocationSampler(application)
}
