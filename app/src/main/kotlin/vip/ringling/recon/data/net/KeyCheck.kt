package vip.ringling.recon.data.net

import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import vip.ringling.recon.data.secret.ApiKeys
import vip.ringling.recon.data.sources.breach.HIBP_USER_AGENT
import vip.ringling.recon.domain.ApiKeyId

sealed interface KeyStatus {
    /** The service accepted the key. [detail] is what it said about the account, if anything. */
    data class Works(val detail: String? = null) : KeyStatus
    data class Rejected(val reason: String) : KeyStatus
    /** No answer about the key either way (offline, rate limit, server trouble): never shown as a bad key. */
    data class Unknown(val reason: String) : KeyStatus
}

/**
 * "Test key": asks the service itself whether the saved key is good, only when the user taps, with the cheapest request there is.
 * None of these costs money: they are the services' own account or status pages, or one free request. Nothing about any target is sent.
 */
@Singleton
class KeyCheck @Inject constructor(private val http: Http, private val keys: ApiKeys, private val endpoints: Endpoints) {
    private class Answer(val code: Int, val body: String) {
        val json: JsonObject? by lazy { runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() }
        fun text(name: String) = json?.get(name)?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
    }

    suspend fun test(id: ApiKeyId): KeyStatus {
        val key = keys.get(id)?.trim() ?: return KeyStatus.Unknown("No key saved.")
        return try {
            when (id) {
                ApiKeyId.HIBP -> judge(Request.Builder().url("${endpoints.hibp}/subscription/status").header("hibp-api-key", key).header("User-Agent", HIBP_USER_AGENT)) { a ->
                    listOfNotNull(a.text("SubscriptionName"), a.text("Rpm")?.let { "$it lookups a minute" }, a.text("SubscribedUntil")?.take(10)?.let { "paid until $it" }).joinToString(" · ")
                }
                ApiKeyId.GITHUB -> judge(Request.Builder().url("${endpoints.github}/rate_limit").header("Authorization", "Bearer $key").header("Accept", "application/vnd.github+json")) { a ->
                    a.json?.get("rate")?.let { r -> runCatching { r.jsonObject }.getOrNull() }?.let { r -> val left = r["remaining"]?.jsonPrimitive?.contentOrNull; val all = r["limit"]?.jsonPrimitive?.contentOrNull; if (left != null && all != null) "$left of $all requests left this hour" else null }
                }.let { s ->
                    // Without an account GitHub allows 60 an hour, so that number means it ignored the token.
                    if (s is KeyStatus.Works && s.detail?.contains(" of 60 ") == true) KeyStatus.Rejected("GitHub ignored this token.") else s
                }
                ApiKeyId.VIRUSTOTAL -> judge(Request.Builder().url("${endpoints.virusTotal}/domains/virustotal.com").header("x-apikey", key).header("accept", "application/json")) { "Used 1 of the day's free lookups" }
                ApiKeyId.FEC -> judge(Request.Builder().url("${endpoints.fec}/v1/candidates/".toHttpUrl().newBuilder().addQueryParameter("api_key", key).addQueryParameter("per_page", "1").build())) { null }
                ApiKeyId.OPENALEX -> judge(Request.Builder().url("${endpoints.openAlex}/rate-limit".toHttpUrl().newBuilder().addQueryParameter("api_key", key).build())) { null }
                ApiKeyId.TWILIO_SID, ApiKeyId.TWILIO_TOKEN -> twilio()
                ApiKeyId.VERIPHONE -> judge(Request.Builder().url(endpoints.veriphoneCredits).header("Authorization", "Bearer $key")) { null }
                ApiKeyId.LEAKCHECK -> KeyStatus.Unknown("This service has no free way to test a key.")
            }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (_: IllegalArgumentException) {
            KeyStatus.Rejected("This key has characters in it that a key can't have. Paste it again.")
        } catch (_: IOException) {
            // The address can hold the key, so the exception's own text is never shown.
            KeyStatus.Unknown("No answer. Check the connection, or the proxy if one is on.")
        }
    }

    private suspend fun twilio(): KeyStatus {
        val sid = keys.get(ApiKeyId.TWILIO_SID)?.trim(); val token = keys.get(ApiKeyId.TWILIO_TOKEN)?.trim()
        if (sid == null || token == null) return KeyStatus.Unknown("Twilio needs both the Account SID and the Auth Token.")
        if (!Regex("AC[0-9a-fA-F]{32}").matches(sid)) return KeyStatus.Rejected("An Account SID is AC followed by 32 letters and digits.")
        return judge(Request.Builder().url("${endpoints.twilioAccount}/Accounts/$sid.json").header("Authorization", Credentials.basic(sid, token))) { a ->
            listOfNotNull(a.text("type")?.let { "$it account" }, a.text("status")).joinToString(" · ")
        }
    }

    private suspend fun judge(request: Request.Builder, detail: (Answer) -> String?): KeyStatus {
        val a = http.execute(request.build()) { r -> Answer(r.code, r.textCapped()) }
        return when {
            a.code == 200 && a.json == null -> KeyStatus.Unknown("The service answered with something Recon doesn't recognise.")
            a.code == 200 -> KeyStatus.Works(detail(a)?.takeIf { it.isNotBlank() })
            a.code == 401 || a.code == 403 -> KeyStatus.Rejected("The service doesn't accept this key (HTTP ${a.code}).")
            a.code == 429 -> KeyStatus.Unknown("Rate limit reached, so the key couldn't be tested. Try again later.")
            else -> KeyStatus.Unknown("The service answered HTTP ${a.code}, which says nothing about the key.")
        }
    }

    companion object {
        /** LeakCheck charges a query for every call, as far as is known. */
        fun canTest(id: ApiKeyId): Boolean = id != ApiKeyId.LEAKCHECK

        fun describe(s: KeyStatus): String = when (s) {
            is KeyStatus.Works -> "This key works." + s.detail?.let { " $it." }.orEmpty()
            is KeyStatus.Rejected -> s.reason
            is KeyStatus.Unknown -> s.reason
        }
    }
}
