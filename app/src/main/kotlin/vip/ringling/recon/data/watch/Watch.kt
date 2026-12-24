package vip.ringling.recon.data.watch

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import vip.ringling.recon.MainActivity
import vip.ringling.recon.R
import vip.ringling.recon.data.db.WatchDao
import vip.ringling.recon.data.db.WatchEntity
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.OsintSource
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.scorable

/** A watched target; [known] says what its baseline holds, e.g. "12 known breaches". */
data class WatchItem(val email: String, val known: String, val lastChecked: Long, val type: InputType = InputType.EMAIL)

/** One change a daily check found. */
data class WatchAlert(val id: Long, val raw: String, val type: InputType, val what: String, val items: List<String>, val ts: Long, val seen: Boolean)

/** Pure diff logic, kept separate from Android so it is unit-tested. */
object WatchLogic {
    /** What can be watched. */
    val types = setOf(InputType.EMAIL, InputType.USERNAME, InputType.DOMAIN)

    private val baseFacts = setOf("Records found", "Leaks listed", "Endpoint", "Queries left", "…")

    /** Stable identifiers of every breach/leak in a breach scan; null when a lookup failed (so we neither alert nor update the baseline). */
    fun signature(findings: List<Finding>): Set<String>? {
        val breach = findings.filter { it.module == ModuleId.BREACH }
        if (breach.any { it.id.endsWith("-error") }) return null
        return buildSet {
            breach.forEach { f ->
                when {
                    f.id.startsWith("BREACH-hibp-") && f.id != "BREACH-hibp-pastes" && f.id != "BREACH-hibp-none" -> add(f.id.removePrefix("BREACH-"))
                    f.id == "BREACH-leakcheck" -> f.facts.filter { it.label !in baseFacts }.forEach { add("leakcheck-" + it.label.lowercase()) }
                }
            }
        }
    }

    private val identityHousekeeping = setOf("IDENTITY-summary", "IDENTITY-profile", "IDENTITY-manual", "IDENTITY-email-summary")

    /** In every username/domain signature, so a baseline with no accounts or subdomains yet is still told apart from a pre-token one. */
    const val TYPED = "v:2"

    /**
     * Signature for watched targets. Email: breach ids ([signature]). Username: `account:<site>` for every site an account was ever seen on.
     * Domain: `sub:<name>` for every certificate-transparency subdomain ever seen (crt.sh), one `whois:<registrar|expiry|status|nameservers>`
     * token (RDAP) and one `wayback:<latest capture>` token. Accounts and subdomains only accumulate: a site that was blocked, rate-limited or
     * skipped as unreliable, or a crt.sh answer cut short, then answering again is not news. WHOIS and Wayback are current-state tokens that
     * keep their [known] value when their lookup failed. Null when nothing at all was learned, so a failed run neither alerts nor moves the
     * baseline.
     */
    fun signatureFor(type: InputType, findings: List<Finding>, known: Set<String>? = null): Set<String>? {
        val prev = known.orEmpty()
        fun carried(prefix: String) = prev.filter { it.startsWith(prefix) }
        return when (type) {
            InputType.EMAIL -> signature(findings)
            InputType.USERNAME -> {
                if (findings.none { it.id == "IDENTITY-summary" }) return null
                val found = findings.filter { it.module == ModuleId.IDENTITY && it.id !in identityHousekeeping && !it.id.endsWith("-error") }.map { "account:" + it.id.removePrefix("IDENTITY-") }
                (found + carried("account:") + TYPED).toSet()
            }
            InputType.DOMAIN -> {
                val byId = findings.associateBy { it.id }
                var learned = false
                val out = mutableSetOf(TYPED)
                out += carried("sub:")
                byId["DOMAIN-subs"]?.let { subs -> learned = true; out += subs.raw.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { "sub:$it" } }
                val rdap = byId["DOMAIN-rdap"]
                if (rdap != null) {
                    learned = true
                    out += "whois:" + listOf("Registrar", "Expires", "Status", "Nameservers").joinToString("|") { l -> "$l=" + (rdap.facts.firstOrNull { it.label == l }?.value ?: "") }
                } else out += carried("whois:")
                val latest = byId["DOMAIN-wayback"]?.facts?.firstOrNull { it.label == "Latest capture" }?.value?.substringBefore('\n')
                if (latest != null) { learned = true; out += "wayback:$latest" } else out += carried("wayback:")
                if (learned) out else null
            }
            else -> if (findings.any { it.id.endsWith("-error") }) null else findings.filter { it.scorable }.map { it.id }.toSet()
        }
    }

    /** A username/domain baseline recorded before typed tokens ([TYPED]) can't be compared: it is re-recorded silently. */
    fun usableBaseline(type: InputType, known: Set<String>?): Set<String>? =
        if (known != null && type in setOf(InputType.USERNAME, InputType.DOMAIN) && TYPED !in known) null else known

    /** One line for the notification, e.g. "2 new subdomains (api, dev) · registration (WHOIS) changed". */
    fun describe(type: InputType, fresh: Set<String>): String {
        val subs = fresh.filter { it.startsWith("sub:") }.map { it.removePrefix("sub:") }
        val accounts = fresh.filter { it.startsWith("account:") }.map { it.removePrefix("account:") }
        return buildList {
            if (subs.isNotEmpty()) add("${subs.size} new subdomain${if (subs.size == 1) "" else "s"} (${subs.sorted().take(3).joinToString(", ")}${if (subs.size > 3) ", …" else ""})")
            if (accounts.isNotEmpty()) add("new account${if (accounts.size == 1) "" else "s"} on ${accounts.sorted().take(3).joinToString(", ")}${if (accounts.size > 3) " +${accounts.size - 3}" else ""}")
            if (fresh.any { it.startsWith("whois:") }) add("registration (WHOIS) changed")
            if (fresh.any { it.startsWith("wayback:") }) add("new Wayback Machine capture")
            val other = fresh.count { ':' !in it }
            if (other > 0) add(if (type == InputType.EMAIL) "$other new breach${if (other == 1) "" else "es"}" else "$other new finding${if (other == 1) "" else "s"}")
        }.joinToString(" · ").replaceFirstChar { it.uppercase() }
    }

    /** The new things one by one, for the alert list. */
    fun details(type: InputType, fresh: Set<String>): List<String> = fresh.sorted().mapNotNull { t ->
        val rest = t.substringAfter(':')
        when {
            t.startsWith("sub:") -> rest
            t.startsWith("account:") -> "Account on $rest"
            t.startsWith("whois:") -> rest.split('|').filter { it.substringAfter('=').isNotEmpty() }.joinToString("\n") { it.replaceFirst("=", ": ") }.ifEmpty { null }
            t.startsWith("wayback:") -> "Captured $rest"
            t.startsWith("hibp-") -> "${t.removePrefix("hibp-")} (Have I Been Pwned)"
            t.startsWith("leakcheck-") -> "${t.removePrefix("leakcheck-")} (LeakCheck)"
            else -> null
        }
    }

    /** How many of the known things are worth counting, named for the target's type. */
    fun knownLabel(type: InputType, known: Set<String>): String {
        fun n(count: Int, one: String, many: String = one + "s") = "$count known ${if (count == 1) one else many}"
        return when (type) {
            InputType.USERNAME -> n(known.count { it.startsWith("account:") }, "account")
            InputType.DOMAIN -> n(known.count { it.startsWith("sub:") }, "subdomain")
            else -> n(known.count { ':' !in it }, "breach", "breaches")
        }
    }

    /** New identifiers since the last check. A first check (no baseline) records silently. */
    fun newItems(known: Set<String>?, now: Set<String>): Set<String> = if (known == null) emptySet() else now - known
}

@Singleton
class WatchRepository @Inject constructor(private val dao: WatchDao) {
    private val json = Json
    val items: Flow<List<WatchEntity>> = dao.all()

    suspend fun add(value: String, now: Long = System.currentTimeMillis(), type: InputType = InputType.EMAIL) {
        val e = value.trim().lowercase()
        // knownJson "null" = baseline not yet recorded.
        dao.upsert(WatchEntity(e, e, type.name, "null", 0L, now))
    }

    suspend fun remove(id: String) { dao.delete(id); dao.deleteEvents(id) }

    val alerts: Flow<List<WatchAlert>> = dao.events().map { l ->
        l.map { e -> WatchAlert(e.id, e.raw, runCatching { InputType.valueOf(e.type) }.getOrDefault(InputType.EMAIL), e.what, e.items.lines().filter { it.isNotBlank() }, e.ts, e.seen) }
    }

    /** Keeps what a check found, so it can still be read after the notification is gone. */
    suspend fun log(e: WatchEntity, type: InputType, fresh: Set<String>, now: Long) {
        dao.addEvent(vip.ringling.recon.data.db.WatchEventEntity(watchId = e.id, raw = e.raw, type = type.name, what = WatchLogic.describe(type, fresh), items = WatchLogic.details(type, fresh).joinToString("\n"), ts = now))
        dao.trimEvents()
    }
    suspend fun markSeen() = dao.markEventsSeen()
    suspend fun all() = dao.snapshot()
    fun item(e: WatchEntity): WatchItem {
        val type = runCatching { InputType.valueOf(e.type) }.getOrDefault(InputType.EMAIL)
        return WatchItem(e.raw, WatchLogic.knownLabel(type, known(e).orEmpty()), e.lastChecked, type)
    }
    suspend fun record(e: WatchEntity, signature: Set<String>, now: Long, changed: Boolean = WatchLogic.newItems(known(e), signature).isNotEmpty()) =
        dao.recordCheck(e.id, e.type, json.encodeToString(signature.sorted()), now, if (changed) now else e.lastChange)

    fun known(e: WatchEntity): Set<String>? = runCatching { json.decodeFromString<List<String>?>(e.knownJson)?.toSet() }.getOrNull()
}

/** Re-runs breach checks for watched emails and returns the ones with something new. */
class WatchChecker(private val repo: WatchRepository, private val source: OsintSource, private val runner: vip.ringling.recon.domain.ScanRunner? = null) {
    suspend fun run(now: Long = System.currentTimeMillis()): Map<String, Set<String>> {
        val alerts = mutableMapOf<String, Set<String>>()
        for (w in repo.all()) {
            val type = runCatching { InputType.valueOf(w.type) }.getOrDefault(InputType.EMAIL)
            val input = ScanInput(w.raw, type)
            // Only the module that feeds each watch runs: breach for email, the username sweep, the domain module.
            val modules = when (type) { InputType.USERNAME -> setOf(ModuleId.IDENTITY); InputType.DOMAIN -> setOf(ModuleId.DOMAIN); else -> null }
            val findings = try {
                if (type == InputType.EMAIL || runner == null) source.run(input).toList() else runner.session(input, modules).lastOrNull()?.findings.orEmpty()
            } catch (e: CancellationException) { throw e } catch (_: Exception) { continue }
            val known = WatchLogic.usableBaseline(type, repo.known(w))
            val sig = WatchLogic.signatureFor(type, findings, known) ?: continue
            val fresh = WatchLogic.newItems(known, sig)
            // 0 rows: the watch was removed while its lookups ran, so there is nothing to alert about.
            if (repo.record(w, sig, now, changed = fresh.isNotEmpty()) > 0 && fresh.isNotEmpty()) { repo.log(w, type, fresh, now); alerts[w.raw] = fresh }
        }
        return alerts
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WatchEntryPoint {
    fun settings(): vip.ringling.recon.data.settings.SettingsRepository
    fun repo(): WatchRepository
    fun breachSource(): vip.ringling.recon.data.sources.breach.BreachSource
    fun runner(): vip.ringling.recon.domain.ScanRunner
}

class WatchWorker(private val ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ep = EntryPointAccessors.fromApplication(ctx, WatchEntryPoint::class.java)
        if (!ep.settings().awaitLoaded()) return Result.retry()
        val repo = ep.repo()
        val types = repo.all().associate { it.raw to (runCatching { InputType.valueOf(it.type) }.getOrDefault(InputType.EMAIL)) }
        val alerts = WatchChecker(repo, ep.breachSource(), ep.runner()).run()
        alerts.forEach { (value, fresh) -> val t = types[value] ?: InputType.EMAIL; Notifier.watch(ctx, value, t, WatchLogic.describe(t, fresh)) }
        return Result.success()
    }
}

object WatchScheduler {
    /** Baseline a newly watched address right away instead of waiting a day. */
    fun runNow(context: Context) {
        // One at a time: each run covers the whole watchlist, so adding several watches in a row must not check all of them once per addition.
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, androidx.work.ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<WatchWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    private const val NAME = "recon-watch"
    private const val NOW = "recon-watch-now"

    /** Whether a check the user asked for is running, waiting for a connection, or neither. */
    enum class Now { IDLE, WAITING, RUNNING }
    fun now(context: Context): Flow<Now> = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(NOW).map { infos ->
        when {
            infos.any { it.state == androidx.work.WorkInfo.State.RUNNING } -> Now.RUNNING
            infos.any { it.state == androidx.work.WorkInfo.State.ENQUEUED } -> Now.WAITING
            else -> Now.IDLE
        }
    }

    fun sync(context: Context, hasWatches: Boolean): androidx.work.Operation {
        val wm = WorkManager.getInstance(context)
        if (!hasWatches) return wm.cancelUniqueWork(NAME)
        val req = PeriodicWorkRequestBuilder<WatchWorker>(24, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        return wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

object Notifier {
    private const val CHANNEL = "watch"
    private const val CLEANUP = "cleanup"
    private const val BREACHES = "breaches"

    /**
     * How a notification names a target. Notifications can show on the lock screen, so an email keeps only its first two characters and its
     * domain, and a phone number only its last four digits. Usernames, domains and names are what the user chose to watch and stay as typed.
     */
    fun mask(value: String, type: InputType): String = when {
        type == InputType.EMAIL && '@' in value -> "${value.substringBefore('@').take(2)}…@${value.substringAfter('@')}"
        type == InputType.PHONE -> value.filter { it.isDigit() }.takeLast(4).let { if (it.length == 4) "•••$it" else "a phone number" }
        else -> value
    }

    fun watch(ctx: Context, value: String, type: InputType, what: String) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Watchlist alerts", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).setAction(vip.ringling.recon.domain.IncomingText.ACTION_WATCHLIST), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val who = mask(value, type)
        val n = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.mipmap.ic_launcher).setContentTitle("Watched target changed: $who")
            .setContentText(what).setStyle(NotificationCompat.BigTextStyle().bigText(what))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open).setAutoCancel(true).build()
        nm.notify(value.hashCode(), n)
    }

    /** Says how many, never which: the names of the companies stay off the lock screen. False when notifications aren't allowed. */
    fun cleanup(ctx: Context, count: Int): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CLEANUP, "Clean up reminders", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).setAction(vip.ringling.recon.domain.IncomingText.ACTION_CLEANUP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(0xc1ea, NotificationCompat.Builder(ctx, CLEANUP).setSmallIcon(R.mipmap.ic_launcher).setContentTitle("Clean up")
            .setContentText(if (count == 1) "1 deletion request is worth another look" else "$count deletion requests are worth another look")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build())
        return true
    }

    /** Says how many, never which services or accounts. False when notifications aren't allowed. */
    fun breaches(ctx: Context, count: Int): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(BREACHES, "New breaches", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).setAction(vip.ringling.recon.domain.IncomingText.ACTION_BREACHES), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text = if (count == 1) "A service where your scans found an account was breached" else "$count services where your scans found an account were breached"
        nm.notify(0xb4ea, NotificationCompat.Builder(ctx, BREACHES).setSmallIcon(R.mipmap.ic_launcher).setContentTitle(if (count == 1) "New breach" else "New breaches")
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build())
        return true
    }

    fun rescan(ctx: Context, summary: String) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Watchlist alerts", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Same lock-screen rules as a single watched target: the summary is already masked (AutoRescanLogic.summary), and its text stays private.
        nm.notify(0x5ca7, NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.mipmap.ic_launcher).setContentTitle("Case targets changed").setContentText(summary)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build())
    }
}
