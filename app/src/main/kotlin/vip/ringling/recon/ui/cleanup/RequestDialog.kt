package vip.ringling.recon.ui.cleanup

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import vip.ringling.recon.domain.DeletionRequest
import vip.ringling.recon.domain.PrivacyLaw
import vip.ringling.recon.ui.signal.FormBody
import vip.ringling.recon.ui.signal.FormDialog
import vip.ringling.recon.ui.signal.SegmentedControl
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.SignalTextField
import vip.ringling.recon.ui.theme.ReconTheme

@Composable
fun RequestDialog(start: DeletionRequest, actions: CleanupActions, onDismiss: () -> Unit) = FormDialog(onDismiss) { RequestForm(start, actions, onDismiss) }

/** Fills in the letter while it is typed. Nothing is saved, and only the user's own mail app can send it. */
@Composable
fun RequestForm(start: DeletionRequest, actions: CleanupActions, onDismiss: () -> Unit) {
    val sig = ReconTheme.signal
    val type = MaterialTheme.typography
    var name by rememberSaveable { mutableStateOf(start.name) }
    var email by rememberSaveable { mutableStateOf(start.email) }
    var link by rememberSaveable { mutableStateOf(start.link) }
    var law by rememberSaveable { mutableIntStateOf(start.law.ordinal) }
    val letter = start.copy(name = name, email = email, link = link, law = PrivacyLaw.entries[law])
    FormBody("Ask ${start.company} to delete your data", "Open in mail", true, { actions.onMail(letter); onDismiss() }, onDismiss) {
        Text("Recon writes the letter and sends nothing. You send it from your own mail app.", color = sig.muted, style = type.bodySmall)
        SignalTextField(name, { name = it }, "Your name (optional)")
        SignalTextField(email, { email = it }, if (start.broker) "E-mail address (optional)" else "E-mail address on the account", keyboard = KeyboardType.Email)
        SignalTextField(link, { link = it }, if (start.broker) "Link to your listing (optional)" else "Link to your profile (optional)", keyboard = KeyboardType.Uri)
        Column {
            SignalLabel("Where you live", Modifier.padding(bottom = 6.dp))
            SegmentedControl(PrivacyLaw.entries.map { it.label }, law, { law = it })
            Text(
                when (letter.law) {
                    PrivacyLaw.NONE -> "Names no law. Many companies still delete data when asked."
                    PrivacyLaw.EU_UK -> "Names the GDPR. They have one month to answer."
                    PrivacyLaw.CALIFORNIA -> "Names the CCPA, for California residents. Companies it covers have 45 days to answer."
                },
                Modifier.padding(top = 6.dp), color = sig.muted, style = type.bodySmall,
            )
        }
        Column(Modifier.fillMaxWidth().background(sig.ground, RoundedCornerShape(10.dp)).border(1.dp, sig.hairline, RoundedCornerShape(10.dp)).padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SignalLabel("The letter", Modifier.weight(1f))
                TextButton({ actions.onCopyRequest(letter) }, Modifier.heightIn(min = 48.dp)) { Text("Copy") }
            }
            Text(letter.subject, color = sig.text, style = type.titleSmall)
            Text(letter.body, Modifier.padding(top = 8.dp), color = sig.text, style = type.bodySmall)
        }
        TextButton({ actions.onOpen(DeletionRequest.contactSearch(start.company)) }, Modifier.heightIn(min = 48.dp)) { Text("Find where to send it") }
    }
}
