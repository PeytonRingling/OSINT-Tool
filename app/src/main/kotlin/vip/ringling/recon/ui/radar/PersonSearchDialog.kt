package vip.ringling.recon.ui.radar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import vip.ringling.recon.ui.signal.FormBody
import vip.ringling.recon.ui.signal.FormDialog
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.SignalTextField
import vip.ringling.recon.ui.theme.ReconTheme

/** Public-records search by name: asks for a first and last name and states what this is and isn't before anything is sent. */
@Composable
fun PersonSearchDialog(onSearch: (String) -> Unit, onDismiss: () -> Unit) = FormDialog(onDismiss) { PersonSearchForm(onSearch, onDismiss) }

@Composable
fun PersonSearchForm(onSearch: (String) -> Unit, onDismiss: () -> Unit, initial: String = "") {
    val sig = ReconTheme.signal
    var name by rememberSaveable { mutableStateOf(initial) }
    val valid = name.trim().split(Regex("\\s+")).count { it.length >= 2 } >= 2
    FormBody("Public records by name", "Search", valid, { onSearch(name) }, onDismiss) {
        SignalTextField(name, { name = it }, "First Last", description = "Person's name", onGo = { if (valid) onSearch(name) })
        Fact("Searched here", "Wikidata, ORCID, OpenAlex, court dockets, the NPI provider registry and FEC donations.")
        Fact("Listed as links", "Official portals and people-finder sites. They open in your browser; Recon sends them nothing.")
        Rules("Matched by name only, so results can be other people. Use this lawfully: not to harass, stalk or intimidate anyone. Shown live, not saved.")
    }
}

@Composable
internal fun Fact(label: String, text: String) {
    val sig = ReconTheme.signal
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        SignalLabel(label, small = true)
        Text(text, color = sig.text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** What the person has to know before searching. */
@Composable
internal fun Rules(text: String) {
    HairPanel(Modifier.fillMaxWidth()) { Text(text, Modifier.padding(12.dp), color = ReconTheme.signal.text, style = MaterialTheme.typography.bodySmall) }
}
