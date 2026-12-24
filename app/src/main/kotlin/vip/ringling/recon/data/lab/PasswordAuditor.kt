package vip.ringling.recon.data.lab

import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import vip.ringling.recon.data.sources.breach.PwnedPasswords
import vip.ringling.recon.domain.AuditLogin
import vip.ringling.recon.domain.AuditReport
import vip.ringling.recon.domain.PasswordAudit

/** Looks every distinct password up the same way the single check does: only the first 5 characters of its hash leave the phone. */
class PasswordAuditor @Inject constructor(private val pwned: PwnedPasswords) {
    /** A password that couldn't be looked up is reported as unchecked, never as fine. */
    suspend fun run(logins: List<AuditLogin>, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): AuditReport = coroutineScope {
        val hashes = logins.map { it.hash }.distinct()
        val gate = Semaphore(PARALLEL)
        val done = java.util.concurrent.atomic.AtomicInteger()
        onProgress(0, hashes.size)
        val seen = hashes.map { h ->
            async {
                gate.withPermit {
                    val n = try { pwned.countHash(h) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                    onProgress(done.incrementAndGet(), hashes.size)
                    n?.let { h to it }
                }
            }
        }.awaitAll().filterNotNull().toMap()
        PasswordAudit.report(logins, seen)
    }

    private companion object { const val PARALLEL = 6 }
}
