package cr.pulso.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import cr.pulso.app.session.WorkoutService
import cr.pulso.app.ui.AppNav
import cr.pulso.app.ui.NavRequest
import cr.pulso.app.ui.theme.PulsoTheme

class MainActivity : ComponentActivity() {

    private val navRequest = mutableStateOf<NavRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only route the launch intent on a fresh start; on configuration change or
        // process restore the nav state is reused instead of replaying old extras.
        if (savedInstanceState == null) {
            handleIntent(intent)
        }
        val container = (application as PulsoApp).container
        setContent {
            PulsoTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    AppNav(
                        container = container,
                        appName = stringResource(R.string.app_name),
                        navRequest = navRequest.value,
                        onNavRequestHandled = { navRequest.value = null },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        navRequestForIntent(intent)?.let { navRequest.value = it }
        consumeNavExtras(intent)
    }
}

/**
 * Maps a launch/notification intent to a navigation request. Kept pure so the routing
 * precedence is unit-tested: finish confirmation > active-run > finished summary.
 */
internal fun navRequestForIntent(intent: Intent?): NavRequest? {
    if (intent == null) return null
    if (intent.getBooleanExtra(WorkoutService.EXTRA_OPEN_FINISH_CONFIRM, false)) {
        return NavRequest.OpenFinishConfirm
    }
    if (intent.getBooleanExtra(WorkoutService.EXTRA_OPEN_ACTIVE_RUN, false)) {
        return NavRequest.OpenActiveRun
    }
    val sessionId = intent.getStringExtra(WorkoutService.EXTRA_SESSION_ID)
    return if (!sessionId.isNullOrBlank()) NavRequest.OpenSummary(sessionId) else null
}

/**
 * Consumes routing extras so a configuration change or process restore does not replay
 * the same navigation request.
 */
internal fun consumeNavExtras(intent: Intent?) {
    intent ?: return
    intent.removeExtra(WorkoutService.EXTRA_SESSION_ID)
    intent.removeExtra(WorkoutService.EXTRA_OPEN_FINISH_CONFIRM)
    intent.removeExtra(WorkoutService.EXTRA_OPEN_ACTIVE_RUN)
}
