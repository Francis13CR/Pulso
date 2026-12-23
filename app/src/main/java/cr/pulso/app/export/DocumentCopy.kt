package cr.pulso.app.export

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Copies between the app's files and a document the user picked in the system file picker. */
internal object DocumentCopy {

    suspend fun toDocument(context: Context, file: File, uri: Uri): Result<Unit> =
        copy("No se pudo guardar el archivo") {
            // "wt" truncates: replacing a longer existing file must not leave its tail behind.
            val output = context.contentResolver.openOutputStream(uri, "wt")
                ?: throw IOException("no se pudo abrir el destino")
            output.use { out -> file.inputStream().use { it.copyTo(out) } }
        }

    suspend fun fromDocument(context: Context, uri: Uri, file: File): Result<Unit> =
        copy("No se pudo leer el archivo") {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IOException("no se pudo abrir el archivo")
            input.use { source -> file.outputStream().use { source.copyTo(it) } }
        }

    private suspend fun copy(message: String, block: () -> Unit): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            block()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IOException("$message: ${e.message ?: "error desconocido"}", e))
        }
    }
}
