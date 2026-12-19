package cr.pulso.app.ui.common

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/** Opens an external URL in the browser, returning a Spanish failure if none exists. */
fun openExternalUrl(context: Context, url: String): Result<Unit> = try {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    Result.success(Unit)
} catch (e: ActivityNotFoundException) {
    Result.failure(IllegalStateException("No hay un navegador disponible.", e))
} catch (e: Exception) {
    Result.failure(IllegalStateException("No se pudo abrir el enlace.", e))
}
