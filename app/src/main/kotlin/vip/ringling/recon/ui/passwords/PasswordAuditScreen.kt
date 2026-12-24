package vip.ringling.recon.ui.passwords

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vip.ringling.recon.data.lab.PasswordAuditor
import vip.ringling.recon.data.sources.breach.PwnedPasswords
import vip.ringling.recon.domain.AuditLogin
import vip.ringling.recon.domain.AuditReport
import vip.ringling.recon.domain.PasswordAudit
import vip.ringling.recon.domain.PasswordExport
import vip.ringling.recon.domain.PasswordGroup
import vip.ringling.recon.ui.cases.ConfirmDialog
import vip.ringling.recon.ui.signal.BracketPanel
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.ProgressLine
import vip.ringling.recon.ui.signal.SegmentedControl
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.SubHeader
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

sealed interface AuditUiState {
    data class Start(val error: String? = null) : AuditUiState
    data class Running(val done: Int, val total: Int) : AuditUiState
    /** [file] says what happened to the export once the user asked to delete it. */
    data class Done(val report: AuditReport, val file: FileState = FileState.THERE) : AuditUiState
    enum class FileState { THERE, DELETED, STUCK }
}

/** Reads the export, keeps only hashes and verdicts, and forgets it all when the page closes. Nothing is saved. */
@HiltViewModel
class PasswordAuditViewModel @Inject constructor(private val auditor: PasswordAuditor, @ApplicationContext private val context: Context) : ViewModel() {
    private val _state = MutableStateFlow<AuditUiState>(AuditUiState.Start())
    val state: StateFlow<AuditUiState> = _state.asStateFlow()
    private var job: Job? = null
    private var source: Uri? = null

    fun check(uri: Uri) {
        job?.cancel()
        source = uri
        _state.value = AuditUiState.Running(0, 0)
        job = viewModelScope.launch {
            _state.value = try {
                val logins = withContext(Dispatchers.IO) { PasswordAudit.reduce(PasswordExport.parse(read(uri)), PwnedPasswords::sha1) }
                if (logins.isEmpty()) AuditUiState.Start("No saved passwords in that file.")
                else AuditUiState.Done(auditor.run(logins) { done, total -> _state.value = AuditUiState.Running(done, total) })
            } catch (e: CancellationException) { throw e } catch (e: PasswordExport.NotAnExport) { AuditUiState.Start(e.message) } catch (_: Exception) { AuditUiState.Start("That file couldn't be read.") }
        }
    }

    fun stop() { job?.cancel(); _state.value = AuditUiState.Start() }

    fun deleteFile() {
        val uri = source ?: return
        viewModelScope.launch {
            val gone = withContext(Dispatchers.IO) { runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }.getOrDefault(false) }
            (_state.value as? AuditUiState.Done)?.let { _state.value = it.copy(file = if (gone) AuditUiState.FileState.DELETED else AuditUiState.FileState.STUCK) }
        }
    }

    private fun read(uri: Uri): String {
        val bytes = context.contentResolver.openInputStream(uri)!!.use { input ->
            val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buffer); if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > MAX_BYTES) throw PasswordExport.NotAnExport("That file is too large to be a password export.")
            }
            out.toByteArray()
        }
        // An older export may not be UTF-8. Guessing wrong would hash the wrong characters and call a leaked password fine.
        return try { bytes.decodeToString(throwOnInvalidSequence = true) } catch (_: CharacterCodingException) { bytes.toString(charset("windows-1252")) }
    }

    private companion object { const val MAX_BYTES = 8 * 1024 * 1024 }
}

@Composable
fun PasswordAuditRoute(pad: PaddingValues, onBack: () -> Unit, onOpenLink: (String) -> Unit) {
    val vm: PasswordAuditViewModel = hiltViewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf(false) }
    // Providers disagree about the type of a CSV file, so everything can be picked and the content decides.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::check) }
    if (deleting) ConfirmDialog("Delete the export?", "This deletes the file you picked from this phone. Your password manager keeps its passwords.", "Delete file", { deleting = false }) { deleting = false; vm.deleteFile() }
    PasswordAuditScreen(st, onPick = { pick.launch(arrayOf("*/*")) }, onStop = vm::stop, onDelete = { deleting = true }, onOpenLink, onBack, contentPadding = pad)
}

/** Every login in a password manager's export: which passwords leaked, which are shared between sites, which are weak. */
@Composable
fun PasswordAuditScreen(
    state: AuditUiState, onPick: () -> Unit, onStop: () -> Unit, onDelete: () -> Unit, onOpenLink: (String) -> Unit, onBack: () -> Unit,
    modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(),
) {
    val sig = ReconTheme.signal
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Box(modifier.fillMaxSize().background(sig.ground), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 720.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "header") { SubHeader("Nothing here is saved", "Password check-up", onBack) }
            when (state) {
                is AuditUiState.Start -> start(state.error, onPick)
                is AuditUiState.Running -> item(key = "running") {
                    HairPanel(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(if (state.total == 0) "Reading the file" else "Checked ${state.done} of ${state.total} passwords", color = sig.text, style = MaterialTheme.typography.titleMedium)
                            ProgressLine(if (state.total == 0) 0f else state.done / state.total.toFloat())
                            SignalButton("Stop", onStop, Modifier.fillMaxWidth())
                        }
                    }
                }
                is AuditUiState.Done -> {
                    val r = state.report
                    item(key = "summary") { Summary(r) }
                    item(key = "file") { ExportFile(state.file, onDelete) }
                    item(key = "tabs") { SegmentedControl(listOf("Leaked · ${r.leakedLogins}", "Reused · ${r.reusedLogins}", "Weak · ${r.weak.size}"), tab, { tab = it }) }
                    when (tab) {
                        0 -> groups(r.leaked, "No leaked passwords", "None of the checked passwords is in a known breach.", onOpenLink) { g -> "Seen ${"%,d".format(g.seen)} times in breaches" }
                        1 -> groups(r.reused, "No reused passwords", "Every site has its own password.", onOpenLink) { g -> "One password on ${g.logins.size} logins" + if ((g.seen ?: 0) > 0) ", and it leaked" else "" }
                        else -> {
                            if (r.weak.isEmpty()) item(key = "none") { Empty("No weak passwords", "None is very short or made of digits only.") }
                            items(r.weak) { l -> HairPanel(Modifier.fillMaxWidth()) { LoginRow(l, l.weak, onOpenLink, Modifier.padding(horizontal = 14.dp)) } }
                        }
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.start(error: String?, onPick: () -> Unit) {
    item(key = "start") {
        val sig = ReconTheme.signal
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Check every saved password at once: which ones leaked, which ones you use on more than one site, and which are easy to guess.", color = sig.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 4.dp))
            HairPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Step("1", "Export your passwords as a CSV file", "In Chrome: Settings, Google Password Manager, Settings, Export passwords. Bitwarden, 1Password, LastPass, Dashlane, Firefox, Safari, KeePassXC and Proton Pass work too.")
                    Step("2", "Pick the file here", "It is read on this phone. For each password, only the first 5 characters of its hash are sent to Have I Been Pwned.")
                    Step("3", "Delete the file afterwards", "An export holds every password in plain text. Recon offers to delete it for you.")
                }
            }
            error?.let { Text(it, color = sig.alertText, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 4.dp)) }
            SignalButton("Choose the export", onPick, Modifier.fillMaxWidth(), filled = true)
        }
    }
}

@Composable
private fun Step(n: String, title: String, text: String) {
    val sig = ReconTheme.signal
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(n, Modifier.width(18.dp), color = sig.signal, style = ReconType.numeral.copy(fontSize = 28.sp, lineHeight = 28.sp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = sig.text, style = MaterialTheme.typography.titleSmall)
            Text(text, color = sig.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Summary(r: AuditReport) {
    val sig = ReconTheme.signal
    BracketPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${r.fine}", color = if (r.fine == r.total) sig.safeText else sig.text, style = ReconType.numeral.copy(fontSize = 56.sp, lineHeight = 52.sp))
                Column(Modifier.padding(bottom = 4.dp)) {
                    Text("of ${r.total} logins are fine", color = sig.text, style = MaterialTheme.typography.titleMedium)
                    Text("Not leaked, not reused, not weak", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (r.unchecked > 0) Text("${r.unchecked} couldn't be checked for leaks because the lookup failed. Run it again to check them.", color = sig.alertText, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ExportFile(file: AuditUiState.FileState, onDelete: () -> Unit) {
    val sig = ReconTheme.signal
    HairPanel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                when (file) {
                    AuditUiState.FileState.THERE -> "The export still holds every password in plain text."
                    AuditUiState.FileState.DELETED -> "The export is deleted. Empty the trash too if your files app has one."
                    AuditUiState.FileState.STUCK -> "Recon isn't allowed to delete it. Delete it in your files app."
                }, Modifier.weight(1f), color = if (file == AuditUiState.FileState.DELETED) sig.muted else sig.text, style = MaterialTheme.typography.bodySmall,
            )
            if (file == AuditUiState.FileState.THERE) SignalButton("Delete file", onDelete, mono = true)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.groups(list: List<PasswordGroup>, title: String, text: String, onOpenLink: (String) -> Unit, label: (PasswordGroup) -> String) {
    if (list.isEmpty()) item(key = "none") { Empty(title, text) }
    items(list) { g ->
        HairPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp)) {
                SignalLabel(label(g), color = if ((g.seen ?: 0) > 0) ReconTheme.signal.alertText else ReconTheme.signal.muted, maxLines = 2)
                g.logins.forEach { LoginRow(it, null, onOpenLink) }
            }
        }
    }
}

@Composable
private fun LoginRow(l: AuditLogin, note: String?, onOpenLink: (String) -> Unit, modifier: Modifier = Modifier) {
    val sig = ReconTheme.signal
    Row(
        (if (l.url.isEmpty()) Modifier else Modifier.clickable(onClickLabel = "Open ${l.site}") { onOpenLink(l.url) }).then(modifier).fillMaxWidth().heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(l.site, color = sig.text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (l.user.isNotEmpty()) Text(l.user, color = sig.muted, style = ReconType.value.copy(fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        note?.let { StatusTag(it, Tone.MUTED) }
        if (l.url.isNotEmpty()) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = sig.muted, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Empty(title: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = ReconTheme.signal.text, style = MaterialTheme.typography.titleMedium)
        Text(text, color = ReconTheme.signal.muted, style = MaterialTheme.typography.bodyMedium)
    }
}
