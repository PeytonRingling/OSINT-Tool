package vip.ringling.recon.ui.breaches

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vip.ringling.recon.data.BreachFeedRepository
import vip.ringling.recon.data.CleanupRepository
import vip.ringling.recon.data.HistoryRepository
import vip.ringling.recon.data.settings.SettingsRepository
import vip.ringling.recon.domain.BreachFeed
import vip.ringling.recon.domain.BreachFeedBuilder
import vip.ringling.recon.domain.FeedRow
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.PublicBreach
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.LedSwitch
import vip.ringling.recon.ui.signal.SegmentedControl
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.SignalIconButton
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.SignalTextField
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.SubHeader
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.theme.ReconTheme

data class BreachFeedUiState(val loading: Boolean = true, val error: String? = null, val feed: BreachFeed? = null, val alerts: Boolean = false)

@HiltViewModel
class BreachFeedViewModel @Inject constructor(
    private val repo: BreachFeedRepository, history: HistoryRepository, cleanup: CleanupRepository, private val settings: SettingsRepository,
) : ViewModel() {
    private class Load(val loading: Boolean, val error: String? = null, val list: List<PublicBreach>? = null)
    private val load = MutableStateFlow(Load(true))
    private var job: Job? = null

    /** Targets marked "Not mine" in Clean up are not the user's accounts. */
    private val records = combine(history.records, cleanup.view.map { it.hiddenTargets }.distinctUntilChanged()) { l, hidden -> l.filter { it.input !in hidden } }

    private val feed = combine(load, records) { l, records -> BreachFeedUiState(l.loading, l.error, l.list?.let { BreachFeedBuilder.build(it, records) }) }

    val state: StateFlow<BreachFeedUiState> = combine(feed, settings.settings.map { it.feedAlerts }.distinctUntilChanged()) { f, on -> f.copy(alerts = on) }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BreachFeedUiState())

    init { refresh(force = false) }

    fun alerts(on: Boolean) { viewModelScope.launch { settings.setFeedAlerts(on) } }

    fun refresh(force: Boolean = true) {
        job?.cancel()
        val before = load.value.list
        load.value = Load(true, list = before)
        job = viewModelScope.launch {
            load.value = try { Load(false, list = repo.load(force)) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Load(false, e.message ?: "Couldn't reach Have I Been Pwned.", before) }
        }
    }
}

@Composable
fun BreachFeedRoute(pad: PaddingValues, onBack: () -> Unit, onRescan: (List<ScanInput>) -> Unit, onOpenLink: (String) -> Unit, askNotifications: () -> Unit = {}) {
    val vm: BreachFeedViewModel = hiltViewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    BreachFeedScreen(st, onBack, { vm.refresh() }, { l -> onRescan(l.map { ScanInput(it, InputType.EMAIL) }) }, onOpenLink, contentPadding = pad, onAlerts = { on -> vm.alerts(on); if (on) askNotifications() })
}

@Composable
fun BreachFeedScreen(
    state: BreachFeedUiState, onBack: () -> Unit, onRefresh: () -> Unit, onRescan: (List<String>) -> Unit, onOpenLink: (String) -> Unit,
    modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(), onAlerts: (Boolean) -> Unit = {}, startQuery: String = "",
) {
    val sig = ReconTheme.signal
    val feed = state.feed
    // Opens on "Your accounts" when there is something there; a choice the user made sticks.
    var picked by rememberSaveable { mutableIntStateOf(-1) }
    val tab = if (picked >= 0) picked else if (feed?.yours?.isNotEmpty() == true) 1 else 0
    var query by rememberSaveable { mutableStateOf(startQuery) }
    val searching = query.isNotBlank()
    val hits = remember(feed, query) { feed?.search(query).orEmpty() }
    Box(modifier.fillMaxSize().background(sig.ground)) {
        LazyColumn(
            Modifier.widthIn(max = 800.dp).fillMaxSize().align(Alignment.TopCenter),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { SubHeader("Have I Been Pwned", "Breach feed", onBack) { SignalIconButton(Icons.Rounded.Refresh, "Refresh", onRefresh) } }
            if (state.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth(), color = sig.signal, trackColor = sig.ledOff) }
            state.error?.let { item { Notice("Couldn't load the breach list", it, alert = true) } }
            if (feed == null) return@LazyColumn
            item(key = "search") { SignalTextField(query, { query = it }, "Was a service breached? Name or address", description = "Search all breaches") }
            if (searching) {
                item(key = "count") {
                    Text(
                        when (hits.size) { 0 -> "No listed breach matches. The list only has breaches Have I Been Pwned knows about."; 1 -> "1 breach"; else -> "${hits.size} breaches" + if (hits.size > MAX_HITS) ", newest $MAX_HITS shown" else "" },
                        color = sig.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 2.dp),
                    )
                }
                items(hits.take(MAX_HITS), key = { "q-${it.breach.name}" }) { BreachRow(it, onOpenLink) }
                return@LazyColumn
            }
            item(key = "alerts") { AlertRow(state.alerts, onAlerts) }
            if (feed.stale.isNotEmpty()) item {
                HairPanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("${feed.stale.size} e-mail${if (feed.stale.size == 1) " was" else "s were"} last checked before the newest breach was published.", color = sig.text, style = MaterialTheme.typography.bodyMedium)
                        SignalButton(if (feed.stale.size == 1) "Re-scan it" else "Re-scan them", { onRescan(feed.stale) }, Modifier.fillMaxWidth(), mono = true)
                    }
                }
            }
            item { SegmentedControl(listOf("Latest", "Your accounts · ${feed.yours.size}"), tab, { picked = it }) }
            if (tab == 1) item {
                Text(
                    if (feed.yours.isEmpty()) "No breached service matches an account or domain in your saved scans. Scan a username or e-mail to compare more."
                    else "These services were breached, and your scans found an account on them. That doesn't prove the account was in the breach.",
                    color = sig.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 2.dp),
                )
            }
            items(if (tab == 1) feed.yours else feed.latest, key = { "$tab-${it.breach.name}" }) { BreachRow(it, onOpenLink) }
            item { Text("The full public list is downloaded and compared on this phone. Nothing about you is sent.", color = sig.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp)) }
        }
    }
}

private const val MAX_HITS = 50

@Composable
private fun AlertRow(on: Boolean, onChange: (Boolean) -> Unit) {
    val sig = ReconTheme.signal
    HairPanel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Alert me about new breaches", color = sig.text, style = MaterialTheme.typography.titleSmall)
                Text("Checks once a day, for services where your scans found an account.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
            }
            LedSwitch(on, onChange, "New breach alerts")
        }
    }
}

@Composable
private fun Notice(title: String, text: String, alert: Boolean) {
    val sig = ReconTheme.signal
    HairPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = if (alert) sig.alertText else sig.text, style = MaterialTheme.typography.titleSmall)
            Text(text, color = sig.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun BreachRow(row: FeedRow, onOpenLink: (String) -> Unit) {
    val sig = ReconTheme.signal
    val f = row.breach.finding
    var open by rememberSaveable(row.breach.name) { mutableStateOf(false) }
    HairPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.clickable(onClickLabel = if (open) "Show less" else "Show more") { open = !open }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(row.breach.title, Modifier.weight(1f), color = sig.text, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                // How serious the leaked data is, not a statement about the user.
                if (f.severity == Severity.EXPOSED) StatusTag("Sensitive data", Tone.ALERT)
            }
            Text(f.detail.lineSequence().first() + (f.facts.firstOrNull { it.label == "Added to HIBP" }?.let { " · published ${it.value}" }.orEmpty()), color = sig.muted, style = MaterialTheme.typography.bodySmall)
            row.matches.take(if (open) Int.MAX_VALUE else 2).forEach { m -> Text("${m.target} · ${m.what}", color = sig.signal, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (row.inResults.isNotEmpty()) StatusTag("In your results", Tone.SIGNAL)
            val tags = f.tags.sortedBy { it !in f.hotTags }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                (if (open) tags else tags.take(3)).forEach { StatusTag(it, if (it in f.hotTags) Tone.ALERT else Tone.MUTED) }
                if (!open && tags.size > 3) StatusTag("+${tags.size - 3}", Tone.MUTED)
            }
            AnimatedVisibility(open) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                    if (row.inResults.isNotEmpty()) Text("Listed for ${row.inResults.joinToString(", ")}", color = sig.text, style = MaterialTheme.typography.bodyMedium)
                    f.detail.lines().getOrNull(2)?.takeIf { it != "What to do:" && !it.startsWith("•") }?.let { Text(it, color = sig.text, style = MaterialTheme.typography.bodyMedium) }
                    if (row.breach.domain.isNotBlank()) SignalLabel(row.breach.domain)
                    f.url?.let { u -> SignalButton("Open on Have I Been Pwned", { onOpenLink(u) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), mono = true) }
                }
            }
        }
    }
}
