package vip.ringling.recon.ui.results

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import vip.ringling.recon.domain.ModuleStatus
import vip.ringling.recon.ui.LinkOpener
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.theme.ReconTheme

// Never forward a query, coordinates or a record identifier to the external browser.
private const val IDAHO_REGISTRY = "https://apps.isp.idaho.gov/sor_id/"

internal fun confirmedEmpty(headerId: String?, status: ModuleStatus?, partial: Boolean) =
    headerId == "REGISTRY-none" && status == ModuleStatus.DONE && !partial

internal fun responseTime(raw: String?, zone: ZoneId = ZoneId.systemDefault()): String {
    val instant = raw?.let { runCatching { Instant.parse(it) }.getOrNull() }
        ?: return "Lookup time unavailable"
    return DateTimeFormatter.ofPattern("'Response received' MMM d, uuuu · HH:mm z", Locale.US)
        .withZone(zone).format(instant)
}

@Composable
internal fun RegistryVerification(received: String?, detail: Boolean = false) {
    val sig = ReconTheme.signal
    val context = LocalContext.current
    var showHelp by rememberSaveable(received) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!detail) Text(responseTime(received), style = MaterialTheme.typography.bodySmall, color = sig.muted)
        Text("Record update dates are unknown.", style = MaterialTheme.typography.bodySmall, color = sig.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SignalButton("Verify with Idaho", {
                LinkOpener.openOrCopy(context, IDAHO_REGISTRY)?.let {
                    Toast.makeText(context, it, Toast.LENGTH_LONG).show()
                }
            }, Modifier.weight(1f).heightIn(min = 48.dp))
            SignalButton(if (showHelp) "Hide guidance" else "Spot an error?", { showHelp = !showHelp },
                Modifier.weight(1f).heightIn(min = 48.dp))
        }
        if (showHelp) {
            Text("Open the Idaho State Police registry and repeat the search. Recon sends no search details with the link.",
                style = MaterialTheme.typography.bodySmall, color = sig.text)
            Text("If the official record looks wrong, use the contact information on the state site to request a review. If only Recon differs, note the lookup time and app version when reporting the issue. Avoid sharing personal details or screenshots.",
                style = MaterialTheme.typography.bodySmall, color = sig.text)
        }
    }
}
