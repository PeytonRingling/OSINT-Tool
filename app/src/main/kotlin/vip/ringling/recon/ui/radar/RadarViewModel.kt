package vip.ringling.recon.ui.radar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vip.ringling.recon.data.HistoryRepository
import vip.ringling.recon.data.ScanController
import vip.ringling.recon.domain.InputDetector
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.RadarMath
import vip.ringling.recon.domain.RadarTarget
import vip.ringling.recon.domain.targetsFromSnapshots
import vip.ringling.recon.domain.ScanInput

data class RadarUiState(
    val query: String = "",
    val detected: InputType? = null,
    /** Modules that will run for the detected input (armed ∩ applicable). */
    val modules: List<ModuleId> = emptyList(),
    val enabled: Set<ModuleId> = ModuleId.entries.toSet(),
    val autoPick: Boolean = true,
    val targets: List<RadarTarget> = emptyList(),
    val running: Boolean = false,
    /** Saved targets that match the query. */
    val matches: List<RadarTarget> = emptyList(),
) {
    val armed: Int get() = enabled.size
}

/** [checkup] is null when nothing has been scanned yet. */
data class Standing(val checkup: vip.ringling.recon.domain.Checkup?)

/** What Home's tiles say. [phoneOpen] is null until the first phone check-up. [toLock] counts accounts scans point at without two-step sign-in. */
data class HomeStatus(val leakedKinds: Int = 0, val toCleanUp: Int = 0, val cleanupDue: Int = 0, val watching: Int = 0, val newAlerts: Int = 0, val phoneOpen: Int? = null, val toLock: Int = 0)

sealed interface RadarEvent {
    /** A scan was started: show its live results. */
    data object OpenLive : RadarEvent
    /** Show the saved results of a previous scan. */
    data class OpenRecord(val id: String) : RadarEvent
}

@HiltViewModel
class RadarViewModel @Inject constructor(
    private val controller: ScanController,
    private val history: HistoryRepository,
    private val snapshots: vip.ringling.recon.data.SnapshotRepository,
    plan: vip.ringling.recon.data.ActionPlan,
    cleanup: vip.ringling.recon.data.CleanupRepository,
    known: vip.ringling.recon.data.KnownData,
    watch: vip.ringling.recon.data.watch.WatchRepository,
    phone: vip.ringling.recon.data.phone.PhoneCheckStore,
    handled: vip.ringling.recon.data.HandledRepository,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val _events = MutableSharedFlow<RadarEvent>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events: SharedFlow<RadarEvent> = _events

    init {
        viewModelScope.launch { snapshots.backfill(history) }
        viewModelScope.launch {
            controller.pendingQuery.collect { q ->
                if (q != null) { controller.consumePending(); query.value = q; submit() }
            }
        }
    }

    private val base = combine(query, controller.enabled, controller.autoPick, controller.session) { q, enabled, auto, session -> Triple(q, enabled to auto, session?.running == true) }

    // Grouped once per saved scan, not on every keystroke.
    private val targets = snapshots.snapshots.map { RadarMath.targetsFromSnapshots(it) }.flowOn(Dispatchers.Default)

    val state: StateFlow<RadarUiState> = combine(base, targets) { (q, ea, running), past ->
        val (enabled, auto) = ea
        val detected = InputDetector.detect(q)
        val modules = detected?.let { t -> controller.modulesFor(ScanInput(q, t)).filter { it in enabled } }.orEmpty()
        RadarUiState(q, detected, modules, enabled, auto, past, running, vip.ringling.recon.domain.pastMatches(q, past))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), RadarUiState())

    /** Where the user stands across all saved scans. On its own, so reading every scan never holds up the radar. */
    val standing: StateFlow<Standing?> = plan.checkup.map { Standing(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Each part starts empty, so a slow one doesn't hold up the others. */
    val status: StateFlow<HomeStatus> = combine(
        combine(known.source, handled.twoStep) { s, c -> s.profile().leaked.size to s.twoStep(c).next.size }.flowOn(Dispatchers.Default).onStart { emit(0 to 0) },
        cleanup.view.map { it.toReview to it.due(System.currentTimeMillis()) }.onStart { emit(0 to 0) },
        watch.items.map { it.size }.onStart { emit(0) },
        watch.alerts.map { l -> l.count { !it.seen } }.onStart { emit(0) },
        phone.status.onStart { emit(null) },
    ) { (leaked, lock), (review, due), watching, alerts, checked -> HomeStatus(leaked, review, due, watching, alerts, checked?.open, lock) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeStatus())

    /** How many modules are on, on its own, for the rail outside the radar. */
    val armed: StateFlow<Int> = state.map { it.armed }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RadarUiState().armed)

    fun onQueryChange(v: String) { query.value = v }
    /** Text another app handed over: shown in the box, searched only when the user presses go. */
    fun prefill(v: String) { query.value = v }

    fun submit() {
        val raw = query.value.trim()
        val type = InputDetector.detect(raw) ?: return
        controller.start(ScanInput(InputDetector.normalize(raw, type), type))
        _events.tryEmit(RadarEvent.OpenLive)
    }

    fun open(t: RadarTarget) {
        if (t.recordId == null) { controller.start(t.input); _events.tryEmit(RadarEvent.OpenLive) } else _events.tryEmit(RadarEvent.OpenRecord(t.recordId))
    }

    /** Re-runs a scan of [input] (used for ZIP targets, whose registry results are never stored). */
    fun rerun(input: ScanInput) { controller.start(input); _events.tryEmit(RadarEvent.OpenLive) }

    fun searchPerson(name: String) {
        val n = InputDetector.normalize(name, InputType.PERSON)
        if (n.split(' ').count { it.length >= 2 } < 2) return
        controller.start(ScanInput(n, InputType.PERSON)); _events.tryEmit(RadarEvent.OpenLive)
    }

    fun searchAddress(q: vip.ringling.recon.domain.AddressQuery) { controller.start(ScanInput(q.raw, InputType.ADDRESS)); _events.tryEmit(RadarEvent.OpenLive) }

    fun analyzePhoto(uri: String) { controller.start(ScanInput(uri, InputType.IMAGE)); _events.tryEmit(RadarEvent.OpenLive) }

    fun toggle(m: ModuleId, on: Boolean) = controller.setEnabled(m, on)
    fun setAuto(on: Boolean) = controller.setAutoPick(on)
}
