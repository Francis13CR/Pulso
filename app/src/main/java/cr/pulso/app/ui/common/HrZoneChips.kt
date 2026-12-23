package cr.pulso.app.ui.common

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cr.pulso.app.core.model.HrZone

/** Shortcut that fills a heart-rate range with one of the zones configured in Settings. */
@Composable
fun HrZoneChips(
    zones: List<HrZone>,
    selectedLow: Int?,
    selectedHigh: Int?,
    onSelect: (HrZone) -> Unit,
) {
    Text(
        text = "Usar zona",
        style = MaterialTheme.typography.titleMedium,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        zones.forEach { zone ->
            FilterChip(
                selected = selectedLow == zone.low && selectedHigh == zone.high,
                onClick = { onSelect(zone) },
                label = { Text("Z${zone.index} · ${zone.low}–${zone.high}") },
            )
        }
    }
}
