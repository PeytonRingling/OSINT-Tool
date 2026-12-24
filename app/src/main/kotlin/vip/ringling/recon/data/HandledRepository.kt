package vip.ringling.recon.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord
import vip.ringling.recon.domain.TwoStep
import vip.ringling.recon.domain.TwoStepChoice

private val Context.handledStore by preferencesDataStore("recon_handled")

/**
 * "Mark as handled" flags and ticked checklist steps, stored as hashes, never the finding itself. On-device only.
 * A mark belongs to one target: the same breach reads the same for every address in it, so the finding alone can't tell them apart.
 */
@Singleton
class HandledRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val key = stringSetPreferencesKey("handled")
    val handled: Flow<Set<String>> = context.handledStore.data.map { it[key] ?: emptySet() }

    private val stepsKey = stringSetPreferencesKey("steps")
    /** Ticked "What to do" steps, as "<finding key>:<step index>". */
    val doneSteps: Flow<Set<String>> = context.handledStore.data.map { it[stepsKey] ?: emptySet() }

    /** Set once marks from before they were per target have been carried over. */
    private val perTarget = booleanPreferencesKey("perTarget")

    /** Ticks or unticks one step of a finding's checklist; finishing the last step marks the finding handled, unticking one un-marks it. */
    suspend fun setStep(target: ScanInput, f: Finding, index: Int, done: Boolean, total: Int) {
        if (TemporarySession.active) return
        val fk = keyOf(target, f)
        context.handledStore.edit { p ->
            val steps = (p[stepsKey] ?: emptySet()).let { if (done) it + "$fk:$index" else it - "$fk:$index" }
            p[stepsKey] = steps
            val all = (0 until total).all { "$fk:$it" in steps }
            p[key] = (p[key] ?: emptySet()).let { if (all && total > 0) it + fk else it - fk }
        }
    }

    /** Ticks a step of a guide. Kept with the other ticked steps, so it is in backups too. */
    suspend fun setGuideStep(guide: String, index: Int, done: Boolean) = editSteps { s -> "${guideKey(guide)}:$index".let { if (done) s + it else s - it } }

    suspend fun resetGuide(guide: String) = editSteps { s -> s.filterNot { it.startsWith(guideKey(guide) + ":") }.toSet() }

    /** Two-step sign-in, by service id. Kept with the ticked steps, as "<service hash>:<choice>", so it is in backups too. */
    val twoStep: Flow<Map<String, TwoStepChoice>> = doneSteps.map { steps ->
        TwoStep.services.mapNotNull { s -> val k = twoStepKey(s.id); TwoStepChoice.entries.firstOrNull { "$k:${it.ordinal}" in steps }?.let { s.id to it } }.toMap()
    }

    /** Null [choice] puts the service back on the to-do list. */
    suspend fun setTwoStep(id: String, choice: TwoStepChoice?) = editSteps { s ->
        val k = twoStepKey(id)
        s.filterNot { it.startsWith("$k:") }.toSet() + listOfNotNull(choice?.let { "$k:${it.ordinal}" })
    }

    private suspend fun editSteps(change: (Set<String>) -> Set<String>) {
        if (TemporarySession.active) return
        context.handledStore.edit { p -> p[stepsKey] = change(p[stepsKey].orEmpty()) }
    }

    /** Marks and ticked steps as stored, for a backup. */
    internal suspend fun saved(): Pair<Set<String>, Set<String>> = context.handledStore.data.first().let { it[key].orEmpty() to it[stepsKey].orEmpty() }

    internal suspend fun restore(marks: Set<String>, steps: Set<String>) {
        if (TemporarySession.active || (marks.isEmpty() && steps.isEmpty())) return
        context.handledStore.edit { p -> p[key] = p[key].orEmpty() + marks; p[stepsKey] = p[stepsKey].orEmpty() + steps }
    }

    suspend fun clear() { context.handledStore.edit { it.clear() } }

    suspend fun set(target: ScanInput, f: Finding, on: Boolean) = setAll(listOf(target to f), on)

    suspend fun setAll(findings: List<Pair<ScanInput, Finding>>, on: Boolean) = write(findings.map { (t, f) -> keyOf(t, f) }.toSet(), on)

    /** The breach dialog's "secured" marks: [review] already names its target (see BreachEvent.tracking), so it is hashed as it is. */
    suspend fun setReview(review: Finding, on: Boolean) = write(setOf(keyOf(review)), on)

    private suspend fun write(ids: Set<String>, on: Boolean) {
        if (TemporarySession.active) return
        context.handledStore.edit { p -> p[key] = (p[key] ?: emptySet()).let { if (on) it + ids else it - ids } }
    }

    /**
     * Copies marks and ticks made before they were per target to every saved scan that showed them, once. Nothing that was marked reopens,
     * and from then on each target has its own mark. [records] is only read when there is something to carry over; null means the saved scans
     * can't be read right now, so it is left for the next launch. The old entries stay (review marks look the same); nothing else matches them.
     */
    suspend fun carryOver(records: suspend () -> List<ScanRecord>?) {
        val before = context.handledStore.data.first()
        if (before[perTarget] == true) return
        val old = before[key].orEmpty(); val oldSteps = before[stepsKey].orEmpty().groupBy({ it.substringBefore(':') }, { it.substringAfter(':') })
        val marks = mutableSetOf<String>(); val steps = mutableSetOf<String>()
        if (old.isNotEmpty() || oldSteps.isNotEmpty()) (records() ?: return).forEach { r ->
            r.findings.forEach { f ->
                val was = keyOf(f); val ticked = oldSteps[was].orEmpty()
                if (was in old || ticked.isNotEmpty()) {
                    val now = keyOf(r.input, f)
                    if (was in old) marks += now
                    ticked.forEach { steps += "$now:$it" }
                }
            }
        }
        context.handledStore.edit { p ->
            if (marks.isNotEmpty()) p[key] = p[key].orEmpty() + marks
            if (steps.isNotEmpty()) p[stepsKey] = p[stepsKey].orEmpty() + steps
            p[perTarget] = true
        }
    }

    companion object {
        private const val HEX = "0123456789abcdef"

        /** Stable key of a finding of [target], from the target and the finding's module, id, title and detail. */
        fun keyOf(target: ScanInput, f: Finding): String = hash("${target.type}|${target.raw.trim().lowercase()}|${f.module}|${f.id}|${f.title}|${f.detail}")

        fun guideKey(guide: String): String = hash("guide|$guide")

        private fun twoStepKey(id: String): String = hash("twostep|$id")

        /** Key without a target: only for review marks and marks saved by older versions. */
        fun keyOf(f: Finding): String = hash("${f.module}|${f.id}|${f.title}|${f.detail}")

        internal fun hash(s: String): String =
            java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).let { d -> buildString(24) { for (i in 0 until 12) { val b = d[i].toInt() and 0xff; append(HEX[b shr 4]).append(HEX[b and 15]) } } }
    }
}
