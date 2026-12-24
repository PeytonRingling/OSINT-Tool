package vip.ringling.recon.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vip.ringling.recon.BuildConfig
import vip.ringling.recon.data.secret.ApiKeys
import vip.ringling.recon.data.update.UpdateManager
import vip.ringling.recon.data.settings.SettingsRepository
import vip.ringling.recon.data.settings.ThemeMode
import vip.ringling.recon.domain.ApiKeyId

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repo: SettingsRepository,
    private val apiKeys: ApiKeys,
    private val updates: UpdateManager,
    database: vip.ringling.recon.data.db.HistoryDb,
    private val backup: vip.ringling.recon.data.BackupManager,
    private val keyCheck: vip.ringling.recon.data.net.KeyCheck,
    private val route: vip.ringling.recon.data.net.RouteTester,
    private val controller: vip.ringling.recon.data.ScanController,
    private val guard: vip.ringling.recon.data.DataGuard,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) : ViewModel() {
    fun setRetention(days: Int) = viewModelScope.launch { repo.setRetentionDays(days) }
    fun setAutoRescan(on: Boolean) = viewModelScope.launch {
        repo.setAutoRescan(on)
        vip.ringling.recon.data.watch.AutoRescanScheduler.sync(appContext, on)
    }
    fun wipeEverything() = viewModelScope.launch {
        if (!guard.wipeEverything()) showMessage("Android could not clear Recon. Use Clear storage in Android app settings.")
    }

    private fun showMessage(message: String) {
        android.widget.Toast.makeText(appContext, message, android.widget.Toast.LENGTH_LONG).show()
    }
    suspend fun testKey(id: ApiKeyId) = keyCheck.test(id)
    suspend fun testRoute() = route.test()
    suspend fun encryptedBackup(passphrase: CharArray): vip.ringling.recon.data.BackupExport = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { try { backup.prepareEncrypted(passphrase) } finally { passphrase.fill(' ') } }
    suspend fun preview(text: String, pass: CharArray?) = try {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { backup.preview(text, pass) }
    } finally { pass?.fill(' ') }

    suspend fun restore(plan: vip.ringling.recon.data.RestorePlan, merge: Boolean) =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            backup.restore(plan, merge) {
                vip.ringling.recon.data.watch.WatchScheduler.sync(appContext, true).result.get(30, java.util.concurrent.TimeUnit.SECONDS)
            }
        }

    private val meter = vip.ringling.recon.data.net.QuotaMeter.shared
    private val clock = kotlinx.coroutines.flow.flow {
        while (true) {
            emit(Unit)
            kotlinx.coroutines.delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    private val storage = database.storage().stats().map { counts ->
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val bytes = listOf("", "-wal", "-shm").sumOf { appContext.getDatabasePath("recon.db$it").length() }
            counts.copy(fileBytes = bytes)
        }
    }
    private val usage = combine(storage, updates.state, meter.usage, vip.ringling.recon.data.db.DbEncryption.statusFlow) { h, u, q, db -> Live(h, u, q, db) }
    private data class Live(val storage: vip.ringling.recon.data.db.StorageStats, val update: vip.ringling.recon.data.update.UpdateState, val quota: Map<vip.ringling.recon.data.net.Metered, vip.ringling.recon.data.net.Usage>, val db: vip.ringling.recon.data.db.DbStatus?)
    val state: StateFlow<SettingsUiState> = combine(repo.settings, apiKeys.keys, usage, clock) { s, k, x, _ ->
        val now = System.currentTimeMillis()
        val quota = vip.ringling.recon.data.net.Metered.entries.associate { m -> m.key to meter.describe(m, x.quota[m], now) + " · " + m.note }
        SettingsUiState(s, k, x.storage.scans, BuildConfig.VERSION_NAME, updates.installedBuild, x.update, x.db, quota, x.storage)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun setTheme(m: ThemeMode) = viewModelScope.launch { repo.setTheme(m) }
    fun setDynamic(on: Boolean) = viewModelScope.launch { repo.setDynamic(on) }
    fun setHaptics(on: Boolean) = viewModelScope.launch { repo.setHaptics(on) }
    fun setProxyMode(m: vip.ringling.recon.data.net.ProxyMode) = viewModelScope.launch { repo.setProxyMode(m) }
    fun setProxyHost(h: String) = viewModelScope.launch { repo.setProxyHost(h) }
    fun setProxyPort(p: Int) = viewModelScope.launch { repo.setProxyPort(p) }
    fun setAppLock(on: Boolean) = viewModelScope.launch {
        if (on && appContext.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceSecure != true) {
            showMessage("Set up a device screen lock before enabling app lock.")
        } else repo.setAppLock(on)
    }
    fun setOpsec(on: Boolean) = viewModelScope.launch { repo.setOpsec(on) }
    fun setLockDelay(value: Int) = viewModelScope.launch { repo.setLockSeconds(value) }
    fun setReminders(value: Boolean) = viewModelScope.launch { repo.setReminders(value) }
    fun setWidget(value: Boolean) = viewModelScope.launch { repo.setWidget(value) }
    fun setRedaction(value: Boolean) = viewModelScope.launch { repo.setRedaction(value) }
    fun setTemporary(value: Boolean) {
        controller.cancelBatch()
        controller.clear()
        controller.consumePending()
        controller.consumePrefill()
        controller.consumeLink()
        vip.ringling.recon.domain.MapMemory.reset()
        vip.ringling.recon.data.TemporarySession.set(appContext, value)
    }
    fun setSecureScreen(on: Boolean) = viewModelScope.launch { repo.setSecureScreen(on) }
    fun setKey(id: ApiKeyId, v: String) = apiKeys.set(id, v)
    fun checkUpdate() = updates.check()
    fun installUpdate() = updates.downloadAndInstall()
    fun dismissUpdateError() = updates.dismissError()
    fun clearHistory() = viewModelScope.launch { guard.clearHistory() }
}
