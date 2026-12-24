package vip.ringling.recon.data.sources.breach

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import vip.ringling.recon.data.net.HttpException

/** One leaked value. Not a data class, and prints as its label only, so the value can't end up in a log or crash report by accident. */
class RevealedValue(val label: String, val value: String, /** Starts hidden until tapped. */ val secret: Boolean, val note: String? = null) {
    override fun toString() = "RevealedValue($label)"
}

class RevealedLeak(val source: String, val date: String?, val values: List<RevealedValue>) {
    val hasPassword: Boolean get() = values.any { it.label == LeakReveal.PASSWORD || it.label == LeakReveal.HASH }
    override fun toString() = "RevealedLeak($source, ${values.size} values)"
}

/** Reads the values out of a keyed LeakCheck answer. Errors never quote the answer. */
internal object LeakReveal {
    const val PASSWORD = "Password"
    const val HASH = "Password hash"
    private const val HASH_NOTE = "Scrambled: this is not the password itself."

    private val skipped = setOf("source", "fields", "email")
    private val hashFields = setOf("hash", "passhash", "password_hash", "passwordhash", "hashed_password")
    private val passwordFields = setOf("password", "pass")
    private val secretField = Regex("(^|_)(ssn|passport|card|cc|cvv|pin|token|secret|salt|answer|iban|license|licence)(_|$)|account_number|credit")
    /** Hex digests of the usual lengths, and "\$2y\$…"-style strings. */
    private val hashLike = Regex("^(?:[0-9a-fA-F]{32}|[0-9a-fA-F]{40}|[0-9a-fA-F]{64}|[0-9a-fA-F]{128}|\\$[0-9a-zA-Z]{1,10}\\$.{10,})$")

    private fun root(body: String): JsonObject = try { Json.parseToJsonElement(body) as? JsonObject } catch (_: Exception) { null }
        ?: throw HttpException(502, "LeakCheck sent an unexpected response")

    fun quota(body: String): Int? = runCatching { (root(body)["quota"] as? JsonPrimitive)?.intOrNull }.getOrNull()

    fun parse(body: String, email: String): List<RevealedLeak> {
        val root = root(body)
        if ((root["success"] as? JsonPrimitive)?.booleanOrNull != true) {
            val error = (root["error"] as? JsonPrimitive)?.contentOrNull
            if (error.equals("Not found", ignoreCase = true)) return emptyList()
            throw HttpException(400, "LeakCheck: ${error ?: "unknown error"}")
        }
        val rows = root["result"] as? JsonArray ?: throw HttpException(502, "LeakCheck sent an unexpected response")
        val groups = linkedMapOf<Pair<String, String?>, LinkedHashMap<Pair<String, String>, RevealedValue>>()
        rows.filterIsInstance<JsonObject>().forEach { row ->
            // A row that names a different address is somebody else's record.
            val owners = texts(row["email"])
            if (owners.isNotEmpty() && owners.none { it.equals(email.trim(), ignoreCase = true) }) return@forEach
            val src = row["source"]
            val obj = src as? JsonObject
            val name = texts(obj?.get("name") ?: (src as? JsonPrimitive)).firstOrNull() ?: "Unknown source"
            val date = texts(obj?.get("breach_date") ?: obj?.get("date")).firstOrNull()
            val into = groups.getOrPut(name to date) { linkedMapOf() }
            row.forEach { (key, element) ->
                if (key.lowercase() !in skipped) texts(element).forEach { v -> value(key.lowercase(), v).let { into.putIfAbsent(it.label to it.value, it) } }
            }
        }
        return groups.map { (k, v) -> RevealedLeak(k.first, k.second, v.values.sortedBy { rank(it) }) }
            .sortedWith(compareByDescending<RevealedLeak> { it.hasPassword }.thenByDescending { it.date.orEmpty() }.thenBy { it.source })
    }

    private fun rank(v: RevealedValue) = when { v.label == PASSWORD -> 0; v.label == HASH -> 1; v.secret -> 2; else -> 3 }

    private fun value(key: String, v: String): RevealedValue = when {
        key in hashFields || (key in passwordFields && hashLike.matches(v)) -> RevealedValue(HASH, v, secret = true, note = HASH_NOTE)
        key in passwordFields -> RevealedValue(PASSWORD, v, secret = true)
        else -> RevealedValue(label(key), v, secret = secretField.containsMatchIn(key))
    }

    private fun label(key: String) = when (key) {
        "ip" -> "IP address"; "dob" -> "Date of birth"; "zip" -> "ZIP"; "ssn" -> "SSN"
        else -> key.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    /** The text of a value, or of each value in a list. Nested objects are ignored. */
    private fun texts(e: JsonElement?): List<String> = when (e) {
        null, JsonNull -> emptyList()
        is JsonPrimitive -> listOfNotNull(e.contentOrNull?.takeIf { it.isNotBlank() })
        is JsonArray -> e.flatMap { if (it is JsonPrimitive) texts(it) else emptyList() }
        is JsonObject -> emptyList()
    }
}
