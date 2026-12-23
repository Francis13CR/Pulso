package cr.pulso.app.session

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import cr.pulso.app.MainActivity
import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionSnapshot
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.core.model.SessionSummary
import java.util.Locale

object WorkoutNotification {

    const val CHANNEL_ID = "pulso_workout"
    const val CHANNEL_NAME = "Entrenamiento"
    const val TITLE_FINAL = "Entrenamiento guardado"

    private const val REQ_CONTENT_ACTIVE = 1101
    private const val REQ_ACTION_PAUSE = 1102
    private const val REQ_ACTION_RESUME = 1103
    private const val REQ_ACTION_SKIP = 1104
    private const val REQ_ACTION_FINISH = 1105
    private const val REQ_CONTENT_FINAL = 1106

    fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Estado y controles del entrenamiento en curso"
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    fun buildInitialNotification(context: Context, title: String): Notification =
        baseBuilder(context, title.ifBlank { "Pulso" }, "Iniciando…")
            .setOngoing(true)
            .build()

    fun buildRestoringNotification(context: Context): Notification =
        baseBuilder(context, "Pulso", "Restaurando entrenamiento…")
            .setOngoing(true)
            .build()

    fun buildFinalizingNotification(context: Context, title: String): Notification =
        baseBuilder(context, title.ifBlank { "Entrenamiento" }, "Finalizando…")
            .setOngoing(true)
            .build()

    fun buildActiveNotification(context: Context, snapshot: SessionSnapshot): Notification {
        val builder = baseBuilder(context, activeTitle(snapshot), activeText(snapshot))
            .setOngoing(true)
            .setContentIntent(
                mainActivityIntent(
                    context = context,
                    requestCode = REQ_CONTENT_ACTIVE,
                    sessionId = null,
                    openFinishConfirm = false,
                    openActiveRun = true,
                ),
            )

        if (snapshot.status == SessionStatus.PAUSED) {
            builder.addAction(
                0,
                "Reanudar",
                serviceAction(context, REQ_ACTION_RESUME, WorkoutService.ACTION_RESUME),
            )
        } else {
            builder.addAction(
                0,
                "Pausar",
                serviceAction(context, REQ_ACTION_PAUSE, WorkoutService.ACTION_PAUSE),
            )
        }
        if (shouldOfferSkipRest(snapshot)) {
            builder.addAction(
                0,
                "Saltar descanso",
                serviceAction(context, REQ_ACTION_SKIP, WorkoutService.ACTION_SKIP),
            )
        }
        builder.addAction(
            0,
            "Finalizar",
            mainActivityIntent(context, REQ_ACTION_FINISH, snapshot.sessionId, true),
        )
        return builder.build()
    }

    fun buildFinalNotification(
        context: Context,
        summary: SessionSummary,
        sessionId: String,
    ): Notification =
        baseBuilder(context, TITLE_FINAL, finalText(summary))
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(mainActivityIntent(context, REQ_CONTENT_FINAL, sessionId, false))
            .build()

    // ---------- Pure formatting helpers ----------

    fun activeTitle(snapshot: SessionSnapshot): String {
        val parts = mutableListOf(snapshot.title.ifBlank { "Entrenamiento" })
        val step = snapshot.activeStep
        if (snapshot.mode == SessionMode.INTERVAL && step != null) {
            parts += step.label
        }
        if (snapshot.planCompleted) {
            parts += "modo libre"
        }
        if (snapshot.status == SessionStatus.PAUSED) {
            parts += if (snapshot.autoPaused) "PAUSA AUTOMÁTICA" else "PAUSADO"
        }
        return parts.joinToString(" · ")
    }

    fun activeText(snapshot: SessionSnapshot): String {
        val hr = snapshot.hrBpm?.toString() ?: "--"
        val pace = formatPace(snapshot.currentPaceSecPerKm)
        val distance = formatDistanceKm(snapshot.distanceMeters)
        val time = formatDuration(snapshot.activeTimeMs)
        return "FC $hr · $pace /km · $distance km · $time"
    }

    fun finalText(summary: SessionSummary): String =
        "${summary.title} · ${formatDistanceKm(summary.distanceMeters)} km · " +
            formatDuration(summary.activeTimeMs)

    fun shouldOfferSkipRest(snapshot: SessionSnapshot): Boolean =
        snapshot.status == SessionStatus.RUNNING &&
            snapshot.mode == SessionMode.INTERVAL &&
            snapshot.activeStep?.kind == BlockType.REST

    fun formatPace(secPerKm: Int?): String {
        if (secPerKm == null || secPerKm <= 0) return "--:--"
        val minutes = secPerKm / 60
        val seconds = secPerKm % 60
        return String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
    }

    fun formatDuration(ms: Long): String {
        val totalSeconds = if (ms <= 0L) 0L else ms / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
        }
    }

    fun formatDistanceKm(meters: Double): String {
        val km = if (meters.isFinite()) meters.coerceAtLeast(0.0) / 1000.0 else 0.0
        return String.format(Locale.US, "%.2f", km).replace('.', ',')
    }

    // ---------- Internals ----------

    private fun baseBuilder(context: Context, title: String, text: String): NotificationCompat.Builder {
        createChannel(context)
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
    }

    private fun serviceAction(context: Context, requestCode: Int, action: String): PendingIntent {
        val intent = Intent(context, WorkoutService::class.java).setAction(action)
        return PendingIntent.getService(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun mainActivityIntent(
        context: Context,
        requestCode: Int,
        sessionId: String?,
        openFinishConfirm: Boolean,
        openActiveRun: Boolean = false,
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (!sessionId.isNullOrBlank()) {
                putExtra(WorkoutService.EXTRA_SESSION_ID, sessionId)
            }
            if (openFinishConfirm) {
                putExtra(WorkoutService.EXTRA_OPEN_FINISH_CONFIRM, true)
            }
            if (openActiveRun) {
                putExtra(WorkoutService.EXTRA_OPEN_ACTIVE_RUN, true)
            }
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
