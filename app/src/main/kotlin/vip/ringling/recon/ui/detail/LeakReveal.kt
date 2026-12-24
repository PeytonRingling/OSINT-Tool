package vip.ringling.recon.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vip.ringling.recon.ui.signal.SignalAlert
import vip.ringling.recon.data.OwnAddresses
import vip.ringling.recon.data.net.Endpoints
import vip.ringling.recon.data.net.Http
import vip.ringling.recon.data.secret.ApiKeys
import vip.ringling.recon.data.sources.breach.LeakCheckClient
import vip.ringling.recon.data.sources.breach.RevealedLeak
import vip.ringling.recon.data.sources.breach.RevealedValue
import vip.ringling.recon.domain.ApiKeyId
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.ui.AppLockPrompt
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

/** Not a data class: its text must never contain a leaked value. */
class LeakRevealState(
    val email: String,
    val hasKey: Boolean = false,
    val own: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    /** Non-null while the values are on screen. */
    val leaks: List<RevealedLeak>? = null,
)

/** The address whose leaked values [f] could be opened for: breach findings of an e-mail scan that found something. */
fun revealTarget(f: Finding, input: ScanInput?): String? = input?.raw?.trim()
    ?.takeIf { input.type == InputType.EMAIL && f.severity != Severity.CLEAN && (f.isBreachRecord() || f.id == "BREACH-leakcheck") }

/** Holds leaked values in memory only, from the unlock until the window closes or the app leaves the screen. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LeakRevealViewModel @Inject constructor(http: Http, endpoints: Endpoints, private val keys: ApiKeys, private val own: OwnAddresses) : ViewModel() {
    private class Session(val loading: Boolean = false, val error: String? = null, val leaks: List<RevealedLeak>? = null)

    private val client = LeakCheckClient(http, endpoints.leakCheckApi, endpoints.leakCheckPublic)
    private val target = MutableStateFlow<String?>(null)
    private val session = MutableStateFlow(Session())
    private var job: Job? = null

    val state: StateFlow<LeakRevealState?> = target.flatMapLatest { email ->
        if (email == null) flowOf(null) else combine(keys.keys, own.isOwn(email), session) { k, mine, s ->
            LeakRevealState(email, ApiKeyId.LEAKCHECK in k, mine, s.loading, s.error, s.leaks.takeIf { mine })
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setTarget(email: String?) {
        if (target.value == email) return
        hide()
        target.value = email
    }

    fun setOwn(on: Boolean) {
        val email = target.value ?: return
        if (!on) hide()
        viewModelScope.launch { own.set(email, on) }
    }

    /** Call only after the device unlock succeeded. */
    fun reveal() {
        val email = target.value ?: return
        job?.cancel()
        session.value = Session(loading = true)
        job = viewModelScope.launch {
            session.value = try {
                val key = keys.get(ApiKeyId.LEAKCHECK)
                if (key == null || !own.isOwn(email).first()) Session() else Session(leaks = client.reveal(email, key))
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Session(error = e.message ?: "LeakCheck didn't answer.") }
        }
    }

    fun unlockFailed() { session.value = Session(error = "Not unlocked. This needs your fingerprint, face or screen lock.") }

    fun hide() {
        job?.cancel()
        session.value = Session()
    }
}

/** Card state plus the window with the values. Everything is dropped when the app leaves the screen. */
@Composable
fun rememberLeakReveal(vm: LeakRevealViewModel, email: String?): (@Composable () -> Unit)? {
    val context = LocalContext.current
    androidx.compose.runtime.LaunchedEffect(email) { vm.setTarget(email) }
    val state by vm.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.hide() }
    DisposableEffect(vm) { onDispose { vm.hide() } }
    val s = state?.takeIf { it.email == email } ?: return null
    s.leaks?.let { leaks ->
        // Its own window, always blocked from screenshots and the recents preview, whatever the app-wide setting is.
        Dialog(onDismissRequest = vm::hide, properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
            RevealedLeaks(s.email, leaks, vm::hide)
        }
    }
    return {
        LeakRevealCard(s, onOwn = vm::setOwn, onReveal = {
            try { AppLockPrompt.show(context, vm::reveal, vm::unlockFailed, title = "Show what leaked") } catch (_: RuntimeException) { vm.unlockFailed() }
        })
    }
}

@Composable
fun LeakRevealCard(state: LeakRevealState, onOwn: (Boolean) -> Unit, onReveal: () -> Unit) {
    val sig = ReconTheme.signal
    var confirm by remember(state.email) { mutableStateOf(false) }
    HairPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SignalLabel("The leaked data itself")
            val body = MaterialTheme.typography.bodyMedium
            when {
                !state.hasKey -> Text("To see the actual passwords and details that leaked, add a paid LeakCheck key under System → Sources. Have I Been Pwned only says which kinds of data leaked.", color = sig.muted, style = body)
                !state.own -> {
                    Text("Recon can show the actual passwords and details LeakCheck has for this address, if it is yours.", color = sig.muted, style = body)
                    SignalButton("This is my address", { confirm = true }, Modifier.fillMaxWidth())
                }
                else -> {
                    Text("Asks for your fingerprint or screen lock, and uses one LeakCheck query. Nothing shown is saved.", color = sig.muted, style = body)
                    SignalButton(if (state.loading) "Asking LeakCheck…" else "Show what leaked", onReveal, Modifier.fillMaxWidth(), filled = true, enabled = !state.loading)
                    TextButton(onClick = { onOwn(false) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Not my address", color = sig.muted) }
                }
            }
            state.error?.let { Text(it, color = sig.alertText, style = body) }
        }
    }
    if (confirm) SignalAlert(
        onDismissRequest = { confirm = false },
        title = { Text("Is this your address?") },
        text = { Text("${state.email}\n\nOnly confirm an address that belongs to you. Recon will then be able to show its leaked passwords and personal details.") },
        confirmButton = { TextButton(onClick = { confirm = false; onOwn(true) }) { Text("Yes, it's mine") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
}

@Composable
fun RevealedLeaks(email: String, leaks: List<RevealedLeak>, onClose: () -> Unit) {
    val sig = ReconTheme.signal
    val withPassword = leaks.count { it.hasPassword }
    Column(Modifier.fillMaxSize().background(sig.panel).safeDrawingPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("What leaked", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = sig.text)
            SignalButton("Close", onClose)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 14.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(email, color = sig.text, style = ReconType.value)
                    Text(
                        if (leaks.isEmpty()) "LeakCheck returned no records for this address."
                        else "${leaks.size} leak${if (leaks.size == 1) "" else "s"}, $withPassword with a password. Change any password you recognise everywhere you used it.",
                        color = sig.muted, style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            itemsIndexed(leaks) { _, leak ->
                HairPanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SignalLabel(leak.date ?: "Date unknown")
                        Text(leak.source, color = sig.text, style = MaterialTheme.typography.titleMedium)
                        if (leak.values.isEmpty()) Text("LeakCheck gave no details for this leak.", color = sig.muted, style = MaterialTheme.typography.bodyMedium)
                        leak.values.forEach { RevealedRow(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RevealedRow(v: RevealedValue) {
    val sig = ReconTheme.signal
    var shown by remember(v) { mutableStateOf(!v.secret) }
    val row = if (v.secret) Modifier.clickable(onClickLabel = if (shown) "Hide" else "Show") { shown = !shown } else Modifier
    Row(row.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(v.label, Modifier.weight(0.36f), color = if (v.secret) sig.alertText else sig.muted, style = MaterialTheme.typography.bodyMedium)
        Column(Modifier.weight(0.64f)) {
            Text(if (shown) v.value else "•••••••• · tap to show", color = if (shown) sig.text else sig.muted, style = ReconType.value)
            v.note?.let { Text(it, color = sig.muted, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
