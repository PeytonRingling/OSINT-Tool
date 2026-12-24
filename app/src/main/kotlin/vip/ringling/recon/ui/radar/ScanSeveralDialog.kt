package vip.ringling.recon.ui.radar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.TargetList
import vip.ringling.recon.ui.signal.FormBody
import vip.ringling.recon.ui.signal.FormDialog
import vip.ringling.recon.ui.signal.SignalTextArea
import vip.ringling.recon.ui.signal.SignalTextField
import vip.ringling.recon.ui.theme.ReconTheme

/** "3 emails, 1 domain" */
internal fun countByType(inputs: List<ScanInput>): String =
    inputs.groupingBy { it.type }.eachCount().toSortedMap().entries.joinToString { (t, n) -> "$n ${t.label.let { if (it == "IP") it else it.lowercase() }}" + if (n == 1) "" else "s" }

/** Paste a list, see what was recognized, then scan it all in one go. [busy] = another run is still going. */
@Composable
fun ScanSeveralDialog(onScan: (List<ScanInput>, caseName: String) -> Unit, onDismiss: () -> Unit, busy: Boolean = false) = FormDialog(onDismiss) { ScanSeveralForm(onScan, onDismiss, busy) }

@Composable
fun ScanSeveralForm(onScan: (List<ScanInput>, caseName: String) -> Unit, onDismiss: () -> Unit, busy: Boolean = false, initial: String = "") {
    var text by rememberSaveable { mutableStateOf(initial) }
    var case by rememberSaveable { mutableStateOf("") }
    val inputs = remember(text) { TargetList.parse(text).inputs }
    FormBody("Scan several targets", if (inputs.size < 2) "Scan" else "Scan all ${inputs.size}", inputs.isNotEmpty() && !busy, { onScan(inputs, case.trim()) }, onDismiss) {
        ScanSeveralContent(text, { text = it }, case, { case = it }, busy)
    }
}

@Composable
private fun ScanSeveralContent(text: String, onText: (String) -> Unit, case: String, onCase: (String) -> Unit, busy: Boolean, modifier: Modifier = Modifier) {
    val sig = ReconTheme.signal
    val list = remember(text) { TargetList.parse(text) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SignalTextArea(text, onText, "One per line: emails, usernames, phones, domains")
        if (busy) Text("Another run is still going. Wait for it to finish first.", color = sig.alertText, style = MaterialTheme.typography.bodySmall)
        if (list.inputs.isNotEmpty()) Text(countByType(list.inputs), color = sig.text, style = MaterialTheme.typography.titleSmall)
        list.skipped.groupBy { it.reason }.forEach { (why, l) ->
            Text("Skipped, $why: " + l.take(3).joinToString { it.text.take(40) } + if (l.size > 3) " and ${l.size - 3} more" else "", color = sig.muted, style = MaterialTheme.typography.bodySmall)
        }
        if (list.inputs.isNotEmpty()) SignalTextField(case, { onCase(it.take(60)) }, "Case name (optional)", description = "Save these to a new case, optional name")
        Text("Scans run one after another in the background and are saved to the Log.", color = sig.muted, style = MaterialTheme.typography.bodySmall)
    }
}
