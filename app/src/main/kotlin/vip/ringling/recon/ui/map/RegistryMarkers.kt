package vip.ringling.recon.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.ui.components.severityColor
import vip.ringling.recon.ui.theme.ReconTheme

internal class MarkerGroup(val anchor: Offset, val members: MutableList<MapPin>)

// Keep anchors on actual pins. Comparing to anchors prevents long chains swallowing a whole street.
internal fun markerGroups(pins: List<MapPin>, spacing: Float, project: (MapPin) -> Offset): List<MarkerGroup> {
    val groups = mutableListOf<MarkerGroup>()
    for (pin in pins.sortedBy { it.id }) {
        val point = project(pin)
        val match = groups.firstOrNull { (it.anchor - point).getDistanceSquared() < spacing * spacing }
        if (match == null) groups.add(MarkerGroup(point, mutableListOf(pin))) else match.members.add(pin)
    }
    return groups
}

@Composable
internal fun RegistryMarkers(
    pins: List<MapPin>, selectedId: String?, onPick: (MapPin) -> Unit, project: (MapPin) -> Offset,
) {
    val spacing = with(LocalDensity.current) { 48.dp.toPx() }
    var chooser by remember { mutableStateOf(emptySet<String>()) }
    val sig = ReconTheme.signal
    markerGroups(pins, spacing, project).forEach { group ->
        val members = group.members
        val pin = members.first()
        val selected = members.any { it.id == selectedId }
        val many = members.size > 1
        val description = if (many) "Choose from ${members.size} overlapping pins"
            else pin.label + if (pin.approximate) ", approximate location" else ""
        val size = when {
            many -> 38.dp
            selected -> 32.dp
            pin.approximate -> 18.dp
            else -> 24.dp
        }
        val point = group.anchor
        Box(Modifier.offset { IntOffset((point.x - spacing / 2).roundToInt(), (point.y - spacing / 2).roundToInt()) }
            .size(48.dp).clip(CircleShape).clickable {
                if (many) chooser = members.map { it.id }.toSet() else onPick(pin)
            }.semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(size).clip(CircleShape).background(if (selected) sig.signal else Color.White)
                .padding(if (selected) 4.dp else 2.dp).clip(CircleShape)
                .background(if (many) sig.panel else severityColor(pin.severity)), contentAlignment = Alignment.Center) {
                if (many) Text(members.size.toString(), color = sig.text, style = MaterialTheme.typography.labelMedium)
                else if (pin.approximate) Box(Modifier.size(8.dp).clip(CircleShape).background(sig.panel))
            }
        }
    }
    if (chooser.isNotEmpty()) {
        val options = pins.filter { it.id in chooser }.sortedBy { it.label }
        AlertDialog(onDismissRequest = { chooser = emptySet() },
            title = { Text("Overlapping pins") },
            text = {
                LazyColumn {
                    item { Text("These records appear close together at this zoom. Addresses may differ.") }
                    items(options, key = { it.id }) { pin ->
                        Text(pin.label + if (pin.approximate) " · approximate" else "",
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                                chooser = emptySet()
                                onPick(pin)
                            }.padding(vertical = 14.dp), color = MaterialTheme.colorScheme.primary)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { chooser = emptySet() }) { Text("Close") } })
    }
}

@Composable
internal fun RegistryLegend(onClose: () -> Unit) {
    AlertDialog(onDismissRequest = onClose, title = { Text("Map legend") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LegendKey(severityColor(Severity.INFO), "Registry record")
                LegendKey(severityColor(Severity.EXPOSED), "Highlighted registry tag. Color does not indicate danger.")
                LegendKey(YOU_COLOR, "Your location, when enabled")
                LegendKey(ReconTheme.signal.signal, "Search center and distance rings. A thick border marks your selection.")
                Text("Hollow pins indicate approximate locations.")
                Text("Numbers count overlapping pins. Tap a number to choose a record or zoom in to separate nearby locations.")
            }
        }, confirmButton = { TextButton(onClick = onClose) { Text("Done") } })
}

@Composable
private fun LegendKey(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(color))
        Text(label)
    }
}
