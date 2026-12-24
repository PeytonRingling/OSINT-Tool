package vip.ringling.recon.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import vip.ringling.recon.data.HistoryRepository
import kotlinx.coroutines.launch
import vip.ringling.recon.data.ScanController
import vip.ringling.recon.data.location.UserLocation
import vip.ringling.recon.data.update.UpdateManager
import vip.ringling.recon.data.update.UpdateState
import vip.ringling.recon.domain.GeoPoint
import vip.ringling.recon.data.settings.AppSettings
import vip.ringling.recon.data.settings.SettingsRepository
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord

@HiltViewModel
class MainViewModel @Inject constructor(
    private val settingsRepo: SettingsRepository,
    private val controller: ScanController,
    private val userLocation: UserLocation,
    private val updates: UpdateManager,
    private val caseFiles: vip.ringling.recon.data.CaseFileRepository,
    private val apiKeys: vip.ringling.recon.data.secret.ApiKeys,
) : ViewModel() {
    /** True on a fresh install (settings loaded, never dismissed, no key saved yet). */
    val firstRun: StateFlow<Boolean> = kotlinx.coroutines.flow.combine(settingsRepo.settings, apiKeys.keys) { s, k -> s.loaded && !s.onboarded && k.isEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun backupSaved(partial: Boolean) { viewModelScope.launch { settingsRepo.recordBackup(partial) } }
    fun dismissWelcome() { viewModelScope.launch { settingsRepo.setOnboarded() } }
    /** Pin a scanned target to a case (only the target is kept, never findings). */
    fun pin(caseId: String, input: vip.ringling.recon.domain.ScanInput) { viewModelScope.launch { caseFiles.addTarget(caseId, input.type, input.raw) } }
    fun createCaseWith(name: String, input: vip.ringling.recon.domain.ScanInput) {
        viewModelScope.launch { caseFiles.create(name, vip.ringling.recon.domain.CaseTarget(input.type, input.raw, System.currentTimeMillis())) }
    }
    val update: StateFlow<UpdateState> = updates.state
    fun checkForUpdateQuietly() = updates.checkQuietly()
    fun requestSearch(query: String) = controller.requestSearch(query)
    val prefill = controller.prefill
    fun requestPrefill(text: String) = controller.requestPrefill(text)
    fun consumePrefill() = controller.consumePrefill()
    val pendingLink = controller.pendingLink
    fun requestLink(url: String) = controller.requestLink(url)
    fun consumeLink() = controller.consumeLink()
    val pendingPhoto = controller.pendingPhoto
    fun requestPhoto(uri: String) = controller.requestPhoto(uri)
    fun consumePhoto() = controller.consumePhoto()
    val openPage = controller.openPage
    fun requestPage(route: String) = controller.requestPage(route)
    fun consumePage() = controller.consumePage()
    fun runPaid(f: Finding) = controller.runPaid(f)
    val batch: StateFlow<vip.ringling.recon.data.BatchState> = controller.batch
    fun rescanAll(inputs: List<vip.ringling.recon.domain.ScanInput>) = controller.rescanAll(inputs)
    /** Scans a pasted list one after another; with a [caseName] the targets also go into a new case. */
    fun scanSeveral(inputs: List<vip.ringling.recon.domain.ScanInput>, caseName: String) {
        if (caseName.isNotBlank()) viewModelScope.launch {
            val id = caseFiles.create(caseName)
            inputs.forEach { caseFiles.addTarget(id, it.type, it.raw) }
        }
        controller.rescanAll(inputs, fresh = true)
    }
    fun dismissBatch() = controller.dismissBatch()
    fun cancelBatch() = controller.cancelBatch()
    fun setPinMode(mode: vip.ringling.recon.data.settings.PinMode) { viewModelScope.launch { settingsRepo.setPinMode(mode) } }
    fun setLight(satellite: Boolean, value: Int) { viewModelScope.launch { settingsRepo.setLight(satellite, value) } }
    fun setMapSatellite(on: Boolean) { viewModelScope.launch { settingsRepo.setMapSatellite(on) } }
    val me: StateFlow<GeoPoint?> = userLocation.location
    fun hasLocationPermission() = userLocation.hasPermission()
    fun refreshLocation() { viewModelScope.launch { userLocation.refresh() } }

    val settings: StateFlow<AppSettings> = settingsRepo.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val scanCompleted: SharedFlow<Unit> = controller.completed
}

@HiltViewModel
class DetailViewModel @Inject constructor(
    handle: SavedStateHandle,
    controller: ScanController,
    history: HistoryRepository,
    private val handledRepo: vip.ringling.recon.data.HandledRepository,
) : ViewModel() {
    private val id: String = checkNotNull(handle["id"])
    /** Set when the finding was opened from a saved scan. Finding ids repeat across scans ("DOMAIN-rdap"), so the id alone could show another target's data. */
    private val recordId: String? = handle["record"]
    /** The finding with the scan target it belongs to. */
    private val shownWithInput: kotlinx.coroutines.flow.Flow<Pair<Finding, ScanInput>?> = flow {
        fun pick(r: ScanRecord?) = r?.findings?.firstOrNull { it.id == id }?.let { it to r.input }
        if (recordId != null) { emit(pick(history.find(recordId))); return@flow }
        var shown: Pair<Finding, ScanInput>? = null
        controller.session.collect { s ->
            shown = when {
                s != null -> s.findings.firstOrNull { it.id == id }?.let { it to s.input } ?: shown
                // The app was restarted on this screen: the scan it came from is the newest saved one.
                shown == null -> pick(history.records.first().firstOrNull())
                else -> null
            }
            emit(shown)
        }
    }
    val finding: StateFlow<Finding?> = shownWithInput.map { it?.first }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    private val keyed = shownWithInput.map { p -> p?.let { vip.ringling.recon.data.HandledRepository.keyOf(it.second, it.first) } }.distinctUntilChanged()
    /** This finding's mark and ticked steps, for the target it was opened from. */
    val handled: StateFlow<Boolean> = combine(keyed, handledRepo.handled) { k, all -> k != null && k in all }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val doneSteps: StateFlow<Set<Int>> = combine(keyed, handledRepo.doneSteps) { k, all -> if (k == null) emptySet() else all.filter { it.startsWith("$k:") }.mapNotNull { it.substringAfter(':').toIntOrNull() }.toSet() }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    fun setHandled(f: Finding, on: Boolean) { viewModelScope.launch { target()?.let { handledRepo.set(it, f, on) } } }
    fun setStep(f: Finding, index: Int, done: Boolean, total: Int) { viewModelScope.launch { target()?.let { handledRepo.setStep(it, f, index, done, total) } } }
    private suspend fun target(): ScanInput? = shownWithInput.first()?.second
    /** The address whose leaked values this finding can open, see [vip.ringling.recon.ui.detail.revealTarget]. */
    val revealTarget: StateFlow<String?> = shownWithInput.map { p -> p?.let { vip.ringling.recon.ui.detail.revealTarget(it.first, it.second) } }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@HiltViewModel
class RecordViewModel @Inject constructor(
    handle: SavedStateHandle,
    history: HistoryRepository,
) : ViewModel() {
    private val id: String = checkNotNull(handle["id"])
    val record: StateFlow<ScanRecord?> = flow { emit(history.find(id)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
