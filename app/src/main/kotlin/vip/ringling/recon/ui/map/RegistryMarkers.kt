package vip.ringling.recon.ui.map

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.alpha
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import vip.ringling.recon.ui.signal.SignalAlert
import vip.ringling.recon.data.settings.PinMode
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

internal val LocalMapHaptics = compositionLocalOf { false }
internal val LocalPinMode = compositionLocalOf<Pair<PinMode, (PinMode) -> Unit>> {
    PinMode.SMART to {}
}

// Leave room for the header, the right-hand map controls, and attribution.
internal fun spreadTargets(origin: Offset, count: Int, step: Float, width: Float, height: Float, top: Float): List<Offset> {
    if (count !in 2..10) return emptyList()
    val radius = maxOf(step * 1.10f, step / (2 * sin(PI / count)).toFloat() + 1f)
    val margin = radius + step / 2
    val right = width - step * 1.25f - margin
    val bottom = height - step * 0.6f - margin
    if (right < margin || bottom < top + margin) return emptyList()
    val center = Offset(origin.x.coerceIn(margin, right), origin.y.coerceIn(top + margin, bottom))
    return List(count) { index ->
        val angle = 2 * PI * index / count - PI / 2
        center + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * radius
    }
}

@Composable
internal fun RegistryMarkers(
    pins: List<MapPin>, zoom: Double, selectedId: String?, onPick: (MapPin) -> Unit,
    width: Float, height: Float, top: Float, project: (MapPin) -> Offset,
) {
    val spacing = with(LocalDensity.current) { 48.dp.toPx() }
    val mode = LocalPinMode.current.first
    var chooser by remember(mode) { mutableStateOf(emptySet<String>()) }
    var spread by remember(mode) { mutableStateOf(emptyList<String>()) }
    val sig = ReconTheme.signal
    val points = pins.associate { it.id to project(it) }
    val byId = remember(pins) { pins.associateBy { it.id } }
    val active = spread.mapNotNull(byId::get)
    val origin = active.firstOrNull()?.let { points.getValue(it.id) }
    val targets = if (origin == null) emptyList() else spreadTargets(origin, active.size, spacing, width, height, top)
    // Collapse on a camera move, including zooming apart previously coincident pins.
    LaunchedEffect(points, width, height) { spread = emptyList() }
    val progress by animateFloatAsState(if (targets.isEmpty()) 0f else 1f, tween(190), label = "Spread pins")
    // Which pins belong together depends on the zoom only; panning just moves the anchors.
    val members = remember(pins, zoom, mode, spacing) { if (mode == PinMode.GROUPED) markerGroups(pins, spacing, project).map { it.members } else pins.map { mutableListOf(it) } }
    val groups = members.map { MarkerGroup(points.getValue(it.first().id), it) }.filterNot { offScreen(it.anchor, width, height, spacing / 2) }
    fun choose(pin: MapPin) {
        spread = emptyList()
        onPick(pin)
    }
    for (group in groups.sortedBy { it.members.any { p -> p.id == selectedId } }) {
        val pin = group.members.first()
        if (targets.isNotEmpty() && pin.id in spread) continue
        val selected = group.members.any { it.id == selectedId }
        key(pin.id) { PinDot(group.anchor, pin, group.members.size, selected, targets.isNotEmpty() || (!selected && selectedId != null)) {
            val nearby = if (mode == PinMode.SMART) listOf(pin) + pins.filter {
                it.id != pin.id && (points.getValue(it.id) - group.anchor).getDistanceSquared() < spacing * spacing
            } else group.members
            when {
                nearby.size == 1 -> choose(pin)
                mode == PinMode.SMART && spreadTargets(group.anchor, nearby.size, spacing, width, height, top).isNotEmpty() ->
                    spread = nearby.map { it.id }
                else -> chooser = nearby.map { it.id }.toSet()
            }
        } }
    }
    if (targets.isNotEmpty()) {
        val ends = active.mapIndexed { i, pin ->
            val point = points.getValue(pin.id)
            point + (targets[i] - point) * progress
        }
        Canvas(Modifier.fillMaxSize()) {
            active.forEachIndexed { i, pin ->
                val point = points.getValue(pin.id)
                drawLine(Color.Black.copy(alpha = 0.65f), point, ends[i], 3.dp.toPx())
                drawLine(Color.White, point, ends[i], 1.dp.toPx())
                drawCircle(sig.signal, 3.dp.toPx(), point)
            }
        }
        val center = targets.reduce { a, b -> a + b } / targets.size.toFloat()
        Box(Modifier.offset { IntOffset((center.x - spacing / 2).roundToInt(), (center.y - spacing / 2).roundToInt()) }
            .size(48.dp).clip(CircleShape).clickable { spread = emptyList() }
            .semantics { contentDescription = "Collapse pins" }, contentAlignment = Alignment.Center) {
            Text("×", Modifier.background(sig.panel, CircleShape).padding(horizontal = 8.dp), color = sig.text)
        }
        active.forEachIndexed { i, pin ->
            PinDot(ends[i], pin, 1, pin.id == selectedId, false) { choose(pin) }
        }
    }
    if (chooser.isNotEmpty()) {
        val options = pins.filter { it.id in chooser }.sortedBy { it.label }
        SignalAlert(onDismissRequest = { chooser = emptySet() },
            title = { Text("Overlapping pins") },
            text = {
                LazyColumn {
                    item { Text("These records appear close together at this zoom. Addresses may differ.") }
                    items(options, key = { it.id }) { pin ->
                        Text(pin.label + if (pin.approximate) " · approximate" else "",
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                                chooser = emptySet()
                                choose(pin)
                            }.padding(vertical = 14.dp), color = MaterialTheme.colorScheme.primary)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { chooser = emptySet() }) { Text("Close") } })
    }
}

@Composable
private fun PinDot(point: Offset, pin: MapPin, count: Int, selected: Boolean, dim: Boolean, onTap: () -> Unit) {
    val sig = ReconTheme.signal
    val feedback = androidx.compose.ui.platform.LocalHapticFeedback.current
    val haptics = LocalMapHaptics.current
    val many = count > 1
    val description = if (many) "Choose from $count overlapping pins"
        else pin.label + if (pin.approximate) ", approximate location" else ""
    val size = when {
        many -> 38.dp
        selected -> 32.dp
        pin.approximate -> 18.dp
        else -> 24.dp
    }
    Box(Modifier.offset { IntOffset((point.x - 24.dp.toPx()).roundToInt(), (point.y - 24.dp.toPx()).roundToInt()) }
        .size(48.dp).alpha(if (dim) 0.65f else 1f).clip(CircleShape).clickable {
            if (haptics) feedback.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.ContextClick)
            onTap()
        }
        .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).clip(CircleShape).background(if (selected) sig.signal else Color.White)
            .padding(if (selected) 4.dp else 2.dp).clip(CircleShape)
            .background(if (many) sig.panel else severityColor(pin.severity)), contentAlignment = Alignment.Center) {
            if (many) Text(count.toString(), color = sig.text, style = MaterialTheme.typography.labelMedium)
            else if (pin.approximate) Box(Modifier.size(8.dp).clip(CircleShape).background(sig.panel))
        }
    }
}

@Composable
internal fun RegistryLegend(onClose: () -> Unit) {
    val (mode, change) = LocalPinMode.current
    SignalAlert(onDismissRequest = onClose, title = { Text("Map legend") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val light = LocalLight.current
                listOf(false, true).forEach { satellite ->
                    var value by remember { mutableFloatStateOf((if (satellite) light.satellite else light.street).toFloat()) }
                    Text((if (satellite) "Satellite" else "Street") + " brightness · ${value.toInt()}%")
                    Slider(value, { value = it }, valueRange = -50f..50f, steps = 19,
                        onValueChangeFinished = { light.update(satellite, value.toInt()) })
                }
                Text("Pin display", style = MaterialTheme.typography.titleMedium)
                PinMode.entries.forEach { option ->
                    Row(Modifier.fillMaxWidth().clickable { change(option) }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(mode == option, onClick = null, modifier = Modifier.padding(end = 12.dp))
                        Text(option.label)
                    }
                }
                Text(when (mode) {
                    PinMode.SMART -> "Tap overlapping pins to spread them. Lines lead to their map positions. Large sets open a list."
                    PinMode.CLASSIC -> "Each pin stays at its map position. Pins may overlap."
                    PinMode.GROUPED -> "Tap a number to choose from overlapping pins. Addresses may differ."
                })
                LegendKey(severityColor(Severity.INFO), "Registry record")
                LegendKey(severityColor(Severity.EXPOSED), "Highlighted registry tag. Color does not indicate danger.")
                LegendKey(YOU_COLOR, "Your location, when enabled")
                LegendKey(ReconTheme.signal.signal, "Search center and distance rings. A thick border marks your selection.")
                Text("Hollow pins indicate approximate locations.")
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
