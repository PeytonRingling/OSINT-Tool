package vip.ringling.recon.ui.watch

import android.content.Context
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vip.ringling.recon.data.TemporarySession
import vip.ringling.recon.data.watch.WatchAlert
import vip.ringling.recon.data.watch.WatchItem
import vip.ringling.recon.data.watch.WatchLogic
import vip.ringling.recon.data.watch.WatchRepository
import vip.ringling.recon.data.watch.WatchScheduler
import vip.ringling.recon.domain.InputDetector
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.ui.cases.AddWatchDialog
import vip.ringling.recon.ui.cases.ConfirmDialog
import vip.ringling.recon.ui.components.icon
import vip.ringling.recon.ui.log.ago
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.SegmentedControl
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.SignalIconButton
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.SubHeader
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

data class WatchUiState(
    val loaded: Boolean = false, val items: List<WatchItem> = emptyList(), val alerts: List<WatchAlert> = emptyList(),
    val check: WatchScheduler.Now = WatchScheduler.Now.IDLE, /** A temporary session changes nothing that is saved. */ val canChange: Boolean = true,
)

data class WatchActions(val onAdd: () -> Unit = {}, val onRemove: (WatchItem) -> Unit = {}, val onCheck: () -> Unit = {}, val onOpen: (ScanInput) -> Unit = {})

@HiltViewModel
class WatchViewModel @Inject constructor(private val repo: WatchRepository, @ApplicationContext private val context: Context) : ViewModel() {
    /** Alerts that were new when the page opened. They stay marked while it is open and count as read from then on. */
    private val fresh = MutableStateFlow(emptySet<Long>())

    init {
        viewModelScope.launch {
            repo.alerts.collect { list ->
                val unread = list.filter { !it.seen }.map { it.id }
                if (unread.isNotEmpty()) { fresh.update { it + unread }; repo.markSeen() }
            }
        }
    }

    val state: StateFlow<WatchUiState> = combine(repo.items, repo.alerts, fresh, WatchScheduler.now(context)) { items, alerts, new, check ->
        WatchUiState(true, items.map(repo::item).sortedBy { it.email }, alerts.map { a -> a.copy(seen = a.seen && a.id !in new) }, check, !TemporarySession.active)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WatchUiState())

    fun add(raw: String) = viewModelScope.launch {
        if (TemporarySession.active) return@launch
        val type = InputDetector.detect(raw)?.takeIf { it in WatchLogic.types } ?: return@launch
        repo.add(InputDetector.normalize(raw, type), type = type)
        WatchScheduler.sync(context, true)
        WatchScheduler.runNow(context)
    }

    fun remove(item: WatchItem) = viewModelScope.launch {
        if (TemporarySession.active) return@launch
        repo.remove(item.email)
        WatchScheduler.sync(context, repo.all().isNotEmpty())
    }

    fun check() = WatchScheduler.runNow(context)
}

@Composable
fun WatchRoute(pad: PaddingValues, onBack: () -> Unit, onOpen: (ScanInput) -> Unit, askNotifications: () -> Unit) {
    val vm: WatchViewModel = hiltViewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<WatchItem?>(null) }
    if (adding) AddWatchDialog(onDismiss = { adding = false }, onAdd = { vm.add(it); askNotifications(); adding = false })
    removing?.let { w ->
        ConfirmDialog("Stop watching?", "${w.email} won't be checked any more. Its alerts are deleted. Saved scans stay.", "Stop watching", { removing = null }) { vm.remove(w); removing = null }
    }
    // Opens on the alerts when there are new ones.
    if (st.loaded) WatchScreen(st, WatchActions({ adding = true }, { removing = it }, vm::check, onOpen), onBack, contentPadding = pad, initialTab = if (st.alerts.any { !it.seen }) 1 else 0)
}

/** What Recon checks every day, and everything those checks found. */
@Composable
fun WatchScreen(state: WatchUiState, actions: WatchActions, onBack: () -> Unit, modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(), now: Long = System.currentTimeMillis(), initialTab: Int = 0) {
    val sig = ReconTheme.signal
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    val fresh = state.alerts.count { !it.seen }
    Box(modifier.fillMaxSize().background(sig.ground), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 720.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "header") {
                SubHeader("Checked every day", "Watchlist", onBack) { if (state.items.isNotEmpty()) SignalIconButton(Icons.Rounded.Refresh, "Check now", actions.onCheck) }
            }
            if (!state.loaded) return@LazyColumn
            item(key = "tabs") { SegmentedControl(listOf("Watching · ${state.items.size}", if (fresh > 0) "Alerts · $fresh new" else "Alerts · ${state.alerts.size}"), tab, { tab = it }) }
            when (state.check) {
                WatchScheduler.Now.RUNNING -> item(key = "check") { Note("Checking now. This can take a few minutes.") }
                WatchScheduler.Now.WAITING -> item(key = "check") { Note("The check starts when the phone is online.") }
                WatchScheduler.Now.IDLE -> Unit
            }
            if (tab == 0) {
                if (state.items.isEmpty()) item(key = "none") { Empty("Nothing watched yet", "Add your e-mail address to hear about new breaches, a username for new accounts, or a domain for new subdomains and registration changes.") }
                items(state.items, key = { "w-${it.email}" }) { WatchRow(it, now, state.canChange, actions) }
                if (state.canChange) item(key = "add") { SignalButton("Watch a target", actions.onAdd, Modifier.fillMaxWidth(), filled = state.items.isEmpty()) }
                else item(key = "temporary") { Note("End the temporary session to change the watchlist.") }
            } else {
                if (state.alerts.isEmpty()) item(key = "quiet") { Empty("No alerts", if (state.items.isEmpty()) "Alerts from watched targets collect here." else "The daily checks haven't found anything new. The first check of a target only records how things stand.") }
                items(state.alerts, key = { "a-${it.id}" }) { AlertCard(it, now, actions) }
            }
        }
    }
}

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
private fun WatchRow(w: WatchItem, now: Long, canChange: Boolean, actions: WatchActions) {
    val sig = ReconTheme.signal
    HairPanel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clickable(onClickLabel = "Open its scans") { actions.onOpen(ScanInput(w.email, w.type)) }.heightIn(min = 68.dp).padding(start = 14.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(w.type.icon(), null, tint = sig.signal, modifier = Modifier.size(20.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(w.email, color = sig.text, style = ReconType.value.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (w.lastChecked == 0L) "Waiting for its first check" else "${w.known} · checked ${ago(w.lastChecked, now)}",
                        color = sig.muted, style = MaterialTheme.typography.bodySmall,
                    )
                    if (w.lastChecked > 0 && now - w.lastChecked > STALE) Text("No full answer since then. A source may be down or need a key.", color = sig.alertText, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (canChange) Box(Modifier.size(48.dp).clickable(onClickLabel = "Stop watching") { actions.onRemove(w) }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, "Stop watching ${w.email}", tint = sig.muted, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun AlertCard(a: WatchAlert, now: Long, actions: WatchActions) {
    val sig = ReconTheme.signal
    HairPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open its scans") { actions.onOpen(ScanInput(a.raw, a.type)) }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(a.raw, Modifier.weight(1f), color = sig.signal, style = ReconType.value, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!a.seen) StatusTag("New", Tone.ALERT)
                Text(ago(a.ts, now), color = sig.muted, style = MaterialTheme.typography.bodySmall)
            }
            Text(a.what, color = sig.text, style = MaterialTheme.typography.titleSmall)
            // One or two changes are already named in the line above.
            val more = a.items.filter { it.removePrefix("Account on ") !in a.what }
            more.take(SHOWN).forEach { Text(it, color = sig.muted, style = MaterialTheme.typography.bodySmall) }
            if (more.size > SHOWN) Text("and ${more.size - SHOWN} more", color = sig.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private const val SHOWN = 6
private const val STALE = 3L * 24 * 60 * 60 * 1000
