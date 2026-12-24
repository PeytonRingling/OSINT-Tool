package vip.ringling.recon.ui.cleanup

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vip.ringling.recon.data.CleanupRepository
import vip.ringling.recon.data.CleanupView
import vip.ringling.recon.data.TemporarySession
import vip.ringling.recon.domain.AccountChoice
import vip.ringling.recon.domain.AccountGroup
import vip.ringling.recon.domain.Broker
import vip.ringling.recon.domain.BrokerMark
import vip.ringling.recon.domain.BrokerState
import vip.ringling.recon.domain.Brokers
import vip.ringling.recon.domain.CloseGuides
import vip.ringling.recon.domain.FoundAccount
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.ProgressLine
import vip.ringling.recon.ui.signal.SegmentedControl
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.SubHeader
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.theme.ReconTheme

/** [view] is null until the saved scans have been read. */
data class CleanupUiState(val view: CleanupView? = null, /** Off in a temporary session, which remembers nothing. */ val canMark: Boolean = true)

data class CleanupActions(
    val onBack: () -> Unit = {},
    val onOpen: (String) -> Unit = {},
    val onMark: (FoundAccount, AccountChoice?) -> Unit = { _, _ -> },
    val onHide: (ScanInput) -> Unit = {},
    val onUnhide: () -> Unit = {},
    val onBroker: (Broker, BrokerState?) -> Unit = { _, _ -> },
)

@HiltViewModel
class CleanupViewModel @Inject constructor(private val repo: CleanupRepository) : ViewModel() {
    val state: StateFlow<CleanupUiState> = repo.view.map { CleanupUiState(it, !TemporarySession.active) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CleanupUiState())
    fun mark(a: FoundAccount, choice: AccountChoice?) { viewModelScope.launch { repo.mark(a.target, a.site, choice) } }
    fun hide(target: ScanInput) { viewModelScope.launch { repo.hide(target) } }
    fun unhide() { viewModelScope.launch { repo.unhideAll() } }
    fun broker(b: Broker, state: BrokerState?) { viewModelScope.launch { repo.markBroker(b.id, state) } }
}

@Composable
fun CleanupRoute(pad: PaddingValues, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val vm: CleanupViewModel = hiltViewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    CleanupScreen(st, CleanupActions(onBack, onOpen, vm::mark, vm::hide, vm::unhide, vm::broker), contentPadding = pad)
}

/** Shrinks a footprint: accounts to close, and people-search companies to opt out of. */
@Composable
fun CleanupScreen(state: CleanupUiState, actions: CleanupActions, modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(), initialTab: Int = 0, now: Long = System.currentTimeMillis()) {
    val sig = ReconTheme.signal
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    val view = state.view
    Box(modifier.fillMaxSize().background(sig.ground)) {
        LazyColumn(
            Modifier.widthIn(max = 800.dp).fillMaxSize().align(Alignment.TopCenter),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { SubHeader("Shrink your footprint", "Clean up", actions.onBack) }
            if (view == null) return@LazyColumn
            val removed = view.brokers.values.count { it.state == BrokerState.REMOVED }
            item { SegmentedControl(listOf("Accounts · ${view.toReview}", "Data brokers · $removed/${Brokers.all.size}"), tab, { tab = it }) }
            if (!state.canMark) item { Hint("This is a temporary session, so choices made here aren't saved.") }
            if (tab == 0) accounts(view, state.canMark, actions) else brokers(view, state.canMark, actions, now)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.accounts(view: CleanupView, canMark: Boolean, actions: CleanupActions) {
    if (view.groups.isEmpty()) item {
        Column(Modifier.padding(vertical = 20.dp, horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("No accounts found yet", color = ReconTheme.signal.text, style = MaterialTheme.typography.titleMedium)
            Text("Scan a username or e-mail address you use, and the accounts it finds will collect here.", color = ReconTheme.signal.muted, style = MaterialTheme.typography.bodyMedium)
        }
    } else item { Hint("Every account you no longer use is one less to be breached. A matching username can belong to someone else, so check the profile first.") }
    items(view.groups, key = { "g-${it.target.type}-${it.target.raw}" }) { GroupCard(it, canMark, actions) }
    if (view.hidden > 0) item { SignalButton(if (view.hidden == 1) "Show 1 hidden target" else "Show ${view.hidden} hidden targets", actions.onUnhide, Modifier.fillMaxWidth(), mono = true) }
}

private fun androidx.compose.foundation.lazy.LazyListScope.brokers(view: CleanupView, canMark: Boolean, actions: CleanupActions, now: Long) {
    item {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Hint("These companies sell pages with names, addresses and relatives. Recon opens their own opt-out page; you fill it in, and nothing is sent from Recon.")
            ProgressLine(view.brokers.values.count { it.state == BrokerState.REMOVED } / Brokers.all.size.toFloat())
        }
    }
    items(Brokers.all, key = { "b-${it.id}" }) { BrokerCard(it, view.brokers[it.id], canMark, actions, now) }
    item { Hint("Some ask for an e-mail address: use one you don't mind giving them. Page addresses were collected in December 2026 and can change.") }
}

@Composable
private fun Hint(text: String) = Text(text, color = ReconTheme.signal.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 2.dp))

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(ReconTheme.signal.hairline))

@Composable
private fun GroupCard(g: AccountGroup, canMark: Boolean, actions: CleanupActions) {
    val sig = ReconTheme.signal
    var all by rememberSaveable { mutableStateOf(false) }
    var decided by rememberSaveable { mutableStateOf(false) }
    HairPanel(Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(g.target.raw, color = sig.text, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (g.toReview.isEmpty()) "All sorted" else "${g.toReview.size} to review", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                }
                if (canMark) TextButton({ actions.onHide(g.target) }, Modifier.heightIn(min = 48.dp)) { Text("Not mine") }
            }
            (if (all || g.toReview.size <= LIMIT + 2) g.toReview else g.toReview.take(LIMIT)).forEach { Line(); AccountRow(it, canMark, actions) }
            if (!all && g.toReview.size > LIMIT + 2) { Line(); SignalButton("Show all ${g.toReview.size}", { all = true }, Modifier.fillMaxWidth().padding(8.dp), mono = true) }
            if (g.decided.isNotEmpty()) {
                Line()
                Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (decided) "Collapse" else "Expand") { decided = !decided }.heightIn(min = 48.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    SignalLabel("Sorted · ${g.decided.size}", Modifier.weight(1f))
                    Icon(if (decided) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = sig.muted)
                }
                if (decided) g.decided.forEach { a ->
                    Line()
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(a.site, Modifier.weight(1f), color = sig.text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        when {
                            a.stillShowing -> StatusTag("Still showing", Tone.INFO)
                            a.gone -> StatusTag("Not seen again", Tone.SAFE)
                            a.mark?.choice == AccountChoice.CLOSED -> StatusTag("Closed", Tone.SAFE)
                            else -> StatusTag("Keeping", Tone.MUTED)
                        }
                        if (canMark) TextButton({ actions.onMark(a, null) }, Modifier.heightIn(min = 48.dp)) { Text("Undo") }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountRow(a: FoundAccount, canMark: Boolean, actions: CleanupActions) {
    val sig = ReconTheme.signal
    var open by rememberSaveable(a.site) { mutableStateOf(false) }
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Collapse" else "Expand") { open = !open }.heightIn(min = 52.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(a.site, Modifier.weight(1f), color = sig.text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (a.guide != null) StatusTag("Steps", Tone.SIGNAL)
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = sig.muted)
        }
        if (open) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            a.guide?.note?.let { Text(it, color = sig.muted, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SignalButton(if (a.guide != null) "How to close it" else "Search how to close it", { actions.onOpen(a.guide?.url ?: CloseGuides.search(a.site)) }, Modifier.weight(1f), filled = true)
                a.profileUrl?.let { u -> SignalButton("Profile", { actions.onOpen(u) }) }
            }
            if (canMark) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SignalButton("Keep it", { actions.onMark(a, AccountChoice.KEEP) }, Modifier.weight(1f))
                SignalButton("I closed it", { actions.onMark(a, AccountChoice.CLOSED) }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun BrokerCard(b: Broker, mark: BrokerMark?, canMark: Boolean, actions: CleanupActions, now: Long) {
    val sig = ReconTheme.signal
    var open by rememberSaveable { mutableStateOf(false) }
    val due = mark?.due(now) == true
    HairPanel(Modifier.fillMaxWidth()) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Collapse" else "Expand") { open = !open }.heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(b.name, color = sig.text, style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (mark == null) b.note else (if (mark.state == BrokerState.REMOVED) "Removed " else "Requested ") + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(mark.atMillis)) +
                            if (!due) "" else if (mark.state == BrokerState.REMOVED) ". Listings can come back, so look again." else ". See whether the listing is gone.",
                        color = sig.muted, style = MaterialTheme.typography.bodySmall,
                    )
                }
                when {
                    due -> StatusTag("Check again", Tone.INFO)
                    mark?.state == BrokerState.REMOVED -> StatusTag("Removed", Tone.SAFE)
                    mark != null -> StatusTag("Requested", Tone.SIGNAL)
                }
                Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = sig.muted)
            }
            if (open) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mark != null) Text(b.note, color = sig.muted, style = MaterialTheme.typography.bodySmall)
                SignalButton("Open opt-out page", { actions.onOpen(b.url) }, Modifier.fillMaxWidth(), filled = true)
                if (canMark) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SignalButton("I asked", { actions.onBroker(b, BrokerState.REQUESTED) }, Modifier.weight(1f))
                    SignalButton("I'm removed", { actions.onBroker(b, BrokerState.REMOVED) }, Modifier.weight(1f))
                }
                if (canMark && mark != null) TextButton({ actions.onBroker(b, null) }, Modifier.heightIn(min = 48.dp)) { Text("Clear status") }
            }
        }
    }
}

private const val LIMIT = 8
