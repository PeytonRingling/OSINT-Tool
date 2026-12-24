package vip.ringling.recon.ui.cases

import android.graphics.RectF
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vip.ringling.recon.data.*
import vip.ringling.recon.data.db.NotebookEntry
import vip.ringling.recon.ui.settings.PassphraseDialog
import vip.ringling.recon.ui.signal.*
import vip.ringling.recon.ui.theme.ReconTheme
import java.time.Instant

@Composable
internal fun Studio(
    caseId: String, rows: List<NotebookEntry>, save: (String, ByteArray) -> Unit,
    capture: suspend (String, String) -> NotebookEntry,
    restoreEntries: suspend (List<NotebookEntry>) -> Int,
    onDraft: (NotebookEntry) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sig = ReconTheme.signal
    var link by remember { mutableStateOf("") }
    var expected by remember { mutableStateOf("") }
    var image by remember { mutableStateOf<StudioImage?>(null) }
    var uri by remember { mutableStateOf<Uri?>(null) }
    var backup by remember { mutableStateOf<Uri?>(null) }
    var password by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<List<NotebookEntry>?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val masks = remember { mutableStateListOf<RectF>() }

    fun runTask(failure: String, work: suspend () -> Unit) {
        if (busy) return
        message = ""
        busy = true
        scope.launch {
            try { work() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { message = failure }
            catch (_: LinkageError) { message = "OCR is unavailable on this device." }
            finally { busy = false }
        }
    }
    fun load(file: Uri, page: Int) = runTask("Cannot read this file. Choose a supported image or unlocked PDF up to 40 MiB.") {
        image = withContext(Dispatchers.IO) { StudioImage.load(context, file, page) }
        uri = file
        masks.clear()
    }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { it?.let { file -> load(file, 0) } }
    val restore = rememberLauncherForActivityResult(OpenDocument()) { if (it != null) { backup = it; password = true } }
    if (password) {
        val file = backup
        val encrypt = file == null
        PassphraseDialog(if (encrypt) "Back up this notebook" else "Open notebook backup",
            if (encrypt) "Keep this passphrase safe. Only this case’s private entries will be included."
            else "Enter the backup passphrase to preview the import.", encrypt, onDismiss = { password = false }) { pass ->
            password = false
            runTask(if (encrypt) "Backup failed. Check the 16 MiB limit." else "Cannot open this backup. Check the file and passphrase.") {
                try {
                    if (file == null) {
                        val bytes = withContext(Dispatchers.Default) { NotebookArchive.seal(rows, pass).toByteArray() }
                        save("recon-notebook.json", bytes)
                    } else {
                        pending = withContext(Dispatchers.IO) {
                            require(file.scheme == "content")
                            val text = requireNotNull(context.contentResolver.openInputStream(file)).use { readBackup(it) }
                            NotebookArchive.open(text, pass, caseId)
                        }
                    }
                } finally { pass.fill('\u0000') }
            }
        }
    }
    pending?.let { incoming ->
        ConfirmDialog("Merge notebook?", "Add up to ${incoming.size} entries to this case. Exact duplicates are skipped. Existing entries stay unchanged.",
            "Merge", { pending = null }) {
            pending = null
            runTask("Import failed. Check encryption and available space.") {
                val added = restoreEntries(incoming)
                message = "$added added · ${incoming.size - added} duplicates skipped"
            }
        }
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotEmpty()) Text(message, color = sig.signal)
        val current = image
        if (current == null) {
            StudioCard("Web page", "Saves a text excerpt and a response hash. The site is contacted once, so avoid links containing secrets.") {
                SignalTextField(link, { link = it.take(1024) }, "https://…", description = "Public HTTPS URL", keyboard = androidx.compose.ui.text.input.KeyboardType.Uri)
                SignalButton("Capture page text", {
                    runTask("Unable to capture. Use a direct public HTTPS page under 2 MB. Check privacy settings and redirects.") {
                        onDraft(capture(link, caseId))
                    }
                }, Modifier.fillMaxWidth(), filled = true, enabled = !busy && link.isNotBlank())
                val archive = remember(link) { runCatching { EvidenceReview.archive(link) }.getOrNull() }
                SignalButton("View archived snapshots", {
                    archive?.let { vip.ringling.recon.ui.LinkOpener.openOrCopy(context, it)?.let { notice -> message = notice } }
                }, Modifier.fillMaxWidth(), enabled = archive != null && !busy)
                Text("Snapshots open in your browser, and the Wayback Machine receives the address. Remove query strings and private paths first.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
            }
            StudioCard("Document", "Read English text, check photo metadata or black out details. All on this phone.") {
                SignalButton("Open image or PDF", { pick.launch(arrayOf("image/*", "application/pdf")) }, Modifier.fillMaxWidth(), enabled = !busy)
            }
            StudioCard("Encrypted transfer", "Move this notebook to another phone with a passphrase.") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SignalButton("Back up", { backup = null; password = true }, Modifier.weight(1f), enabled = !busy && rows.isNotEmpty())
                    SignalButton("Restore", { restore.launch(arrayOf("*/*")) }, Modifier.weight(1f), enabled = !busy)
                }
            }
        } else {
            Text(current.description)
            Text("File SHA-256 · ${current.fileHash}", style = MaterialTheme.typography.bodySmall)
            val matches = remember(rows, current.fileHash) {
                rows.count { current.fileHash in EvidenceReview.hashes(it.body) }
            }
            if (matches > 0) Text("Same file hash in $matches saved entries", color = sig.signal)
            OutlinedTextField(expected, { expected = it.trim().take(65) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Expected SHA-256 (optional)") })
            if (expected.isNotEmpty()) Text(when {
                !expected.matches(Regex("[0-9a-fA-F]{64}")) -> "Enter all 64 hexadecimal characters"
                expected.equals(current.fileHash, true) -> "File matches the supplied hash"
                else -> "Hash mismatch · check the file and reference"
            })
            SignalButton("Draft file citation", {
                val now = System.currentTimeMillis()
                onDraft(NotebookEntry(0, caseId, "File review", "File SHA-256 · ${current.fileHash}\n${current.description}", "Unverified", now))
            }, Modifier.fillMaxWidth(), enabled = !busy)
            if (current.pages > 1) Row {
                TextButton({ load(requireNotNull(uri), current.page - 1) }, enabled = !busy && current.page > 0 && masks.isEmpty()) { Text("Previous") }
                TextButton({ load(requireNotNull(uri), current.page + 1) }, enabled = !busy && current.page + 1 < current.pages && masks.isEmpty()) { Text("Next page") }
            }
            Text("Drag to cover details. OCR and PNG use only the visible page. PNG copies omit original metadata and may be resized.", color = sig.muted)
            MaskPreview(current, masks, !busy)
            Row {
                TextButton({ masks.removeAt(masks.lastIndex) }, enabled = !busy && masks.isNotEmpty()) { Text("Undo mask") }
                TextButton({ masks.clear(); image = null; expected = ""; uri = null; message = "" }, enabled = !busy) { Text("Close document") }
            }
            SignalButton("Save flattened PNG", {
                val boxes = masks.toList()
                runTask("Could not prepare the PNG.") {
                    save("recon-page.png", withContext(Dispatchers.Default) { StudioImage.png(current.flattened(boxes)) })
                }
            }, Modifier.fillMaxWidth(), enabled = !busy)
            SignalButton("Extract text", {
                val boxes = masks.toList()
                runTask("No readable text. Try a sharper page with English text.") {
                    val now = System.currentTimeMillis()
                    val body = withContext(Dispatchers.Default) {
                        val rendered = current.flattened(boxes)
                        val text = StudioImage.recognize(context, rendered)
                        require(text.isNotBlank())
                        "OCR · ${Instant.ofEpochMilli(now)}\nFile SHA-256 · ${current.fileHash}\nPNG SHA-256 · ${digest(StudioImage.png(rendered))}\n\n" +
                            text.take(11600) + if (text.length > 11600) "\n[Excerpt truncated]" else ""
                    }
                    val name = if (current.pages > 1) "Document page ${current.page + 1}" else "Document"
                    onDraft(NotebookEntry(0, caseId, name, body, "Unverified", now))
                }
            }, Modifier.fillMaxWidth(), filled = true, enabled = !busy)
        }
    }
}

@Composable
private fun StudioCard(title: String, detail: String, content: @Composable ColumnScope.() -> Unit) {
    val sig = ReconTheme.signal
    HairPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = sig.text, style = MaterialTheme.typography.titleMedium)
                Text(detail, color = sig.muted, style = MaterialTheme.typography.bodySmall)
            }
            content()
        }
    }
}

@Composable
private fun MaskPreview(image: StudioImage, masks: MutableList<RectF>, enabled: Boolean) {
    val bitmap = remember(image) { image.bitmap.asImageBitmap() }
    var active by remember(image) { mutableStateOf<RectF?>(null) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val ratio = bitmap.width.toFloat() / bitmap.height
        Canvas(Modifier.width(minOf(maxWidth, 460.dp * ratio)).aspectRatio(ratio)
            .pointerInput(image, enabled) {
                if (!enabled) return@pointerInput
                var start = Offset.Zero
                fun unit(p: Offset) = Offset((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f))
                detectDragGestures(
                    onDragStart = { start = unit(it) },
                    onDragCancel = { active = null },
                    onDragEnd = { active?.takeUnless { it.isEmpty }?.let { masks.add(it) }; active = null },
                ) { change, _ ->
                    change.consume()
                    val end = unit(change.position)
                    active = RectF(start.x, start.y, end.x, end.y).apply { sort() }
                }
            }) {
            drawImage(bitmap, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
            (masks + listOfNotNull(active)).forEach {
                drawRect(Color.Black, Offset(it.left * size.width, it.top * size.height), Size(it.width() * size.width, it.height() * size.height))
            }
        }
    }
}
