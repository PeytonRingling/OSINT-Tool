package vip.ringling.recon.data.phone

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import vip.ringling.recon.data.HandledRepository
import vip.ringling.recon.data.TemporarySession
import vip.ringling.recon.domain.Power

private val Context.phoneStore by preferencesDataStore("recon_phone")

/** The last phone check-up: when, and how many things were still open. */
data class PhoneStatus(val at: Long, val open: Int)

/** What the user vouched for and what the last check-up saw, as hashes: no app name is stored. Not in backups, since it is about this phone. */
@Singleton
class PhoneCheckStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val knownKey = stringSetPreferencesKey("known")
    private val seenKey = stringSetPreferencesKey("seen")
    private val atKey = longPreferencesKey("at")
    private val openKey = intPreferencesKey("open")

    val known: Flow<Set<String>> = context.phoneStore.data.map { it[knownKey].orEmpty() }
    val status: Flow<PhoneStatus?> = context.phoneStore.data.map { p -> p[atKey]?.let { PhoneStatus(it, p[openKey] ?: 0) } }

    /** Null before the first check-up. */
    suspend fun lastSeen(): Set<String>? = context.phoneStore.data.first().let { p -> p[atKey]?.let { p[seenKey].orEmpty() } }

    suspend fun setKnown(key: String, on: Boolean) = write { p -> p[knownKey] = p[knownKey].orEmpty().let { if (on) it + key else it - key } }

    suspend fun record(seen: Set<String>, open: Int, now: Long = System.currentTimeMillis()) = write { p -> p[seenKey] = seen; p[openKey] = open; p[atKey] = now }

    suspend fun clear() { context.phoneStore.edit { it.clear() } }

    private suspend fun write(change: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) { if (!TemporarySession.active) context.phoneStore.edit { change(it) } }

    companion object { fun key(app: String, powers: List<Power>): String = HandledRepository.hash("phone|$app|" + powers.joinToString(",") { it.name }) }
}
