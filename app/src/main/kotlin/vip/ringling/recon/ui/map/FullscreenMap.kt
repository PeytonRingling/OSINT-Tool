package vip.ringling.recon.ui.map

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.GeoPoint
import vip.ringling.recon.domain.MapCamera
import vip.ringling.recon.domain.pinSeverity
import vip.ringling.recon.ui.results.RegistryRow
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.theme.ReconTheme

/** Edge-to-edge map of every located result. Tap a pin for a summary card; "Details" closes the map and opens the record. */
@Composable
fun FullscreenMap(
    findings: List<Finding>,
    me: GeoPoint?,
    initialSelectedId: String?,
    onDismiss: () -> Unit,
    onOpen: (Finding) -> Unit,
    camera: MapCamera? = null,
    zip: String? = null,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FullscreenMapContent(findings, me, initialSelectedId, onDismiss, onOpen, camera, zip)
    }
}

@Composable
fun FullscreenMapContent(
    findings: List<Finding>,
    me: GeoPoint?,
    initialSelectedId: String?,
    onDismiss: () -> Unit,
    onOpen: (Finding) -> Unit,
    camera: MapCamera? = null,
    zip: String? = null,
) {
    val located = findings.filter { it.geo != null }
    var selectedId by rememberSaveable { mutableStateOf(initialSelectedId) }
    val selected = findings.firstOrNull { it.id == selectedId }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var legend by remember { mutableStateOf(false) }
    if (legend) RegistryLegend { legend = false }
    androidx.activity.compose.BackHandler(expanded) { expanded = false }
    Column(Modifier.fillMaxSize().background(ReconTheme.signal.panel).safeDrawingPadding()) {
        TileMap(
            pins = located.map { MapPin(it.id, it.geo!!, it.pinSeverity(), it.title, vip.ringling.recon.domain.APPROXIMATE_TAG in it.tags) },
            me = me, selectedId = selectedId, registryMarkers = true,
            onPinClick = { selectedId = it.id; expanded = false },
            camera = camera, zip = zip,
            modifier = Modifier.weight(1f).fillMaxWidth(), onClose = onDismiss, oneFingerPan = true,
            clipShape = androidx.compose.ui.graphics.RectangleShape,
        )
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).animateContentSize()) {
            Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SignalButton(if (expanded) "Hide results" else "Results (${findings.size})",
                    { expanded = !expanded }, Modifier.weight(1f))
                SignalButton("Map legend", { legend = true }, Modifier.weight(1f))
            }
            if (expanded) {
                LazyColumn(Modifier.fillMaxHeight(0.4f)) {
                    items(findings, key = { it.id }) { record ->
                        RegistryRow(record, me, selectedId == record.id, onOpen = { onOpen(record) }) {
                            selectedId = record.id
                            expanded = false
                        }
                    }
                }
            } else if (selected != null) {
                RegistryRow(selected, me, true, onOpen = { onOpen(selected) }) { onOpen(selected) }
            }
        }
    }
}
