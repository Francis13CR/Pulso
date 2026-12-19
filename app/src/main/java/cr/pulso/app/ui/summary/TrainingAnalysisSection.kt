package cr.pulso.app.ui.summary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cr.pulso.app.AppContainer
import cr.pulso.app.ai.TrainingAnalysisPrompt
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.DEFAULT_OPENCODE_GO_MODEL
import cr.pulso.app.data.SessionDetail
import cr.pulso.app.ui.common.OutlinedSectionCard
import cr.pulso.app.ui.common.PrimaryButton
import cr.pulso.app.ui.common.SecondaryButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun TrainingAnalysisSection(
    detail: SessionDetail,
    container: AppContainer,
    settings: AppSettings,
    onOpenSettings: () -> Unit,
) {
    val apiKey = settings.aiApiKey?.trim().orEmpty()
    OutlinedSectionCard {
        if (apiKey.isEmpty()) {
            Text(
                text = "Conecta OpenCode Go para obtener un análisis inteligente de este entrenamiento.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Agrega tu API key en Ajustes → Análisis con IA.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SecondaryButton(
                text = "Ir a Ajustes",
                onClick = onOpenSettings,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            val model = settings.aiModel.trim().ifEmpty { DEFAULT_OPENCODE_GO_MODEL }
            val scope = rememberCoroutineScope()
            var analyzing by remember(detail.session.id) { mutableStateOf(false) }
            var result by rememberSaveable(detail.session.id) { mutableStateOf<String?>(null) }
            var errorMessage by rememberSaveable(detail.session.id) {
                mutableStateOf<String?>(null)
            }

            Text(
                text = "Modelo: $model · Se enviará solo el resumen de la sesión " +
                    "(sin tu ruta ni ubicación) a OpenCode Go.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (analyzing) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = "Analizando…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            PrimaryButton(
                text = when {
                    analyzing -> "Analizando…"
                    result != null -> "Volver a analizar"
                    else -> "Analizar entrenamiento"
                },
                onClick = {
                    if (analyzing) return@PrimaryButton
                    val currentKey = settings.aiApiKey?.trim().orEmpty()
                    val currentModel = settings.aiModel.trim()
                        .ifEmpty { DEFAULT_OPENCODE_GO_MODEL }
                    if (currentKey.isEmpty()) {
                        errorMessage = "Configura tu API key de OpenCode Go en Ajustes."
                        result = null
                        return@PrimaryButton
                    }
                    val systemPrompt = TrainingAnalysisPrompt.systemPrompt()
                    val userPrompt = TrainingAnalysisPrompt.userPrompt(
                        detail = detail,
                        zones = settings.zones,
                        ageYears = settings.ageYears,
                        weightKg = settings.weightKg,
                        heightCm = settings.heightCm,
                        gender = settings.gender,
                    )
                    analyzing = true
                    result = null
                    errorMessage = null
                    scope.launch {
                        val outcome = try {
                            container.openCodeGoClient.analyze(
                                apiKey = currentKey,
                                model = currentModel,
                                systemPrompt = systemPrompt,
                                userPrompt = userPrompt,
                                sessionKey = "pulso-${detail.session.id}",
                            )
                        } catch (e: CancellationException) {
                            analyzing = false
                            throw e
                        } catch (e: Exception) {
                            Result.failure(e)
                        }
                        analyzing = false
                        outcome.fold(
                            onSuccess = { text ->
                                result = text
                                errorMessage = null
                            },
                            onFailure = { error ->
                                result = null
                                errorMessage = error.message?.takeIf { it.isNotBlank() }
                                    ?: "No se pudo generar el análisis."
                            },
                        )
                    }
                },
                enabled = !analyzing,
                modifier = Modifier.fillMaxWidth(),
            )

            result?.let { text ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SelectionContainer {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            errorMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Text(
                text = "Análisis generado por IA; puede equivocarse y no sustituye consejo profesional.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
