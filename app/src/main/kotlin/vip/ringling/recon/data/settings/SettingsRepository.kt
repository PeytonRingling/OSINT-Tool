package vip.ringling.recon.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import vip.ringling.recon.data.net.ProxyMode
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

private val Context.store by preferencesDataStore("recon_settings")

/** Non-secret preferences only. API keys will live in Keystore-backed encrypted storage (Phase 2). */
@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val themeKey = stringPreferencesKey("theme")
    private val dynamicKey = booleanPreferencesKey("dynamic")
    private val hapticsKey = booleanPreferencesKey("haptics")
    private val pinModeKey = stringPreferencesKey("registry_pin_mode")
    private val streetLight = intPreferencesKey("street_light")
    private val satelliteLight = intPreferencesKey("satellite_light")
    private val satelliteKey = booleanPreferencesKey("map_satellite")
    private val proxyModeKey = stringPreferencesKey("proxy_mode")
    private val proxyHostKey = stringPreferencesKey("proxy_host")
    private val proxyPortKey = intPreferencesKey("proxy_port")
    private val lockKey = booleanPreferencesKey("app_lock")
    private val retentionKey = intPreferencesKey("retention_days")
    private val rescanKey = booleanPreferencesKey("auto_rescan")
    private val onboardedKey = booleanPreferencesKey("onboarded")
    private val opsecKey = booleanPreferencesKey("opsec")
    private val reminders = booleanPreferencesKey("backup_reminders")
    private val cleanupKey = booleanPreferencesKey("cleanup_reminders")
    private val feedKey = booleanPreferencesKey("feed_alerts")
    private val feedSeenKey = androidx.datastore.preferences.core.longPreferencesKey("feed_seen")
    private val partialBackupKey = androidx.datastore.preferences.core.longPreferencesKey("last_partial_backup")
    private val lastBackupKey = androidx.datastore.preferences.core.longPreferencesKey("last_backup")
    private val lockDelay = intPreferencesKey("lock_seconds")
    private val widget = booleanPreferencesKey("allow_locked_widget")
    private val redact = booleanPreferencesKey("redact_reports")
    private val secureScreenKey = booleanPreferencesKey("secure_screen")

    private val retries = MutableStateFlow(0L)
    fun retryLoad() { retries.value++ }

    val settings: Flow<AppSettings> = restartable(retries, context.store.data).map { p ->
        AppSettings(
            themeMode = p[themeKey]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK,
            dynamicColor = p[dynamicKey] ?: false,
            haptics = p[hapticsKey] ?: true,
            pinMode = PinMode.entries.firstOrNull { it.name == p[pinModeKey] } ?: PinMode.SMART,
            streetLight = p[streetLight] ?: 0,
            satelliteLight = p[satelliteLight] ?: 0,
            mapSatellite = p[satelliteKey] ?: false,
            proxyMode = p[proxyModeKey]?.let { runCatching { ProxyMode.valueOf(it) }.getOrNull() } ?: ProxyMode.OFF,
            proxyHost = p[proxyHostKey].orEmpty(),
            proxyPort = p[proxyPortKey] ?: 1080,
            appLock = p[lockKey] ?: false,
            retentionDays = p[retentionKey] ?: 0,
            autoRescan = p[rescanKey] ?: false,
            onboarded = p[onboardedKey] ?: false,
            opsec = p[opsecKey] ?: false,
            secureScreen = p[secureScreenKey] ?: true,
            lockSeconds = p[lockDelay]?.takeIf { it in listOf(30, 60, 300) } ?: 0,
            allowLockedWidget = p[widget] ?: false,
            redactReports = p[redact] ?: true,
            backupReminders = p[reminders] ?: false,
            cleanupReminders = p[cleanupKey] ?: false,
            feedAlerts = p[feedKey] ?: false,
            feedSeen = p[feedSeenKey] ?: 0L,
            lastBackup = p[lastBackupKey] ?: 0L,
            lastPartialBackup = p[partialBackupKey] ?: 0L,
            loaded = true,
        )
    }.onEach { s ->
        // Publish only after applying the saved privacy policy. Until then the network remains blocked.
        vip.ringling.recon.data.net.Opsec.on = s.opsec
        vip.ringling.recon.data.net.ProxyState.apply(s.proxyMode, s.proxyHost, s.proxyPort)
    }.shareIn(CoroutineScope(SupervisorJob() + Dispatchers.IO), SharingStarted.Eagerly, replay = 1)

    /**
     * Waits for the saved settings (and with them the proxy) to be applied. Until then every request is held at a dead port, so background work
     * that starts together with the process would fail all its lookups. False if they didn't load in time.
     */
    suspend fun awaitLoaded(timeoutMillis: Long = 15_000L): Boolean =
        kotlinx.coroutines.withTimeoutOrNull(timeoutMillis) { settings.first() } != null

    suspend fun setTheme(mode: ThemeMode) = context.store.edit { it[themeKey] = mode.name }
    suspend fun setDynamic(on: Boolean) = context.store.edit { it[dynamicKey] = on }
    suspend fun setHaptics(on: Boolean) = context.store.edit { it[hapticsKey] = on }
    suspend fun setPinMode(mode: PinMode) = context.store.edit { it[pinModeKey] = mode.name }
    suspend fun setLight(satellite: Boolean, value: Int) = context.store.edit {
        it[if (satellite) satelliteLight else streetLight] = value.coerceIn(-50, 50)
    }
    suspend fun setMapSatellite(on: Boolean) = context.store.edit { it[satelliteKey] = on }
    suspend fun setProxyMode(m: ProxyMode) = context.store.edit { it[proxyModeKey] = m.name }
    suspend fun setProxyHost(h: String) = context.store.edit { it[proxyHostKey] = h }
    suspend fun setProxyPort(p: Int) = context.store.edit { it[proxyPortKey] = p }
    suspend fun setAppLock(on: Boolean) = context.store.edit { it[lockKey] = on }
    suspend fun setRetentionDays(d: Int) = context.store.edit { it[retentionKey] = d }
    suspend fun setAutoRescan(on: Boolean) = context.store.edit { it[rescanKey] = on }
    suspend fun setOpsec(on: Boolean) = context.store.edit { it[opsecKey] = on }
    suspend fun setLockSeconds(value: Int) = context.store.edit { it[lockDelay] = value }
    suspend fun setReminders(on: Boolean) = context.store.edit { it[reminders] = on }
    suspend fun setCleanupReminders(on: Boolean) = context.store.edit { it[cleanupKey] = on }
    /** Only breaches published after it was turned on are news. */
    suspend fun setFeedAlerts(on: Boolean, now: Long = System.currentTimeMillis()) = context.store.edit { it[feedKey] = on; if (on) it[feedSeenKey] = now }
    suspend fun setFeedSeen(at: Long) = context.store.edit { it[feedSeenKey] = maxOf(it[feedSeenKey] ?: 0L, at) }
    suspend fun recordBackup(partial: Boolean) = context.store.edit { it[if (partial) partialBackupKey else lastBackupKey] = System.currentTimeMillis() }
    suspend fun setWidget(value: Boolean) = context.store.edit { it[widget] = value }
    suspend fun setRedaction(value: Boolean) = context.store.edit { it[redact] = value }
    suspend fun setSecureScreen(on: Boolean) = context.store.edit { it[secureScreenKey] = on }
    suspend fun setOnboarded(on: Boolean = true) = context.store.edit { it[onboardedKey] = on }
    /** Forget every setting (used by "Wipe everything"). */
    suspend fun reset() { context.store.edit { it.clear() } }
}

/** Retry cancels a stalled collection as well as the backoff after a read error. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal fun <T> restartable(attempts: Flow<Long>, source: Flow<T>): Flow<T> = attempts.flatMapLatest {
    source.retryWhen { cause, _ ->
        if (cause !is Exception || cause is kotlinx.coroutines.CancellationException) return@retryWhen false
        kotlinx.coroutines.delay(10_000L)
        true
    }
}
