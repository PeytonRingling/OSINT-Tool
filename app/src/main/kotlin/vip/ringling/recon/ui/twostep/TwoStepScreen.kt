package vip.ringling.recon.ui.twostep

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vip.ringling.recon.data.HandledRepository
import vip.ringling.recon.data.KnownData
import vip.ringling.recon.data.TemporarySession
import vip.ringling.recon.domain.TwoStepChoice
import vip.ringling.recon.domain.TwoStepGroup
import vip.ringling.recon.domain.TwoStepItem
import vip.ringling.recon.domain.TwoStepPlan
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

/** [plan] is null until the saved scans have been read. */
data class TwoStepUiState(val plan: TwoStepPlan? = null, val canMark: Boolean = true)

@HiltViewModel
class TwoStepViewModel @Inject constructor(known: KnownData, private val marks: HandledRepository) : ViewModel() {
    val state: StateFlow<TwoStepUiState> = combine(known.source, marks.twoStep) { s, c -> TwoStepUiState(s.twoStep(c), !TemporarySession.active) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TwoStepUiState())

    fun mark(id: String, choice: TwoStepChoice?) { viewModelScope.launch { marks.setTwoStep(id, choice) } }
}

@Composable
fun TwoStepRoute(pad: PaddingValues, onBack: () -> Unit, onOpenLink: (String) -> Unit) {
    val vm: TwoStepViewModel = hiltViewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    TwoStepScreen(st, vm::mark, onOpenLink, onBack, contentPadding = pad)
}

/** Which accounts to put a second sign-in step on, the ones scans point at first. */
@Composable
fun TwoStepScreen(
    state: TwoStepUiState, onMark: (String, TwoStepChoice?) -> Unit, onOpenLink: (String) -> Unit, onBack: () -> Unit,
    modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(), initialTab: Int = 0,
) {
    val sig = ReconTheme.signal
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    /** The open row; empty when the user closed it, null until they touch one. */
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val plan = state.plan
    val next = remember(plan) { plan?.next.orEmpty() }
    val rest = remember(plan) { plan?.todo.orEmpty().filter { !it.found }.groupBy { it.service.group } }
    val open = picked ?: next.firstOrNull()?.service?.id
    val row: @Composable (TwoStepItem) -> Unit = { i ->
        ServiceRow(i, open == i.service.id, state.canMark, { picked = if (open == i.service.id) "" else i.service.id }, { c -> picked = null; onMark(i.service.id, c) }, onOpenLink)
    }
    Box(modifier.fillMaxSize().background(sig.ground), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 720.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "header") { SubHeader("Lock your accounts", "Two-step sign-in", onBack) }
            if (plan == null) return@LazyColumn
            item(key = "summary") { Summary(plan) }
            item(key = "tabs") { SegmentedControl(listOf("To do \u00b7 ${plan.todo.size}", "Sorted \u00b7 ${plan.on.size + plan.unused.size}"), tab, { tab = it }) }
            if (tab == 0) {
                if (next.isNotEmpty()) item(key = "next") { Group("Start with these", "Your saved scans point at an account here.", next, row) }
                TwoStepGroup.entries.forEach { g -> rest[g]?.let { l -> item(key = g.name) { Group(g.label, g.why, l, row) } } }
                if (plan.todo.isEmpty()) item(key = "none") { Note("Nothing left on this list.") }
            } else {
                if (plan.on.isNotEmpty()) item(key = "on") { Group("Turned on", null, plan.on, row) }
                if (plan.unused.isNotEmpty()) item(key = "unused") { Group("Not used", null, plan.unused, row) }
                if (plan.on.isEmpty() && plan.unused.isEmpty()) item(key = "none") { Note("Accounts you mark as on, or as not used, move here.") }
            }
            item(key = "note") {
                Note("Recon can\u2019t see whether a service has this turned on, so you mark it yourself. The links open the service\u2019s own help page." +
                    if (state.canMark) "" else " This is a temporary session, so nothing can be marked.")
            }
        }
    }
}

@Composable
private fun Summary(p: TwoStepPlan) {
    val sig = ReconTheme.signal
    BracketPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                when { p.next.size == 1 -> "1 account to lock first"; p.next.isNotEmpty() -> "${p.next.size} accounts to lock first"; p.on.isNotEmpty() -> if (p.on.size == 1) "1 account locked" else "${p.on.size} accounts locked"; else -> "Start with your e-mail" },
                color = sig.text, style = MaterialTheme.typography.titleMedium,
            )
            Text("With a second step, a leaked password alone can\u2019t open an account. A passkey or an authenticator app is stronger than text-message codes. Keep the backup codes somewhere other than this phone.", color = sig.muted, style = MaterialTheme.typography.bodyMedium)
            val counted = p.on.size + p.next.size
            if (p.on.isNotEmpty() && counted > 0) ProgressLine(p.on.size.toFloat() / counted)
        }
    }
}

@Composable
private fun Group(title: String, why: String?, items: List<TwoStepItem>, row: @Composable (TwoStepItem) -> Unit) {
    val sig = ReconTheme.signal
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
        SignalLabel(title, Modifier.padding(horizontal = 2.dp))
        why?.let { Text(it, color = sig.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 2.dp)) }
        HairPanel(Modifier.fillMaxWidth()) {
            Column { items.forEachIndexed { i, it -> if (i > 0) Box(Modifier.fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(sig.hairline)); row(it) } }
        }
    }
}

@Composable
private fun ServiceRow(i: TwoStepItem, open: Boolean, canMark: Boolean, onToggle: () -> Unit, onMark: (TwoStepChoice?) -> Unit, onOpenLink: (String) -> Unit) {
    val sig = ReconTheme.signal
    val type = MaterialTheme.typography
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Collapse" else "Expand", onClick = onToggle).heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(i.service.name, color = sig.text, style = type.titleSmall)
                i.reasons.firstOrNull()?.let { Text(if (i.reasons.size > 1) "$it, and ${i.reasons.size - 1} more" else it, color = sig.muted, style = type.bodySmall) }
            }
            when (i.choice) { TwoStepChoice.ON -> StatusTag("On", Tone.SAFE); TwoStepChoice.UNUSED -> StatusTag("Not used", Tone.MUTED); null -> Unit }
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = sig.muted)
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(i.service.note, color = sig.text, style = type.bodyMedium)
                i.reasons.drop(1).take(4).forEach { Text(it, color = sig.muted, style = type.bodySmall) }
                SignalButton("How to turn it on", { onOpenLink(i.service.url) }, Modifier.fillMaxWidth(), filled = i.choice == null)
                if (canMark) {
                    if (i.choice == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SignalButton("It\u2019s on", { onMark(TwoStepChoice.ON) }, Modifier.weight(1f))
                        SignalButton("I don\u2019t use it", { onMark(TwoStepChoice.UNUSED) }, Modifier.weight(1f))
                    } else SignalButton("Move back to to-do", { onMark(null) }, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, color = ReconTheme.signal.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 4.dp))
