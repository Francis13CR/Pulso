package cr.pulso.app.export

import android.content.Context
import java.io.File

object TcxShare {

    fun share(
        context: Context,
        file: File,
        chooserTitle: String = "Compartir TCX",
    ): Result<Unit> = FileShare.share(
        context = context,
        file = file,
        mimeType = "application/xml",
        label = "TCX",
        chooserTitle = chooserTitle,
    )
}
