package vip.ringling.recon

import androidx.core.content.edit
import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import vip.ringling.recon.data.net.ProxyState
import vip.ringling.recon.data.settings.SettingsRepository
import okhttp3.OkHttpClient
import vip.ringling.recon.data.net.StreetTiles

@HiltAndroidApp
class ReconApp : Application(), SingletonImageLoader.Factory {
    @Inject lateinit var settingsRepo: SettingsRepository
    @Inject lateinit var dataGuard: dagger.Lazy<vip.ringling.recon.data.DataGuard>
    @Inject lateinit var snapshotRepo: dagger.Lazy<vip.ringling.recon.data.SnapshotRepository>

    @Inject lateinit var handledRepo: dagger.Lazy<vip.ringling.recon.data.HandledRepository>
    @Inject lateinit var history: dagger.Lazy<vip.ringling.recon.data.HistoryRepository>

    override fun onCreate() {
        super.onCreate()
        getSharedPreferences("quota", MODE_PRIVATE).let { p -> vip.ringling.recon.data.net.QuotaMeter.shared.attach(p.getString("usage", null)) { v -> p.edit { putString("usage", v) } } }
        // Age-based deletion runs at every launch and whenever the setting changes; the daily case re-scan is (re)scheduled to match the setting.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            settingsRepo.settings.filter { it.loaded }.map { it.retentionDays to it.autoRescan }.distinctUntilChanged().collect { (days, rescan) ->
                runCatching { vip.ringling.recon.data.RetentionWorker.sync(this@ReconApp, days) }
                runCatching { dataGuard.get().purgeOlderThan(days) }
                runCatching { vip.ringling.recon.data.watch.AutoRescanScheduler.sync(this@ReconApp, rescan) } // WorkManager may be absent (e.g. under test)
            }
        }
        // A cleaned photo shared last time is no longer needed.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { runCatching { vip.ringling.recon.data.lab.PhotoClean.clear(this@ReconApp) } }
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            settingsRepo.settings.filter { it.loaded }.map { it.feedAlerts }.distinctUntilChanged().collect { runCatching { vip.ringling.recon.data.watch.FeedAlertScheduler.sync(this@ReconApp, it) } }
        }
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            settingsRepo.settings.filter { it.loaded }.map { it.cleanupReminders }.distinctUntilChanged().collect { runCatching { vip.ringling.recon.data.watch.CleanupReminderScheduler.sync(this@ReconApp, it) } }
        }
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            runCatching {
                handledRepo.get().carryOver {
                    // Reading opens the database, so its status is known only afterwards. In a session-only one the real scans are missing.
                    history.get().records.first().takeIf { vip.ringling.recon.data.db.DbEncryption.status?.sessionOnly != true }
                }
            }
        }
        // Keep the risk widget's single number in step with the stored scans (also clears it when everything is wiped).
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            runCatching { kotlinx.coroutines.flow.combine(snapshotRepo.get().snapshots, settingsRepo.settings) { snapshots, settings ->
                if (settings.appLock && !settings.allowLockedWidget) null
                else vip.ringling.recon.domain.WidgetRisk.overall(snapshots)
            }.distinctUntilChanged().collect { RiskWidget.publish(this@ReconApp, it) } }
        }
    }

    /** Memory cache only: registry photos and map tiles are displayed, never written to disk. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
        .diskCache(null)
        .components {
            add(
                OkHttpNetworkFetcherFactory(callFactory = {
                    OkHttpClient.Builder()
                        .proxySelector(ProxyState.selector)
                        .addInterceptor(StreetTiles())
                        .addInterceptor(vip.ringling.recon.data.net.SourceHealth)
                        .build()
                }),
            )
        }
        .build()
}
