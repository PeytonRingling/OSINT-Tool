package vip.ringling.recon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.Wordmark
import vip.ringling.recon.ui.theme.ReconTheme

/** What shows until the privacy settings have loaded; nothing else may appear before that. [stalled] = it is taking too long. */
@Composable
internal fun StartupScreen(stalled: Boolean, onRetry: () -> Unit) {
    val sig = ReconTheme.signal
    Box(Modifier.fillMaxSize().background(sig.ground).safeDrawingPadding().semantics { if (!stalled) contentDescription = "Loading Recon" }, contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 360.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Wordmark()
            if (stalled) {
                Text("Your privacy settings haven\u2019t loaded. Recon stays locked until they do.", color = sig.text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                SignalButton("Try again", onRetry, Modifier.fillMaxWidth(), filled = true)
            }
        }
    }
}
