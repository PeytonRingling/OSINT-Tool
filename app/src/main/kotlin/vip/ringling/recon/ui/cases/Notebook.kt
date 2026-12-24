package vip.ringling.recon.ui.cases

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import vip.ringling.recon.data.db.NotebookEntry
import vip.ringling.recon.ui.signal.*
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType
import vip.ringling.recon.data.EvidenceReview
import java.time.Instant
import java.time.ZoneId

private val ratings = listOf("Unverified", "Supported", "Disputed")

internal fun List<NotebookEntry>.matching(query: String, rating: String?): List<NotebookEntry> =
    filter { row ->
        (rating == null || row.confidence == rating) &&
            (row.source.contains(query.trim(), true) || row.body.contains(query.trim(), true))
    }

@Composable
internal fun Notebook(vm: CaseDetailViewModel, save: (String, ByteArray) -> Unit, close: () -> Unit) {
    val entries by vm.notebook.collectAsStateWithLifecycle()
    val sig = ReconTheme.signal
    val scope = rememberCoroutineScope()
    // Keep private text in memory only. Do not put drafts or searches in saved instance state.
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) }
    // Held by the view model: the entries are dropped from memory whenever Recon goes to the background, and the draft must survive that (copying text from another app).
    var draft by vm.notebookDraft
    var deleting by remember { mutableStateOf<Long?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var studio by androidx.compose.runtime.saveable.rememberSaveable(vm.caseId) { mutableStateOf(false) }
    var selected by remember(entries == null) { mutableStateOf(emptyList<Long>()) }
    var tools by remember { mutableStateOf(false) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var oldest by remember { mutableStateOf(false) }
    val edit = draft
    fun dismiss() {
        if (busy) return
        if (edit == null && studio) { studio = false; return }
        if (edit == null) close() else { draft = null; error = false }
    }
    Dialog(onDismissRequest = ::dismiss, properties = DialogProperties(
        securePolicy = SecureFlagPolicy.SecureOn, usePlatformDefaultWidth = false,
    )) {
        Surface(Modifier.fillMaxSize(), color = sig.ground, contentColor = sig.text) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Cancel is spelled out while an entry is being written, so nobody mistakes the arrow for "save".
                vip.ringling.recon.ui.signal.SubHeader("Private notebook", if (edit != null) "Entry" else if (studio) "Evidence Studio" else "Notebook", ::dismiss) {
                    if (edit != null) TextButton(onClick = ::dismiss, enabled = !busy) { Text("Cancel") }
                }
                if (entries == null) {
                    Text("Requires an encrypted database and a regular session. Check System → Data.")
                } else if (edit != null) {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(edit.source, { draft = edit.copy(source = it.take(1024)) }, Modifier.fillMaxWidth(),
                            label = { Text("Source name or URL") }, singleLine = true)
                        OutlinedTextField(edit.body, { draft = edit.copy(body = it.take(12000)) }, Modifier.fillMaxWidth(),
                            label = { Text("Evidence and context") }, minLines = 4, maxLines = 10)
                        val masked = remember(edit.body) { EvidenceReview.redact(edit.body) }
                        if (masked != edit.body) {
                            Text("Possible contact or ID information. Review before saving.")
                            TextButton({ draft = edit.copy(body = masked) }, enabled = masked.length <= 12000) { Text("Mask suggested text") }
                        }
                        Text(EvidenceReview.assessment(edit))
                        FlowRow {
                            TextButton({ draft = edit.copy(body = edit.body + " #star") }, enabled = "#star" !in EvidenceReview.tags(edit.body) && edit.body.length <= 11994) { Text("Bookmark") }
                            TextButton({ draft = edit.copy(body = "[ ] " + edit.body) }, enabled = edit.body.length <= 11996 && !edit.body.startsWith("[")) { Text("Make task") }
                        }
                        Text("Your assessment of this source", style = MaterialTheme.typography.bodyMedium)
                        SegmentedControl(ratings, ratings.indexOf(edit.confidence), { draft = edit.copy(confidence = ratings[it]) })
                        Text("Ratings are yours. They never affect exposure scores.", color = sig.muted)
                        if (error) Text("Could not save. Check storage and encryption.", color = sig.alertText)
                        SignalButton("Save entry", {
                            busy = true
                            scope.launch {
                                try {
                                    val saved = vm.saveEntry(edit.copy(source = edit.source.trim(), body = edit.body.trim(),
                                        ts = if (edit.id == 0L) System.currentTimeMillis() else edit.ts))
                                    error = !saved
                                    if (saved) draft = null
                                } catch (_: android.database.sqlite.SQLiteException) {
                                    error = true
                                } finally { busy = false }
                            }
                        }, Modifier.fillMaxWidth(), filled = true, enabled = !busy && edit.source.isNotBlank() && edit.body.isNotBlank())
                    }
                } else if (studio) {
                    Studio(vm.caseId, entries.orEmpty(), save, vm.capture::read, vm::restoreNotebook) { draft = it; studio = false }
                } else {
                    val rows = entries.orEmpty()
                    val cards by produceState<List<IndexCard>>(emptyList(), rows, tools) {
                        value = if (tools) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { indexEntries(rows) } else emptyList()
                    }
                    val visible = remember(rows, query, filter, oldest) {
                        val matches = rows.matching(query, ratings.getOrNull(filter - 1))
                        if (oldest) matches.sortedBy { it.ts } else matches.sortedByDescending { it.ts }
                    }
                    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item { Text("Encrypted on this device. Only explicit PDF review exports private text. Excluded from regular reports, ZIPs and backups. Use Evidence Studio for encrypted backup. Deleting the case deletes these entries.", color = sig.muted) }
                        item { SignalButton("New entry", { draft = NotebookEntry(0, vm.caseId, "", "", ratings.first(), 0) }, Modifier.fillMaxWidth(), filled = true) }
                        item { SignalButton("Evidence Studio", { studio = true }, Modifier.fillMaxWidth()) }
                        if (rows.isNotEmpty()) {
                            item {
                                Row {
                                    TextButton({ tools = !tools }) { Text(if (tools) "Hide review" else "Review & compare") }
                                    TextButton({ oldest = !oldest }) { Text(if (oldest) "Oldest first" else "Newest first") }
                                }
                                if (tools && cards.size == rows.size) ReviewTools(cards, selected.mapNotNull { id -> cards.find { it.entry.id == id }?.entry },
                                    { selected = it }, { query = it; filter = 0 }, save)
                            }
                            item { SignalTextField(query, { query = it }, "Search sources and evidence") }
                            item { SegmentedControl(listOf("All") + ratings, filter, { filter = it }) }
                            if (visible.isEmpty()) item { Text("No matching entries.") }
                        }
                        items(visible, key = { it.id }) { row ->
                            HairPanel(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val day = Instant.ofEpochMilli(row.ts).atZone(ZoneId.systemDefault()).toLocalDate()
                                    SignalLabel("${row.confidence} · $day", color = sig.signal)
                                    Text(row.source, style = ReconType.value)
                                    Text(row.body)
                                    if (row.body.startsWith("[ ] ") || row.body.startsWith("[x] ")) {
                                        val done = row.body.startsWith("[x] ")
                                        TextButton({
                                            busy = true
                                            scope.launch {
                                                try {
                                                    error = !vm.saveEntry(row.copy(body = (if (done) "[ ] " else "[x] ") + row.body.drop(4)))
                                                } catch (_: android.database.sqlite.SQLiteException) { error = true }
                                                finally { busy = false }
                                            }
                                        }, enabled = !busy) { Text(if (done) "Reopen task" else "Mark complete") }
                                        if (error) Text("Could not save task.", color = sig.alertText)
                                    }
                                    if (tools) {
                                        TextButton({
                                            selected = if (row.id in selected) selected - row.id else (selected + row.id).takeLast(2)
                                            if (selected.isNotEmpty()) scope.launch { listState.animateScrollToItem(3) }
                                        }) { Text(if (row.id in selected) "Deselect" else "Select for review") }
                                    }
                                    if (deleting == row.id) Text("Permanently delete this entry?")
                                    Row {
                                        TextButton({ deleting = null; draft = row }) { Text("Edit") }
                                        TextButton({
                                            if (deleting == row.id) { selected = selected - row.id; vm.removeEntry(row.id); deleting = null }
                                            else deleting = row.id
                                        }) { Text(if (deleting == row.id) "Confirm delete" else "Delete", color = sig.alertText) }
                                        if (deleting == row.id) TextButton({ deleting = null }) { Text("Cancel") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
