package vip.ringling.recon.ui.radar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import vip.ringling.recon.data.PrivacyCheck
import vip.ringling.recon.ui.signal.Led
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.theme.ReconTheme

/**
 * Pinned above Radar for as long as scan history isn't encrypted (or, worse, isn't being saved at all). It can't be dismissed: it goes
 * away only when the cause does. "Details" opens System, where the privacy check and Data → Database encryption explain it.
 */
@Composable
fun StorageBanner(warning: PrivacyCheck.StorageWarning, onDetails: () -> Unit, modifier: Modifier = Modifier) {
    val sig = ReconTheme.signal
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).background(sig.alert.copy(alpha = 0.12f)).border(1.dp, sig.alert.copy(alpha = 0.55f), shape).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Led(true, tone = Tone.ALERT)
        Column(Modifier.weight(1f)) {
            Text(warning.title, color = sig.alertText, style = MaterialTheme.typography.titleSmall)
            Text(warning.detail, color = sig.text, style = MaterialTheme.typography.bodySmall)
        }
        SignalButton("Details", onDetails, mono = true)
    }
}
