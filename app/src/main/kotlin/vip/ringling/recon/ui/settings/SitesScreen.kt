package vip.ringling.recon.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.stateIn
import vip.ringling.recon.data.sources.identity.SiteChoices
import vip.ringling.recon.data.sources.identity.SiteControls
import vip.ringling.recon.data.sources.identity.SiteHealth
import vip.ringling.recon.data.sources.identity.SiteListProvider
import vip.ringling.recon.data.sources.identity.SiteRow
import vip.ringling.recon.data.sources.identity.SiteStatus
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.LedSwitch
import vip.ringling.recon.ui.signal.SignalIconButton
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.SignalTextField
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

data class SitesUiState(val query: String = "", val rows: List<SiteRow> = emptyList(), val loaded: Boolean = false) {
    val shown: List<SiteRow> get() = SiteControls.search(rows, query)
    val on: Int get() = rows.count { it.on }
    val drifted: Int get() = rows.count { it.status == SiteStatus.DRIFTED }
    val blocked: Int get() = rows.count { it.status == SiteStatus.BLOCKED }
}

// Refresh stored status and expired retry windows while the screen is observed.
internal fun siteRows(sites: SiteListProvider, choices: SiteChoices, health: SiteHealth) =
    combine(choices.off, flow {
        while (true) {
            emit(Unit)
            delay(15_000L)
        }
    }) { off, _ -> SiteControls.rows(sites.load(), off, health) }

@HiltViewModel
class SitesViewModel @Inject constructor(private val sites: SiteListProvider, private val choices: SiteChoices, private val health: SiteHealth) : ViewModel() {
    private val query = MutableStateFlow("")
    private val rows = siteRows(sites, choices, health).flowOn(Dispatchers.Default)
    val state: StateFlow<SitesUiState> = combine(query, rows) { q, r -> SitesUiState(q, r, loaded = true) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SitesUiState())

    fun setQuery(q: String) { query.value = q }
    fun setEnabled(site: String, on: Boolean) = choices.setEnabled(site, on)
}

@Composable
fun SitesRoute(pad: PaddingValues, onBack: () -> Unit) {
    val vm: SitesViewModel = hiltViewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    SitesScreen(st, vm::setQuery, vm::setEnabled, onBack, contentPadding = pad)
}

/** System → Username sites: every site a username sweep can check, its health, and an on/off switch that is saved. */
@Composable
fun SitesScreen(
    state: SitesUiState, onQuery: (String) -> Unit, onToggle: (String, Boolean) -> Unit, onBack: () -> Unit,
    modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(),
) {
    val sig = ReconTheme.signal
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp, start = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SignalIconButton(Icons.Rounded.ArrowBack, "Back to System", onBack)
                Column(Modifier.weight(1f)) {
                    SignalLabel("System · Sources", color = sig.signal, small = true)
                    Text("Username sites", color = sig.text, style = ReconType.pageTitle.copy(fontSize = 28.sp, lineHeight = 30.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Normal))
                }
            }
        }
        item {
            Text(
                if (!state.loaded) "Loading…" else "${state.on} of ${state.rows.size} on · ${state.drifted} drifted · ${state.blocked} blocked",
                color = sig.muted, style = MaterialTheme.typography.bodySmall,
            )
        }
        item {
            Text(
                "Drifted: the site changed and its answers can't be trusted, so it stays off until an update repairs it. Blocked: it kept refusing this phone, so sweeps skip it and retry weekly.",
                color = sig.muted, style = MaterialTheme.typography.bodySmall,
            )
        }
        item { SignalTextField(state.query, onQuery, "Search sites", description = "Search username sites") }
        items(state.shown, key = { it.name }) { row -> SiteRowItem(row, onToggle) }
        if (state.loaded && state.shown.isEmpty()) item { Text("No site matches “${state.query.trim()}”.", color = sig.muted, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun SiteRowItem(row: SiteRow, onToggle: (String, Boolean) -> Unit) {
    val sig = ReconTheme.signal
    HairPanel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(row.name, Modifier.weight(1f, fill = false), color = sig.text, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    StatusTag(row.status.label, when (row.status) { SiteStatus.WORKING -> Tone.SAFE; SiteStatus.DRIFTED -> Tone.ALERT; SiteStatus.BLOCKED -> Tone.MUTED })
                }
                if (row.note.isNotEmpty()) Text(row.note, color = sig.muted, style = MaterialTheme.typography.bodySmall)
            }
            if (row.canTurnOn) LedSwitch(row.on, { onToggle(row.name, it) }, contentDescription = "Check ${row.name} in username sweeps")
        }
    }
}
