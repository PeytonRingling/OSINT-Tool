package vip.ringling.recon.ui.known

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import vip.ringling.recon.data.KnownData
import vip.ringling.recon.data.sources.breach.BreachAdvice
import vip.ringling.recon.domain.DataSpot
import vip.ringling.recon.domain.ExposureProfile
import vip.ringling.recon.domain.LeakedKind
import vip.ringling.recon.domain.PublicKind
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.ui.signal.BracketPanel
import vip.ringling.recon.ui.results.breachDate
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.SegmentedControl
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.SubHeader
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

/** [profile] is null until the saved scans have been read. */
data class KnownUiState(val profile: ExposureProfile? = null, val only: ScanInput? = null)

@HiltViewModel
class KnownViewModel @Inject constructor(known: KnownData) : ViewModel() {
    private val only = MutableStateFlow<ScanInput?>(null)
    val state: StateFlow<KnownUiState> = combine(known.source, only) { s, o -> KnownUiState(s.profile(o), o) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), KnownUiState())

    fun show(target: ScanInput?) { only.value = target }
}

@Composable
fun KnownRoute(pad: PaddingValues, onBack: () -> Unit, onOpen: (DataSpot) -> Unit) {
    val vm: KnownViewModel = hiltViewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    KnownScreen(st, vm::show, onOpen, onBack, contentPadding = pad)
}

/** Which details are out, and where: the saved scans turned around from "what did this breach hold" to "who has my phone number". */
@Composable
fun KnownScreen(state: KnownUiState, onShow: (ScanInput?) -> Unit, onOpen: (DataSpot) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(), initialTab: Int = 0) {
    val sig = ReconTheme.signal
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    val p = state.profile
    Box(modifier.fillMaxSize().background(sig.ground), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 720.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "header") { SubHeader("From your saved scans", "What\u2019s out there", onBack) }
            if (p == null) return@LazyColumn
            if (p.targets.isEmpty()) {
                item(key = "empty") { Empty("Nothing scanned yet", "Scan your e-mail address or username, and the details that leaked or are public collect here.") }
                return@LazyColumn
            }
            item(key = "target") { TargetPicker(p.targets, state.only, onShow) }
            item(key = "summary") { if (tab == 0) Summary(p) else PublicSummary(p) }
            item(key = "tabs") { SegmentedControl(listOf("Leaked · ${p.leaked.size}", "Public · ${p.public.size}"), tab, { tab = it }) }
            if (tab == 0) {
                if (p.leaked.isEmpty()) item(key = "none") { Empty("No leaked details", "The latest scans found no breach that lists what it held.") }
                else item(key = "leaked") { HairPanel(Modifier.fillMaxWidth()) { Column { p.leaked.forEachIndexed { i, k -> if (i > 0) Hairline(); LeakedRow(k, showTarget = state.only == null && p.targets.size > 1, onOpen) } } } }
                item(key = "note") { Note("Counts places, not copies. A breach lists what it held in general, so a detail may not have leaked for every account in it.") }
            } else {
                if (p.public.isEmpty()) item(key = "none") { Empty("Nothing public found", "No profile the scans found shows a name, place, e-mail address or website.") }
                items(p.public, key = { "p-${it.label}" }) { PublicCard(it, onOpen) }
                if (p.public.isNotEmpty()) item(key = "note") { Note("Anyone can read these on the profiles listed. A matching username can belong to someone else: mark those \u201cNot mine\u201d under Clean up and they leave this list.") }
            }
        }
    }
}

@Composable
private fun Hairline() = Box(Modifier.fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(ReconTheme.signal.hairline))

@Composable
private fun Note(text: String) = Text(text, color = ReconTheme.signal.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 4.dp))

@Composable
private fun Empty(title: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = ReconTheme.signal.text, style = MaterialTheme.typography.titleMedium)
        Text(text, color = ReconTheme.signal.muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun TargetPicker(targets: List<ScanInput>, only: ScanInput?, onShow: (ScanInput?) -> Unit) {
    if (targets.size < 2) return
    val sig = ReconTheme.signal
    var open by remember { mutableStateOf(false) }
    Box {
        HairPanel(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Choose a target") { open = true }.heightIn(min = 52.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(only?.raw ?: "All ${targets.size} targets", Modifier.weight(1f), color = sig.text, style = ReconType.value.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = sig.muted)
            }
        }
        DropdownMenu(open, { open = false }, containerColor = sig.panel) {
            (listOf<ScanInput?>(null) + targets).forEach { t ->
                DropdownMenuItem({ Text(t?.raw ?: "All targets", color = if (t == only) sig.signal else sig.text, style = ReconType.value, maxLines = 1, overflow = TextOverflow.Ellipsis) }, onClick = { open = false; onShow(t) })
            }
        }
    }
}

@Composable
private fun Summary(p: ExposureProfile) {
    val risky = p.leaked.count { it.risky }
    Headline(
        p.leaked.size, risky > 0, if (p.leaked.size == 1) "kind of detail leaked" else "kinds of detail leaked",
        when { p.leaked.isEmpty() -> "Nothing in the latest scans"; risky == 0 -> "None of them opens an account or your wallet"; else -> "$risky can be used against you: " + p.leaked.filter { it.risky }.take(3).joinToString { it.name.lowercase() } },
    )
}

@Composable
private fun PublicSummary(p: ExposureProfile) {
    val profiles = p.public.flatMap { k -> k.values.flatMap { it.spots } }.distinctBy { it.recordId to it.finding.id }.size
    Headline(p.public.size, false, if (p.public.size == 1) "kind of detail is public" else "kinds of detail are public", if (profiles == 0) "Nothing in the latest scans" else "On $profiles ${if (profiles == 1) "profile" else "profiles"} anyone can open")
}

@Composable
private fun Headline(count: Int, alert: Boolean, title: String, detail: String) {
    val sig = ReconTheme.signal
    BracketPanel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("$count", color = if (alert) sig.alertText else sig.text, style = ReconType.numeral.copy(fontSize = 56.sp, lineHeight = 52.sp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = sig.text, style = MaterialTheme.typography.titleMedium)
                Text(detail, color = sig.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun LeakedRow(k: LeakedKind, showTarget: Boolean, onOpen: (DataSpot) -> Unit) {
    val sig = ReconTheme.signal
    var open by rememberSaveable(k.name) { mutableStateOf(false) }
    var all by rememberSaveable(k.name) { mutableStateOf(false) }
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Hide where" else "Show where") { open = !open }.padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(if (k.risky) sig.alert else sig.info))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(k.name, color = if (k.risky) sig.alertText else sig.text, style = MaterialTheme.typography.titleSmall)
                Text(listOfNotNull("${k.places} place${if (k.places == 1) "" else "s"}", k.latestYear?.let { "latest $it" }).joinToString(" · "), color = sig.muted, style = MaterialTheme.typography.bodySmall)
            }
            if (k.risky) StatusTag("Risky", Tone.ALERT)
            Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, tint = sig.muted)
        }
        if (open) Column(Modifier.padding(start = 34.dp, end = 14.dp, bottom = 10.dp)) {
            BreachAdvice.explain(k.name)?.let { Text(it, color = sig.text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 4.dp)) }
            (if (all) k.spots else k.spots.take(SHOWN)).forEach { s ->
                SpotRow(s, listOfNotNull(s.date.takeIf { it.isNotEmpty() }?.let(::breachDate), s.input.raw.takeIf { showTarget }).joinToString(" · "), onOpen)
            }
            if (!all && k.spots.size > SHOWN) SignalButton("Show all ${k.spots.size}", { all = true }, Modifier.fillMaxWidth(), mono = true)
        }
    }
}

@Composable
private fun SpotRow(s: DataSpot, detail: String, onOpen: (DataSpot) -> Unit) {
    val sig = ReconTheme.signal
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = "Open finding") { onOpen(s) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(s.where, color = sig.text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, color = sig.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = sig.muted, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun PublicCard(k: PublicKind, onOpen: (DataSpot) -> Unit) {
    val sig = ReconTheme.signal
    HairPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp)) {
            SignalLabel(k.label)
            k.values.forEach { v ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = "Open finding") { onOpen(v.spots.first()) }.heightIn(min = 52.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(v.value, color = sig.text, style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text("On ${v.spots.map { it.where }.distinct().let { l -> l.take(3).joinToString() + if (l.size > 3) " and ${l.size - 3} more" else "" }}", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = sig.muted, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

private const val SHOWN = 5
