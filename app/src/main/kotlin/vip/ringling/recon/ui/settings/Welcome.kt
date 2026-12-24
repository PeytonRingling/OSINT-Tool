package vip.ringling.recon.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.Wordmark
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

/** Shown once on a fresh install: what Recon does, that everything stays on the phone, and what the optional keys unlock. */
@Composable
fun WelcomeDialog(onSetupKeys: () -> Unit, onSkip: () -> Unit) {
    Dialog(onDismissRequest = onSkip, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { WelcomeScreen(onSetupKeys, onSkip) }
}

@Composable
fun WelcomeScreen(onSetupKeys: () -> Unit, onSkip: () -> Unit) {
    val sig = ReconTheme.signal
    Box(
        Modifier.fillMaxSize().background(sig.ground).background(Brush.radialGradient(listOf(sig.signal.copy(alpha = 0.10f), Color.Transparent), radius = 1100f)).safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                Wordmark()
                Text("See what\u2019s out there about you.", color = sig.text, style = ReconType.pageTitle.copy(fontSize = 46.sp, lineHeight = 46.sp))
                Point(Icons.Outlined.Radar, "Scan", "Your e-mail address, username, phone number or domain, checked against breaches and public sources.")
                Point(Icons.Outlined.Checklist, "Fix", "Every scan feeds one list of what to do first.")
                Point(Icons.Outlined.PhoneAndroid, "Private", "No account and no server. Results stay on this phone. Each source is sent only what it has to look up.")
                HairPanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SignalLabel("Optional keys")
                        Text("Most sources need no key. Have I Been Pwned needs one for breach and paste checks of an e-mail address. LeakCheck shows more detail with one.", color = sig.text, style = MaterialTheme.typography.bodyMedium)
                        Text("Keys are encrypted on this phone. Add them any time in System \u2192 Sources.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SignalButton("Add keys", onSetupKeys, Modifier.weight(1f))
                SignalButton("Start", onSkip, Modifier.weight(1f), filled = true)
            }
        }
    }
}

@Composable
private fun Point(icon: ImageVector, title: String, text: String) {
    val sig = ReconTheme.signal
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, null, tint = sig.signal, modifier = Modifier.padding(top = 2.dp).size(22.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = sig.text, style = MaterialTheme.typography.titleMedium)
            Text(text, color = sig.muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
