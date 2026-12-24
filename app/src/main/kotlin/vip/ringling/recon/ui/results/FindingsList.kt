package vip.ringling.recon.ui.results

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.ModuleStatus
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.domain.matching
import vip.ringling.recon.domain.riskiestFirst
import vip.ringling.recon.domain.scorable
import vip.ringling.recon.ui.components.RemoteImage
import vip.ringling.recon.ui.components.icon
import vip.ringling.recon.ui.components.sharedFinding
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.SegmentedControl
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.SignalTextField
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.SubHeader
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.signal.tone
import vip.ringling.recon.ui.theme.ReconTheme

/** The full findings list: filter, search, and grouped by source or by risk. Tapping a row opens its detail. */
@Composable
fun FindingsList(state: ResultsUiState, actions: ResultsActions, modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(), onBack: (() -> Unit)? = null, showHeader: Boolean = true, compact: Boolean = false) {
    val sig = ReconTheme.signal
    var query by rememberSaveable(state.input) { mutableStateOf("") }
    var byRisk by rememberSaveable { mutableStateOf(false) }
    val shown = remember(state.findings, state.filter, query) {
        state.findings.filter { f ->
            // Links, notes and offers have no verdict, so they are only in "All". That also keeps each list as long as the count that opened it.
            when (state.filter) {
                FindingFilter.ALL -> true
                FindingFilter.EXPOSED -> f.scorable && f.severity == Severity.EXPOSED
                FindingFilter.INFO -> f.scorable && f.severity == Severity.INFO
                FindingFilter.CLEAN -> f.scorable && f.severity == Severity.CLEAN
            }
        }.matching(query)
    }
    val groups = remember(shown, byRisk) {
        if (byRisk) {
            val (evidence, other) = shown.partition { it.scorable }
            evidence.groupBy { it.severity }.toSortedMap(compareByDescending { it.ordinal }).map { (s, l) -> s.label to l } + listOfNotNull(("Links and notes" to other).takeIf { other.isNotEmpty() })
        } else shown.groupBy { it.module }.toSortedMap(compareBy { it.ordinal }).map { (m, l) -> m.label to l.riskiestFirst() }
    }
    val plain = state.filter == FindingFilter.ALL && query.isBlank()
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showHeader && onBack != null) item(key = "header") {
            val n = if (query.isBlank()) shown.count { it.scorable } else shown.size
            SubHeader(state.input?.raw.orEmpty(), if (n == 1) "1 finding" else "$n findings", onBack)
        }
        item(key = "filter") { SegmentedControl(FindingFilter.entries.map { it.label }, state.filter.ordinal, { actions.onFilter(FindingFilter.entries[it]) }) }
        if (state.findings.size > 4) item(key = "search") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SignalTextField(query, { query = it }, if (compact) "Search" else "Search findings", Modifier.weight(1f), description = "Search findings")
                SignalButton(if (byRisk) "By risk" else "By source", { byRisk = !byRisk }, Modifier.semantics { contentDescription = if (byRisk) "Grouped by risk. Group by source" else "Grouped by source. Group by risk" }, mono = true)
            }
        }
        groups.forEach { (label, list) -> item(key = "g-$label") { FindingGroup(label, "${list.size}", list, state.handled, state.input, shared = true, onOpen = actions.onFinding) } }
        if (shown.isEmpty() && !plain) item(key = "none") {
            Text(if (query.isBlank()) "No ${state.filter.label.lowercase()} findings." else "No findings match \u201c${query.trim()}\u201d.", color = sig.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp))
        }
        if (plain) item(key = "rest") { SourceStates(state) }
    }
}

/** The sources with nothing to list: still running, failed, or finished without a finding. A failure is never shown as an empty result. */
@Composable
private fun SourceStates(state: ResultsUiState) {
    val sig = ReconTheme.signal
    val have = remember(state.findings) { state.findings.mapTo(HashSet()) { it.module } }
    val running = state.statuses.filter { it.value == ModuleStatus.RUNNING || it.value == ModuleStatus.QUEUED }.keys.map { it.label }
    val failed = state.statuses.keys.filter { state.statuses[it] == ModuleStatus.FAILED || it in state.errors }
    val empty = state.statuses.filter { it.value == ModuleStatus.DONE && it.key !in have && it.key !in state.errors }.keys.map { it.label }
    if (running.isEmpty() && failed.isEmpty() && empty.isEmpty()) return
    HairPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SignalLabel("Other sources")
            if (running.isNotEmpty()) Text("Still checking: ${running.joinToString()}", color = sig.text, style = MaterialTheme.typography.bodyMedium)
            failed.forEach { m -> Text("${m.label} failed: ${state.errors[m] ?: "no answer"}", color = sig.alertText, style = MaterialTheme.typography.bodyMedium) }
            if (empty.isNotEmpty()) Text("Nothing found by ${empty.joinToString()}", color = sig.muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Tappable list of findings on the exposure screen: logo, title, one summary line, the first data classes (risky ones red) and severity. */
@Composable
fun FindingGroup(title: String, trailing: String, items: List<Finding>, handled: Set<String> = emptySet(), target: vip.ringling.recon.domain.ScanInput? = null, showSeverity: Boolean = true, showTags: Boolean = true, shared: Boolean = false, onOpen: (Finding) -> Unit) {
    val sig = ReconTheme.signal
    HairPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { SignalLabel(title, Modifier.weight(1f)); SignalLabel(trailing) }
            var all by rememberSaveable(title) { mutableStateOf(false) }
            val keys = remember(items, target) { items.map { f -> target?.let { vip.ringling.recon.data.HandledRepository.keyOf(it, f) } } }
            // A long group (a username sweep, a crt.sh dump) is drawn in one go, so it starts short.
            (if (all || items.size <= GROUP_LIMIT + 5) items else items.take(GROUP_LIMIT)).forEachIndexed { i, f ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(sig.text.copy(alpha = 0.07f)))
                val done = keys[i] in handled
                Row(
                    (if (shared) Modifier.sharedFinding(f.id) else Modifier).fillMaxWidth().heightIn(min = 64.dp).alpha(if (done) 0.5f else 1f).clickable(onClickLabel = "Open details") { onOpen(f) }
                        .semantics { contentDescription = "${f.title}, ${f.severity.name.lowercase()}" }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (f.imageUrl != null) RemoteImage(f.imageUrl, "Logo", Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Fit, placeholderIcon = false)
                    else Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(sig.text.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) { Icon(f.module.icon(), null, tint = sig.muted, modifier = Modifier.size(20.dp)) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(f.title, Modifier.weight(1f), color = sig.text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (done) StatusTag("Handled ✓", Tone.SAFE) else if (f.paid != null) StatusTag("Optional", Tone.MUTED)
                            // Links, notes and failed sources say nothing about the target, so they carry no verdict.
                            else if (showSeverity && f.scorable) StatusTag(f.severity.label, f.severity.tone())
                        }
                        Text(f.detail.lineSequence().first(), color = sig.muted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (showTags && f.tags.isNotEmpty()) vip.ringling.recon.ui.components.TagRow(f.tags, f.hotTags)
                        if (showSeverity && f.scorable && f.confidence == vip.ringling.recon.domain.Confidence.LOW) StatusTag("Low confidence", Tone.MUTED)
                    }
                }
            }
            if (!all && items.size > GROUP_LIMIT + 5) SignalButton("Show all ${items.size}", { all = true }, Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp), mono = true)
        }
    }
}

private const val GROUP_LIMIT = 25
