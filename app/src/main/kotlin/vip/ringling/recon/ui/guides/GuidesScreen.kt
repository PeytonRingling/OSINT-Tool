package vip.ringling.recon.ui.guides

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import vip.ringling.recon.data.HandledRepository
import vip.ringling.recon.data.TemporarySession
import vip.ringling.recon.domain.Guide
import vip.ringling.recon.domain.Guides
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.ProgressLine
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.SubHeader
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

@HiltViewModel
class GuidesViewModel @Inject constructor(private val marks: HandledRepository) : ViewModel() {
    /** Guide id to the positions of its ticked steps. */
    val done: StateFlow<Map<String, Set<Int>>> = marks.doneSteps.map { steps ->
        Guides.all.associate { g -> g.id to HandledRepository.guideKey(g.id).let { k -> g.steps.indices.filter { "$k:$it" in steps }.toSet() } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    val canMark: Boolean get() = !TemporarySession.active

    fun step(guide: String, index: Int, on: Boolean) { viewModelScope.launch { marks.setGuideStep(guide, index, on) } }
    fun reset(guide: String) { viewModelScope.launch { marks.resetGuide(guide) } }
}

@Composable
fun GuidesRoute(pad: PaddingValues, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val vm: GuidesViewModel = hiltViewModel()
    val done by vm.done.collectAsStateWithLifecycle()
    GuidesScreen(done, onBack, onOpen, contentPadding = pad)
}

@Composable
fun GuideRoute(id: String?, pad: PaddingValues, onBack: () -> Unit, onOpenLink: (String) -> Unit) {
    val vm: GuidesViewModel = hiltViewModel()
    val done by vm.done.collectAsStateWithLifecycle()
    val g = Guides.find(id) ?: return
    GuideScreen(g, done[g.id].orEmpty(), vm.canMark, onBack, { i, on -> vm.step(g.id, i, on) }, { vm.reset(g.id) }, onOpenLink, contentPadding = pad)
}

@Composable
fun GuidesScreen(done: Map<String, Set<Int>>, onBack: () -> Unit, onOpen: (String) -> Unit, modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues()) {
    val sig = ReconTheme.signal
    Page(modifier, contentPadding) {
        item { SubHeader("Step by step", "What happened?", onBack) }
        items(Guides.all, key = { it.id }) { g ->
            val n = done[g.id].orEmpty().size
            GuideRow(g.title, g.summary, { onOpen(g.id) }, progress = when (n) { 0 -> null; g.steps.size -> "Done"; else -> "$n of ${g.steps.size}" })
        }
        item { Text("Written for the United States. In immediate danger, call 911.", color = sig.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp)) }
    }
}

@Composable
fun GuideScreen(
    guide: Guide, done: Set<Int>, canMark: Boolean, onBack: () -> Unit, onStep: (Int, Boolean) -> Unit, onReset: () -> Unit, onOpenLink: (String) -> Unit,
    modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(),
) {
    val sig = ReconTheme.signal
    val next = guide.steps.indices.firstOrNull { it !in done }
    Page(modifier, contentPadding) {
        item { SubHeader("Step by step", "What to do", onBack) }
        item {
            Column(Modifier.padding(horizontal = 2.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(guide.title, color = sig.text, style = MaterialTheme.typography.headlineSmall)
                Text(if (next == null) "All ${guide.steps.size} steps done." else "The most urgent step comes first.", color = if (next == null) sig.safeText else sig.muted, style = MaterialTheme.typography.bodyMedium)
                ProgressLine(done.size.toFloat() / guide.steps.size)
            }
        }
        itemsIndexed(guide.steps, key = { i, _ -> i }) { i, s ->
            val ticked = i in done
            HairPanel(Modifier.fillMaxWidth()) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().let { m -> if (canMark) m.toggleable(ticked, role = Role.Checkbox) { onStep(i, it) } else m }.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(Modifier.size(28.dp).clip(RoundedCornerShape(7.dp)).background(if (ticked) sig.signal else if (i == next) sig.alert else sig.ledOff), contentAlignment = Alignment.Center) {
                            Text(if (ticked) "✓" else "${i + 1}", color = if (ticked) sig.onSignal else if (i == next) sig.ground else sig.text, style = ReconType.value.copy(fontSize = 13.sp))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(s.title, color = if (ticked) sig.muted else sig.text, style = MaterialTheme.typography.titleMedium)
                            Text(s.text, color = sig.muted, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    s.link?.let { l -> SignalButton(l.label, { onOpenLink(l.url) }, Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) }
                }
            }
        }
        if (canMark && done.isNotEmpty()) item { SignalButton("Start over", onReset, Modifier.fillMaxWidth()) }
        if (!canMark) item { Text("This is a temporary session, so steps can't be ticked off.", color = sig.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 2.dp)) }
    }
}

@Composable
private fun Page(modifier: Modifier, pad: PaddingValues, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Box(modifier.fillMaxSize().background(ReconTheme.signal.ground)) {
        LazyColumn(
            Modifier.widthIn(max = 720.dp).fillMaxSize().align(Alignment.TopCenter),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 8.dp, bottom = pad.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
        )
    }
}

/** A row that leads to a guide, or to all of them. */
@Composable
fun GuideRow(title: String, text: String, onOpen: () -> Unit, modifier: Modifier = Modifier, alert: Boolean = false, progress: String? = null) {
    val sig = ReconTheme.signal
    HairPanel(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "Open", onClick = onOpen).heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = if (alert) sig.alertText else sig.text, style = MaterialTheme.typography.titleSmall)
                Text(text, color = sig.muted, style = MaterialTheme.typography.bodySmall)
            }
            progress?.let { StatusTag(it, if (it == "Done") Tone.SAFE else Tone.SIGNAL) }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = sig.muted)
        }
    }
}
