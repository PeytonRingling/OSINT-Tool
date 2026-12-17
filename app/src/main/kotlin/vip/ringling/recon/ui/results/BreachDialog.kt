package vip.ringling.recon.ui.results

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import vip.ringling.recon.data.HandledRepository
import vip.ringling.recon.data.TemporarySession
import vip.ringling.recon.data.sources.breach.BreachAdvice
import vip.ringling.recon.domain.*
import vip.ringling.recon.ui.signal.*
import vip.ringling.recon.ui.theme.ReconTheme

private fun masked(input: ScanInput): String {
    val value = input.raw.trim()
    return when (input.type) {
        InputType.EMAIL -> value.take(1) + "•••@" + value.substringAfter('@').take(1) + "•••"
        InputType.PHONE -> "••• " + value.takeLast(2)
        else -> value.take(1) + "•••"
    }
}

@Composable
internal fun BreachDialog(report: BreachReport, input: ScanInput, state: ResultsUiState, actions: ResultsActions, close: () -> Unit) {
    val sig = ReconTheme.signal
    val temporary = TemporarySession.active
    val keys = remember(report, input) { report.events.associate { it.first.identity to HandledRepository.keyOf(it.tracking(input)) } }
    fun done(event: BreachEvent) = !temporary && keys.getValue(event.first.identity) in state.handled
    var changesOnly by rememberSaveable { mutableStateOf(false) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(sig.panel).safeDrawingPadding().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Exposure intelligence", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = sig.text)
                SignalButton("Close", close)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 14.dp)) {
                item {
                    BracketPanel(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SignalLabel("Breach risk · ${report.events.size} events")
                            Text("${report.score} / 100", style = MaterialTheme.typography.headlineLarge, color = sig.signal)
                            Text("Review priority based on sensitivity (60), frequency excluding compilations (20) and exposure in the last two years (20).", color = sig.muted)
                            Text(report.categories.joinToString(" · ").ifEmpty { "No categories reported" }, color = sig.text)
                            if (report.combined.isNotEmpty()) {
                                Text("LeakCheck reports these across the whole search. Individual sources may differ.", color = sig.muted)
                                Text(report.combined.joinToString(), color = sig.text)
                                BreachAdvice.forClasses(report.categories.toList()).forEach { Text(it, color = sig.muted) }
                            }
                            Text(if (temporary) "Temporary session · tracking off" else
                                "${report.events.count(::done)} of ${report.events.size} secured for this search", color = sig.signal)
                        }
                    }
                }
                item {
                    Text(when {
                        !report.comparable -> "No comparable previous check"
                        report.changes == 0 -> "No new reports from previously checked providers"
                        else -> "${report.changes} new or updated since the previous scan"
                    }, color = if (report.changes > 0) sig.alertText else sig.muted)
                    if (report.addedCombined.isNotEmpty()) Text("New across LeakCheck · " + report.addedCombined.joinToString(), color = sig.alertText)
                    if (report.events.any { it.changed }) SignalButton(if (changesOnly) "Show all events" else "Show changes only",
                        { changesOnly = !changesOnly }, Modifier.fillMaxWidth().padding(top = 8.dp))
                }
                items(report.events.filter { !changesOnly || it.changed }, key = { it.first.identity }) { event ->
                    var expanded by rememberSaveable { mutableStateOf(false) }
                    HairPanel(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.fillMaxWidth().clickable(onClickLabel = if (expanded) "Collapse" else "Expand") { expanded = !expanded }) {
                                SignalLabel(event.first.date.ifBlank { "Date unknown" } + if (done(event)) " · Secured" else "")
                                Text(event.first.name + if (expanded) "  −" else "  +", style = MaterialTheme.typography.titleLarge, color = sig.text)
                                Text(event.reports.map { it.provider }.distinct().joinToString(" + "), color = sig.signal)
                                if (event.changed) Text(if (event.fresh) "New since last scan" else "New fields · " + event.added.joinToString(), color = sig.alertText)
                                if ("Passwords" in event.fields) Text("Password field reported · storage format unknown", color = sig.alertText)
                                if ("Password hashes" in event.fields) Text("Password hash reported", color = sig.alertText)
                                if (event.reports.any { it.compilation }) Text("Compilation · may repeat older leaks", color = sig.muted)
                            }
                            if (expanded) {
                                if (event.reports.size > 1) Text("Possible duplicate grouped by source name and date", color = sig.muted)
                                for (row in event.reports) {
                                    Text(row.provider + " · " + row.confidence, color = sig.signal)
                                    Text(when {
                                        row.provider == "HIBP" -> "Breach-wide categories may vary by account"
                                        row.fields.isEmpty() -> "No per-source fields available"
                                        else -> "Fields across matching records"
                                    }, color = sig.muted)
                                    if (row.fields.isNotEmpty()) Text(row.fields.joinToString(), color = sig.text)
                                    if (row.matched) Text("Matched search · " + masked(input), color = sig.signal)
                                    SignalButton("Open ${row.provider} details", { close(); actions.onOpenFinding(row.finding) }, Modifier.fillMaxWidth())
                                }
                                if (event.fields.isNotEmpty() && report.combined.isEmpty()) {
                                    SignalLabel("Recommended actions")
                                    BreachAdvice.forClasses(event.fields.toList()).forEach { Text(it, color = sig.text) }
                                }
                                if (!temporary) SignalButton(if (done(event)) "Reopen review" else "Mark secured",
                                    { actions.onHandled(event.tracking(input), !done(event)) }, Modifier.fillMaxWidth(), filled = !done(event))
                            }
                        }
                    }
                }
            }
        }
    }
}
