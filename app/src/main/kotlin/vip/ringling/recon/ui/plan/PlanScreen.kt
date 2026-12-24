package vip.ringling.recon.ui.plan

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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vip.ringling.recon.data.ActionPlan
import vip.ringling.recon.data.HandledRepository
import vip.ringling.recon.data.TemporarySession
import vip.ringling.recon.domain.Checkup
import vip.ringling.recon.domain.CheckupFix
import vip.ringling.recon.domain.FixItem
import vip.ringling.recon.ui.signal.BracketPanel
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.ProgressLine
import vip.ringling.recon.ui.signal.RiskNumeral
import vip.ringling.recon.ui.signal.SegmentedControl
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.SubHeader
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

/** [checkup] is null when nothing has been scanned yet. */
data class PlanUiState(val loaded: Boolean = false, val checkup: Checkup? = null, /** Off in a temporary session, which remembers nothing. */ val canMark: Boolean = true)

@HiltViewModel
class PlanViewModel @Inject constructor(plan: ActionPlan, private val handled: HandledRepository) : ViewModel() {
    val state: StateFlow<PlanUiState> = plan.checkup.map { PlanUiState(true, it, !TemporarySession.active) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlanUiState())

    fun mark(fix: CheckupFix, done: Boolean) { viewModelScope.launch { handled.setAll(fix.items.map { it.input to it.finding }, done) } }
}

@Composable
fun PlanRoute(pad: PaddingValues, onBack: () -> Unit, onOpen: (FixItem) -> Unit, onGuides: () -> Unit = {}, onTwoStep: () -> Unit = {}) {
    val vm: PlanViewModel = hiltViewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    PlanScreen(st, onBack, vm::mark, onOpen, contentPadding = pad, onGuides = onGuides, onTwoStep = onTwoStep)
}

/** Every fix across the saved scans, most helpful first, with what is already done. */
@Composable
fun PlanScreen(state: PlanUiState, onBack: () -> Unit, onMark: (CheckupFix, Boolean) -> Unit, onOpen: (FixItem) -> Unit, modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(), onGuides: () -> Unit = {}, onTwoStep: () -> Unit = {}) {
    val sig = ReconTheme.signal
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val c = state.checkup
    Box(modifier.fillMaxSize().background(sig.ground)) {
        LazyColumn(
            Modifier.widthIn(max = 800.dp).fillMaxSize().align(Alignment.TopCenter),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { SubHeader("All targets", "Action plan", onBack) }
            if (!state.loaded) return@LazyColumn
            if (c == null) {
                item { Empty("Nothing scanned yet", "Scan an e-mail address, username or domain and its fixes will collect here.") }
                return@LazyColumn
            }
            item {
                BracketPanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            RiskNumeral(c.worstRisk, size = 64)
                            Column(Modifier.weight(1f)) {
                                Text("Highest of ${count(c.targetCount, "target")}", color = sig.text, style = MaterialTheme.typography.titleSmall)
                                Text("${count(c.exposedTotal, "exposed finding")} still open", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (c.fixes.any { it.closable } || c.done.isNotEmpty()) {
                            ProgressLine(c.progress)
                            Text("${c.done.size} of ${count(c.done.size + c.fixes.count { it.closable }, "fix", "fixes")} done. Marking a fix done doesn't lower the score: the data stays leaked.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            item { SegmentedControl(listOf("To do · ${c.fixes.size}", "Done · ${c.done.size}"), tab, { tab = it }) }
            val list = if (tab == 0) c.fixes else c.done
            if (list.isEmpty()) item {
                if (tab == 0) Empty("Nothing left to do", "Every exposed finding in your latest scans is marked handled, or there were none.")
                else Empty("Nothing done yet", "Fixes you finish move here.")
            }
            items(list, key = { "$tab-${it.title}" }) { f -> FixCard(f, done = tab == 1, canMark = state.canMark, onMark, onOpen) }
            if (tab == 0) item(key = "twostep") { vip.ringling.recon.ui.guides.GuideRow("Turn on two-step sign-in", "Which accounts to lock first, and how", onTwoStep) }
            item(key = "guides") { vip.ringling.recon.ui.guides.GuideRow("Something already went wrong?", "Steps for a scam, a hacked account or a stolen identity", onGuides) }
        }
    }
}

private fun count(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

@Composable
private fun Empty(title: String, text: String) {
    val sig = ReconTheme.signal
    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = sig.text, style = MaterialTheme.typography.titleMedium)
        Text(text, color = sig.muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun FixCard(f: CheckupFix, done: Boolean, canMark: Boolean, onMark: (CheckupFix, Boolean) -> Unit, onOpen: (FixItem) -> Unit) {
    val sig = ReconTheme.signal
    var all by rememberSaveable(f.title) { mutableStateOf(false) }
    HairPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(f.title, Modifier.weight(1f), color = if (f.urgent) sig.alertText else sig.text, style = MaterialTheme.typography.titleMedium)
                if (f.urgent) StatusTag("Urgent", Tone.ALERT) else if (f.targets.size > 1) StatusTag("Helps ${f.targets.size}", Tone.SIGNAL)
            }
            Text(f.detail, color = sig.muted, style = MaterialTheme.typography.bodyMedium)
            Column {
                (if (all) f.items else f.items.take(SHOWN)).forEach { item ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = "Open finding") { onOpen(item) }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // Advice that spans several breaches names the breach too, since the target alone would repeat.
                        Column(Modifier.weight(1f)) {
                            Text(item.target, color = sig.text, style = ReconType.value, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!f.closable) Text(item.finding.title, color = sig.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = sig.muted, modifier = Modifier.size(20.dp))
                    }
                }
            }
            if (!all && f.items.size > SHOWN) SignalButton("Show all ${f.items.size}", { all = true }, Modifier.fillMaxWidth(), mono = true)
            when {
                !f.closable -> SignalLabel("Clears when these are handled", small = true, modifier = Modifier.padding(vertical = 4.dp))
                canMark -> SignalButton(if (done) "Move back to to-do" else "Mark done", { onMark(f, !done) }, Modifier.fillMaxWidth(), mono = true)
            }
        }
    }
}

private const val SHOWN = 3
