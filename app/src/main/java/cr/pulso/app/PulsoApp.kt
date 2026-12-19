package cr.pulso.app

import android.app.Application
import android.util.Log
import kotlinx.coroutines.launch

class PulsoApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.appScope.launch {
            try {
                container.templateRepository.seedIfNeeded(container.settingsRepository)
            } catch (e: Exception) {
                Log.w(TAG, "No se pudieron sembrar las plantillas iniciales", e)
            }
        }
    }

    private companion object {
        const val TAG = "PulsoApp"
    }
}
