package vip.ringling.recon.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import vip.ringling.recon.data.net.SourceHealth
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.theme.ReconTheme

@Composable
internal fun HealthPanel() {
    var open by remember { mutableStateOf(false) }
    val stats by SourceHealth.entries.collectAsState()
    val sig = ReconTheme.signal
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SignalButton(if (open) "Hide source health" else "Source health & activity", { open = !open }, Modifier.fillMaxWidth())
        if (open) {
            Text("Observed this session · no extra requests. HTTP counts cover the shared lookup and image clients. A completed module can still have partial results.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
            if (stats.isEmpty()) Text("No activity observed yet.", color = sig.text, style = MaterialTheme.typography.bodyMedium)
            stats.entries.sortedByDescending { it.value.time }.forEach { (name, item) ->
                Text(name, color = sig.text, style = MaterialTheme.typography.titleSmall)
                Text("${item.last} · ${item.duration} ms · ${java.time.Instant.ofEpochMilli(item.time).toString().take(19)} UTC\n${item.count} observed · ${item.issues} exceptions or HTTP errors",
                    color = sig.muted, style = MaterialTheme.typography.bodySmall)
            }
            TextButton({ SourceHealth.entries.value = emptyMap() }) { Text("Clear activity") }
        }
    }
}
