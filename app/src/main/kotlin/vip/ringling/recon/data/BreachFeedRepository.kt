package vip.ringling.recon.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Request
import vip.ringling.recon.data.net.Endpoints
import vip.ringling.recon.data.net.Http
import vip.ringling.recon.data.net.HttpException
import vip.ringling.recon.data.net.textCapped
import vip.ringling.recon.data.sources.breach.HIBP_USER_AGENT
import vip.ringling.recon.data.sources.breach.HibpBreach
import vip.ringling.recon.data.sources.breach.HibpMapper
import vip.ringling.recon.domain.BreachFeedBuilder
import vip.ringling.recon.domain.PublicBreach

/** Have I Been Pwned's public breach list. Needs no key; the request is the same for everybody, so it says nothing about the user. Kept in memory only. */
@Singleton
class BreachFeedRepository @Inject constructor(private val http: Http, private val endpoints: Endpoints) {
    private val lock = Mutex()
    private var cached: Pair<Long, List<PublicBreach>>? = null

    suspend fun load(force: Boolean = false, now: Long = System.currentTimeMillis()): List<PublicBreach> = lock.withLock {
        cached?.takeIf { !force && now - it.first in 0 until MAX_AGE }?.let { return it.second }
        val list = withContext(Dispatchers.Default) {
            val body = http.execute(Request.Builder().url("${endpoints.hibp}/breaches").header("User-Agent", HIBP_USER_AGENT).header("Accept", "application/json").build()) { r ->
                if (!r.isSuccessful) throw HttpException(r.code, "Have I Been Pwned answered with an error (HTTP ${r.code})")
                r.textCapped()
            }
            parse(body)
        }
        cached = now to list
        list
    }

    /** When the newest breach was published. A tiny request, so the daily check downloads the full list only when there is something new. */
    suspend fun newestPublished(): Long = withContext(Dispatchers.Default) {
        val body = http.execute(Request.Builder().url("${endpoints.hibp}/latestbreach").header("User-Agent", HIBP_USER_AGENT).header("Accept", "application/json").build()) { r ->
            if (!r.isSuccessful) throw HttpException(r.code, "Have I Been Pwned answered with an error (HTTP ${r.code})")
            r.textCapped()
        }
        val added = try { json.decodeFromString<HibpBreach>(body).addedDate } catch (_: IllegalArgumentException) { "" }
        BreachFeedBuilder.parseAdded(added).takeIf { it > 0 } ?: throw HttpException(502, "Have I Been Pwned sent an unexpected response")
    }

    companion object {
        private const val MAX_AGE = 60 * 60_000L
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        fun parse(body: String): List<PublicBreach> {
            val rows = try { json.decodeFromString<List<HibpBreach>>(body) } catch (_: IllegalArgumentException) { throw HttpException(502, "Have I Been Pwned sent an unexpected response") }
            // The list has had hundreds of entries for years: an empty one is a fault, not good news.
            if (rows.isEmpty()) throw HttpException(502, "Have I Been Pwned sent an empty list")
            return rows.filter { !it.isRetired && !it.isFabricated }.map { PublicBreach(it.name, it.title.ifBlank { it.name }, it.domain, BreachFeedBuilder.parseAdded(it.addedDate), HibpMapper.breachFinding(it)) }
        }
    }
}
