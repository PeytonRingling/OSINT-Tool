package vip.ringling.recon.ui.results

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import vip.ringling.recon.domain.Briefing
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.theme.ReconTheme

/**
 * What the scan means, in words. It leaves out what the screen already shows as numbers: the counts sit above it and the map below.
 * [onFirstStep] opens what the first step is about.
 */
@Composable
fun BriefingCard(b: Briefing, modifier: Modifier = Modifier, onFirstStep: (() -> Unit)? = null) {
    val sig = ReconTheme.signal
    val lead = b.points.firstOrNull() ?: b.headline
    HairPanel(modifier.fillMaxWidth()) {
        Column {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SignalLabel("Briefing")
                Text(lead, color = sig.text, style = MaterialTheme.typography.titleSmall)
                b.points.drop(1).forEach { Text(it, color = sig.muted, style = MaterialTheme.typography.bodySmall) }
            }
            b.firstStep?.let { step ->
                Box(Modifier.fillMaxWidth().height(1.dp).background(sig.hairline))
                Row(
                    Modifier.fillMaxWidth().let { m -> if (onFirstStep != null) m.clickable(onClickLabel = "Show the findings", onClick = onFirstStep) else m }.heightIn(min = 52.dp).padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Start with: $step", Modifier.weight(1f), color = sig.signal, style = MaterialTheme.typography.bodySmall)
                    if (onFirstStep != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = sig.signal)
                }
            }
        }
    }
}

/** "Since your last scan": risk change plus what is new, so a re-scan answers "what's different?" without opening the Log. */
@Composable
fun SinceLastCard(s: vip.ringling.recon.domain.SinceLast, modifier: Modifier = Modifier, onHistory: () -> Unit = {}) {
    val sig = ReconTheme.signal
    val date = java.time.Instant.ofEpochMilli(s.previousTs).atZone(java.time.ZoneId.systemDefault()).toLocalDate().let { "${it.month.name.take(3).lowercase().replaceFirstChar { c -> c.uppercase() }} ${it.dayOfMonth}" }
    val col = when { s.delta > 0 -> sig.alertText; s.delta < 0 -> sig.safeText; else -> sig.muted }
    HairPanel(modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SignalLabel("Since last scan")
            Text(vip.ringling.recon.domain.SinceLastBuilder.headline(s, date), color = col, style = MaterialTheme.typography.titleSmall)
            s.newTitles.take(4).forEach { Text("+ $it", color = sig.text, style = MaterialTheme.typography.bodySmall) }
            if (s.newTitles.size > 4) Text("+ ${s.newTitles.size - 4} more", color = sig.muted, style = MaterialTheme.typography.bodySmall)
            if (!s.changed) Text("Nothing new or gone since then.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
            if (s.incomplete) Text("A source failed this time, so removed findings aren't counted.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
            androidx.compose.material3.TextButton(onHistory, Modifier.heightIn(min = 48.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("See every scan") }
        }
    }
}

/** Domain e-mail spoofing grade with its checklist (domain scans only). */
@Composable
fun MailGradeCard(g: vip.ringling.recon.domain.MailGrade, modifier: Modifier = Modifier) {
    val sig = ReconTheme.signal
    val col = when (g.letter) { "A", "B" -> sig.safeText; "C" -> sig.infoText; else -> sig.alertText }
    HairPanel(modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column { SignalLabel("E-mail spoofing protection"); Text("${g.score}/100", color = sig.muted, style = MaterialTheme.typography.bodySmall) }
                Text(g.letter, color = col, style = vip.ringling.recon.ui.theme.ReconType.numeral.copy(fontSize = androidx.compose.ui.unit.TextUnit(56f, androidx.compose.ui.unit.TextUnitType.Sp)))
            }
            g.checks.forEach { c ->
                val mark = when (c.state) { vip.ringling.recon.domain.CheckState.PASS -> "✓" to sig.safeText; vip.ringling.recon.domain.CheckState.PARTIAL -> "~" to sig.infoText; vip.ringling.recon.domain.CheckState.FAIL -> "✗" to sig.alertText }
                androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(mark.first, color = mark.second, style = MaterialTheme.typography.titleSmall)
                    Column { Text(c.name, color = sig.text, style = MaterialTheme.typography.titleSmall); Text(c.advice, color = sig.muted, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}
