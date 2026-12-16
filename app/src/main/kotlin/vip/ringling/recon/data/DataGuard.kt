package vip.ringling.recon.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vip.ringling.recon.data.db.ScanDao
import vip.ringling.recon.data.db.SnapshotDao

/** Housekeeping for sensitive data: age-based deletion of scans and the "wipe everything" panic button. Everything is on-device. */
@Singleton
class DataGuard @Inject constructor(
    @ApplicationContext private val context: Context,
    private val scans: ScanDao,
    private val snapshots: SnapshotDao,
) {
    /** Deletes scans (history rows and their Log snapshots) older than [days]; 0 keeps everything. Cases, notes and the watchlist are untouched. */
    suspend fun purgeOlderThan(days: Int, now: Long = System.currentTimeMillis()) {
        if (days <= 0) return
        val cutoff = now - days * DAY
        scans.deleteBefore(cutoff); snapshots.deleteBefore(cutoff)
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
