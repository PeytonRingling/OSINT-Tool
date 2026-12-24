package vip.ringling.recon

import android.content.Intent
import androidx.compose.ui.platform.testTag
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import vip.ringling.recon.ui.AppLockPrompt
import vip.ringling.recon.domain.Incoming
import vip.ringling.recon.domain.IncomingText
import vip.ringling.recon.ui.LockGate
import vip.ringling.recon.ui.LockScreen
import vip.ringling.recon.ui.MainViewModel
import vip.ringling.recon.ui.ReconRoot
import vip.ringling.recon.ui.theme.ReconTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    @javax.inject.Inject lateinit var policies: vip.ringling.recon.data.settings.SettingsRepository
    private var ready by mutableStateOf(false)
    private var locked by mutableStateOf(true)
    private var lockEnabled = true
    private var graceUntil = 0L
    private var timeoutSeconds = 0
    private var generation = 0
    private var authenticating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            if (!ready) {
                ReconTheme { StartupGate(policies::retryLoad) }
            } else {
                LockGate(locked, lockScreen = {
                    ReconTheme { LockScreen(onUnlock = ::promptUnlock) }
                }) {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.testTag("unlocked-content")) {
                        ReconRoot(vm)
                    }
                }
            }
        }
        lifecycleScope.launch {
            policies.settings.map { Triple(it.appLock, it.secureWindow, it.lockSeconds) }.distinctUntilChanged().collect { (on, secure, seconds) ->
                if (timeoutSeconds != seconds) graceUntil = 0
                timeoutSeconds = seconds
                lockEnabled = on
                if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                if (!ready) {
                    locked = on
                    ready = true
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) enter()
                }
            }
        }
    }

    private fun enter() {
        if (!ready) return
        if (locked) promptUnlock() else {
            handleShare(intent)
            if (hasWindowFocus()) consumeClipboard()
        }
    }

    override fun onResume() {
        super.onResume()
        if (locked && withinGrace(graceUntil, android.os.SystemClock.elapsedRealtime())) locked = false
        graceUntil = 0L
        enter()
    }

    override fun onStop() {
        if (lockEnabled) {
            // Cover immediately. Only an already unlocked activity may resume without a new prompt.
            graceUntil = if (ready && !locked && timeoutSeconds > 0)
                android.os.SystemClock.elapsedRealtime() + timeoutSeconds * 1000L else 0L
            generation++
            authenticating = false
            locked = true
        }
        super.onStop()
    }

    private fun promptUnlock() {
        if (!ready || !locked || authenticating) return
        val attempt = ++generation
        fun failed() {
            if (attempt != generation) return
            generation++
            authenticating = false
            android.widget.Toast.makeText(this, "Still locked. Check your device screen lock and retry.", android.widget.Toast.LENGTH_SHORT).show()
        }
        authenticating = true
        try {
            AppLockPrompt.show(this, onSuccess = {
                if (acceptUnlock(attempt, generation, lifecycle.currentState)) {
                    generation++
                    authenticating = false
                    locked = false
                    enter()
                }
            }, onFail = ::failed)
        } catch (_: RuntimeException) { failed() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (ready && !locked) enter()
    }

    private var scanClipboardOnFocus = false

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Clipboard reads are only allowed while we have focus (Android 10+), so the launcher shortcut defers to here. Any app can fire this intent, so the clipboard is only PUT IN THE SEARCH BOX: nothing is sent anywhere until the user presses go.
        if (hasFocus) consumeClipboard()
    }

    private fun consumeClipboard() {
        if (ready && !locked && scanClipboardOnFocus) {
            scanClipboardOnFocus = false
            val cm = getSystemService(android.content.ClipboardManager::class.java)
            vip.ringling.recon.domain.IncomingText.clean(cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString())?.let(vm::requestPrefill)
        }
    }

    /** Text shared into Recon (share sheet), selected text ("Recon" in the selection menu), mailto:/tel: links and the clipboard shortcut fill the search box (links: the Lab's inspector). Nothing is searched until the user presses go. */
    private fun handleShare(intent: Intent?) {
        intent ?: return
        val text = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> null
        }
        @Suppress("DEPRECATION") // the typed getter needs API 33
        val stream = if (intent.action == Intent.ACTION_SEND) runCatching { intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)?.toString() }.getOrNull() else null
        when (val r = IncomingText.photo(intent.action, intent.type, stream, packageName) ?: IncomingText.route(intent.action, intent.type, text, intent.data?.scheme, intent.data?.schemeSpecificPart)) {
            is Incoming.Prefill -> vm.requestPrefill(r.text)
            is Incoming.Link -> vm.requestLink(r.url)
            Incoming.ClipboardOnFocus -> scanClipboardOnFocus = true
            Incoming.Watchlist -> vm.requestPage("watch")
            Incoming.Cleanup -> vm.requestPage("cleanup")
            is Incoming.Photo -> vm.requestPhoto(r.uri)
            Incoming.Breaches -> vm.requestPage("breaches")
            null -> return
        }
        setIntent(Intent(this, MainActivity::class.java))
    }
}

internal fun acceptUnlock(attempt: Int, generation: Int, state: Lifecycle.State) =
    attempt == generation && state.isAtLeast(Lifecycle.State.STARTED)

@androidx.compose.runtime.Composable
internal fun StartupGate(retry: () -> Unit) {
    var attempt by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var stalled by androidx.compose.runtime.remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(attempt) {
        kotlinx.coroutines.delay(6_000)
        stalled = true
    }
    vip.ringling.recon.ui.StartupScreen(stalled) { stalled = false; attempt++; retry() }
}

internal fun withinGrace(until: Long, now: Long) = until > 0 && now < until
