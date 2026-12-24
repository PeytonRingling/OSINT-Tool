package vip.ringling.recon.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import vip.ringling.recon.domain.Finding

import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.Tone

/** Up to [max] tags, the risky ones first, then how many more there are. */
@Composable
fun TagRow(tags: List<String>, hot: Set<String>, modifier: Modifier = Modifier, max: Int = 3) {
    val sorted = remember(tags, hot) { tags.sortedBy { it !in hot } }
    androidx.compose.foundation.layout.FlowRow(modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        sorted.take(max).forEach { StatusTag(it, if (it in hot) Tone.ALERT else Tone.MUTED) }
        if (sorted.size > max) StatusTag("+${sorted.size - max}", Tone.MUTED)
    }
}

const val LEGAL_NOTICE_TEXT = "Idaho's registry is an open record, but Idaho Code §74-120 bars using this inquiry for any commercial " +
    "purpose or for compiling a telephone or mailing list. Using registry information to harass or intimidate " +
    "anyone, or to commit a crime against a listed person, is prosecutable (Idaho Code §18-8326, §18-8413). " +
    "Recon looks up only what you search, live, and never stores or compiles registry data. Records may not " +
    "match the person you have in mind — verify before relying on them."

/** Text that shows two lines and expands in place, so nothing important is ever cut off with an ellipsis. */
@Composable
fun ExpandableText(text: String, modifier: Modifier = Modifier, collapsedLines: Int = 2, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyMedium, key: String = text.take(24), initiallyExpanded: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    var expanded by rememberSaveable(key) { mutableStateOf(initiallyExpanded) }
    var overflows by remember(text) { mutableStateOf(false) }
    // The whole text is the button, so "Read more" needs no 48dp row of its own.
    Column(
        modifier.then(if (overflows || expanded) Modifier.clickable(role = Role.Button) { expanded = !expanded }.heightIn(min = 48.dp) else Modifier),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text, style = style, color = cs.onSurfaceVariant, maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
        )
        if (overflows || expanded) Text(if (expanded) "Show less" else "Read more", style = MaterialTheme.typography.labelLarge, color = cs.primary)
    }
}

/** The legal notice stays on screen above registry results (collapsed to two lines, expandable) once it has been acknowledged. */
@Composable
fun LegalNoticeBanner(modifier: Modifier = Modifier, initiallyExpanded: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Column(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Gavel, null, tint = ReconThemeInfo())
            Text("Legal notice", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
        }
        ExpandableText(LEGAL_NOTICE_TEXT, key = "legal-banner", style = MaterialTheme.typography.bodySmall, initiallyExpanded = initiallyExpanded)
    }
}

/** Registry summary row: the "matches are by location only" disclaimer, fully readable. */
@Composable
fun RegistrySummaryRow(f: Finding, modifier: Modifier = Modifier, initiallyExpanded: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        Text(f.title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        ExpandableText(f.detail, key = "registry-summary", initiallyExpanded = initiallyExpanded)
    }
}

@Composable
fun LegalNotice(onAcknowledge: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Gavel, null, tint = ReconThemeInfo())
            Text("Legal notice", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        }
        Text(LEGAL_NOTICE_TEXT, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        Button(onClick = onAcknowledge, modifier = Modifier.heightIn(min = 48.dp)) { Text("I understand — show results") }
    }
}

@Composable
private fun ReconThemeInfo() = vip.ringling.recon.ui.theme.ReconTheme.severity.info
