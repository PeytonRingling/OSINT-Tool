package vip.ringling.recon.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vip.ringling.recon.ui.signal.SignalAlert
import vip.ringling.recon.data.net.ProxyMode
import vip.ringling.recon.data.settings.AppSettings
import vip.ringling.recon.data.settings.ThemeMode
import vip.ringling.recon.data.update.UpdateState
import vip.ringling.recon.domain.ApiKeyId
import vip.ringling.recon.ui.signal.BracketPanel
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.Led
import vip.ringling.recon.ui.signal.LedSwitch
import vip.ringling.recon.ui.signal.PageHeader
import vip.ringling.recon.ui.signal.SegmentedControl
import vip.ringling.recon.data.net.KeyCheck
import vip.ringling.recon.data.net.KeyStatus
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val keys: Map<ApiKeyId, String> = emptyMap(),
    val historyCount: Int = 0,
    val versionName: String = "0.1.0",
    val installedBuild: Int = 1,
    val update: UpdateState = UpdateState.Idle,
    val dbStatus: vip.ringling.recon.data.db.DbStatus? = null,
    /** Usage line per metered key ("3 today · 140 of 1,000 this month"), counted on this device. */
    val quota: Map<ApiKeyId, String> = emptyMap(),
    val storage: vip.ringling.recon.data.db.StorageStats = vip.ringling.recon.data.db.StorageStats(),
) {
    val keysSet: Int get() = ApiKeyId.entries.count { !keys[it].isNullOrBlank() }
}

data class SettingsActions(
    val onTheme: (ThemeMode) -> Unit = {},
    val onDynamic: (Boolean) -> Unit = {},
    val onHaptics: (Boolean) -> Unit = {},
    val onKeyChange: (ApiKeyId, String) -> Unit = { _, _ -> },
    val onClearHistory: () -> Unit = {},
    val onCheckUpdate: () -> Unit = {},
    val onInstallUpdate: () -> Unit = {},
    val onDismissUpdateError: () -> Unit = {},
    val onProxyMode: (ProxyMode) -> Unit = {},
    val onProxyHost: (String) -> Unit = {},
    val onProxyPort: (Int) -> Unit = {},
    val onAppLock: (Boolean) -> Unit = {},
    val onExportBackup: () -> Unit = {},
    val onImportBackup: () -> Unit = {},
    val onRetention: (Int) -> Unit = {},
    val onAutoRescan: (Boolean) -> Unit = {},
    val onWipe: () -> Unit = {},
    val onOpsec: (Boolean) -> Unit = {},
    val onSecureScreen: (Boolean) -> Unit = {},
    val onLockDelay: (Int) -> Unit = {},
    val onReminders: (Boolean) -> Unit = {},
    val onWidget: (Boolean) -> Unit = {},
    val onTemporary: (Boolean) -> Unit = {},
    val onRedaction: (Boolean) -> Unit = {},
    val onSites: () -> Unit = {},
    val onOpenLink: (String) -> Unit = {},
    val onTestKey: suspend (ApiKeyId) -> KeyStatus = { KeyStatus.Unknown("not available") },
    val onTestRoute: suspend () -> vip.ringling.recon.data.net.RouteResult = { vip.ringling.recon.data.net.RouteResult.Failed("not available") },
)

/** The parts of the System page, in tab order. */
enum class SysPart(val label: String) { PRIVACY("Privacy"), SOURCES("Sources"), DATA("Data"), APP("App") }

/** "System": one short page per part. The header and the tabs stay put while a part scrolls. */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    actions: SettingsActions,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    initiallyExpandedKey: ApiKeyId? = null,
    /** A part another screen asked for (a reminder, the update notice); [onOpened] is called once it is showing. */
    openPart: SysPart? = null,
    onOpened: () -> Unit = {},
    initialPart: SysPart = if (initiallyExpandedKey != null) SysPart.SOURCES else SysPart.PRIVACY,
) {
    val sig = ReconTheme.signal
    var index by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(initialPart.ordinal) }
    val part = SysPart.entries[index]
    androidx.compose.runtime.LaunchedEffect(openPart) { if (openPart != null) { index = openPart.ordinal; onOpened() } }
    BoxWithConstraints(modifier.fillMaxSize().background(Brush.radialGradient(listOf(sig.signal.copy(alpha = 0.06f), Color.Transparent), radius = 700f))) {
        val wide = maxWidth >= 700.dp
        Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding() + 8.dp, start = 16.dp, end = 16.dp)) {
            PageHeader("Configuration", "System") {
                Text("v${state.versionName}\nBUILD ${state.installedBuild}", color = sig.muted, textAlign = TextAlign.End, style = ReconType.labelSmall.copy(fontSize = 10.5.sp, letterSpacing = 0.08.sp))
            }
            SegmentedControl(SysPart.entries.map { it.label }, index, { index = it }, Modifier.padding(top = 12.dp, bottom = 4.dp))
            androidx.compose.runtime.key(part) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = contentPadding.calculateBottomPadding() + 24.dp)) {
                    (state.update as? UpdateState.Available)?.takeIf { part != SysPart.APP }?.let { u ->
                        HairPanel(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Build ${u.info.build} is available", Modifier.weight(1f), color = sig.signal, style = MaterialTheme.typography.titleSmall)
                                SignalButton("View", { index = SysPart.APP.ordinal }, mono = true)
                            }
                        }
                    }
                    if (part == SysPart.PRIVACY) StatusPanel(state, Modifier.padding(top = 8.dp))
                    val first: @Composable () -> Unit
                    val second: @Composable () -> Unit
                    when (part) {
                        SysPart.PRIVACY -> { first = { PrivacyCheckSection(state, actions); RoutingSection(state, actions) }; second = { ProtectionSection(state, actions); LockSection(state, actions) } }
                        SysPart.SOURCES -> { first = { KeysSection(state, actions, initiallyExpandedKey) }; second = { SourcesSection(actions) } }
                        SysPart.DATA -> { first = { StorageSection(state); BackupSection(state, actions) }; second = { ScansSection(state, actions); ResetSection(actions) } }
                        SysPart.APP -> { first = { UpdatesSection(state, actions); DisplaySection(state, actions) }; second = { AboutSection(state) } }
                    }
                    if (wide) Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) { Column(Modifier.weight(1f)) { first() }; Column(Modifier.weight(1f)) { second() } }
                    else { first(); second() }
                }
            }
        }
    }
}

@Composable
private fun StatusPanel(state: SettingsUiState, modifier: Modifier = Modifier) {
    val sig = ReconTheme.signal
    BracketPanel(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            Cell("Routing", when (state.settings.proxyMode) { ProxyMode.OFF -> "Direct"; ProxyMode.TOR -> "Tor"; ProxyMode.CUSTOM -> "Proxy" }, Modifier.weight(1f))
            Cell("App lock", if (state.settings.appLock) "On" else "Off", Modifier.weight(1f))
            Cell("Keys", "${state.keysSet}", Modifier.weight(1f), suffix = "/${ApiKeyId.entries.size}", valueColor = sig.signal)
        }
    }
}

@Composable
private fun Cell(label: String, value: String, modifier: Modifier, suffix: String = "", valueColor: Color = ReconTheme.signal.text) {
    Column(modifier.padding(horizontal = 14.dp, vertical = 12.dp).semantics { contentDescription = "$label: $value$suffix" }) {
        SignalLabel(label, small = true)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, color = valueColor, style = ReconType.pageTitle.copy(fontSize = 26.sp, lineHeight = 30.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Normal))
            if (suffix.isNotEmpty()) Text(suffix, color = ReconTheme.signal.muted, style = ReconType.value.copy(fontSize = 12.sp), modifier = Modifier.padding(bottom = 4.dp))
        }
    }
}

@Composable
private fun SysSection(title: String, content: @Composable () -> Unit) {
    SignalLabel(title, Modifier.padding(start = 2.dp, top = 16.dp, bottom = 8.dp))
    HairPanel(Modifier.fillMaxWidth()) { Column { content() } }
}

@Composable
private fun Divider() = Row(Modifier.fillMaxWidth().height(1.dp).background(ReconTheme.signal.hairline)) {}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val sig = ReconTheme.signal
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, color = sig.text, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, color = sig.muted, style = MaterialTheme.typography.bodySmall)
        }
        LedSwitch(checked, onChange, title)
    }
}

@Composable
private fun PrivacyCheckSection(state: SettingsUiState, a: SettingsActions) = SysSection("Privacy check") { PrivacyCheckPanel(state, a) }

@Composable
private fun RoutingSection(state: SettingsUiState, a: SettingsActions) {
    val sig = ReconTheme.signal
    val modes = ProxyMode.entries
    SysSection("Network") {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Route lookups through a proxy", color = sig.text, style = MaterialTheme.typography.titleSmall)
            SegmentedControl(modes.map { it.label.substringBefore(" (").let { l -> if (l == "Custom SOCKS5") "Custom" else l } }, state.settings.proxyMode.ordinal, { a.onProxyMode(modes[it]) })
            when (state.settings.proxyMode) {
                ProxyMode.OFF -> Text("Requests go straight from this phone.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                ProxyMode.TOR -> Text("Uses Orbot's SOCKS proxy at 127.0.0.1:9050 (start Orbot and connect first). If it isn't running, lookups fail rather than leaking. Photos and map tiles use it too.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                ProxyMode.CUSTOM -> {
                    ProxyField("Host", state.settings.proxyHost, KeyboardType.Uri) { a.onProxyHost(it) }
                    ProxyField("Port", state.settings.proxyPort.toString(), KeyboardType.Number) { it.toIntOrNull()?.let(a.onProxyPort) }
                    Text("SOCKS5 only. Invalid settings fail closed.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            RouteTestRow(state.settings.proxyMode, a.onTestRoute)
        }
    }
}

@Composable
private fun ProtectionSection(state: SettingsUiState, a: SettingsActions) {
    SysSection("While you search") {
        SwitchRow("OPSEC mode", "Never contact a target's own server from your address. Photos load when tapped, links open only in Tor Browser (or are copied), and the link inspector needs Tor or a proxy.", state.settings.opsec, a.onOpsec)
        Divider()
        val temporary by vip.ringling.recon.data.TemporarySession.database.collectAsStateWithLifecycle()
        var ending by remember { mutableStateOf(false) }
        SwitchRow("Temporary session", "New scans aren't saved, and cases stay in memory until you end the session or Recon closes. Saved history, settings and scheduled work aren't affected.", temporary != null) {
            if (it) a.onTemporary(true) else ending = true
        }
        if (ending) SignalAlert(
            onDismissRequest = { ending = false },
            title = { Text("End temporary session?") },
            text = { Text("Discard temporary cases and the current scan, then return to saved cases.") },
            confirmButton = { TextButton(onClick = { ending = false; a.onTemporary(false) }) { Text("Discard and end") } },
            dismissButton = { TextButton(onClick = { ending = false }) { Text("Cancel") } },
        )
        Divider()
        SwitchRow("Redact reports", "Reports show counts and severity only, without names, results, notes or links. Evidence bundles need full reports, and backups stay complete.", state.settings.redactReports, a.onRedaction)
    }
}

@Composable
private fun LockSection(state: SettingsUiState, a: SettingsActions) {
    SysSection("On this phone") {
        SwitchRow("App lock", "Fingerprint, face or PIN. Hides Recon from recents.", state.settings.appLock, a.onAppLock)
        if (state.settings.appLock) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Lock again after leaving", color = ReconTheme.signal.muted, style = MaterialTheme.typography.bodySmall)
                val delays = listOf(0, 30, 60, 300)
                SegmentedControl(listOf("Now", "30 s", "1 min", "5 min"), delays.indexOf(state.settings.lockSeconds).coerceAtLeast(0), { a.onLockDelay(delays[it]) })
            }
            Divider()
            SwitchRow("Show widget score while locked", "Let the home screen show the saved risk score.", state.settings.allowLockedWidget, a.onWidget)
        }
        Divider()
        SwitchRow(
            "Block screenshots",
            if (state.settings.appLock) "Always on while App lock is on." else "Hides Recon from screenshots, screen recordings and the recents preview.",
            state.settings.secureWindow, a.onSecureScreen,
        )
    }
}

/** Flags what weakens privacy right now (unencrypted history, OPSEC off, screenshots allowed), with a one-tap fix where there is one. */
@Composable
private fun PrivacyCheckPanel(state: SettingsUiState, a: SettingsActions) {
    val sig = ReconTheme.signal
    val items = vip.ringling.recon.data.PrivacyCheck.evaluate(state.dbStatus, state.settings)
    val open = items.count { !it.ok }
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (open == 0) "Nothing weakens your privacy" else "Worth fixing", Modifier.weight(1f), color = sig.text, style = MaterialTheme.typography.titleSmall)
            StatusTag(if (open == 0) "All clear" else "$open to review", if (open == 0) Tone.SAFE else Tone.ALERT)
        }
        items.forEach { item ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Led(true, tone = if (item.ok) Tone.SAFE else Tone.ALERT)
                Column(Modifier.weight(1f)) {
                    Text(item.title, color = if (item.ok) sig.text else sig.alertText, style = MaterialTheme.typography.bodyMedium)
                    Text(item.detail, color = sig.muted, style = MaterialTheme.typography.bodySmall)
                }
                if (!item.ok) when (item.kind) {
                    vip.ringling.recon.data.PrivacyCheck.Kind.OPSEC -> SignalButton("Turn on", { a.onOpsec(true) }, mono = true)
                    vip.ringling.recon.data.PrivacyCheck.Kind.SCREEN -> SignalButton("Turn on", { a.onSecureScreen(true) }, mono = true)
                    vip.ringling.recon.data.PrivacyCheck.Kind.STORAGE -> Unit // nothing to toggle: the reason and what to do are in the text
                }
            }
        }
    }
}

@Composable
private fun ProxyField(label: String, value: String, type: KeyboardType, onChange: (String) -> Unit) {
    val sig = ReconTheme.signal
    // What is typed lives here; the saved value arrives late and would otherwise overwrite newer keystrokes (or refill a cleared port).
    var text by remember { mutableStateOf(value) }
    var focused by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(value, focused) { if (!focused) text = value }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).background(sig.panel, androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SignalLabel(label, Modifier.width(44.dp), small = true)
        androidx.compose.foundation.text.BasicTextField(
            value = text, onValueChange = { text = it; onChange(it) }, singleLine = true, textStyle = ReconType.value.copy(fontSize = 14.sp, color = sig.text),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(sig.signal),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
            modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused }.semantics { contentDescription = "Proxy $label" },
        )
    }
}

@Composable
private fun DisplaySection(state: SettingsUiState, a: SettingsActions) {
    SysSection("Display") {
        Column(Modifier.padding(14.dp)) {
            SegmentedControl(ThemeMode.entries.map { it.label }, state.settings.themeMode.ordinal, { a.onTheme(ThemeMode.entries[it]) })
        }
        Divider()
        SwitchRow("Dynamic color", "Material You. Dark stays true black.", state.settings.dynamicColor, a.onDynamic)
        Divider()
        SwitchRow("Haptics", "Vibrate when a scan completes.", state.settings.haptics, a.onHaptics)
    }
}

@Composable
private fun SourcesSection(a: SettingsActions) {
    val sig = ReconTheme.signal
    SysSection("Sources") {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Username sites", color = sig.text, style = MaterialTheme.typography.titleSmall)
                Text("Choose which sites a username sweep checks, and see which are working, drifted or blocked.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
            }
            SignalButton("Manage", a.onSites, mono = true)
        }
        Divider()
        HealthPanel()
    }
}

@Composable
private fun KeysSection(state: SettingsUiState, a: SettingsActions, initiallyExpanded: ApiKeyId?) {
    val sig = ReconTheme.signal
    var open by remember { mutableStateOf(initiallyExpanded) }
    SysSection("API keys") {
        ApiKeyId.entries.forEachIndexed { i, id ->
            if (i > 0) Divider()
            val set = !state.keys[id].isNullOrBlank()
            Column {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClickLabel = if (open == id) "Collapse" else "Edit ${id.label}") { open = if (open == id) null else id }
                        .semantics { contentDescription = "${id.label}, ${if (set) "saved" else "not set"}" }.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Led(set, tone = Tone.SAFE)
                    Column(Modifier.weight(1f)) {
                        Text(id.label, color = sig.text, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        Text(keySummary(id), color = sig.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        state.quota[id]?.takeIf { set }?.let { Text(it, color = if ("near the free limit" in it || "rate-limited" in it) sig.alertText else sig.muted, style = MaterialTheme.typography.bodySmall) }
                    }
                    StatusTag(if (set) "Saved" else "Not set", if (set) Tone.SAFE else Tone.MUTED)
                }
                if (open == id) KeyEditor(id, state.keys[id].orEmpty(), a)
            }
        }
        Divider()
        Text(
            "Usage counts are kept on this device only (counts and status codes, never queries) and are a guide: the service's own dashboard is authoritative. Keys are entered here at runtime. They are encrypted with a hardware-backed Android Keystore key, never logged, and never leave this device except in requests to the service they belong to.",
            color = sig.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(14.dp),
        )
    }
}

private fun keySummary(id: ApiKeyId) = id.hint.substringBefore(". ").substringBefore(": ").removeSuffix(".")

@Composable
private fun KeyEditor(id: ApiKeyId, value: String, a: SettingsActions) {
    val sig = ReconTheme.signal
    var reveal by remember { mutableStateOf(false) }
    // Typed text is kept in memory and stored once typing pauses, or on leaving: encrypting and saving on every keystroke lagged and could drop characters.
    var text by remember { mutableStateOf(value) }
    var saved by remember { mutableStateOf(value) }
    val save by androidx.compose.runtime.rememberUpdatedState<(String) -> Unit> { a.onKeyChange(id, it) }
    fun commit() { if (text != saved) { saved = text; save(text) } }
    androidx.compose.runtime.LaunchedEffect(value) { if (value != saved) { saved = value; text = value } }
    androidx.compose.runtime.LaunchedEffect(text) { kotlinx.coroutines.delay(500); commit() }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { commit() } }
    Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The row above already shows the first sentence.
        if (id.hint.removeSuffix(".") != keySummary(id)) Text(id.hint, color = sig.muted, style = MaterialTheme.typography.bodySmall)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).background(sig.panel, androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.foundation.layout.Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
                if (text.isEmpty()) Text("Paste key", color = sig.muted, style = ReconType.value.copy(fontSize = 14.sp))
                androidx.compose.foundation.text.BasicTextField(
                    value = text, onValueChange = { text = it }, singleLine = true, textStyle = ReconType.value.copy(fontSize = 14.sp, color = sig.text),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(sig.signal),
                    visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation('•'),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "${id.label} API key" },
                )
            }
            IconButton(onClick = { reveal = !reveal }, Modifier.size(48.dp)) { Icon(if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (reveal) "Hide key" else "Reveal key", tint = sig.muted) }
        }
        KeyTestRow(id, text, ::commit, a)
    }
}

/** "Test key" asks the service whether the saved key is good; without a key, the way to get one. */
@Composable
private fun KeyTestRow(id: ApiKeyId, text: String, commit: () -> Unit, a: SettingsActions) {
    val sig = ReconTheme.signal
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    // An answer is about the key it was given for, so editing the key drops it.
    var status by remember(text) { mutableStateOf<KeyStatus?>(null) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (KeyCheck.canTest(id) && text.isNotBlank()) SignalButton(if (busy) "Testing…" else "Test key", {
            commit(); busy = true
            scope.launch { try { status = a.onTestKey(id) } finally { busy = false } }
        }, Modifier.weight(1f), filled = true, enabled = !busy)
        SignalButton(if (text.isBlank()) "Get a key" else "Open service", { a.onOpenLink(id.page) }, Modifier.weight(1f))
    }
    status?.let { Text(KeyCheck.describe(it), color = when (it) { is KeyStatus.Works -> sig.safeText; is KeyStatus.Rejected -> sig.alertText; is KeyStatus.Unknown -> sig.muted }, style = MaterialTheme.typography.bodySmall) }
    if (!KeyCheck.canTest(id) && text.isNotBlank()) Text("Testing this key would use up a lookup, so Recon doesn't. A scan shows whether it works.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun UpdatesSection(state: SettingsUiState, a: SettingsActions) {
    val sig = ReconTheme.signal
    val u = state.update
    val busy = u is UpdateState.Checking || u is UpdateState.Downloading || u is UpdateState.Installing
    SysSection("Updates") {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Installed: v${state.versionName} · build ${state.installedBuild}", color = sig.text, style = MaterialTheme.typography.titleSmall)
            when (u) {
                UpdateState.Idle -> Text("Check whether a newer build has been published.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                UpdateState.Checking -> { Text("Checking GitHub…", color = sig.muted, style = MaterialTheme.typography.bodySmall); LinearProgressIndicator(Modifier.fillMaxWidth(), color = sig.signal, trackColor = sig.ledOff) }
                is UpdateState.UpToDate -> Text("You're on the latest build.", color = sig.safeText, style = MaterialTheme.typography.bodyMedium)
                is UpdateState.Available -> {
                    Text("What’s new", color = sig.text, style = MaterialTheme.typography.titleSmall)
                    Text(u.info.changes ?: "No release notes provided for this build.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                    Text("Build ${u.info.build} is available · ${"%.1f".format(u.info.sizeBytes / 1_048_576.0)} MB" + (u.info.publishedAt?.let { " · ${it.take(10)}" } ?: ""), color = sig.signal, style = MaterialTheme.typography.bodyMedium)
                    SignalButton("Download and install", a.onInstallUpdate, Modifier.fillMaxWidth(), filled = true)
                }
                is UpdateState.Downloading -> {
                    Text("Downloading build ${u.info.build}… ${(u.progress * 100).toInt()}%", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(progress = { u.progress }, Modifier.fillMaxWidth(), color = sig.signal, trackColor = sig.ledOff)
                }
                is UpdateState.NeedsPermission -> {
                    Text("Android needs your OK before Recon can install updates. Allow it in the screen that opened, come back, and tap install again.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                    SignalButton("Install build ${u.info.build}", a.onInstallUpdate, Modifier.fillMaxWidth(), filled = true)
                }
                is UpdateState.Installing -> { Text("Installing build ${u.info.build}… Recon will restart.", color = sig.muted, style = MaterialTheme.typography.bodySmall); LinearProgressIndicator(Modifier.fillMaxWidth(), color = sig.signal, trackColor = sig.ledOff) }
                is UpdateState.Failed -> {
                    Text(u.message, color = sig.alertText, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = a.onDismissUpdateError, Modifier.heightIn(min = 48.dp)) { SignalLabel("Dismiss") }
                }
            }
            SignalButton("Check for updates", a.onCheckUpdate, Modifier.fillMaxWidth(), enabled = !busy)
        }
    }
}

@Composable
private fun ActionRow(title: String, subtitle: String, titleColor: Color = ReconTheme.signal.text, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, color = titleColor, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, color = ReconTheme.signal.muted, style = MaterialTheme.typography.bodySmall)
        }
        trailing()
    }
}

@Composable
private fun StorageSection(state: SettingsUiState) {
    val sig = ReconTheme.signal
    val stats = state.storage
    val context = androidx.compose.ui.platform.LocalContext.current
    fun size(bytes: Long) = android.text.format.Formatter.formatShortFileSize(context, bytes)
    SysSection("Storage") {
        Row(Modifier.fillMaxWidth()) {
            Cell("Database", size(stats.fileBytes), Modifier.weight(1.2f))
            Cell("Scans", "${stats.scans}", Modifier.weight(1f))
            Cell("Cases", "${stats.cases}", Modifier.weight(1f))
        }
        Text("Also ${stats.logs} log entries, ${stats.notes} notes and ${stats.watches} watches.", Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp), color = sig.muted, style = MaterialTheme.typography.bodySmall)
        Divider()
        val d = state.dbStatus
        ActionRow("Encryption", when {
            d == null -> "Checking…"
            d.encrypted -> "Scans, cases and notes are encrypted on this phone. The key stays in the Android Keystore."
            else -> d.reason.ifBlank { "No reason was recorded. Fully close Recon, reopen it, then check this row again." }
        }) {
            if (d == null) StatusTag("Unknown", Tone.MUTED) else StatusTag(if (d.encrypted) "On" else "Not encrypted", if (d.encrypted) Tone.SAFE else Tone.ALERT)
        }
    }
}

@Composable
private fun BackupSection(state: SettingsUiState, a: SettingsActions) {
    val sig = ReconTheme.signal
    fun date(at: Long) = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(at))
    SysSection("Backup") {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text(if (state.settings.lastBackup == 0L) "No complete backup yet" else "Last backup ${date(state.settings.lastBackup)}", color = sig.text, style = MaterialTheme.typography.titleSmall)
                if (state.settings.lastPartialBackup > 0L) Text("Last partial backup ${date(state.settings.lastPartialBackup)}", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                Text("Scans, cases, watchlist and what you marked done, encrypted with a passphrase you choose. Never keys or settings.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val session by vip.ringling.recon.data.TemporarySession.database.collectAsStateWithLifecycle()
                SignalButton("Export", a.onExportBackup, Modifier.weight(1f))
                SignalButton("Import", a.onImportBackup, Modifier.weight(1f), enabled = session == null)
            }
        }
        Divider()
        SwitchRow("Backup reminders", "Reminds you in the app after 30 days, or when there is no complete backup.", state.settings.backupReminders, a.onReminders)
    }
}

@Composable
private fun ScansSection(state: SettingsUiState, a: SettingsActions) {
    val sig = ReconTheme.signal
    var confirm by remember { mutableStateOf(false) }
    if (confirm) SignalAlert(
        onDismissRequest = { confirm = false }, title = { Text("Delete scan history?") },
        text = { Text("Removes ${state.historyCount} saved scans (and the Log built from them) from this device. Cases keep their targets.") },
        confirmButton = { TextButton(onClick = { confirm = false; a.onClearHistory() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
    val context = androidx.compose.ui.platform.LocalContext.current
    SysSection("Scans") {
        ActionRow("Scan history", "${state.historyCount} saved on this device only" + state.storage.historyBytes.let { if (it > 0) ". Clearing frees about ${android.text.format.Formatter.formatShortFileSize(context, it)} inside the database." else "" }) {
            SignalButton("Clear", { confirm = true }, enabled = state.historyCount > 0 || state.storage.logs > 0, mono = true)
        }
        Divider()
        val options = listOf(0 to "Off", 30 to "30 days", 90 to "90 days", 365 to "1 year")
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Auto-delete scans", color = sig.text, style = MaterialTheme.typography.titleSmall)
            SegmentedControl(options.map { it.second }, options.indexOfFirst { it.first == state.settings.retentionDays }.coerceAtLeast(0), { a.onRetention(options[it].first) })
            Text("Also removes their Log entries. Cases, notes and the watchlist are kept.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
        }
        Divider()
        SwitchRow("Re-scan cases daily", "Scans every case target in the background and notifies you only if something got worse or is new.", state.settings.autoRescan, a.onAutoRescan)
    }
}

@Composable
private fun ResetSection(a: SettingsActions) {
    val sig = ReconTheme.signal
    var wipe by remember { mutableStateOf(false) }
    if (wipe) SignalAlert(
        onDismissRequest = { wipe = false }, title = { Text("Wipe everything?") },
        text = { Text("Android will close Recon, delete all private app data including scans, cases, keys and settings, and reset permissions. This cannot be undone. Files exported outside the app will remain.") },
        confirmButton = { TextButton(onClick = { wipe = false; a.onWipe() }) { Text("Wipe everything", color = sig.alertText) } },
        dismissButton = { TextButton(onClick = { wipe = false }) { Text("Cancel") } },
    )
    SysSection("Reset") { ActionRow("Wipe everything", "Resets Recon to a fresh install.", sig.alertText) { SignalButton("Wipe", { wipe = true }, mono = true) } }
}

@Composable
private fun AboutSection(state: SettingsUiState) {
    val sig = ReconTheme.signal
    SysSection("About") {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Recon ${state.versionName}", color = sig.text, style = MaterialTheme.typography.titleSmall)
            Text(
                "Everything runs on this device: no backend, no telemetry. The offender registry module performs live lookups of your query only and never stores or compiles registry data " +
                    "(Idaho Code §74-120: no commercial use, no telephone or mailing lists). Registry photos and map tiles are shown but never saved, registry records can't be exported, " +
                    "and your location is used only on this device to show distances.",
                color = sig.muted, style = MaterialTheme.typography.bodySmall,
            )
            Text("Extra username sites derived from WhatsMyName © Micah Hoffman and contributors, CC BY-SA 4.0 (github.com/WebBreacher/WhatsMyName).", color = sig.muted, style = MaterialTheme.typography.bodySmall)
            Text("QR decoding uses ZXing (github.com/zxing/zxing), Apache License 2.0.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
            Text("Fonts: Instrument Serif, Geist and Geist Mono (SIL Open Font License 1.1).", color = sig.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** "Test connection": shows what an outside server sees (Tor exit / your proxy / your real address), so Tor mode can be verified. */
@Composable
private fun RouteTestRow(mode: ProxyMode, test: suspend () -> vip.ringling.recon.data.net.RouteResult) {
    val sig = ReconTheme.signal
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var verdict by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SignalButton(if (busy) "Testing…" else "Test connection", {
            busy = true; verdict = null
            scope.launch {
                verdict = try { vip.ringling.recon.data.net.RouteTester.describe(mode, test()) } catch (e: Exception) { "The test itself failed: ${e.javaClass.simpleName}${e.message?.let { ": " + it.take(100) } ?: ""}" to false }
                busy = false
            }
        }, enabled = !busy, mono = true)
        verdict?.let { (text, ok) -> Text(text, Modifier.fillMaxWidth(), color = if (ok) sig.safeText else sig.alertText, style = MaterialTheme.typography.bodySmall) }
    }
}
