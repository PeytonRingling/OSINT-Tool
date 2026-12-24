package vip.ringling.recon.ui.cases

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import vip.ringling.recon.domain.CaseSearch
import vip.ringling.recon.ui.signal.LedSwitch
import vip.ringling.recon.ui.signal.SegmentedControl
import vip.ringling.recon.ui.signal.SignalAlert
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.theme.ReconTheme

internal enum class CaseOrder(val label: String) { RECENT("Recent"), NAME("Name"), REVIEW("Review") }
internal enum class CaseFocus(val label: String) { ALL("All"), REVIEW("Review"), PENDING("Unscanned") }

internal fun List<CaseView>.dashboard(query: String, focus: CaseFocus, order: CaseOrder): List<CaseView> {
    val filtered = filter { c ->
        CaseSearch.matches(c.file, query) && when (focus) {
            CaseFocus.ALL -> true
            CaseFocus.REVIEW -> c.reviewCount > 0
            CaseFocus.PENDING -> c.states.isEmpty() || c.states.any { it.latest == null }
        }
    }
    return when (order) {
        CaseOrder.NAME -> filtered.sortedBy { it.file.name.lowercase() }
        CaseOrder.REVIEW -> filtered.sortedByDescending { it.reviewCount }
        CaseOrder.RECENT -> filtered.sortedByDescending { c ->
            maxOf(c.file.createdAt, c.events.firstOrNull()?.snapshot?.ts ?: 0L,
                c.file.notes.maxOfOrNull { it.ts } ?: 0L, c.file.targets.maxOfOrNull { it.addedAt } ?: 0L)
        }
    }
}

internal data class DashboardOptions(val order: CaseOrder, val watches: Boolean = true, val compact: Boolean = false)

@Composable
internal fun rememberDashboard(): MutableState<DashboardOptions> {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("case_dashboard", 0) }
    val options = remember(prefs) {
        val order = CaseOrder.entries.find { it.name == prefs.getString("order", null) } ?: CaseOrder.RECENT
        mutableStateOf(DashboardOptions(order, prefs.getBoolean("watches", true), prefs.getBoolean("compact", false)))
    }
    val current = options.value
    LaunchedEffect(current) {
        prefs.edit {
            putString("order", current.order.name)
            putBoolean("watches", current.watches)
            putBoolean("compact", current.compact)
        }
    }
    return options
}

/** How the case list is arranged. */
@Composable
internal fun DashboardDialog(options: DashboardOptions, update: (DashboardOptions) -> Unit, onDismiss: () -> Unit) {
    val sig = ReconTheme.signal
    SignalAlert(
        onDismissRequest = onDismiss, title = { Text("Arrange cases") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SignalLabel("Sort by")
                SegmentedControl(CaseOrder.entries.map { it.label }, options.order.ordinal, { update(options.copy(order = CaseOrder.entries[it])) })
                Toggle("Compact cards", null, options.compact) { update(options.copy(compact = it)) }
                Toggle("Show the watchlist", if (options.watches) null else "Hidden watches still run.", options.watches) { update(options.copy(watches = it)) }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Done", color = sig.signal) } },
    )
}

@Composable
private fun Toggle(label: String, note: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    val sig = ReconTheme.signal
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = sig.text, style = MaterialTheme.typography.titleSmall)
            note?.let { Text(it, color = sig.muted, style = MaterialTheme.typography.bodySmall) }
        }
        LedSwitch(on, onChange, label)
    }
}
