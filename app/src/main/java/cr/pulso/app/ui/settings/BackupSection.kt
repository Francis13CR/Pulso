package cr.pulso.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cr.pulso.app.AppContainer
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.data.BackupManager
import cr.pulso.app.data.BackupManifest
import cr.pulso.app.export.DocumentCopy
import cr.pulso.app.ui.common.ConfirmDialog
import cr.pulso.app.ui.common.OutlinedSectionCard
import cr.pulso.app.ui.common.PrimaryButton
import cr.pulso.app.ui.common.SecondaryButton
import cr.pulso.app.ui.common.formatSessionDateTime
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

@Composable
internal fun BackupSection(container: AppContainer, settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Pair<File, BackupManifest>?>(null) }
    val workFile = remember { File(context.cacheDir, "respaldo.zip") }
    DisposableEffect(Unit) {
        onDispose { if (working == null) workFile.delete() }
    }

    fun run(label: String, block: suspend () -> Result<String?>) {
        if (working != null) return
        working = label
        message = null
        // Application-scoped: leaving Settings must not cut a backup or a restore in half.
        container.appScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            val result = block()
            failed = result.isFailure
            message = result.fold({ it }, { it.message ?: "Algo salió mal." })
            working = null
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BackupManager.MIME_TYPE),
    ) { uri ->
        if (uri != null) {
            run("Creando respaldo…") {
                val saved = container.backupManager.write(workFile).mapCatching { manifest ->
                    DocumentCopy.toDocument(context.applicationContext, workFile, uri).getOrThrow()
                    val now = System.currentTimeMillis()
                    container.settingsRepository.update { it.copy(lastBackupAtMs = now) }
                    "Respaldo guardado: ${contents(manifest)}."
                }
                workFile.delete()
                saved
            }
        }
    }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            run("Revisando archivo…") {
                DocumentCopy.fromDocument(context.applicationContext, uri, workFile).mapCatching {
                    pending = workFile to container.backupManager.inspect(workFile).getOrThrow()
                    null
                }.onFailure { workFile.delete() }
            }
        }
    }

    OutlinedSectionCard {
        Text(
            text = "Guarda en un solo archivo todos tus entrenamientos, rutinas y ajustes. Elige Drive " +
                "al guardarlo para tenerlo fuera del teléfono.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = settings.lastBackupAtMs?.let { "Último respaldo: ${formatSessionDateTime(it)}" }
                ?: "Todavía no has hecho un respaldo.",
            style = MaterialTheme.typography.bodyLarge,
        )
        PrimaryButton(
            text = "Guardar respaldo",
            onClick = { saveLauncher.launch("pulso-respaldo-${LocalDate.now()}.zip") },
            enabled = working == null,
            modifier = Modifier.fillMaxWidth(),
        )
        SecondaryButton(
            text = "Restaurar respaldo",
            // Drive does not always report the ZIP type, so any file can be picked and is checked after.
            onClick = { openLauncher.launch(arrayOf("*/*")) },
            enabled = working == null,
            modifier = Modifier.fillMaxWidth(),
        )
        (working ?: message)?.let { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = when {
                    working != null -> MaterialTheme.colorScheme.onSurfaceVariant
                    failed -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.tertiary
                },
            )
        }
        Text(
            text = "Contiene tus rutas y tu pulso, así que guárdalo en un lugar privado. No incluye las " +
                "claves de Strava ni de la IA: en otro teléfono tendrás que conectarlas de nuevo.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    pending?.let { (file, manifest) ->
        ConfirmDialog(
            title = "¿Restaurar este respaldo?",
            message = "Es del ${formatSessionDateTime(manifest.createdAtMs)} y tiene ${contents(manifest)}. " +
                "Se agregará lo que falte, sin borrar ni duplicar tus entrenamientos. " +
                "Tus ajustes y zonas se reemplazarán por los del respaldo.",
            confirmText = "Restaurar",
            dismissText = "Cancelar",
            onConfirm = {
                pending = null
                run("Restaurando…") {
                    val restored = container.backupManager.restore(file).map { result ->
                        "Restaurado: ${count(result.sessionsAdded, "entrenamiento nuevo", "entrenamientos nuevos")}" +
                            " y ${count(result.templatesAdded, "rutina nueva", "rutinas nuevas")}."
                    }
                    file.delete()
                    restored
                }
            },
            onDismiss = {
                pending = null
                file.delete()
            },
        )
    }
}

private fun contents(manifest: BackupManifest): String =
    "${count(manifest.sessions, "entrenamiento", "entrenamientos")} y " +
        count(manifest.templates, "rutina", "rutinas")

private fun count(value: Int, one: String, many: String): String = "$value ${if (value == 1) one else many}"
