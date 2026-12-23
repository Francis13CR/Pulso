package cr.pulso.app.strava

import android.annotation.SuppressLint
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.util.Log
import cr.pulso.app.PulsoApp
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.data.SessionUploader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Uploads a finished session on its own, waiting for a connection and retrying network failures. */
object AutoUpload {
    const val MIN_ACTIVE_MS = 120_000L
    const val MIN_DISTANCE_METERS = 200.0
    private const val EXTRA_SESSION_ID = "session_id"
    private const val RETRY_MS = 30_000L
    private const val TAG = "AutoUpload"

    /** Very short sessions are usually tests; they can still be uploaded by hand. */
    fun shouldUpload(settings: AppSettings, summary: SessionSummary): Boolean =
        isEnabled(settings) &&
            summary.activeTimeMs >= MIN_ACTIVE_MS &&
            summary.distanceMeters >= MIN_DISTANCE_METERS

    fun isEnabled(settings: AppSettings): Boolean = settings.autoUploadStrava && settings.stravaConfigured()

    @SuppressLint("MissingPermission")
    fun schedule(context: Context, sessionId: String) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        fun job(expedited: Boolean): JobInfo {
            val builder = JobInfo.Builder(
                sessionId.hashCode(),
                ComponentName(context, StravaUploadJobService::class.java),
            )
                .setExtras(PersistableBundle().apply { putString(EXTRA_SESSION_ID, sessionId) })
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(RETRY_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setPersisted(true)
            if (expedited && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setExpedited(true)
            return builder.build()
        }
        val scheduled = runCatching { scheduler.schedule(job(expedited = true)) }
            .getOrDefault(JobScheduler.RESULT_FAILURE)
        if (scheduled == JobScheduler.RESULT_SUCCESS) return
        runCatching { scheduler.schedule(job(expedited = false)) }
            .onFailure { Log.w(TAG, "No se pudo programar la subida de $sessionId", it) }
    }

    fun sessionId(params: JobParameters): String? = params.extras.getString(EXTRA_SESSION_ID)

    /** True when the attempt failed for a reason that may go away by itself. */
    suspend fun attempt(settings: AppSettings, uploader: SessionUploader, sessionId: String): Boolean {
        if (!isEnabled(settings)) return false
        val outcome = uploader.upload(sessionId)
        return outcome is UploadOutcome.Error && outcome.retryable
    }
}

class StravaUploadJobService : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val sessionId = AutoUpload.sessionId(params) ?: return false
        val container = (application as PulsoApp).container
        running[params.jobId] = scope.launch {
            val retry = try {
                AutoUpload.attempt(container.settingsRepository.current(), container.sessionUploader, sessionId)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("StravaUploadJob", "Falló la subida automática de $sessionId", e)
                false
            }
            jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
