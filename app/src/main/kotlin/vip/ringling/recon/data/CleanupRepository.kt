package vip.ringling.recon.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import vip.ringling.recon.domain.AccountChoice
import vip.ringling.recon.domain.AccountCleanup
import vip.ringling.recon.domain.AccountGroup
import vip.ringling.recon.domain.AccountMark
import vip.ringling.recon.domain.BrokerMark
import vip.ringling.recon.domain.BrokerState
import vip.ringling.recon.domain.Brokers
import vip.ringling.recon.domain.ScanInput

private val Context.cleanupStore by preferencesDataStore("recon_cleanup")

data class CleanupView(val groups: List<AccountGroup>, val hidden: Int, val brokers: Map<String, BrokerMark>, val hiddenTargets: Set<ScanInput> = emptySet()) {
    val toReview: Int get() = groups.sumOf { it.toReview.size }
    /** Requests and opt-outs that are worth another look. */
    fun due(now: Long): Int = dueAccounts(now).size + dueBrokers(now).size
    internal fun dueAccounts(now: Long) = groups.flatMap { g -> g.waiting.filter { it.mark?.due(now) == true } }
    internal fun dueBrokers(now: Long) = Brokers.all.filter { brokers[it.id]?.due(now) == true }
}

/** What the user decided about found accounts and data brokers. Accounts and targets are stored as hashes; nothing leaves the phone. */
@Singleton
class CleanupRepository @Inject constructor(@ApplicationContext private val context: Context, history: HistoryRepository) {
    private val accounts = stringSetPreferencesKey("accounts")
    private val hiddenTargets = stringSetPreferencesKey("hidden")
    private val brokers = stringSetPreferencesKey("brokers")
    /** What a reminder already mentioned, "<id>|<time of the mark>": marking it again starts a new wait. */
    private val reminded = stringSetPreferencesKey("reminded")

    /** What came due since the last reminder. */
    suspend fun newlyDue(now: Long): Set<String> {
        val v = view.first()
        val due = v.dueAccounts(now).map { "${key(it.target, it.site)}|${it.mark?.atMillis}" } + v.dueBrokers(now).map { "${it.id}|${v.brokers[it.id]?.atMillis}" }
        return due.toSet() - context.cleanupStore.data.first()[reminded].orEmpty()
    }
    suspend fun reminded(due: Set<String>) { context.cleanupStore.edit { it[reminded] = it[reminded].orEmpty() + due } }

    val view: Flow<CleanupView> = combine(history.records, context.cleanupStore.data) { records, p ->
        val marks = decode(p[accounts], AccountChoice.entries) { c, at -> AccountMark(c, at) }
        val hidden = p[hiddenTargets].orEmpty()
        val (off, on) = AccountCleanup.build(records) { t, site -> marks[key(t, site)] }.partition { key(it.target) in hidden }
        CleanupView(on, off.size, decode(p[brokers], BrokerState.entries) { s, at -> BrokerMark(s, at) }, off.map { it.target }.toSet())
    }.flowOn(Dispatchers.Default)

    /** Null [choice] puts the account back to review. */
    suspend fun mark(target: ScanInput, site: String, choice: AccountChoice?, now: Long = System.currentTimeMillis()) = put(accounts, key(target, site), choice?.name, now)

    suspend fun markBroker(id: String, state: BrokerState?, now: Long = System.currentTimeMillis()) = put(brokers, id, state?.name, now)

    /** "Not mine": leaves a target's accounts out. */
    suspend fun hide(target: ScanInput) { if (!TemporarySession.active) context.cleanupStore.edit { it[hiddenTargets] = it[hiddenTargets].orEmpty() + key(target) } }
    suspend fun unhideAll() { if (!TemporarySession.active) context.cleanupStore.edit { it.remove(hiddenTargets) } }
    /** Account choices, broker states and hidden targets as stored, for a backup. */
    internal suspend fun saved(): Triple<Set<String>, Set<String>, Set<String>> =
        context.cleanupStore.data.first().let { Triple(it[accounts].orEmpty(), it[brokers].orEmpty(), it[hiddenTargets].orEmpty()) }

    internal suspend fun restore(savedAccounts: List<String>, savedBrokers: List<String>, hidden: Set<String>, merge: Boolean) {
        if (TemporarySession.active) return
        context.cleanupStore.edit { p ->
            p[accounts] = ProgressStore.combine(p[accounts].orEmpty(), savedAccounts, merge)
            p[brokers] = ProgressStore.combine(p[brokers].orEmpty(), savedBrokers, merge)
            p[hiddenTargets] = p[hiddenTargets].orEmpty() + hidden
        }
    }

    suspend fun clear() { context.cleanupStore.edit { it.clear() } }

    private suspend fun put(pref: androidx.datastore.preferences.core.Preferences.Key<Set<String>>, id: String, state: String?, now: Long) {
        if (TemporarySession.active) return
        context.cleanupStore.edit { p ->
            val rest = p[pref].orEmpty().filterNot { it.startsWith("$id|") }.toSet()
            p[pref] = if (state == null) rest else rest + "$id|$state|$now"
        }
    }

    private fun <E : Enum<E>, T> decode(rows: Set<String>?, states: List<E>, make: (E, Long) -> T): Map<String, T> = rows.orEmpty().mapNotNull { row ->
        val (id, state, at) = row.split('|').takeIf { it.size == 3 } ?: return@mapNotNull null
        id to make(states.firstOrNull { it.name == state } ?: return@mapNotNull null, at.toLongOrNull() ?: return@mapNotNull null)
    }.toMap()

    private fun key(target: ScanInput, site: String = "") = HandledRepository.hash("cleanup|${target.type}|${target.raw.trim().lowercase()}|$site")
}
