package vip.ringling.recon.ui.results

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import vip.ringling.recon.data.HandledRepository
import vip.ringling.recon.data.TemporarySession
import vip.ringling.recon.data.sources.breach.BreachAdvice
import vip.ringling.recon.domain.*
import vip.ringling.recon.ui.components.TagRow
import vip.ringling.recon.ui.signal.*
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

private fun masked(input: ScanInput): String {
    val value = input.raw.trim()
    return when (input.type) {
        InputType.EMAIL -> value.take(1) + "•••@" + value.substringAfter('@').take(1) + "•••"
        InputType.PHONE -> "••• " + value.takeLast(2)
        else -> value.take(1) + "•••"
    }
}

/** "2013-10-04" -> "Oct 4, 2013", "2016-05" -> "May 2016"; a bare year stays as it is. */
internal fun breachDate(iso: String): String = runCatching {
    when (iso.length) {
        10 -> LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.ENGLISH))
        7 -> YearMonth.parse(iso).format(DateTimeFormatter.ofPattern("MMM uuuu", Locale.ENGLISH))
        else -> iso
    }
}.getOrDefault(iso).ifBlank { "Date unknown" }

private fun hot(fields: Collection<String>) = fields.filter { BreachSeverity.isExposedClass(it) || it == "Password hashes" }.toSet()

private enum class BreachView(val label: String) { ALL("All"), NEW("New"), OPEN("To secure") }

@Composable
internal fun BreachDialog(report: BreachReport, input: ScanInput, state: ResultsUiState, actions: ResultsActions, close: () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) { BreachReportScreen(report, input, state.handled, actions, close, Modifier.safeDrawingPadding()) }
}

/** Every breach of one target in one place, merged across the sources that reported it. */
@Composable
internal fun BreachReportScreen(report: BreachReport, input: ScanInput, handled: Set<String>, actions: ResultsActions, close: () -> Unit, modifier: Modifier = Modifier) {
    val sig = ReconTheme.signal
    val temporary = TemporarySession.active
    val keys = remember(report, input) { report.events.associate { it.first.identity to HandledRepository.keyOf(it.tracking(input)) } }
    fun done(event: BreachEvent) = !temporary && keys.getValue(event.first.identity) in handled
    var view by rememberSaveable { mutableStateOf(BreachView.ALL) }
    val secured = report.events.count(::done)
    val views = if (temporary) listOf(BreachView.ALL, BreachView.NEW) else BreachView.entries
    val shown = report.events.filter { e -> when (view) { BreachView.ALL -> true; BreachView.NEW -> e.changed; BreachView.OPEN -> !done(e) } }
    Box(Modifier.fillMaxSize().background(sig.ground), contentAlignment = Alignment.TopCenter) {
        LazyColumn(modifier.widthIn(max = 720.dp).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)) {
            item(key = "header") { SubHeader("Breach report", input.raw, close) }
            item(key = "summary") { Summary(report, secured, temporary) }
            if (report.events.isNotEmpty()) item(key = "view") {
                SegmentedControl(views.map { v -> when (v) { BreachView.NEW -> "New · ${report.events.count { it.changed }}"; BreachView.OPEN -> "To secure · ${report.events.size - secured}"; BreachView.ALL -> "All · ${report.events.size}" } }, views.indexOf(view).coerceAtLeast(0), { view = views[it] })
            }
            if (shown.isEmpty() && report.events.isNotEmpty()) item(key = "none") {
                Text(if (view == BreachView.NEW) (if (report.comparable) "Nothing new since the scan before." else "No earlier scan to compare with.") else "Every breach is marked secured.", color = sig.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp))
            }
            items(shown, key = { it.first.identity }) { e -> EventCard(e, input, done(e), temporary, report.combined.isEmpty(), actions, close) }
        }
    }
}

@Composable
private fun Summary(report: BreachReport, secured: Int, temporary: Boolean) {
    val sig = ReconTheme.signal
    BracketPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Figure("${report.events.size}", if (report.events.size == 1) "Breach" else "Breaches", Modifier.weight(1f))
                Figure(if (report.comparable) "${report.changes}" else "–", "New or changed", Modifier.weight(1f))
                Figure(if (temporary) "–" else "$secured", "Secured", Modifier.weight(1f))
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TickBar(ceil(report.score / 5.0).toInt().coerceIn(0, 20), tone = riskTone(report.score))
                Text("Review priority ${report.score} of 100, from how sensitive the data is, how many breaches there are and how recent they are.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
            }
            if (report.categories.isNotEmpty()) TagRow(report.categories.toList(), hot(report.categories), max = 8)
            if (report.combined.isNotEmpty()) {
                Text("LeakCheck lists these for the whole search, not per breach: ${report.combined.joinToString()}.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                if (report.addedCombined.isNotEmpty()) Text("New there: ${report.addedCombined.joinToString()}", color = sig.alertText, style = MaterialTheme.typography.bodySmall)
                Advice(BreachAdvice.forClasses(report.categories.toList()))
            }
            if (temporary) Text("Temporary session: nothing is marked or saved.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Figure(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, color = ReconTheme.signal.text, style = ReconType.numeral.copy(fontSize = 34.sp, lineHeight = 36.sp))
        SignalLabel(label, small = true)
    }
}

@Composable
private fun Advice(steps: List<String>) {
    val sig = ReconTheme.signal
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SignalLabel("What to do", color = sig.signal)
        steps.forEach { Text(it, color = sig.text, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun EventCard(event: BreachEvent, input: ScanInput, done: Boolean, temporary: Boolean, advise: Boolean, actions: ResultsActions, close: () -> Unit) {
    val sig = ReconTheme.signal
    var expanded by rememberSaveable { mutableStateOf(false) }
    HairPanel(Modifier.fillMaxWidth()) {
        Column {
            Column(Modifier.fillMaxWidth().clickable(onClickLabel = if (expanded) "Collapse" else "Expand") { expanded = !expanded }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(event.first.name, color = if (done) sig.muted else sig.text, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(breachDate(event.first.date) + " · " + event.reports.map { it.provider }.distinct().joinToString(" + "), color = sig.muted, style = MaterialTheme.typography.bodySmall)
                    }
                    if (done) StatusTag("Secured", Tone.SAFE) else if (event.fresh) StatusTag("New", Tone.ALERT) else if (event.changed) StatusTag("Changed", Tone.ALERT)
                    Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, tint = sig.muted)
                }
                if (event.fields.isNotEmpty()) TagRow(event.fields.toList(), hot(event.fields), max = if (expanded) event.fields.size else 3)
            }
            if (expanded) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val notes = listOfNotNull(
                    if (!event.fresh && event.added.isNotEmpty()) "New since the scan before: ${event.added.joinToString()}." else null,
                    if ("Passwords" in event.fields) "How the passwords were stored isn\u2019t reported, so treat them as readable." else null,
                    if (event.reports.any { it.compilation }) "A compilation: it may repeat older leaks." else null,
                    if (event.reports.size > 1) "Reported more than once, and grouped here by name and date." else null,
                )
                notes.forEach { Text(it, color = sig.muted, style = MaterialTheme.typography.bodySmall) }
                if (event.fields.isNotEmpty() && advise) Advice(BreachAdvice.forClasses(event.fields.toList()))
                Column {
                    for (row in event.reports) ProviderRow(row, input) { close(); actions.onOpenFinding(row.finding) }
                }
                if (!temporary) SignalButton(if (done) "Reopen" else "Mark secured", { actions.onReview(event.tracking(input), !done) }, Modifier.fillMaxWidth(), filled = !done)
            }
        }
    }
}

@Composable
private fun ProviderRow(row: BreachEvidence, input: ScanInput, onOpen: () -> Unit) {
    val sig = ReconTheme.signal
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = "Open ${row.provider} details", onClick = onOpen).heightIn(min = 52.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(row.provider + " · " + row.confidence.lowercase(), color = sig.text, style = MaterialTheme.typography.titleSmall)
            Text(when {
                row.provider == "HIBP" -> "Lists what the whole breach held. Your account may have had less."
                row.fields.isEmpty() -> "Doesn\u2019t say what this source held."
                else -> "Held: " + row.fields.joinToString()
            }, color = sig.muted, style = MaterialTheme.typography.bodySmall)
            if (row.matched) Text("Matched " + masked(input), color = sig.signal, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = sig.muted, modifier = Modifier.size(20.dp))
    }
}
