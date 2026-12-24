package vip.ringling.recon.data.watch

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import vip.ringling.recon.data.CleanupRepository

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CleanupReminderEntryPoint {
    fun cleanup(): CleanupRepository
}

/** Once a day: says when a deletion request or opt-out is worth another look. Reads the phone only, and mentions each one once. */
class CleanupReminderWorker(private val ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val repo = EntryPointAccessors.fromApplication(ctx, CleanupReminderEntryPoint::class.java).cleanup()
        val due = repo.newlyDue(System.currentTimeMillis())
        if (due.isNotEmpty() && Notifier.cleanup(ctx, due.size)) repo.reminded(due)
        return Result.success()
    }
}

object CleanupReminderScheduler {
    private const val NAME = "recon-cleanup"
    fun sync(context: Context, on: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!on) { wm.cancelUniqueWork(NAME); return }
        wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<CleanupReminderWorker>(24, TimeUnit.HOURS).build())
    }
}
