package vip.ringling.recon.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable

/**
 * What the user ticked off, as it is stored: hashes, a state and a time, never a name, an address or a finding.
 * The same target and finding hash the same on every phone, so the marks still fit after a move.
 */
@Serializable
data class BProgress(
    /** Findings marked handled. */
    val handled: List<String> = emptyList(),
    /** Ticked checklist steps, "<finding hash>:<step>". */
    val steps: List<String> = emptyList(),
    /** Clean up choices, "<account hash>|<choice>|<time>". */
    val accounts: List<String> = emptyList(),
    /** Data brokers, "<broker id>|<state>|<time>". */
    val brokers: List<String> = emptyList(),
    /** Targets marked "Not mine", as hashes. */
    val hidden: List<String> = emptyList(),
) {
    val size: Int get() = handled.size + steps.size + accounts.size + brokers.size + hidden.size

    /** Drops rows that don't have the stored shape, so a damaged or made-up file can't write anything else. */
    fun clean() = BProgress(handled.filter(HASH::matches), steps.filter(STEP::matches), accounts.filter(ACCOUNT::matches), brokers.filter(BROKER::matches), hidden.filter(HASH::matches))

    private companion object {
        val HASH = Regex("[0-9a-f]{24}")
        val STEP = Regex("[0-9a-f]{24}:\\d{1,3}")
        val ACCOUNT = Regex("[0-9a-f]{24}\\|[A-Z]{1,20}\\|\\d{1,15}")
        val BROKER = Regex("[a-z0-9-]{1,40}\\|[A-Z]{1,20}\\|\\d{1,15}")
    }
}

/** Reads and restores the marks for a backup. The addresses marked as the user's own are left out on purpose: they unlock leaked values. */
@Singleton
class ProgressStore @Inject constructor(private val handled: HandledRepository, private val cleanup: CleanupRepository) {
    suspend fun read(): BProgress {
        val (marks, steps) = handled.saved()
        val (accounts, brokers, hidden) = cleanup.saved()
        return BProgress(marks.sorted(), steps.sorted(), accounts.sorted(), brokers.sorted(), hidden.sorted()).clean()
    }

    /** Adds what is missing here. A choice made on both phones follows the later one when [merge] is on, and otherwise stays as it is here. */
    suspend fun restore(p: BProgress, merge: Boolean) {
        handled.restore(p.handled.toSet(), p.steps.toSet())
        cleanup.restore(p.accounts, p.brokers, p.hidden.toSet(), merge)
    }

    companion object {
        /** Rows are "id|STATE|time", one per id. */
        internal fun combine(here: Set<String>, saved: List<String>, merge: Boolean): Set<String> {
            fun id(row: String) = row.substringBefore('|')
            fun at(row: String) = row.substringAfterLast('|').toLongOrNull() ?: 0L
            val out = here.associateBy(::id).toMutableMap()
            saved.forEach { row -> val local = out[id(row)]; if (local == null || (merge && at(row) > at(local))) out[id(row)] = row }
            return out.values.toSet()
        }
    }
}
