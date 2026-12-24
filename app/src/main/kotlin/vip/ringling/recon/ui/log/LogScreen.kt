package vip.ringling.recon.ui.log

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import vip.ringling.recon.ui.signal.SignalAlert
import vip.ringling.recon.ui.signal.SignalIconButton
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.concurrent.TimeUnit
import vip.ringling.recon.domain.LogHit
import vip.ringling.recon.domain.LogMath
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.domain.scorable
import vip.ringling.recon.domain.LogTarget
import vip.ringling.recon.domain.ScanSnapshot
import vip.ringling.recon.ui.components.icon
import vip.ringling.recon.ui.signal.PageHeader
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.SegmentedControl
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.Sparkline
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.signal.textColor
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

data class LogActions(
    val onMode: (LogMode) -> Unit = {},
    val onOpenTarget: (LogTarget) -> Unit = {},
    val onOpenScan: (ScanSnapshot) -> Unit = {},
    val onDelete: (LogTarget) -> Unit = {},
    val onClearAll: () -> Unit = {},
    val onRescanAll: () -> Unit = {},
    val onUndoClear: () -> Unit = {},
    val onPlan: () -> Unit = {},
    val onHistory: (LogTarget) -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onFinding: (LogHit) -> Unit = {},
)

fun ago(ts: Long, now: Long): String {
    val m = TimeUnit.MILLISECONDS.toMinutes(now - ts); val h = TimeUnit.MILLISECONDS.toHours(now - ts); val d = TimeUnit.MILLISECONDS.toDays(now - ts)
    return when { m < 1 -> "just now"; m < 60 -> "${m}m ago"; h < 24 -> "${h}h ago"; d < 60 -> "${d}d ago"; d < 730 -> "${d / 30}mo ago"; else -> "${d / 365}y ago" }
}

private fun toneOf(risk: Int) = when (LogMath.riskTone(risk)) { 2 -> Tone.ALERT; 1 -> Tone.INFO; else -> Tone.SAFE }

@Composable
fun LogScreen(state: LogUiState, actions: LogActions, modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(), startQuery: String = "") {
    val sig = ReconTheme.signal
    var confirmClear by remember { mutableStateOf(false) }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(startQuery) }
    val q = query.trim().lowercase()
    androidx.compose.runtime.LaunchedEffect(q) { actions.onQuery(q) }
    // Matches for what was typed before are not matches for this.
    val hits = state.hits.takeIf { it.query == q && q.isNotEmpty() }
    val targets = if (q.isEmpty()) state.targets else state.targets.filter { q in it.value.lowercase() }
    val scans = if (q.isEmpty()) state.scans else state.scans.filter { q in it.value.lowercase() }
    var pendingDelete by remember { mutableStateOf<LogTarget?>(null) }
    if (confirmClear) SignalAlert(
        onDismissRequest = { confirmClear = false }, title = { Text("Clear all scans?") },
        text = { Text("This deletes ${state.scanCount} saved scans from this device. It can't be undone.") },
        confirmButton = { TextButton(onClick = { confirmClear = false; actions.onClearAll() }) { Text("Clear all scans") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
    pendingDelete?.let { t ->
        SignalAlert(
            onDismissRequest = { pendingDelete = null }, title = { Text("Forget ${t.value}?") },
            text = { Text("Deletes its ${t.scans.size} saved scan${if (t.scans.size == 1) "" else "s"} from this device.") },
            confirmButton = { TextButton(onClick = { pendingDelete = null; actions.onDelete(t) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } },
        )
    }
    Box(modifier.fillMaxSize().background(Brush.radialGradient(listOf(sig.signal.copy(alpha = 0.06f), Color.Transparent), radius = 700f))) {
        LazyColumn(
            Modifier.widthIn(max = 800.dp).fillMaxSize().align(Alignment.TopCenter),
            contentPadding = PaddingValues(top = contentPadding.calculateTopPadding() + 24.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp, start = 16.dp, end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                PageHeader("Activity", "Log") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${state.scanCount} SCANS\n${state.targets.size} TARGETS", color = sig.muted, textAlign = TextAlign.End, style = ReconType.labelSmall.copy(fontSize = 10.5.sp, letterSpacing = 0.08.sp))
                        if (state.targets.any { !it.type.countsOnly }) SignalIconButton(Icons.Rounded.Refresh, "Re-scan all targets", actions.onRescanAll)
                    }
                }
            }
            state.checkup?.takeIf { it.fixes.isNotEmpty() && q.isEmpty() }?.let { c -> item(key = "checkup") { PlanLink(c, actions.onPlan) } }
            if (state.scanCount > 1 || query.isNotEmpty()) item(key = "search") { vip.ringling.recon.ui.signal.SignalTextField(query, { query = it }, "Search targets and results", description = "Search the log") }
            item { SegmentedControl(LogMode.entries.map { it.label }, state.mode.ordinal, { actions.onMode(LogMode.entries[it]) }, Modifier.padding(top = 4.dp, bottom = 4.dp)) }
            if (state.undoCount > 0) item {
                HairPanel(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Cleared ${state.undoCount} scans.", Modifier.weight(1f), color = sig.text, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
                        SignalButton("Undo", actions.onUndoClear, filled = true, mono = true)
                    }
                }
            }
            if (state.scanCount == 0 && state.undoCount == 0) item {
                Text("Nothing logged yet. Scans are saved on this device only.", color = sig.muted, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 24.dp, horizontal = 4.dp))
            }
            when (state.mode) {
                LogMode.BY_TARGET -> items(targets, key = { it.key }) { t -> TargetRow(t, state.now, { actions.onOpenTarget(t) }, { actions.onHistory(t) }, { pendingDelete = t }) }
                LogMode.TIMELINE -> {
                    var lastDay = ""
                    scans.forEach { s ->
                        val day = dayBucket(s.ts, state.now)
                        if (day != lastDay) { lastDay = day; item(key = "d-$day") { SignalLabel(day, Modifier.padding(top = 10.dp, start = 2.dp)) } }
                        item(key = "s-${s.id}") { ScanRow(s, state.now) { actions.onOpenScan(s) } }
                    }
                }
            }
            if (hits != null && hits.total > 0) {
                item(key = "hits") { SignalLabel("In saved results · ${hits.total}", Modifier.padding(top = 10.dp, start = 2.dp)) }
                items(hits.shown, key = { "h-${it.recordId}-${it.finding.id}" }) { h -> HitRow(h) { actions.onFinding(h) } }
                if (hits.total > hits.shown.size) item(key = "more") { Text("Only the first ${hits.shown.size} are shown. Add a word to narrow it down.", color = sig.muted, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 2.dp)) }
            }
            if (q.isNotEmpty() && hits != null && hits.total == 0 && targets.isEmpty()) item(key = "none") {
                Text("Nothing saved matches.", color = sig.muted, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 16.dp, horizontal = 2.dp))
            }
            if (state.scanCount > 0 && q.isEmpty()) item {
                Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                    TextButton(onClick = { confirmClear = true }, Modifier.heightIn(min = 48.dp)) { SignalLabel("Clear all scans") }
                }
            }
        }
    }
}

private fun dayBucket(ts: Long, now: Long): String {
    val d = TimeUnit.MILLISECONDS.toDays(now - ts)
    return when { d < 1 -> "Today"; d < 2 -> "Yesterday"; d < 8 -> "This week"; else -> "Earlier" }
}

/** The score of a scan, the same wherever a scan is listed. */
@Composable
internal fun RiskTag(risk: Int) = StatusTag(if (risk == 0) "Clean" else "Risk $risk", toneOf(risk))

/** Areas and names get a count, never a verdict. */
@Composable
internal fun RecordsTag(records: Int?) = StatusTag(records?.let { "$it record${if (it == 1) "" else "s"}" } ?: "Area", if (records == null || records == 0) Tone.MUTED else Tone.INFO)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TargetRow(t: LogTarget, now: Long, onOpen: () -> Unit, onHistory: () -> Unit, onDelete: () -> Unit) {
    val sig = ReconTheme.signal
    val tone = if (t.isArea) Tone.INFO else toneOf(t.latest.risk)
    val desc = "${t.value}, ${t.type.label}, ${t.scans.size} scan${if (t.scans.size == 1) "" else "s"}, " + if (t.isArea) (t.latest.records?.let { "$it records" } ?: "area scan") else "risk ${t.latest.risk}"
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RoundedCornerShape(10.dp)).background(sig.panel.copy(alpha = 0.78f)).border(1.dp, sig.hairline, RoundedCornerShape(10.dp))
            .combinedClickable(onClickLabel = "Open latest results", onLongClickLabel = "Delete this target's scans", onClick = onOpen, onLongClick = onDelete)
            .semantics { contentDescription = desc; customActions = listOfNotNull(CustomAccessibilityAction("Show every scan") { onHistory(); true }.takeIf { !t.isArea && t.scans.size > 1 }, CustomAccessibilityAction("Delete this target's scans") { onDelete(); true }) }.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(sig.text.copy(alpha = 0.05f)), contentAlignment = Alignment.Center) { Icon(t.type.icon(), null, tint = sig.muted, modifier = Modifier.size(20.dp)) }
        Column(Modifier.weight(1f)) {
            Text(t.value, color = sig.text, style = androidx.compose.material3.MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${t.type.label} · ${t.scans.size} scan${if (t.scans.size == 1) "" else "s"} · ${ago(t.latest.ts, now)}", color = sig.muted, style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
        }
        if (t.isArea) {
            // A count, never a verdict: an empty registry search says nothing about how safe a place is.
            RecordsTag(t.latest.records)
        } else if (t.scans.size > 1) {
            Column(Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Show every scan", onClick = onHistory).heightIn(min = 48.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Sparkline(t.risks, tone, Modifier.size(width = 72.dp, height = 28.dp))
                Text(LogMath.deltaLabel(t), color = tone.textColor(), style = ReconType.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.06.sp))
            }
        } else {
            RiskTag(t.latest.risk)
        }
    }
}

@Composable
private fun ScanRow(s: ScanSnapshot, now: Long, onOpen: () -> Unit) {
    val sig = ReconTheme.signal
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, sig.text.copy(alpha = 0.07f), RoundedCornerShape(10.dp)).combinedClickableOpen(onOpen)
            .semantics { contentDescription = "${s.value}, ${s.type.label}, ${ago(s.ts, now)}" }.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(s.type.icon(), null, tint = sig.muted, modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(s.value, color = sig.text, style = ReconType.value, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(ago(s.ts, now), color = sig.muted, style = ReconType.labelSmall)
        }
        if (s.isArea) RecordsTag(s.records) else RiskTag(s.risk)
    }
}

/** A result found by the search: what it is, whose it is and, when the title doesn't show it, the line that matched. */
@Composable
private fun HitRow(h: LogHit, onOpen: () -> Unit) {
    val sig = ReconTheme.signal
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, sig.text.copy(alpha = 0.07f), RoundedCornerShape(10.dp))
            .clickable(onClickLabel = "Open this result", onClick = onOpen).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(h.input.type.icon(), null, tint = sig.muted, modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(h.finding.title, color = sig.text, style = androidx.compose.material3.MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            h.snippet?.let { Text(it, color = sig.text, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Text("${h.finding.module.label} · ${h.input.raw}", color = sig.muted, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (h.finding.scorable && h.finding.severity == Severity.EXPOSED) StatusTag("Exposed", Tone.ALERT)
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableOpen(onOpen: () -> Unit): Modifier = this.combinedClickable(onClickLabel = "Open results", onClick = onOpen)


/** One line into the action plan. */
@Composable
private fun PlanLink(c: vip.ringling.recon.domain.Checkup, onOpen: () -> Unit) {
    val sig = ReconTheme.signal
    HairPanel(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().combinedClickableOpen(onOpen).heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                SignalLabel("Action plan · ${c.fixes.size} to do")
                Text(c.fixes.first().title, color = sig.text, style = androidx.compose.material3.MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = sig.muted)
        }
    }
}
