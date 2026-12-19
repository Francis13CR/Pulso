package cr.pulso.app.ui.common

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import cr.pulso.app.session.ActiveRunState
import cr.pulso.app.session.WorkoutService
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Binds to [WorkoutService] with BIND_AUTO_CREATE for the lifetime of the composition
 * and exposes its [WorkoutService.runState] as a [StateFlow].
 *
 * The emitted value is null until the service is bound/disconnected. A freshly created
 * bound service reports [ActiveRunState] with a null snapshot (no active session), so
 * callers should check `state?.snapshot != null` before treating it as an active run.
 *
 * Unbinds and clears the flow on dispose; never throws if binding fails.
 */
@Composable
fun rememberWorkoutServiceState(retryKey: Int = 0): StateFlow<ActiveRunState?> {
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val state = remember { MutableStateFlow<ActiveRunState?>(null) }
    val stateFlow = remember(state) { state.asStateFlow() }

    DisposableEffect(appContext, retryKey) {
        var collectJob: Job? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val service = (binder as? WorkoutService.LocalBinder)?.service() ?: return
                collectJob?.cancel()
                collectJob = scope.launch {
                    service.runState.collect { runState -> state.value = runState }
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                collectJob?.cancel()
                collectJob = null
                state.value = null
            }
        }
        val bound = runCatching {
            appContext.bindService(
                Intent(appContext, WorkoutService::class.java),
                connection,
                Context.BIND_AUTO_CREATE,
            )
        }.getOrDefault(false)

        onDispose {
            collectJob?.cancel()
            collectJob = null
            if (bound) {
                runCatching { appContext.unbindService(connection) }
            }
            state.value = null
        }
    }

    return stateFlow
}
