package vip.ringling.recon.ui.lab

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import vip.ringling.recon.data.lab.TraceResult
import vip.ringling.recon.domain.PasswordMaker
import vip.ringling.recon.domain.Flag
import vip.ringling.recon.domain.HeaderAnalyzer
import vip.ringling.recon.domain.LabRouter
import vip.ringling.recon.domain.LabTool
import vip.ringling.recon.domain.LinkAnalysis
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.domain.Verdict
import vip.ringling.recon.ui.signal.BracketPanel
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.LedSwitch
import vip.ringling.recon.ui.signal.SignalIconButton
import vip.ringling.recon.ui.signal.SegmentedControl
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.SignalTextArea
import vip.ringling.recon.ui.signal.SignalTextField
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.SubHeader
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

private val LabTool.icon get() = when (this) {
    LabTool.LINK -> Icons.Outlined.Link; LabTool.MESSAGE -> Icons.AutoMirrored.Outlined.Message; LabTool.HEADERS -> Icons.Outlined.Email; LabTool.DECODE -> Icons.Outlined.Code
    LabTool.QR -> Icons.Outlined.QrCode; LabTool.PHOTO -> Icons.Outlined.PhotoCamera; LabTool.PASSWORD -> Icons.Outlined.Key
}

/** Something another app handed over: a link to look at or a picture to clean. */
data class LabIncoming(val link: String? = null, val photo: String? = null, val onUsed: () -> Unit = {})

/** Where the Lab's rows lead, and how a cleaned photo is saved. */
class LabActions(val onPivot: (String) -> Unit = {}, val onPasswords: () -> Unit = {}, val onGuides: () -> Unit = {}, val onSave: (String, ByteArray) -> Unit = { _, _ -> })

/** The Lab tab: one box that takes whatever was pasted and opens the tool that reads it, plus the tools that need no text. Nothing here creates a scan. */
@Composable
fun LabScreen(vm: LabViewModel, actions: LabActions, modifier: Modifier = Modifier, incoming: LabIncoming = LabIncoming(), contentPadding: PaddingValues = PaddingValues(), initialTool: LabTool? = null, initialText: String = "") {
    var tool by rememberSaveable { mutableStateOf(initialTool) }
    var pasted by rememberSaveable { mutableStateOf(initialText) }
    val context = androidx.compose.ui.platform.LocalContext.current
    // Counts openings, so the same link handed over again starts the tool afresh.
    var opened by rememberSaveable { mutableStateOf(0) }
    fun open(t: LabTool, text: String = "") { pasted = text; tool = t; opened++ }
    fun close() { if (tool == LabTool.PHOTO) vm.dropPhoto(); pasted = ""; tool = null }
    // Shared into Recon: a link is only put in the box, a picture is read on the phone.
    androidx.compose.runtime.LaunchedEffect(incoming.link) { incoming.link?.let { open(LabTool.LINK, it); incoming.onUsed() } }
    androidx.compose.runtime.LaunchedEffect(incoming.photo) { incoming.photo?.let { open(LabTool.PHOTO); vm.cleanPhoto(context, it.toUri()); incoming.onUsed() } }
    androidx.activity.compose.BackHandler(tool != null) { close() }
    androidx.compose.runtime.key(tool, opened) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 800.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp, start = 16.dp, end = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val now = tool
                if (now != null) SubHeader("Lab", now.title, ::close)
                when (now) {
                    null -> LabStart(pasted, { pasted = it }, ::open, actions.onGuides)
                    LabTool.HEADERS -> HeaderTool(pasted, actions.onPivot)
                    LabTool.MESSAGE -> MessageTool(pasted, { open(LabTool.LINK, it) }, actions.onGuides)
                    LabTool.LINK -> LinkTool(vm, actions.onPivot, pasted)
                    LabTool.QR -> QrTool { open(LabTool.LINK, it) }
                    LabTool.DECODE -> DecodeTool(pasted)
                    LabTool.PHOTO -> PhotoTool(vm, actions.onSave)
                    LabTool.PASSWORD -> PasswordTool(vm, actions.onPasswords)
                }
            }
        }
    }
}

@Composable
private fun LabStart(text: String, onText: (String) -> Unit, onOpen: (LabTool, String) -> Unit, onGuides: () -> Unit) {
    val sig = ReconTheme.signal
    val found = remember(text) { LabRouter.detect(text) }
    vip.ringling.recon.ui.signal.PageHeader("Nothing here is saved", "Lab")
    BracketPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Is this safe?", color = sig.text, style = MaterialTheme.typography.titleLarge)
            SignalTextArea(text, onText, "Paste a suspicious link, message or e-mail header, or a code to read")
            SignalButton(
                when (found) { null -> "Check it"; LabTool.LINK -> "Look at this link"; LabTool.MESSAGE -> "Check this message"; LabTool.HEADERS -> "Check these headers"; else -> "Decode this" },
                { found?.let { onOpen(it, text) } }, Modifier.fillMaxWidth(), filled = true, enabled = found != null,
            )
            Text(if (found == LabTool.LINK) "Opens the link tool. Nothing is contacted until you say so." else "Read on this phone. Nothing is sent.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
    vip.ringling.recon.ui.guides.GuideRow("Something already went wrong?", "What to do after a scam, a hack or a leak", onGuides, alert = true)
    SignalLabel("Tools", Modifier.padding(top = 6.dp, start = 2.dp))
    HairPanel(Modifier.fillMaxWidth()) {
        Column {
            listOf(
                LabTool.QR to "See where it leads before you open it", LabTool.PHOTO to "Take out its location and camera data",
                LabTool.PASSWORD to "Check for leaks, or make a new one", LabTool.LINK to "Follow its redirects, check its domain",
                LabTool.HEADERS to "Find out who really sent an e-mail", LabTool.DECODE to "Base64, hex, JWT, timestamps",
            ).forEachIndexed { i, (t, about) ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(sig.hairline))
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = "Open") { onOpen(t, "") }.heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(t.icon, null, tint = sig.signal, modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.title, color = sig.text, style = MaterialTheme.typography.titleSmall)
                        Text(about, color = sig.muted, style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = sig.muted)
                }
            }
        }
    }
}

/** Shows what a picture gives away and hands back a copy without it. */
@Composable
private fun PhotoTool(vm: LabViewModel, onSave: (String, ByteArray) -> Unit) {
    val sig = ReconTheme.signal
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val state by vm.photo.collectAsStateWithLifecycle()
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri -> uri?.let { vm.cleanPhoto(context, it) } }
    PhotoToolContent(state, { pick.launch("image/*") }, { onSave(it.fileName, it.bytes) }, { p ->
        scope.launch {
            val ok = runCatching {
                val uri = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { vip.ringling.recon.data.lab.PhotoClean.shareable(context, p) }
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType(p.format.mime).putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = android.content.ClipData.newRawUri(null, uri)
                context.startActivity(android.content.Intent.createChooser(send, "Share clean copy").putExtra(android.content.Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(context, vip.ringling.recon.MainActivity::class.java))))
            }.isSuccess
            if (!ok) android.widget.Toast.makeText(context, "Couldn't share the photo.", android.widget.Toast.LENGTH_LONG).show()
        }
    })
    Text("What the picture itself shows stays: faces, signs, screens and house numbers.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun PhotoToolContent(state: PhotoState, onPick: () -> Unit, onSave: (vip.ringling.recon.data.lab.CleanPhoto) -> Unit, onShare: (vip.ringling.recon.data.lab.CleanPhoto) -> Unit) {
    val sig = ReconTheme.signal
    val p = (state as? PhotoState.Ready)?.photo
    if (p == null) {
        Text("Photos can carry where and when they were taken, and on what. This makes a copy without that. It all happens on this phone, and the original isn't changed.", color = sig.muted, style = MaterialTheme.typography.bodyMedium)
        if (state is PhotoState.Failed) Text("That file couldn't be read as a picture, so no clean copy was made.", color = sig.alertText, style = MaterialTheme.typography.bodyMedium)
        SignalButton(if (state is PhotoState.Working) "Cleaning…" else "Choose a photo", onPick, Modifier.fillMaxWidth(), filled = true, enabled = state !is PhotoState.Working)
        return
    }
    BracketPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (p.removed.isEmpty()) "Nothing hidden in it" else "Clean copy ready", color = sig.text, style = MaterialTheme.typography.titleLarge)
                StatusTag(p.format.extension, Tone.SAFE)
            }
            p.removed.forEach { FlagRow(Flag(Severity.CLEAN, "Removed: ${it.replaceFirstChar { c -> c.lowercase() }}")) }
            if (p.resaved) Text("This kind of file had to be saved again as a JPEG, so the quality can differ slightly.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SignalButton("Save", { onSave(p) }, Modifier.weight(1f))
                SignalButton("Share", { onShare(p) }, Modifier.weight(1f), filled = true)
            }
        }
    }
    HairPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                SignalLabel("In the original")
                if (p.hasLocation) StatusTag("Location", Tone.ALERT)
            }
            if (p.facts.isEmpty()) Text("No camera, date or owner details.", color = sig.muted, style = MaterialTheme.typography.bodyMedium)
            p.facts.forEach { f ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(f.label, Modifier.weight(0.4f), color = sig.muted, style = MaterialTheme.typography.bodyMedium)
                    Text(f.value, Modifier.weight(0.6f), color = if (f.label == "GPS") sig.alertText else sig.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (!p.hasLocation) Text("Android can hide the location from Recon, so the original may still have one. The clean copy doesn't.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
    SignalButton("Another photo", onPick, Modifier.fillMaxWidth(), mono = true)
}

@Composable
private fun FlagRow(f: Flag) {
    val sig = ReconTheme.signal
    val (mark, col) = when (f.severity) { Severity.CLEAN -> "✓" to sig.safeText; Severity.INFO -> "~" to sig.infoText; Severity.EXPOSED -> "✗" to sig.alertText }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(mark, color = col, style = MaterialTheme.typography.titleSmall)
        Text(f.text, color = sig.text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun AuthTag(n: String, v: String?) = StatusTag("$n ${v ?: "?"}", when (v) { "pass" -> Tone.SAFE; null -> Tone.MUTED; "fail", "permerror" -> Tone.ALERT; else -> Tone.INFO })

@Composable
private fun VerdictTag(v: Verdict) = StatusTag(v.label, when (v) { Verdict.CLEAN -> Tone.SAFE; Verdict.CHECK -> Tone.INFO; else -> Tone.ALERT })

@Composable
private fun HeaderTool(initial: String, onPivot: (String) -> Unit) {
    val sig = ReconTheme.signal
    var raw by rememberSaveable { mutableStateOf(initial) }
    var run by rememberSaveable { mutableStateOf(initial.isNotBlank()) }
    val report = remember(raw, run) { if (run) HeaderAnalyzer.analyze(raw) else null }
    Text("In your mail app open the message's \"original\" / \"view source\" / \"headers\", copy the top part and paste it here. Nothing is sent anywhere; it is read on this phone.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
    SignalTextArea(raw, { raw = it; run = false }, "Paste the message headers here")
    SignalButton("Analyze headers", { run = true }, Modifier.fillMaxWidth(), filled = true, enabled = raw.isNotBlank())
    if (run && report == null) Text("That doesn't look like e-mail headers (no From or Received lines found).", color = sig.alertText, style = MaterialTheme.typography.bodyMedium)
    report?.let { r ->
        HairPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { SignalLabel("Verdict"); VerdictTag(r.verdict) }
                listOf("From" to r.from, "Reply-To" to r.replyTo, "Return-Path" to r.returnPath, "Subject" to r.subject, "Date" to r.date).forEach { (k, v) ->
                    if (v != null) Column { SignalLabel(k, small = true); Text(v, color = sig.text, style = ReconType.value.copy(fontSize = 12.sp)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AuthTag("SPF", r.spf); AuthTag("DKIM", r.dkim); AuthTag("DMARC", r.dmarc)
                }
            }
        }
        HairPanel(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { SignalLabel("What stands out"); r.flags.sortedBy { -it.severity.ordinal }.forEach { FlagRow(it) } } }
        if (r.hops.isNotEmpty()) HairPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SignalLabel("Path (first server first)")
                r.hops.forEachIndexed { i, h -> Text("${i + 1}. ${h.from.ifBlank { "?" }} → ${h.by.ifBlank { "?" }}" + (h.ip?.let { " [$it]" } ?: ""), color = sig.muted, style = ReconType.value.copy(fontSize = 11.sp)) }
            }
        }
        if (r.leads.isNotEmpty()) HairPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SignalLabel("Search next")
                r.leads.forEach { SignalButton(it.label, { onPivot(it.query) }, Modifier.fillMaxWidth(), mono = true) }
            }
        }
    }
}

@Composable
private fun LinkTool(vm: LabViewModel, onPivot: (String) -> Unit, initial: String) {
    val sig = ReconTheme.signal
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf(initial.trim()) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<TraceResult?>(null) }
    var domainFlags by remember { mutableStateOf<List<Flag>?>(null) }
    var checking by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val hasVt = remember { vm.hasVtKey() }
    var vtFlags by remember { mutableStateOf<List<Flag>?>(null) }
    var vtTarget by remember { mutableStateOf<String?>(null) }     // the domain VirusTotal's page should open for
    var vtBusy by remember { mutableStateOf(false) }
    // Everything on screen belongs to the link in the box: changing the link stops what is still running for the old one, so a late answer can't be read as the new link's verdict.
    var work by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun setLink(v: String) {
        url = v; work?.cancel(); work = null
        busy = false; checking = false; vtBusy = false
        result = null; domainFlags = null; vtFlags = null; vtTarget = null
    }
    /** Runs [block] as the current job. One that was replaced can take a moment to stop, so only the current job may clear the busy flags. */
    fun run(block: suspend () -> Unit) {
        work?.cancel()
        var self: kotlinx.coroutines.Job? = null
        self = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) { try { block() } finally { if (work === self) { busy = false; checking = false; vtBusy = false } } }
        work = self
        busy = false; checking = false; vtBusy = false
        self.start()
    }
    suspend fun checkDomain(target: String) {
        val h = LinkAnalysis.host(LinkTracerNormalize(target)) ?: return
        checking = true; vtTarget = h; vtFlags = null
        // The lookups report failures as answers, a cancelled one included: stop here rather than show it under the next link.
        val flags = vm.domainCheck(h); currentCoroutineContext().ensureActive()
        domainFlags = flags; checking = false
        // With a VirusTotal key the DOMAIN (only) is looked up automatically.
        if (hasVt) vtFlags = vip.ringling.recon.data.lab.VirusTotal.flags(vm.vtDomain(h), "domain")
    }
    fun followLink() {
        result = null; domainFlags = null; vtFlags = null; vtTarget = null
        run {
            busy = true
            val r = vm.trace(url); currentCoroutineContext().ensureActive()
            result = r; busy = false
            r.chain.lastOrNull()?.let { checkDomain(it) }
        }
    }
    Text("Follows the link's redirects to show where it really ends up. Recon contacts the link (through your Tor/proxy setting if on) but never loads the page.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
    SignalTextField(url, { setLink(it) }, "Paste a link", description = "Link to inspect", keyboard = androidx.compose.ui.text.input.KeyboardType.Uri)
    if (url.isNotBlank()) Text(localPreview(url), color = sig.text, style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SignalButton("Check domain only", { run { checkDomain(url) } }, Modifier.weight(1f), enabled = url.isNotBlank() && !checking && !busy, mono = true)
        SignalButton(if (busy) "Following…" else "Follow link", { followLink() }, Modifier.weight(1f), filled = true, enabled = url.isNotBlank() && !busy)
    }
    Text("\"Check domain only\" never contacts the site: it asks a DNS block list and the domain registry (RDAP) instead.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
    domainFlags?.let { fl -> HairPanel(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { SignalLabel("Domain check · no contact"); fl.sortedBy { -it.severity.ordinal }.forEach { FlagRow(it) } } } }
    vtTarget?.let { host ->
        HairPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SignalLabel("VirusTotal")
                vtFlags?.sortedBy { -it.severity.ordinal }?.forEach { FlagRow(it) }
                if (!hasVt) Text("Add a free VirusTotal key under System → Sources to see what ~70 security engines say about this domain here. Without one you can open the report in your browser.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                SignalButton("Open domain report on VirusTotal", { vip.ringling.recon.ui.LinkOpener.openOrCopy(ctx, vip.ringling.recon.data.lab.VirusTotal.domainPage(host))?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show() } }, Modifier.fillMaxWidth(), mono = true)
                val full = result?.chain?.lastOrNull() ?: LinkTracerNormalize(url)
                if (hasVt) {
                    SignalButton(if (vtBusy) "Looking up…" else "Look up the full link (sends it to VirusTotal)", { run { vtBusy = true; vtFlags = (vtFlags.orEmpty().filter { it.text.startsWith("VirusTotal:") && "domain" in it.text }) + vip.ringling.recon.data.lab.VirusTotal.flags(vm.vtUrl(full), "link").map { it.copy(text = "Link " + it.text) } } }, Modifier.fillMaxWidth(), enabled = !vtBusy && vtFlags != null, mono = true)
                } else SignalButton("Open link report on VirusTotal", { vip.ringling.recon.ui.LinkOpener.openOrCopy(ctx, vip.ringling.recon.data.lab.VirusTotal.urlPage(full))?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show() } }, Modifier.fillMaxWidth(), mono = true)
            }
        }
    }
    result?.let { r ->
        val flags = LinkAnalysis.analyze(r.chain, failed = r.error != null && r.hops.isNotEmpty())
        r.error?.takeIf { r.hops.isEmpty() }?.let { Text(it, color = sig.alertText, style = MaterialTheme.typography.bodyMedium) }
        if (r.hops.isNotEmpty()) {
            HairPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SignalLabel("Redirect chain · ${r.hops.size} step${if (r.hops.size == 1) "" else "s"}")
                    r.hops.forEachIndexed { i, h ->
                        Column { Text("${i + 1}. ${h.code?.toString() ?: "no reply"}", color = sig.muted, style = ReconType.value.copy(fontSize = 11.sp)); Text(h.url, color = if (i == r.hops.lastIndex) sig.signal else sig.text, style = ReconType.value.copy(fontSize = 12.sp)) }
                    }
                    r.error?.let { Text(it, color = sig.muted, style = MaterialTheme.typography.bodySmall) }
                }
            }
            HairPanel(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { SignalLabel("What stands out"); flags.sortedBy { -it.severity.ordinal }.forEach { FlagRow(it) } } }
            vip.ringling.recon.domain.LinkAnalysis.host(r.chain.last())?.let { h -> SignalButton("Scan $h", { onPivot(h) }, Modifier.fillMaxWidth(), mono = true) }
        }
    }
}

@Composable
private fun PasswordTool(vm: LabViewModel, onAll: () -> Unit) {
    val sig = ReconTheme.signal
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    Text("Has this password appeared in a breach? It is hashed on this phone and only the first 5 characters of the hash are sent. Nothing is saved.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
    Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp)).background(sig.panel).border(1.dp, sig.signal.copy(alpha = 0.4f), RoundedCornerShape(10.dp)).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
        if (pw.isEmpty()) Text("Type a password to check", color = sig.muted, style = ReconType.value.copy(fontSize = 14.sp))
        BasicTextField(pw, { pw = it; msg = null }, Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, autoCorrectEnabled = false), textStyle = ReconType.value.copy(fontSize = 15.sp, color = sig.text), cursorBrush = SolidColor(sig.signal))
    }
    SignalButton(if (busy) "Checking…" else "Check password", {
        val asked = pw
        scope.launch {
            busy = true
            val answer = try { runCatching { vm.passwordCount(asked) }.also { r -> (r.exceptionOrNull() as? kotlinx.coroutines.CancellationException)?.let { throw it } } } finally { busy = false }
            // Typed on while the check ran: this answer is about a different password.
            if (pw == asked) msg = answer.fold(
                { n -> if (n == 0L) "Not found in known breaches. That doesn't make it strong: use a long, unique one." to true else "Seen ${"%,d".format(n)} times in breaches. Don't use it anywhere." to false },
                { "Couldn't check: ${it.message ?: it.javaClass.simpleName}" to false },
            )
        }
    }, Modifier.fillMaxWidth(), filled = true, enabled = pw.isNotEmpty() && !busy)
    msg?.let { (text, ok) -> Text(text, color = if (ok) sig.safeText else sig.alertText, style = MaterialTheme.typography.titleSmall) }
    HairPanel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Check all saved passwords", onClick = onAll).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Check all of them", color = sig.text, style = MaterialTheme.typography.titleMedium)
                Text("Leaked, reused and weak passwords in your password manager\u2019s export.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
            }
            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = sig.muted)
        }
    }
    PasswordMakerCard()
}

/** Makes a random password on the phone. It lives in this card only until the tool is left. */
@Composable
private fun PasswordMakerCard() {
    val sig = ReconTheme.signal
    val context = androidx.compose.ui.platform.LocalContext.current
    var length by rememberSaveable { mutableStateOf(PasswordMaker.DEFAULT) }
    var symbols by rememberSaveable { mutableStateOf(true) }
    var made by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    fun make() { made = PasswordMaker.make(length, symbols); copied = false }
    HairPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Make a password", color = sig.text, style = MaterialTheme.typography.titleMedium)
                Text("Random, made on this phone and not saved. Copy it into your password manager.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
            }
            made?.let { p ->
                Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp)).background(sig.ledOff).padding(14.dp), contentAlignment = Alignment.CenterStart) {
                    Text(p, color = sig.text, style = ReconType.value.copy(fontSize = 16.sp, lineHeight = 22.sp))
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("$length characters", color = sig.text, style = MaterialTheme.typography.titleSmall)
                    Text("${PasswordMaker.bits(length, symbols)} bits of randomness", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                }
                SignalIconButton(Icons.Rounded.Remove, "Shorter", { length = (length - 2).coerceAtLeast(PasswordMaker.MIN); if (made != null) make() })
                SignalIconButton(Icons.Rounded.Add, "Longer", { length = (length + 2).coerceAtMost(PasswordMaker.MAX); if (made != null) make() })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Include symbols", Modifier.weight(1f), color = sig.text, style = MaterialTheme.typography.titleSmall)
                LedSwitch(symbols, { symbols = it; if (made != null) make() }, "Include symbols")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SignalButton(if (made == null) "Make password" else "Another", { make() }, Modifier.weight(1f), filled = made == null)
                made?.let { p ->
                    SignalButton(if (copied) "Copied" else "Copy", {
                        context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(vip.ringling.recon.ui.sensitiveClip("Password", p)); copied = true
                    }, Modifier.weight(1f), filled = true)
                }
            }
        }
    }
}

@Composable
private fun MessageTool(initial: String, onInspectLink: (String) -> Unit, onGuides: () -> Unit) {
    val sig = ReconTheme.signal
    var raw by rememberSaveable { mutableStateOf(initial) }
    var run by rememberSaveable { mutableStateOf(initial.isNotBlank()) }
    val r = remember(raw, run) { if (run) vip.ringling.recon.domain.ScamCheck.analyze(raw) else null }
    Text("Paste a suspicious text, e-mail or chat message. It is checked for the usual scam cues on this phone: nothing is sent or saved.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
    SignalTextArea(raw, { raw = it; run = false }, "Paste the message here")
    SignalButton("Check message", { run = true }, Modifier.fillMaxWidth(), filled = true, enabled = raw.isNotBlank())
    r?.let {
        HairPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    SignalLabel("Verdict")
                    StatusTag(when (it.verdict) { Verdict.CLEAN -> "No scam cues"; Verdict.CHECK -> "A few cues"; Verdict.SUSPICIOUS -> "Likely a scam"; Verdict.FORGED -> "Very likely a scam" }, when (it.verdict) { Verdict.CLEAN -> Tone.SAFE; Verdict.CHECK -> Tone.INFO; else -> Tone.ALERT })
                }
                it.flags.sortedBy { f -> -f.severity.ordinal }.forEach { f -> FlagRow(f) }
            }
        }
        if (it.verdict != Verdict.CLEAN) vip.ringling.recon.ui.guides.GuideRow("Already clicked, replied or paid?", "What to do now, step by step", onGuides, alert = true)
        if (it.links.isNotEmpty()) SignalLabel("Links in the message", Modifier.padding(top = 6.dp, start = 2.dp))
        it.links.take(5).forEach { l -> vip.ringling.recon.ui.guides.GuideRow(if (l.length > 90) l.take(90) + "…" else l, "Look at this link", { onInspectLink(l) }) }
    }
}

@Composable
private fun QrTool(onInspectLink: (String) -> Unit) {
    val sig = ReconTheme.signal
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var text by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    val decodeScope = rememberCoroutineScope()
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            text = null
            failed = false
            decodeScope.launch {
                text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val bitmap = vip.ringling.recon.data.StudioImage.load(ctx, uri).bitmap
                        try { vip.ringling.recon.data.lab.QrReader.decode(bitmap) } finally { bitmap.recycle() }
                    }.getOrNull()
                }
                failed = text == null
            }
        }
    }
    var scanning by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val cameraPermission = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> denied = !ok; scanning = ok }
    Text("Point the camera at a QR code, or pick a screenshot or photo of one. It is decoded on this phone (nothing is uploaded or saved) so you can see where it leads before you open it.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SignalButton(if (scanning) "Stop camera" else "Scan with camera", {
            if (scanning) scanning = false
            else if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) { denied = false; scanning = true }
            else cameraPermission.launch(android.Manifest.permission.CAMERA)
        }, Modifier.weight(1f), filled = true)
        SignalButton("Choose image", { scanning = false; pick.launch("image/*") }, Modifier.weight(1f))
    }
    if (denied) Text("Camera permission was declined. You can still pick an image, or allow the camera for Recon in system settings.", color = sig.alertText, style = MaterialTheme.typography.bodySmall)
    if (scanning) Box(Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, sig.signal.copy(alpha = 0.5f), RoundedCornerShape(12.dp))) {
        QrCameraScanner(onResult = { t -> text = t; failed = false; scanning = false }, modifier = Modifier.fillMaxSize())
    }
    if (failed) Text("No QR code found in that image. Try a sharper, closer crop.", color = sig.alertText, style = MaterialTheme.typography.bodyMedium)
    text?.let { t ->
        HairPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SignalLabel("Decoded")
                Text(t, color = sig.text, style = ReconType.value.copy(fontSize = 13.sp))
                Text(localPreview(t), color = sig.muted, style = MaterialTheme.typography.bodySmall)
                if (vip.ringling.recon.data.lab.LinkTracer.normalize(t) != null && (t.startsWith("http", true) || '.' in t)) SignalButton("Inspect this link", { onInspectLink(t) }, Modifier.fillMaxWidth(), filled = true)
            }
        }
    }
}

@Composable
private fun DecodeTool(initial: String) {
    val sig = ReconTheme.signal
    var raw by rememberSaveable { mutableStateOf(initial) }
    val results = remember(raw) { vip.ringling.recon.domain.LabDecoder.run(raw) }
    Text("Paste Base64, hex, a URL-encoded string, a JWT or a Unix timestamp. Everything decodes here, live, on this phone.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
    SignalTextArea(raw, { raw = it }, "Paste text to decode")
    if (raw.isNotBlank() && results.isEmpty()) Text("Nothing recognisable. It may be encrypted or hashed, which can't be reversed.", color = sig.muted, style = MaterialTheme.typography.bodyMedium)
    results.forEach { d -> HairPanel(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { SignalLabel(d.label, small = true); Text(d.value, color = sig.text, style = ReconType.value.copy(fontSize = 12.sp)) } } }
}

private fun LinkTracerNormalize(raw: String) = vip.ringling.recon.data.lab.LinkTracer.normalize(raw) ?: raw

internal fun localPreview(raw: String): String {
    val link = vip.ringling.recon.data.lab.LinkTracer.normalize(raw) ?: return "No supported HTTP link detected"
    val uri = link.toHttpUrlOrNull() ?: return "No supported HTTP link detected"
    return listOfNotNull("Destination · ${uri.host}", if (uri.username.isNotEmpty() || uri.password.isNotEmpty()) "Contains credentials before the host" else null,
        if (!uri.isHttps) "Unencrypted HTTP" else null,
        if (uri.host.contains("xn--", true)) "Encoded international domain" else null,
        if (uri.query != null) "Query may contain private data" else null).joinToString(" · ")
}
