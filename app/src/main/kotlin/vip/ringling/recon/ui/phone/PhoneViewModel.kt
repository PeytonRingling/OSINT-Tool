package vip.ringling.recon.ui.phone

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vip.ringling.recon.data.BreachFeedRepository
import vip.ringling.recon.data.TemporarySession
import vip.ringling.recon.data.phone.PhoneCheckStore
import vip.ringling.recon.data.phone.PhoneInspector
import vip.ringling.recon.domain.BreachedApp
import vip.ringling.recon.domain.FlaggedApp
import vip.ringling.recon.domain.PhoneCheck
import vip.ringling.recon.domain.PhoneFacts
import vip.ringling.recon.domain.PhoneReport

sealed interface AppBreaches {
    data object Idle : AppBreaches
    data object Loading : AppBreaches
    data object Failed : AppBreaches
    data class Ready(val apps: List<BreachedApp>) : AppBreaches
}

data class PhoneUiState(val report: PhoneReport? = null, val failed: Boolean = false, val breaches: AppBreaches = AppBreaches.Idle, val canMark: Boolean = true)

@HiltViewModel
class PhoneViewModel @Inject constructor(private val inspector: PhoneInspector, private val store: PhoneCheckStore, private val feed: BreachFeedRepository) : ViewModel() {
    private data class Read(val facts: PhoneFacts, val seen: Set<String>?)

    private val read = MutableStateFlow<Read?>(null)
    private val failed = MutableStateFlow(false)
    private val breaches = MutableStateFlow<AppBreaches>(AppBreaches.Idle)
    private var job: Job? = null

    val state: StateFlow<PhoneUiState> = combine(read, failed, breaches, store.known) { r, f, b, known ->
        PhoneUiState(r?.let { report(it, known) }, f, b, canMark = !TemporarySession.active)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PhoneUiState())

    /** Runs each time the page comes back into view, since the user changes things in Android's settings in between. */
    fun refresh() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            try {
                // Compared with the check before this visit, so "New" doesn't vanish while the page is open.
                val now = Read(inspector.read(), read.value.let { if (it == null) store.lastSeen() else it.seen })
                failed.value = false
                read.value = now
                save(now)
            } catch (c: CancellationException) { throw c } catch (_: Exception) { failed.value = true }
        }
    }

    fun setKnown(app: FlaggedApp, on: Boolean) { viewModelScope.launch { store.setKnown(app.key, on); read.value?.let { save(it) } } }

    /** Downloads the whole public breach list and compares it here: the list of apps isn't sent. */
    fun compare() {
        if (breaches.value is AppBreaches.Loading) return
        breaches.value = AppBreaches.Loading
        viewModelScope.launch {
            breaches.value = try {
                val apps = read.value?.facts?.apps.orEmpty(); val list = feed.load()
                AppBreaches.Ready(withContext(Dispatchers.Default) { PhoneCheck.breached(apps, list) })
            } catch (c: CancellationException) { throw c } catch (_: Exception) { AppBreaches.Failed }
        }
    }

    private suspend fun save(r: Read) = withContext(Dispatchers.Default) { report(r, store.known.first()) }.let { rep -> store.record(rep.apps.map { it.key }.toSet(), rep.open) }

    private fun report(r: Read, known: Set<String>) = PhoneCheck.report(r.facts, known, r.seen, LocalDate.now(), PhoneCheckStore::key)
}
