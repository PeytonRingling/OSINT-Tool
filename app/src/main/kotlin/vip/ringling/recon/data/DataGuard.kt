package vip.ringling.recon.data

import android.content.Context
import androidx.room.withTransaction
import androidx.work.*
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Housekeeping for sensitive data: age-based deletion of scans and the "wipe everything" panic button. Everything is on-device. */
@Singleton
class DataGuard @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: vip.ringling.recon.data.db.HistoryDb,
) {
    /** Deletes scans (history rows and their Log snapshots) and watch alerts older than [days]; 0 keeps everything. Cases, notes and the watchlist itself are untouched. */
    suspend fun purgeOlderThan(days: Int, now: Long = System.currentTimeMillis()) {
        if (days <= 0) return
        val cutoff = now - days * DAY
        db.withTransaction {
            db.scans().deleteBefore(cutoff)
            db.snapshots().deleteBefore(cutoff)
            db.watches().deleteEventsBefore(cutoff)
        }
    }

    suspend fun clearHistory() = db.withTransaction {
        db.scans().clear()
        db.snapshots().clear()
    }

    /** Android stops the process and clears private storage together, including pending work. */
    suspend fun wipeEverything(): Boolean = withContext(Dispatchers.IO) {
        requestReset { context.getSystemService(android.app.ActivityManager::class.java)?.clearApplicationUserData() == true }
    }

    private companion object { const val DAY = 24L * 60 * 60 * 1000 }
}

internal fun requestReset(clear: () -> Boolean): Boolean = try {
    clear()
} catch (_: RuntimeException) {
    false
}

@dagger.hilt.EntryPoint
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
interface RetentionDependencies {
    fun guard(): DataGuard
    fun settings(): vip.ringling.recon.data.settings.SettingsRepository
}

class RetentionWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val deps = dagger.hilt.android.EntryPointAccessors.fromApplication(applicationContext, RetentionDependencies::class.java)
        return try {
            val settings = kotlinx.coroutines.withTimeoutOrNull(15_000L) { deps.settings().settings.first() }
                ?: return Result.retry()
            deps.guard().purgeOlderThan(settings.retentionDays)
            Result.success()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        fun sync(context: Context, days: Int) {
            val wm = WorkManager.getInstance(context)
            val name = "recon-retention"
            if (days <= 0) wm.cancelUniqueWork(name)
            else wm.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<RetentionWorker>(1, TimeUnit.DAYS).build())
        }
    }
}
