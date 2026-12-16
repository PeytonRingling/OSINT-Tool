package vip.ringling.recon.data.sources.identity

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The username sites the user turned off for sweeps (System → Username sites). Holds site names only, no user data. */
interface SiteChoices {
    val off: StateFlow<Set<String>>
    fun setEnabled(site: String, on: Boolean)
    /** Turns every site back on ("Wipe everything"). */
    fun reset()
}

/** Every site on and nothing saved (default for tests). */
class InMemorySiteChoices(off: Set<String> = emptySet()) : SiteChoices {
    private val state = MutableStateFlow(off)
    override val off: StateFlow<Set<String>> = state.asStateFlow()
    override fun setEnabled(site: String, on: Boolean) { state.value = if (on) state.value - site else state.value + site }
    override fun reset() { state.value = emptySet() }
}

/** Saved in a private SharedPreferences file, so a choice survives restarts and app updates. */
@Singleton
class PrefsSiteChoices @Inject constructor(@ApplicationContext context: Context) : SiteChoices {
    private val prefs = context.getSharedPreferences("recon_site_choices", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(prefs.getStringSet(KEY, null)?.toSet().orEmpty())
    override val off: StateFlow<Set<String>> = state.asStateFlow()

    @Synchronized override fun setEnabled(site: String, on: Boolean) {
        val next = if (on) state.value - site else state.value + site
        if (next == state.value) return
        prefs.edit { putStringSet(KEY, next) }
        state.value = next
    }

    @Synchronized override fun reset() {
        prefs.edit { remove(KEY) }
        state.value = emptySet()
    }

    private companion object { const val KEY = "off" }
}

/** How a site is doing, from what ships with the app (CI's site-health check) and what this phone has seen. */
enum class SiteStatus(val label: String) { WORKING("Working"), DRIFTED("Drifted"), BLOCKED("Blocked") }

data class SiteRow(val name: String, val status: SiteStatus, val note: String, val on: Boolean) {
    /** A drifted site would give wrong answers, so it stays off until a new site list repairs it. */
    val canTurnOn: Boolean get() = status != SiteStatus.DRIFTED
}

object SiteControls {
    const val BLOCKED_NOTE = "Blocked or unreachable ${SiteHealth.STREAK_LIMIT} sweeps in a row from this phone, so it's skipped for now and retried weekly."

    /**
     * DRIFTED: the bundled list disables it (CI found its answers no longer mean what they used to). BLOCKED: this phone's sweeps are skipping it
     * ([SiteHealth]). WORKING: everything else. Sorted by name.
     */
    fun rows(sites: List<Site>, off: Set<String>, health: SiteHealth, now: Long = System.currentTimeMillis()): List<SiteRow> =
        sites.sortedBy { it.name.lowercase() }.map { s ->
            when {
                s.disabled != null -> SiteRow(s.name, SiteStatus.DRIFTED, s.disabled, on = false)
                health.shouldSkip(s.name, now) -> SiteRow(s.name, SiteStatus.BLOCKED, BLOCKED_NOTE, on = s.name !in off)
                else -> SiteRow(s.name, SiteStatus.WORKING, "", on = s.name !in off)
            }
        }

    fun search(rows: List<SiteRow>, query: String): List<SiteRow> = query.trim().let { q -> if (q.isEmpty()) rows else rows.filter { it.name.contains(q, ignoreCase = true) } }
}
