package vip.ringling.recon.ui.radar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.RadarTarget
import vip.ringling.recon.ui.components.icon
import vip.ringling.recon.ui.signal.BracketPanel
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.Led
import vip.ringling.recon.ui.signal.ModuleTile
import vip.ringling.recon.ui.signal.SegmentedControl
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.signal.Wordmark
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

data class RadarActions(
    val onQuery: (String) -> Unit = {},
    val onSubmit: () -> Unit = {},
    val onTarget: (RadarTarget) -> Unit = {},
    val onLoadout: () -> Unit = {},
    val onPhoto: () -> Unit = {},
    val onBreaches: () -> Unit = {},
    val onPlan: () -> Unit = {},
    val onCleanup: () -> Unit = {},
    val onKnown: () -> Unit = {},
    val onWatch: () -> Unit = {},
    val onPhone: () -> Unit = {},
    val onPasswords: () -> Unit = {},
    val onTwoStep: () -> Unit = {},
    val onGuides: () -> Unit = {},
    val onAddress: () -> Unit = {},
    val onPerson: () -> Unit = {},
    val onSeveral: () -> Unit = {},
    val onStorageDetails: () -> Unit = {},
)

private val shortNames = mapOf(
    ModuleId.BREACH to "Breach", ModuleId.IDENTITY to "Identity", ModuleId.PHONE to "Phone intel", ModuleId.DOMAIN to "Domain",
    ModuleId.REGISTRY to "Registry", ModuleId.IMAGE to "Photo", ModuleId.NETWORK to "Network", ModuleId.CRYPTO to "Crypto",
    ModuleId.CODE to "Code", ModuleId.EMAILINTEL to "Email intel", ModuleId.DORKS to "Dorks", ModuleId.PEOPLE to "Public records",
)

fun typeLabel(t: InputType?): String = t?.label ?: "none"

@Composable
fun RadarScreen(
    state: RadarUiState, actions: RadarActions, modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(), wide: Boolean = false,
    storage: vip.ringling.recon.data.PrivacyCheck.StorageWarning? = null,
    /** Null while the saved scans are still being read. */
    standing: Standing? = null,
    status: HomeStatus = HomeStatus(),
) {
    val sig = ReconTheme.signal
    Box(modifier.fillMaxSize().background(Brush.radialGradient(listOf(sig.signal.copy(alpha = 0.08f), androidx.compose.ui.graphics.Color.Transparent), radius = 900f))) {
        if (wide) {
            Row(
                Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding()).padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(Modifier.weight(1.1f)) {
                    storage?.let { StorageBanner(it, actions.onStorageDetails, Modifier.padding(bottom = 8.dp)) }
                    RadarHeader(state, actions, Modifier.padding(bottom = 8.dp))
                    RadarCanvas(state.targets, actions.onTarget, Modifier.fillMaxWidth().weight(1f))
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    TargetDock(state, actions)
                    standing?.let { StandingCard(it, actions.onPlan) }
                    ActionButtons(actions)
                    Tiles(status, actions)
                    SignalLabel("Recent targets", Modifier.padding(top = 6.dp, start = 2.dp))
                    state.targets.take(8).forEach { RecentRow(it, actions.onTarget) }
                }
            }
        } else {
            // The search dock is pinned below the scrolling radar, so the keyboard (which shrinks this column) always leaves it in view.
            val imeOpen = androidx.compose.foundation.layout.WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
            Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding(), bottom = if (imeOpen) 8.dp else contentPadding.calculateBottomPadding() + 16.dp)) {
                storage?.let { StorageBanner(it, actions.onStorageDetails, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f)) {
                // The radar gives up its height so the cards under it fit; on a short screen the page scrolls. The keyboard doesn't resize it.
                val full = maxWidth * (412f / 390f)
                val fitting = (maxHeight - CARDS).coerceIn(minOf(210.dp, full), full)
                var radarHeight by remember { mutableStateOf(fitting) }
                if (!imeOpen) radarHeight = fitting
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RadarHeader(state, actions, Modifier.padding(horizontal = 20.dp))
                    RadarCanvas(state.targets, actions.onTarget, Modifier.fillMaxWidth().height(radarHeight))
                    Column(Modifier.padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        standing?.let { StandingCard(it, actions.onPlan) }
                        ActionButtons(actions)
                        Tiles(status, actions)
                    }
                }
                }
                Column(Modifier.padding(horizontal = 16.dp).padding(top = 6.dp)) { TargetDock(state, actions) }
            }
        }
    }
}

@Composable
private fun RadarHeader(state: RadarUiState, actions: RadarActions, modifier: Modifier = Modifier) {
    val sig = ReconTheme.signal
    Row(modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Wordmark()
        Row(
            Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, sig.line, RoundedCornerShape(10.dp))
                .clickable(onClickLabel = "Open loadout") { actions.onLoadout() }
                .semantics { contentDescription = "Open loadout, ${state.armed} of ${ModuleId.entries.size} modules armed" }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SignalLabel("Loadout", color = sig.text)
            SignalLabel("${state.armed}/${ModuleId.entries.size}", color = sig.signal)
        }
    }
}

@Composable
fun TargetDock(state: RadarUiState, actions: RadarActions, modifier: Modifier = Modifier) {
    val sig = ReconTheme.signal
    BracketPanel(modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SignalLabel("Target")
                SignalLabel(
                    if (state.detected == null) "Auto-detect on" else "Auto › ${typeLabel(state.detected)} · ${state.modules.size} mod",
                    color = sig.signal,
                )
            }
            Row(
                Modifier.padding(top = 8.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(10.dp)).background(androidx.compose.ui.graphics.Color(0xFF0A0F0B).let { if (sig.ground.red > 0.5f) sig.panel else it })
                    .border(1.dp, sig.signal.copy(alpha = 0.4f), RoundedCornerShape(10.dp)).padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (state.query.isEmpty()) Text("Email, @user, phone…", color = sig.muted, style = ReconType.value.copy(fontSize = 14.sp), maxLines = 1)
                    BasicTextField(
                        value = state.query, onValueChange = actions.onQuery, singleLine = true,
                        textStyle = ReconType.value.copy(fontSize = 15.sp, color = sig.text), cursorBrush = SolidColor(sig.signal),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                        keyboardActions = KeyboardActions(onGo = { actions.onSubmit() }),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Email, phone, username, domain or ZIP" },
                    )
                }
                val clipboard = androidx.compose.ui.platform.LocalContext.current.getSystemService(android.content.ClipboardManager::class.java)
                if (state.query.isEmpty()) Box(
                    Modifier.size(48.dp).clickable(onClickLabel = "Paste from clipboard") {
                        vip.ringling.recon.domain.IncomingText.clean(clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString())?.let(actions.onQuery)
                    },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.ContentPaste, "Paste from clipboard", tint = sig.muted, modifier = Modifier.size(20.dp)) }
                if (state.query.isNotEmpty()) Box(Modifier.size(48.dp).clickable(onClickLabel = "Clear") { actions.onQuery("") }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, "Clear", tint = sig.muted, modifier = Modifier.size(20.dp))
                }
                Box(
                    Modifier.size(width = 48.dp, height = 44.dp).clip(RoundedCornerShape(8.dp)).background(sig.signal.copy(alpha = if (state.detected != null) 1f else 0.4f))
                        .clickable(enabled = state.detected != null, onClickLabel = "Run scan") { actions.onSubmit() },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.AutoMirrored.Rounded.ArrowForward, "Run scan", tint = sig.onSignal, modifier = Modifier.size(20.dp)) }
            }
            state.matches.forEach { t ->
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = if (t.isArea) "Search again" else "Open last scan") { actions.onTarget(t) }.heightIn(min = 48.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Outlined.History, null, tint = sig.muted, modifier = Modifier.size(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.input.raw, color = sig.text, style = ReconType.value.copy(fontSize = 13.sp), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(if (t.isArea) "Search again" else "Open last scan", color = sig.muted, style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                    }
                    StatusTag(blipStatus(t), if (t.isArea) Tone.MUTED else vip.ringling.recon.ui.signal.riskTone(t.risk))
                }
            }
            if (state.modules.isNotEmpty()) {
                androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.modules.forEach { StatusTag(shortNames[it] ?: it.label, Tone.SIGNAL) }
                }
            }
        }
    }
}

/** Where the user stands: the highest score, the next fix and how many are left. */
@Composable
private fun StandingCard(standing: Standing, onPlan: () -> Unit) {
    val sig = ReconTheme.signal
    val c = standing.checkup
    if (c == null) {
        HairPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("See where you stand", color = sig.text, style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                Text("Scan your e-mail address below. Fixes from every scan collect here.", color = sig.muted, style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
            }
        }
        return
    }
    val next = c.fixes.firstOrNull()
    HairPanel(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "Open action plan", onClick = onPlan).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            vip.ringling.recon.ui.signal.RiskNumeral(c.worstRisk, size = 52, showSuffix = false)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SignalLabel(if (next == null) "Highest risk" else "Next step · ${c.fixes.size} to do")
                Text(next?.title ?: "No open fixes in your scans", color = if (next?.urgent == true) sig.alertText else sig.text, style = androidx.compose.material3.MaterialTheme.typography.titleSmall, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (c.done.isNotEmpty()) vip.ringling.recon.ui.signal.ProgressLine(c.progress, Modifier.padding(top = 4.dp))
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = sig.muted)
        }
    }
}

/** Every page about the user's own safety, always in the same place. A tile lights up when there is something to do. */
@Composable
private fun Tiles(s: HomeStatus, a: RadarActions) {
    SignalLabel("Stay safe", Modifier.padding(top = 6.dp, start = 2.dp))
    fun review(n: Int) = "$n to review"
    val tiles = listOf(
        TileState(Icons.Outlined.Visibility, "What\u2019s out there", when (s.leakedKinds) { 0 -> "Leaked details"; 1 -> "1 kind leaked"; else -> "${s.leakedKinds} kinds leaked" }, false, a.onKnown),
        TileState(Icons.Outlined.CleaningServices, "Clean up", if (s.cleanupDue > 0) "${s.cleanupDue} to check again" else if (s.toCleanUp > 0) review(s.toCleanUp) else "Old accounts", s.cleanupDue > 0, a.onCleanup),
        TileState(Icons.Outlined.PhoneAndroid, "Phone check-up", when (s.phoneOpen) { null -> "Not checked yet"; 0 -> "All clear"; else -> review(s.phoneOpen) }, s.phoneOpen == null || s.phoneOpen > 0, a.onPhone),
        TileState(Icons.Outlined.Notifications, "Watchlist", when { s.newAlerts == 1 -> "1 new alert"; s.newAlerts > 1 -> "${s.newAlerts} new alerts"; s.watching > 0 -> "${s.watching} watched"; else -> "Daily checks" }, s.newAlerts > 0, a.onWatch),
        TileState(Icons.Outlined.NewReleases, "Breach feed", "Latest leaks", false, a.onBreaches),
        TileState(Icons.Outlined.Key, "Passwords", "Leaked or reused", false, a.onPasswords),
        TileState(Icons.Outlined.Lock, "Two-step sign-in", if (s.toLock > 0) "${s.toLock} to turn on" else "Lock your accounts", s.toLock > 0, a.onTwoStep),
        TileState(Icons.Outlined.HealthAndSafety, "Get help", "What to do now", false, a.onGuides),
    )
    tiles.chunked(2).forEach { pair -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { pair.forEach { Tile(it, Modifier.weight(1f)) } } }
}

private class TileState(val icon: androidx.compose.ui.graphics.vector.ImageVector, val title: String, val detail: String, val lit: Boolean, val onClick: () -> Unit)

@Composable
private fun Tile(t: TileState, modifier: Modifier = Modifier) {
    val sig = ReconTheme.signal
    val type = androidx.compose.material3.MaterialTheme.typography
    HairPanel(modifier) {
        Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = t.onClick).heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(t.icon, null, tint = sig.signal, modifier = Modifier.size(20.dp))
            Column {
                Text(t.title, color = sig.text, style = type.titleSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(t.detail, color = if (t.lit) sig.signal else sig.muted, style = type.bodySmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}

/** Height of everything under the radar on a phone. */
private val CARDS = 480.dp

@Composable
private fun ActionButtons(actions: RadarActions) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QuickAction("Name", "Name search", Icons.Outlined.Badge, actions.onPerson, Modifier.weight(1f))
        QuickAction("Address", "Address search", Icons.Outlined.Home, actions.onAddress, Modifier.weight(1f))
        QuickAction("Photo", "Photo metadata", Icons.Outlined.Image, actions.onPhoto, Modifier.weight(1f))
        QuickAction("List", "Scan several targets", Icons.AutoMirrored.Outlined.PlaylistAdd, actions.onSeveral, Modifier.weight(1f))
    }
}

@Composable
private fun QuickAction(label: String, description: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val sig = ReconTheme.signal
    Column(
        modifier.heightIn(min = 64.dp).clip(RoundedCornerShape(10.dp)).background(sig.panel.copy(alpha = 0.78f)).border(1.dp, sig.line, RoundedCornerShape(10.dp))
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = description }.padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, null, tint = sig.signal, modifier = Modifier.size(20.dp))
        SignalLabel(label, color = sig.text, small = true)
    }
}

@Composable
private fun RecentRow(t: RadarTarget, onTarget: (RadarTarget) -> Unit) {
    val sig = ReconTheme.signal
    HairPanel(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClickLabel = "Open results") { onTarget(t) }.semantics { contentDescription = blipDescription(t) }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(t.input.type.icon(), null, tint = sig.muted, modifier = Modifier.size(18.dp))
            Text(t.input.raw, Modifier.weight(1f), color = sig.text, style = ReconType.value, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            StatusTag(blipStatus(t), if (t.clean) Tone.SAFE else if (t.critical) Tone.ALERT else Tone.INFO)
        }
    }
}

private data class TileSpec(val module: ModuleId, val name: String, val detail: String)

private val tiles = listOf(
    TileSpec(ModuleId.BREACH, "Breach check", "HIBP · LeakCheck"),
    TileSpec(ModuleId.IDENTITY, "Identity", "Sites + email checks"),
    TileSpec(ModuleId.PHONE, "Phone intel", "Carrier · spam reports"),
    TileSpec(ModuleId.DOMAIN, "Domain recon", "DNS · mail auth · RDAP"),
    TileSpec(ModuleId.REGISTRY, "Offender registry", "Idaho · live ZIP lookup"),
    TileSpec(ModuleId.IMAGE, "Photo metadata", "On-device EXIF + hashes"),
    TileSpec(ModuleId.NETWORK, "Network intel", "RDAP · rDNS · Tor list"),
    TileSpec(ModuleId.CRYPTO, "Crypto wallet", "Public block explorers"),
    TileSpec(ModuleId.CODE, "Code footprint", "GitHub public API"),
    TileSpec(ModuleId.EMAILINTEL, "Email intel", "Offline checks + DNS"),
    TileSpec(ModuleId.PEOPLE, "Public records", "Name search · courts"),
    TileSpec(ModuleId.DORKS, "Search dorks", "Ready-made operators"),
)

/** Body of the Loadout bottom sheet: segmented Auto-pick / Manual, 2-column tile grid, armed counter and Done. */
@Composable
fun LoadoutContent(enabled: Set<ModuleId>, autoPick: Boolean, onToggle: (ModuleId, Boolean) -> Unit, onAuto: (Boolean) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val sig = ReconTheme.signal
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
            Column { SignalLabel("Sensors"); Text("Loadout", color = sig.text, style = ReconType.pageTitle.copy(fontSize = 38.sp, lineHeight = 38.sp)) }
            Text("${enabled.size}/${ModuleId.entries.size} armed", color = sig.signal, style = ReconType.value, modifier = Modifier.padding(bottom = 4.dp))
        }
        SegmentedControl(listOf("Auto-pick", "Manual"), if (autoPick) 0 else 1, { onAuto(it == 0) }, Modifier.padding(top = 14.dp, bottom = 12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tiles.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { t -> ModuleTile(t.module.icon(), t.name, t.detail, t.module in enabled, { onToggle(t.module, t.module !in enabled) }, Modifier.weight(1f)) }
                    if (pair.size == 1) Box(Modifier.weight(1f))
                }
            }
        }
        SignalButton("Done", onDone, Modifier.fillMaxWidth().padding(top = 14.dp).height(48.dp), filled = true)
    }
}
