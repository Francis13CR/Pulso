package cr.pulso.app.ui.progress

import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cr.pulso.app.AppContainer
import cr.pulso.app.analysis.BestEfforts
import cr.pulso.app.analysis.BestMark
import cr.pulso.app.analysis.HrTime
import cr.pulso.app.analysis.Progress
import cr.pulso.app.analysis.SessionAnalysis
import cr.pulso.app.analysis.WeekTotals
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.data.db.SessionEntity
import cr.pulso.app.ui.common.BarChart
import cr.pulso.app.ui.common.ChartBar
import cr.pulso.app.ui.common.OutlinedSectionCard
import cr.pulso.app.ui.common.PulsoTopBar
import cr.pulso.app.ui.common.SpanishLocale
import cr.pulso.app.ui.common.ZoneBars
import cr.pulso.app.ui.common.formatActiveTime
import cr.pulso.app.ui.common.formatDistanceKm
import cr.pulso.app.ui.common.formatPace
import cr.pulso.app.ui.common.formatSessionDateTime
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val DayMonth = DateTimeFormatter.ofPattern("d MMM", SpanishLocale)
private val DayMonthShort = DateTimeFormatter.ofPattern("d/M", SpanishLocale)

@Composable
fun ProgressScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenSession: (String) -> Unit,
) {
    val repository = container.sessionRepository
    val historyFlow = remember(repository) { repository.observeHistory() }
    val history by historyFlow.collectAsStateWithLifecycle<List<SessionEntity>?>(initialValue = null)
    val settingsFlow = remember(container) { container.settingsRepository.settings }
    val settings by settingsFlow.collectAsStateWithLifecycle<AppSettings?>(initialValue = null)

    Scaffold(
        topBar = { PulsoTopBar(title = "Progreso", onBack = onBack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val sessions = history
        if (sessions == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle("Kilómetros por semana")
            WeeksCard(container, sessions, settings)
            SectionTitle("Mejores marcas")
            BestMarksCard(container, sessions, onOpenSession)
        }
    }
}

@Composable
private fun WeeksCard(container: AppContainer, sessions: List<SessionEntity>, settings: AppSettings?) {
    val weeks = remember(sessions) { Progress.weekly(sessions, System.currentTimeMillis()) }
    var selected by rememberSaveable { mutableIntStateOf(Progress.WEEKS - 1) }
    val week = weeks[selected]
    var histogram by remember { mutableStateOf<List<HrTime>>(emptyList()) }
    LaunchedEffect(week.sessionIds) {
        histogram = try {
            container.sessionRepository.getHrHistogram(week.sessionIds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("ProgressScreen", "No se pudieron leer las zonas de la semana", e)
            emptyList()
        }
    }

    OutlinedSectionCard {
        BarChart(
            bars = weeks.map { item ->
                ChartBar(
                    label = DayMonthShort.format(item.monday),
                    valueLabel = formatDistanceKm(item.distanceMeters),
                    value = item.distanceMeters,
                    description = "${weekLabel(item.monday)}: ${formatDistanceKm(item.distanceMeters)} km",
                )
            },
            selectedIndex = selected,
            onSelect = { selected = it },
        )
        WeekSummary(week, isCurrent = selected == weeks.lastIndex)
        if (settings != null && histogram.isNotEmpty()) {
            HorizontalDivider()
            Text("Tiempo en zonas", style = MaterialTheme.typography.titleMedium)
            ZoneBars(SessionAnalysis.zoneTimes(histogram, settings.zones))
        }
        Note("Toca una semana para ver su detalle.")
    }
}

@Composable
private fun WeekSummary(week: WeekTotals, isCurrent: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = if (isCurrent) "Esta semana" else weekLabel(week.monday),
            style = MaterialTheme.typography.titleMedium,
        )
        val count = week.sessionIds.size
        Text(
            text = if (count == 0) {
                "Sin entrenamientos"
            } else {
                "${formatDistanceKm(week.distanceMeters)} km · ${formatActiveTime(week.activeTimeMs)} · " +
                    if (count == 1) "1 entrenamiento" else "$count entrenamientos"
            },
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun weekLabel(monday: LocalDate): String =
    "Del ${DayMonth.format(monday)} al ${DayMonth.format(monday.plusDays(6))}"

@Composable
private fun BestMarksCard(
    container: AppContainer,
    sessions: List<SessionEntity>,
    onOpenSession: (String) -> Unit,
) {
    var marks by remember { mutableStateOf<Map<Int, BestMark>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(sessions) {
        try {
            marks = container.bestEffortsStore.bestMarks(sessions)
            failed = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("ProgressScreen", "No se pudieron calcular las marcas", e)
            failed = true
        }
    }
    OutlinedSectionCard {
        val current = marks
        when {
            failed -> Note("No se pudieron calcular las marcas.")
            current == null -> Note("Calculando…")
            else -> BestEfforts.DISTANCES.forEachIndexed { index, distance ->
                if (index > 0) HorizontalDivider()
                BestMarkRow(distance, current[distance], onOpenSession)
            }
        }
        Note(
            "El tramo más rápido dentro de cualquier entrenamiento, contando las pausas. " +
                "Las corridas en cinta no cuentan.",
        )
    }
}

@Composable
private fun BestMarkRow(distanceMeters: Int, mark: BestMark?, onOpenSession: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(if (mark == null) Modifier else Modifier.clickable { onOpenSession(mark.sessionId) }),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text("${distanceMeters / 1_000} km", style = MaterialTheme.typography.titleMedium)
            Note(mark?.let { formatSessionDateTime(it.startedAtMs) } ?: "Aún sin marca")
        }
        if (mark != null) {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatActiveTime(mark.timeMs),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Note("${formatPace((mark.timeMs / distanceMeters).toInt())} /km")
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text = text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
