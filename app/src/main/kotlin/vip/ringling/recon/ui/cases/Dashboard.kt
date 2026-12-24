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
import vip.ringling.recon.ui.signal.SegmentedControl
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

internal data class DashboardOptions(val order: CaseOrder, val watches: Boolean, val totals: Boolean, val compact: Boolean = false, val shortcuts: Boolean = false)

@Composable
internal fun rememberDashboard(): MutableState<DashboardOptions> {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("case_dashboard", 0) }
    val options = remember(prefs) {
        val order = CaseOrder.entries.find { it.name == prefs.getString("order", null) } ?: CaseOrder.RECENT
        mutableStateOf(DashboardOptions(order, prefs.getBoolean("watches", true), prefs.getBoolean("totals", true), prefs.getBoolean("compact", false), prefs.getBoolean("shortcuts", false)))
    }
    val current = options.value
    LaunchedEffect(current) {
        prefs.edit {
            putString("order", current.order.name)
            putBoolean("watches", current.watches)
            putBoolean("totals", current.totals)
            putBoolean("compact", current.compact)
            putBoolean("shortcuts", current.shortcuts)
        }
    }
    return options
}

@Composable
internal fun DashboardPanel(cases: List<CaseView>, options: DashboardOptions, update: (DashboardOptions) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val sig = ReconTheme.signal
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val review = cases.sumOf { it.reviewCount }; val unscanned = cases.sumOf { c -> c.states.count { it.latest == null } }
            val totals = listOfNotNull("$review to review".takeIf { review > 0 }, "$unscanned not scanned yet".takeIf { unscanned > 0 }).joinToString(" · ").ifEmpty { "Everything reviewed" }
            Text(if (options.totals && cases.isNotEmpty()) totals else "", Modifier.weight(1f), color = sig.muted, style = MaterialTheme.typography.bodyMedium)
            TextButton({ open = !open }, Modifier.heightIn(min = 48.dp)) { Text(if (open) "Done" else "Customize", color = sig.signal) }
        }
        androidx.compose.animation.AnimatedVisibility(open) {
          Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Compact case cards", Modifier.weight(1f), color = sig.text)
                Switch(options.compact, { update(options.copy(compact = it)) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Quick actions", Modifier.weight(1f), color = sig.text)
                Switch(options.shortcuts, { update(options.copy(shortcuts = it)) })
            }
            Text("Sort cases by", color = sig.muted)
            SegmentedControl(CaseOrder.entries.map { it.label }, options.order.ordinal, { update(options.copy(order = CaseOrder.entries[it])) })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Target totals", Modifier.weight(1f), color = sig.text)
                Switch(options.totals, { update(options.copy(totals = it)) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Show watchlist", Modifier.weight(1f), color = sig.text)
                Switch(options.watches, { update(options.copy(watches = it)) })
            }
            if (!options.watches) Text("Hidden watches still run.", color = sig.muted)
          }
        }
    }
}
