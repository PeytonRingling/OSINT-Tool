package vip.ringling.recon.ui.cases

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vip.ringling.recon.data.EvidenceReview
import vip.ringling.recon.data.PdfWriter
import vip.ringling.recon.data.db.NotebookEntry
import vip.ringling.recon.ui.signal.SignalButton

internal data class IndexCard(val entry: NotebookEntry, val labels: Set<String>, val hashes: Set<String>)

internal fun indexEntries(rows: List<NotebookEntry>) = rows.map {
    IndexCard(it, EvidenceReview.tags(it.body), EvidenceReview.hashes(it.body))
}

internal fun connections(anchor: IndexCard, cards: List<IndexCard>) = cards.mapNotNull { other ->
    if (other.entry.id == anchor.entry.id) return@mapNotNull null
    val reasons = buildList {
        if (other.entry.source.equals(anchor.entry.source, true)) add("same source label")
        if (other.hashes.any { it in anchor.hashes }) add("shared SHA-256")
        addAll(other.labels.intersect(anchor.labels) - "#star")
    }
    if (reasons.isEmpty()) null else other to reasons.joinToString()
}

@Composable
internal fun ReviewTools(cards: List<IndexCard>, selected: List<NotebookEntry>, select: (List<Long>) -> Unit,
                         search: (String) -> Unit, save: (String, ByteArray) -> Unit) {
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val tasks = remember(cards) { cards.filter { it.entry.body.startsWith("[ ] ") || it.entry.body.startsWith("[x] ") } }
    val labels = remember(cards) { cards.flatMap { it.labels }.groupingBy { it }.eachCount() }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Use #tags and /folders in notes. Add #star to bookmark. Start a task with [ ] and mark it [x] when done.")
        if (tasks.isNotEmpty()) {
            val done = tasks.count { it.entry.body.startsWith("[x] ") }
            Text("$done of ${tasks.size} tasks complete")
            LinearProgressIndicator(progress = { done.toFloat() / tasks.size }, modifier = Modifier.fillMaxWidth())
            TextButton({ search("[ ] ") }) { Text("Show open tasks") }
        }
        FlowRow {
            labels.entries.sortedByDescending { it.value }.take(24).forEach { (tag, count) ->
                TextButton({ search(tag) }) { Text("$tag ($count)") }
            }
        }
        if (selected.isEmpty()) Text("Select one entry to explore its connections or two to compare.")
        else {
            TextButton({ select(emptyList()) }) { Text("Clear selection (${selected.size})") }
            if (selected.size == 1) {
                val anchor = cards.first { it.entry.id == selected.single().id }
                Text("Links from ${anchor.entry.source}")
                val edges = remember(anchor, cards) { connections(anchor, cards) }
                if (edges.isEmpty()) Text("No shared tags, sources or hashes.")
                if (edges.isNotEmpty()) {
                    val shown = edges.take(6)
                    val accent = MaterialTheme.colorScheme.primary
                    Box(Modifier.fillMaxWidth().height((shown.size * 52).dp)) {
                        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                            val hub = androidx.compose.ui.geometry.Offset(12.dp.toPx(), size.height / 2)
                            drawCircle(accent, 7.dp.toPx(), hub)
                            shown.indices.forEach { i ->
                                val node = androidx.compose.ui.geometry.Offset(64.dp.toPx(), (i * 52 + 26).dp.toPx())
                                drawLine(accent, hub, node, 1.dp.toPx())
                                drawCircle(accent, 4.dp.toPx(), node)
                            }
                        }
                        Column(Modifier.padding(start = 68.dp)) {
                            shown.forEach { (card, reason) ->
                                TextButton({ select(listOf(anchor.entry.id, card.entry.id)) }, Modifier.height(52.dp)) {
                                    Text("${card.entry.source} · $reason", maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                edges.drop(6).take(6).forEach { (card, reason) ->
                    TextButton({ select(listOf(anchor.entry.id, card.entry.id)) }) {
                        Text("↳ ${card.entry.source} · $reason")
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    selected.forEach { entry ->
                        key(entry.id) {
                            Column(Modifier.weight(1f).heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                                Text(entry.source, style = MaterialTheme.typography.titleMedium)
                                Text(entry.body)
                            }
                        }
                    }
                }
            }
            SignalButton("Review selected PDF", { preview = EvidenceReview.report(selected) }, Modifier.fillMaxWidth())
        }
    }
    preview?.let { report ->
        AlertDialog(onDismissRequest = { if (!working) preview = null },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text("Export private text?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("This PDF is unencrypted. Automatic masking can miss identifying details. Cancel and edit the entries if needed.")
                    if (error) Text("PDF export failed.")
                    Text(report)
                }
            },
            dismissButton = { TextButton({ preview = null }, enabled = !working) { Text("Cancel") } },
            confirmButton = { TextButton({
                working = true
                scope.launch {
                    try {
                        val bytes = withContext(Dispatchers.Default) { PdfWriter.fromMarkdown(report) }
                        save("reviewed-evidence.pdf", bytes)
                        preview = null
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { error = true }
                    finally { working = false }
                }
            }, enabled = !working) { Text("Save PDF") } })
    }
}
