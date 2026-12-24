package vip.ringling.recon.data.watch

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import vip.ringling.recon.data.BreachFeedRepository
import vip.ringling.recon.data.CleanupRepository
import vip.ringling.recon.data.HistoryRepository
import vip.ringling.recon.data.TemporarySession
import vip.ringling.recon.data.db.DbEncryption
import vip.ringling.recon.data.settings.SettingsRepository
import vip.ringling.recon.domain.BreachFeedBuilder
import vip.ringling.recon.domain.PublicBreach
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord

/** What a check of the public breach list found, and up to when the list has now been read. */
data class FeedCheck(val fresh: Int, val seen: Long)

object FeedAlertLogic {
    /** Asks when the newest breach was published first; the whole list is only downloaded when that is after [seen]. A failure throws, so nothing counts as read. */
    suspend fun check(seen: Long, newest: suspend () -> Long, list: suspend () -> List<PublicBreach>, records: suspend () -> List<ScanRecord>, notMine: suspend () -> Set<ScanInput>): FeedCheck {
        val latest = newest()
        if (latest <= seen) return FeedCheck(0, seen)
        val all = list()
        val hidden = notMine()
        val feed = BreachFeedBuilder.build(all, records().filter { it.input !in hidden })
        return FeedCheck(feed.newSince(seen).size, all.maxOf { it.addedMillis }.coerceAtLeast(seen))
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface FeedAlertEntryPoint {
    fun feed(): BreachFeedRepository
    fun history(): HistoryRepository
    fun cleanup(): CleanupRepository
    fun settings(): SettingsRepository
}

/** Once a day: compares newly published breaches with the accounts in saved scans. The comparison is on the phone; the request is the same for everybody. */
class FeedAlertWorker(private val ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val deps = EntryPointAccessors.fromApplication(ctx, FeedAlertEntryPoint::class.java)
        if (!deps.settings().awaitLoaded()) return Result.retry()
        val s = deps.settings().settings.first()
        if (!s.feedAlerts || TemporarySession.active) return Result.success()
        return try {
            val c = FeedAlertLogic.check(
                s.feedSeen, { deps.feed().newestPublished() }, { deps.feed().load(force = true) },
                { deps.history().records.first() }, { deps.cleanup().view.first().hiddenTargets },
            )
            // Reading opened the database. A session-only one doesn't hold the real scans, so this check says nothing.
            if (DbEncryption.status?.sessionOnly == true) return Result.success()
            if (c.fresh == 0 || Notifier.breaches(ctx, c.fresh)) deps.settings().setFeedSeen(c.seen)
            Result.success()
        } catch (e: CancellationException) { throw e } catch (_: Exception) { if (runAttemptCount < 3) Result.retry() else Result.success() }
    }
}

object FeedAlertScheduler {
    private const val NAME = "recon-feed"
    fun sync(context: Context, on: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!on) { wm.cancelUniqueWork(NAME); return }
        val req = PeriodicWorkRequestBuilder<FeedAlertWorker>(24, TimeUnit.HOURS).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
    }
}
