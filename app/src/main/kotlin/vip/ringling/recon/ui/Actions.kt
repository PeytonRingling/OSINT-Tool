package vip.ringling.recon.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import kotlinx.coroutines.launch
import vip.ringling.recon.domain.Export
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.ui.detail.DetailActions

/** Copy / share / export plumbing shared by every screen that shows findings. */
class ReconActions(
    val detail: DetailActions,
    val exportScan: (ScanInput, List<Finding>) -> Unit,
    /** Save arbitrary bytes through the system file picker (case reports). */
    val saveBackup: (String, ByteArray, Boolean) -> Unit = { _, _, _ -> },
    val saveFile: (String, ByteArray) -> Unit = { _, _ -> },
    /** Like [saveFile], but the content is put together off the main thread first (PDFs and long reports take a while). */
    val buildFile: (String, () -> ByteArray) -> Unit = { _, _ -> },
    val shareText: (String, String) -> Unit = { _, _ -> },
    val redacted: Boolean = true,
)

/** Keep file contents in activity memory only. LockGate removes the composable while the picker is open. */
internal class PendingExports : androidx.lifecycle.ViewModel() {
    private var json: ByteArray? = null
    private var file: ByteArray? = null
    var isBackup = false
        private set

    fun stageJson(value: String) { json = value.toByteArray() }
    var partial = false
        private set
    fun stageFile(data: ByteArray, backup: Boolean = false, partial: Boolean = false) {
        file = data
        isBackup = backup
        this.partial = partial
    }
    fun takeJson(): ByteArray? = json.also { json = null }
    fun takeFile(): ByteArray? = file.also { file = null; isBackup = false; partial = false }
}

/** Allow-list only aggregate values. Never try to scrub arbitrary free text with patterns. */
internal fun redactedSummary(findings: List<Finding>): String =
    "# Recon summary\n\n" + vip.ringling.recon.domain.Severity.entries.joinToString("\n") { severity ->
        "- ${severity.label} · ${findings.count { it.severity == severity }}"
    }

private fun summaryJson(findings: List<Finding>) = vip.ringling.recon.domain.Severity.entries.joinToString(
    separator = ",", prefix = "{", postfix = "}",
) { severity -> "\"${severity.name}\":${findings.count { it.severity == severity }}" }

@Composable
fun rememberReconActions(snackbar: SnackbarHostState, onPivot: (String) -> Unit = {}, onRunPaid: (Finding) -> Unit = {}, redact: Boolean = true, onBackupSaved: (Boolean) -> Unit = {}): ReconActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pending: PendingExports = androidx.lifecycle.viewmodel.compose.viewModel(
        viewModelStoreOwner = androidx.activity.compose.LocalActivity.current as androidx.activity.ComponentActivity,
    )
    fun finish(uri: android.net.Uri?, data: ByteArray?, success: String, backup: Boolean = false, partial: Boolean = false) {
        if (uri == null) return
        scope.launch {
            val saved = data != null && kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(data) } != null
                } catch (_: java.io.IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            }
            if (saved && backup) onBackupSaved(partial)
            snackbar.showSnackbar(if (saved) success else "Export failed. Please try again.")
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        finish(uri, pending.takeJson(), "Exported JSON")
    }
    fun export(name: String, json: String) { pending.stageJson(json); launcher.launch(name) }
    val bytesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val backup = pending.isBackup
        val partial = pending.partial
        finish(uri, pending.takeFile(), "Saved", backup, partial)
    }

    fun build(name: String, content: () -> ByteArray) {
        scope.launch {
            pending.stageFile(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { content() })
            bytesLauncher.launch(name)
        }
    }

    val pivot by androidx.compose.runtime.rememberUpdatedState(onPivot)
    val runPaid by androidx.compose.runtime.rememberUpdatedState(onRunPaid)
    return remember(context, redact) {
        ReconActions(redacted = redact,
            detail = DetailActions(
                onCopy = { f ->
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(sensitiveClip("Recon finding", if (redact) redactedSummary(listOf(f)) else Export.text(f)))
                    scope.launch { snackbar.showSnackbar("Copied") }
                },
                onShare = { f ->
                    val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, if (redact) redactedSummary(listOf(f)) else Export.text(f)) }
                    context.startActivity(Intent.createChooser(send, "Share finding").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                },
                onExport = { f -> if (redact) export("recon-summary.json", summaryJson(listOf(f))) else export("recon-${f.module.name.lowercase()}-${f.id.takeLast(12)}.json", Export.finding(f)) },
                onEvidence = { f -> if (redact) build("recon-summary.pdf") { vip.ringling.recon.data.PdfWriter.fromMarkdown(redactedSummary(listOf(f))) }
                else { val now = System.currentTimeMillis(); build(vip.ringling.recon.domain.Evidence.fileName(f, now)) { vip.ringling.recon.data.PdfWriter.fromMarkdown(vip.ringling.recon.domain.Evidence.markdown(f, now)) } } },
                onPivot = { pivot(it) },
                onRunPaid = { runPaid(it) },
                onOpenMap = { g ->
                    // Coordinates only: nothing about who is at this address is passed to the maps app.
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, "geo:${g.lat},${g.lng}?q=${g.lat},${g.lng}".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                },
                onOpenUrl = { url ->
                    LinkOpener.openOrCopy(context, url)?.let { msg -> scope.launch { snackbar.showSnackbar(msg) } }
                },
            ),
            exportScan = { input, findings -> if (redact) export("recon-summary.json", summaryJson(findings)) else export("recon-scan-${input.type.name.lowercase()}.json", Export.scan(input, findings)) },
            saveBackup = { name, data, partial -> pending.stageFile(data, backup = true, partial = partial); bytesLauncher.launch(name) },
            saveFile = { name, data -> pending.stageFile(data); bytesLauncher.launch(name) },
            buildFile = { name, content -> build(name, content) },
            shareText = { title, text ->
                val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text); putExtra(Intent.EXTRA_SUBJECT, title) }
                context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            },
        )
    }
}
