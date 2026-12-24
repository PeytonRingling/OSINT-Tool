package vip.ringling.recon.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vip.ringling.recon.domain.Fact
import vip.ringling.recon.domain.RegistryOffense
import vip.ringling.recon.domain.RegistryRecord
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

/** What the registry lists about a person, one part at a time. Wording and colours stay neutral. */
@Composable
internal fun RegistryRecordView(r: RegistryRecord) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        FactsCard(
            listOfNotNull(Fact("Address", r.address).takeIf { r.address.isNotBlank() }, r.status?.let { Fact("Status", it) }, r.lastRegistered?.let { Fact("Last registered", it) }),
            title = "On the registry",
        )
        if (r.offenses.isNotEmpty()) Section("Offenses", "${r.offenses.size}") {
            r.offenses.forEachIndexed { i, o -> if (i > 0) Divider(); OffenseRow(o, Modifier.padding(vertical = 12.dp)) }
        }
        Notes(r)
    }
}

/** The part under a row of the results list, which already shows the name, address and tags. */
@Composable
internal fun RegistryRecordSummary(r: RegistryRecord, modifier: Modifier = Modifier) {
    val sig = ReconTheme.signal
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        listOfNotNull(r.status?.let { "Status: $it" }, r.lastRegistered?.let { "Last registered: $it" }).takeIf { it.isNotEmpty() }
            ?.let { Text(it.joinToString(" \u00b7 "), color = sig.muted, style = MaterialTheme.typography.bodyMedium) }
        r.offenses.forEach { OffenseRow(it) }
        Notes(r)
    }
}

@Composable
private fun OffenseRow(o: RegistryOffense, modifier: Modifier = Modifier) {
    val sig = ReconTheme.signal
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(o.text, color = sig.text, style = MaterialTheme.typography.bodyLarge)
        val where = listOf(o.date, o.place).filter { it.isNotBlank() }.joinToString(" \u00b7 ")
        if (where.isNotEmpty() || o.statute.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(where, Modifier.weight(1f), color = sig.muted, style = MaterialTheme.typography.bodySmall)
            if (o.statute.isNotEmpty()) Text("Code ${o.statute}", color = sig.muted, style = ReconType.value.copy(fontSize = 12.sp))
        }
    }
}

@Composable
private fun Notes(r: RegistryRecord) {
    r.notes.forEach { Text(it, color = ReconTheme.signal.muted, style = MaterialTheme.typography.bodySmall) }
}
