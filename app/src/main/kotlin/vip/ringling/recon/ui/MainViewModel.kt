package vip.ringling.recon.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flow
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
    /** Bumped when something outside the Cases screen (the radar's "New case" button) asks it to open the new-case dialog. */
    private val _newCase = kotlinx.coroutines.flow.MutableStateFlow(0)
    val newCaseRequests: StateFlow<Int> = _newCase
    fun requestNewCase() { _newCase.value += 1 }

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
    fun runPaid(f: Finding) = controller.runPaid(f)
    val batch: StateFlow<vip.ringling.recon.data.BatchState> = controller.batch
    fun rescanAll(inputs: List<vip.ringling.recon.domain.ScanInput>) = controller.rescanAll(inputs)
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
    val handled: StateFlow<Set<String>> = handledRepo.handled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    fun setHandled(f: Finding, on: Boolean) { viewModelScope.launch { handledRepo.set(f, on) } }
    val doneSteps: StateFlow<Set<String>> = handledRepo.doneSteps.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    fun setStep(f: Finding, index: Int, done: Boolean, total: Int) { viewModelScope.launch { handledRepo.setStep(f, index, done, total) } }
    val finding: StateFlow<Finding?> = combine(controller.session, history.records) { s, recs ->
        s?.findings?.firstOrNull { it.id == id }
            ?: recs.firstNotNullOfOrNull { r -> r.findings.firstOrNull { it.id == id } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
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
