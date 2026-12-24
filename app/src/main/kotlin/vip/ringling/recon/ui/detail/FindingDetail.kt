package vip.ringling.recon.ui.detail

import vip.ringling.recon.domain.pinSeverity
import vip.ringling.recon.domain.registryRecord
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vip.ringling.recon.domain.Export
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.neutral
import vip.ringling.recon.domain.Severity
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Map
import androidx.compose.ui.layout.ContentScale
import vip.ringling.recon.ui.components.LocalUserLocation
import vip.ringling.recon.ui.components.RemoteImage
import vip.ringling.recon.ui.components.distanceLabel
import vip.ringling.recon.ui.map.MapPin
import vip.ringling.recon.ui.map.TileMap
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.SignalIconButton
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.signal.tone
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType
import vip.ringling.recon.ui.components.ConfidenceMeter
import vip.ringling.recon.ui.components.icon
import vip.ringling.recon.ui.components.sharedFinding

data class DetailActions(
    val onCopy: (Finding) -> Unit = {},
    val onShare: (Finding) -> Unit = {},
    val onExport: (Finding) -> Unit = {},
    val onOpenUrl: (String) -> Unit = {},
    val onOpenMap: (vip.ringling.recon.domain.GeoPoint) -> Unit = {},
    val onPivot: (String) -> Unit = {},
    val onRunPaid: (Finding) -> Unit = {},
    val onHandled: (Finding, Boolean) -> Unit = { _, _ -> },
    /** Tick / untick step [index] of [total] in the finding's "What to do" checklist. */
    val onStep: (Finding, Int, Boolean, Int) -> Unit = { _, _, _, _ -> },
    val onEvidence: (Finding) -> Unit = {},
    /** Opens a guide by its id; null where there is nowhere to open it. */
    val onGuide: ((String) -> Unit)? = null,
)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun FindingDetail(
    finding: Finding,
    actions: DetailActions,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(),
    handled: Boolean = false,
    doneSteps: Set<Int> = emptySet(),
    /** "Show what leaked", for breach findings of an e-mail scan. */
    reveal: (@Composable () -> Unit)? = null,
) {
    val sig = ReconTheme.signal
    val isBreach = finding.isBreachRecord()
    val record = remember(finding) { finding.registryRecord() }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (onBack != null) SignalIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                Icon(finding.module.icon(), null, tint = sig.signal, modifier = Modifier.size(18.dp))
                SignalLabel(finding.module.label, Modifier.weight(1f))
                SignalIconButton(Icons.Rounded.ContentCopy, "Copy", { actions.onCopy(finding) })
                SignalIconButton(Icons.Rounded.Share, "Share", { actions.onShare(finding) })
            }
        }
        item { Hero(finding, isBreach) }
        reveal?.let { item(key = "reveal") { it() } }
        if (isBreach) breachSections(finding, actions, doneSteps) else if (record != null) item(key = "record") { RegistryRecordView(record) } else if (finding.detail.isNotBlank() && !finding.detailRepeatsFacts()) item {
            DetailText(finding.detail)
        }
        if (finding.pivots.isNotEmpty()) item { PivotsCard(finding.pivots, actions.onPivot) }
        if (finding.links.isNotEmpty()) item { LinksCard(finding.links, actions.onOpenUrl) }
        if (finding.facts.isNotEmpty() && !isBreach) item { FactsCard(finding.facts) }
        finding.geo?.let { g ->
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TileMap(
                        pins = listOf(MapPin(finding.id, g, finding.pinSeverity(), finding.title)), me = LocalUserLocation.current,
                        selectedId = finding.id, onPinClick = {}, modifier = Modifier.fillMaxWidth().height(220.dp),
                    )
                    SignalButton("Open in Maps", { actions.onOpenMap(g) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Map)
                }
            }
        }
        if (finding.module == ModuleId.REGISTRY) item(key = "verify") { vip.ringling.recon.ui.results.RegistryVerification(null, detail = true) }
        finding.url?.takeIf { !isBreach }?.let { url -> item(key = "url") { LinksCard(listOf(vip.ringling.recon.domain.Link(url.removePrefix("https://"), url)), actions.onOpenUrl) } }
        finding.paid?.let { paid ->
            item(key = "paid") {
                PaidActionCard(paid, onConfirmed = { actions.onRunPaid(finding); onBack?.invoke() })
            }
        }
        // Registry records can't be exported: a saved file of registrants is a compiled list (Idaho Code §74-120).
        val markable = !finding.neutral && finding.severity != Severity.CLEAN
        if (markable || Export.exportable(finding)) item(key = "actions") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (markable) SignalButton(if (handled) "Handled ✓ · undo" else "Mark as handled", { actions.onHandled(finding, !handled) }, Modifier.weight(1f), filled = !handled)
                if (Export.exportable(finding)) SaveButton(finding, actions, if (markable) Modifier else Modifier.fillMaxWidth())
            }
        }
        if (finding.raw.isNotBlank()) item(key = "raw") { RawCard(finding.raw) }
    }
}

/** An account's one-line summary is built from its first facts, which the details table shows in full. */
private fun Finding.detailRepeatsFacts() = facts.isNotEmpty() && detail == facts.take(2).joinToString(" · ") { "${it.label}: ${it.value}" }

/** What the finding is, in one look: title, severity and tags, plus the photo and distance of a registry record. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Hero(finding: Finding, isBreach: Boolean) {
    val sig = ReconTheme.signal
    val registry = finding.module == ModuleId.REGISTRY
    Column(Modifier.fillMaxWidth().sharedFinding(finding.id), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!registry && finding.imageUrl != null) RemoteImage(finding.imageUrl, "Logo", Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Fit, placeholderIcon = false)
            Text(finding.title, Modifier.weight(1f), color = sig.text, style = ReconType.pageTitle.copy(fontSize = 36.sp, lineHeight = 38.sp))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!finding.neutral) StatusTag(finding.severity.label, finding.severity.tone())
            if (!isBreach) finding.tags.sortedBy { it !in finding.hotTags }.forEach { StatusTag(it, if (it in finding.hotTags) Tone.ALERT else Tone.MUTED) }
        }
        finding.confidence?.takeIf { finding.imageLargeUrl == null && !registry }?.let { ConfidenceMeter(it) }
        distanceLabel(finding)?.let { Text("$it ${vip.ringling.recon.ui.components.distanceSuffix(finding)}", style = MaterialTheme.typography.titleMedium, color = sig.signal) }
        if (registry) {
            if (vip.ringling.recon.domain.APPROXIMATE_TAG in finding.tags) {
                Text("Approximate pin · the address could not be placed precisely. Verify the original record.", color = sig.alertText, style = MaterialTheme.typography.bodyMedium)
            }
            val photo = finding.imageLargeUrl ?: finding.imageUrl
            RemoteImage(
                photo, "Photo of ${finding.title}",
                Modifier.fillMaxWidth().height(if (photo != null) 260.dp else 72.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Fit,
            )
        }
    }
}

@Composable
private fun SaveButton(finding: Finding, actions: DetailActions, modifier: Modifier) {
    if (finding.severity == Severity.CLEAN) { SignalButton("Save JSON", { actions.onExport(finding) }, modifier, icon = Icons.Rounded.FileDownload); return }
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        SignalButton("Save", { open = true }, Modifier.fillMaxWidth().takeIf { modifier != Modifier } ?: Modifier, icon = Icons.Rounded.FileDownload)
        androidx.compose.material3.DropdownMenu(open, { open = false }, containerColor = ReconTheme.signal.panel) {
            androidx.compose.material3.DropdownMenuItem({ Text("Evidence PDF") }, { open = false; actions.onEvidence(finding) })
            androidx.compose.material3.DropdownMenuItem({ Text("JSON data") }, { open = false; actions.onExport(finding) })
        }
    }
}

/** The source's own answer, closed until asked for. */
@Composable
private fun RawCard(raw: String) {
    val sig = ReconTheme.signal
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    HairPanel(Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Collapse" else "Expand") { open = !open }.heightIn(min = 48.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                SignalLabel("Raw data", Modifier.weight(1f))
                Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = sig.muted)
            }
            if (open) SelectionContainer(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) { Text(raw, color = sig.muted, style = ReconType.value.copy(fontSize = 12.sp)) }
        }
    }
}

/** Renders a multi-line detail: short "Heading:" lines, "• " bullets, and ordinary paragraphs. */
@Composable
private fun DetailText(detail: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        detail.lines().filter { it.isNotBlank() }.forEachIndexed { i, line ->
            when {
                line.endsWith(":") && line.length <= 24 -> Text(line.removeSuffix(":").uppercase(), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                line.startsWith("• ") -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("•", style = MaterialTheme.typography.bodyLarge, color = cs.primary)
                    Text(line.removePrefix("• "), style = MaterialTheme.typography.bodyLarge, color = cs.onSurface)
                }
                i == 0 -> Text(line, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                else -> Text(line, style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun FactsCard(facts: List<vip.ringling.recon.domain.Fact>, title: String = "Details") {
    val sig = ReconTheme.signal
    Section(title, null) {
        facts.forEachIndexed { i, f ->
            if (i > 0) Divider()
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(f.label, Modifier.weight(0.42f), style = MaterialTheme.typography.bodyMedium, color = sig.muted)
                Text(f.value, Modifier.weight(0.58f), style = MaterialTheme.typography.bodyMedium, color = sig.text)
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PivotsCard(pivots: List<vip.ringling.recon.domain.Pivot>, onPivot: (String) -> Unit) {
    Section("Search next", null) {
        FlowRow(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            pivots.forEach { p -> SignalButton(p.label, { onPivot(p.query) }, icon = Icons.Rounded.Search) }
        }
    }
}

@Composable
private fun LinksCard(links: List<vip.ringling.recon.domain.Link>, onOpen: (String) -> Unit) {
    val sig = ReconTheme.signal
    Section("Open in browser", null) {
        links.forEachIndexed { i, l ->
            if (i > 0) Divider()
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = "Open ${l.label}") { onOpen(l.url) }.heightIn(min = 52.dp).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(l.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = sig.text, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp), tint = sig.muted)
            }
        }
    }
}
