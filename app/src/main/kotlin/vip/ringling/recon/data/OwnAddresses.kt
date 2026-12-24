package vip.ringling.recon.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

private val Context.ownStore by preferencesDataStore("recon_own")

/**
 * E-mail addresses the user has marked as their own; leaked values are shown for these only. Kept as salted hashes, never the address.
 * During a temporary session a mark is held in memory and saved nowhere.
 */
@Singleton
class OwnAddresses @Inject constructor(@ApplicationContext private val context: Context) {
    private val marks = stringSetPreferencesKey("own")
    private val saltKey = stringPreferencesKey("salt")
    /** Marks of one temporary session, dropped with it. */
    private val temporary = MutableStateFlow<Pair<Any?, Set<String>>>(null to emptySet())

    fun isOwn(email: String): Flow<Boolean> = combine(context.ownStore.data, temporary, TemporarySession.database) { p, t, session ->
        val saved = p[saltKey]?.let { hash(it, email) in p[marks].orEmpty() } == true
        saved || (session != null && t.first === session && normalize(email) in t.second)
    }

    suspend fun set(email: String, own: Boolean) {
        TemporarySession.database.value?.let { session ->
            val before = temporary.value.takeIf { it.first === session }?.second.orEmpty()
            temporary.value = session to if (own) before + normalize(email) else before - normalize(email)
            if (own) return
        }
        context.ownStore.edit { p ->
            val salt = p[saltKey] ?: ByteArray(16).also { SecureRandom().nextBytes(it) }.toHex().also { p[saltKey] = it }
            val h = hash(salt, email)
            p[marks] = p[marks].orEmpty().let { if (own) it + h else it - h }
        }
    }

    private fun normalize(email: String) = email.trim().lowercase()
    private fun hash(salt: String, email: String) = MessageDigest.getInstance("SHA-256").digest("$salt|${normalize(email)}".toByteArray()).toHex()
    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}
