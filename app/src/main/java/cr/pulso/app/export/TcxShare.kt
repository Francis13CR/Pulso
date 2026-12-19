package cr.pulso.app.export

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import cr.pulso.app.BuildConfig
import java.io.File

object TcxShare {

    fun share(
        context: Context,
        file: File,
        chooserTitle: String = "Compartir TCX",
    ): Result<Unit> {
        if (!file.isFile || !file.canRead() || file.length() == 0L) {
            return Result.failure(IllegalStateException("El archivo TCX no está disponible."))
        }
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${BuildConfig.APPLICATION_ID}.fileprovider",
                file,
            )
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/xml"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newUri(context.contentResolver, "TCX", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, chooserTitle)
            if (context !is Activity) {
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("No se pudo compartir el archivo TCX: no hay una app disponible.", e),
            )
        }
    }
}
