package vip.ringling.recon.ui.log

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vip.ringling.recon.data.HistoryRepository
import vip.ringling.recon.data.SnapshotRepository
import vip.ringling.recon.domain.LogHits
import vip.ringling.recon.domain.LogMath
import vip.ringling.recon.domain.LogSearch
import vip.ringling.recon.domain.LogTarget
import vip.ringling.recon.domain.ScanSnapshot

enum class LogMode(val label: String) { BY_TARGET("By target"), TIMELINE("Timeline") }

data class LogUiState(
    val targets: List<LogTarget> = emptyList(),
    /** Every scan, newest first (the "Timeline" view). */
    val scans: List<ScanSnapshot> = emptyList(),
    val mode: LogMode = LogMode.BY_TARGET,
    val now: Long = System.currentTimeMillis(),
    /** Number of scans a Clear all can still bring back (kept in memory only until the app closes or something new is saved). */
    val undoCount: Int = 0,
    val checkup: vip.ringling.recon.domain.Checkup? = null,
    /** Matches inside saved results for the text in the search box. */
    val hits: LogHits = LogHits(),
) {
    val scanCount: Int get() = scans.size
}

@HiltViewModel
class LogViewModel @Inject constructor(
    private val history: HistoryRepository,
    private val snapshots: SnapshotRepository,
    plan: vip.ringling.recon.data.ActionPlan,
) : ViewModel() {
    private val mode = MutableStateFlow(LogMode.BY_TARGET)

    init { viewModelScope.launch { snapshots.backfill(history) } }

    private var backup: Pair<List<vip.ringling.recon.domain.ScanRecord>, List<ScanSnapshot>>? = null
    private val undo = MutableStateFlow(0)

    private val query = MutableStateFlow("")
    /** The saved results are only read while something is typed. */
    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    private val hits = query.debounce { if (it.isEmpty()) 0L else 200L }.flatMapLatest { q -> if (q.length < LogSearch.MIN) flowOf(LogHits(q)) else history.records.map { LogSearch.find(it, q) } }

    fun search(text: String) { query.value = text.trim().lowercase() }

    val state: StateFlow<LogUiState> = combine(snapshots.snapshots, mode, undo, plan.checkup, hits) { snaps, m, u, checkup, h ->
        LogUiState(LogMath.targets(snaps), snaps.sortedByDescending { it.ts }, m, undoCount = if (snaps.isEmpty()) u else 0, now = System.currentTimeMillis(), checkup = checkup, hits = h)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LogUiState())

    fun setMode(m: LogMode) { mode.value = m }

    /** Forget every scan of one target (history rows and snapshots). */
    fun deleteTarget(t: LogTarget) = viewModelScope.launch {
        t.scans.forEach { history.delete(it.id) }
        snapshots.deleteTarget(t.type, t.value)
    }

    fun clearAll() = viewModelScope.launch {
        val recs = history.records.first(); val snaps = snapshots.snapshots.first()
        if (recs.isEmpty() && snaps.isEmpty()) return@launch // a second tap must not replace the undo copy with nothing
        backup = recs to snaps
        history.clear(); snapshots.clear(); undo.value = snaps.size
    }

    fun undoClear() = viewModelScope.launch {
        val (recs, snaps) = backup ?: return@launch
        recs.forEach { history.add(it) }; snapshots.restore(snaps)
        backup = null; undo.value = 0
    }
}
