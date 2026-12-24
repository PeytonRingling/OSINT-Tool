package vip.ringling.recon.ui.log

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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavType
import androidx.navigation.navArgument
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import vip.ringling.recon.data.HistoryRepository
import vip.ringling.recon.domain.HistoryStep
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.TargetHistory
import vip.ringling.recon.ui.signal.BracketPanel
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.SignalIconButton
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.Sparkline
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.SubHeader
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.signal.riskTone
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

object HistoryRoute {
    const val PATTERN = "history/{type}?value={value}"
    val arguments = listOf(navArgument("type") { type = NavType.StringType }, navArgument("value") { type = NavType.StringType; defaultValue = "" })
    fun of(input: ScanInput) = "history/${input.type.name}?value=${android.net.Uri.encode(input.raw)}"
}

@HiltViewModel
class TargetHistoryViewModel @Inject constructor(handle: SavedStateHandle, history: HistoryRepository) : ViewModel() {
    private val input = ScanInput(checkNotNull(handle["value"]), InputType.valueOf(checkNotNull(handle["type"])))
    /** Null until the saved scans have been read. */
    val state: StateFlow<TargetHistory?> = history.records.map { TargetHistory.build(input, it) }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun TargetHistoryRoute(pad: PaddingValues, onBack: () -> Unit, onOpen: (recordId: String) -> Unit, onRescan: (ScanInput) -> Unit) {
    val vm: TargetHistoryViewModel = hiltViewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    st?.let { TargetHistoryScreen(it, onBack, onOpen, { onRescan(it.input) }, contentPadding = pad) }
}

/** Every saved scan of one target: the score over time, then what appeared or went missing at each one. */
@Composable
fun TargetHistoryScreen(h: TargetHistory, onBack: () -> Unit, onOpen: (String) -> Unit, onRescan: () -> Unit, modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(), now: Long = System.currentTimeMillis()) {
    val sig = ReconTheme.signal
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 720.dp).fillMaxSize(),
            contentPadding = PaddingValues(top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp, start = 16.dp, end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "header") { SubHeader("${h.input.type.label} · history", h.input.raw, onBack) { SignalIconButton(Icons.Rounded.Refresh, "Scan again", onRescan) } }
            val latest = h.latest
            if (latest == null) item(key = "empty") {
                Text("No saved scans of this target.", color = sig.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp))
            } else item(key = "chart") {
                BracketPanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Figure("${latest.risk}", "Risk now", Modifier.weight(1f))
                            Figure("${h.highest}", "Highest", Modifier.weight(1f))
                            Figure(h.total?.let(::signed) ?: "–", "Since first", Modifier.weight(1f))
                        }
                        if (h.steps.size > 1) Sparkline(h.risks, riskTone(latest.risk), Modifier.fillMaxWidth().height(96.dp))
                        else Text("One scan so far. Scan again later to see what changes.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            items(h.steps, key = { it.recordId }) { s -> StepCard(s, now) { onOpen(s.recordId) } }
        }
    }
}

private fun signed(n: Int) = when { n > 0 -> "+$n"; n < 0 -> "\u2212${-n}"; else -> "0" }

@Composable
private fun Figure(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, color = ReconTheme.signal.text, style = ReconType.numeral.copy(fontSize = 34.sp, lineHeight = 36.sp))
        SignalLabel(label, small = true)
    }
}

@Composable
private fun StepCard(s: HistoryStep, now: Long, onOpen: () -> Unit) {
    val sig = ReconTheme.signal
    HairPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open this scan", onClick = onOpen).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.ts)), color = sig.text, style = MaterialTheme.typography.titleSmall)
                    Text(ago(s.ts, now), color = sig.muted, style = MaterialTheme.typography.bodySmall)
                }
                s.delta?.takeIf { it != 0 }?.let { StatusTag(signed(it), if (it > 0) Tone.ALERT else Tone.SAFE) }
                RiskTag(s.risk)
            }
            Titles("New", s.appeared, sig.text)
            Titles("Not in this scan", s.missing, sig.muted)
            val note = when {
                s.first -> "First saved scan"
                !s.changed -> "No change"
                else -> null
            }
            note?.let { Text(it, color = sig.muted, style = MaterialTheme.typography.bodySmall) }
            if (s.incomplete) Text("A source failed, so this scan may be missing findings.", color = sig.alertText, style = MaterialTheme.typography.bodySmall)
            else if (s.afterIncomplete && s.appeared.isNotEmpty()) Text("A source failed in the scan before, so these may not be new.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Titles(label: String, titles: List<String>, color: androidx.compose.ui.graphics.Color) {
    if (titles.isEmpty()) return
    val sig = ReconTheme.signal
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (label == "New") "+" else "\u2212", color = if (label == "New") sig.alertText else sig.muted, style = ReconType.value)
        Text("$label: " + titles.take(4).joinToString() + if (titles.size > 4) " and ${titles.size - 4} more" else "", color = color, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
    }
}
