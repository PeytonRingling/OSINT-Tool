package vip.ringling.recon.domain

/** One saved login from a password manager's export. Not a data class, so its password can never be printed by accident. */
class SavedLogin(val site: String, val url: String, val user: String, val password: String)

/** Reads the CSV that browsers and password managers export. Everything stays in memory. */
object PasswordExport {
    class NotAnExport(message: String) : Exception(message)

    private val passwordNames = listOf("password", "login_password", "passwort", "contraseña", "mot de passe")
    private val urlNames = listOf("url", "login_uri", "website", "web site", "login_url", "urls")
    private val titleNames = listOf("name", "title", "account", "display name")
    private val userNames = listOf("username", "login_username", "login", "user", "email", "login name")

    /** Chrome, Edge, Firefox, Safari, Bitwarden, 1Password, LastPass, Dashlane, KeePassXC and Proton Pass all name their columns in the first row. */
    fun parse(text: String): List<SavedLogin> {
        val rows = rows(text.removePrefix("\uFEFF"))
        val header = rows.firstOrNull()?.map { it.trim().lowercase() } ?: throw NotAnExport("The file is empty.")
        fun column(names: List<String>) = names.firstNotNullOfOrNull { n -> header.indexOf(n).takeIf { it >= 0 } }
        val password = column(passwordNames) ?: throw NotAnExport("This isn't a password export: it has no password column. Export as CSV and try again.")
        val url = column(urlNames); val title = column(titleNames); val user = column(userNames); val email = header.indexOf("email").takeIf { it >= 0 }
        return rows.drop(1).mapNotNull { r ->
            fun cell(i: Int?) = i?.let(r::getOrNull)?.trim().orEmpty()
            // Not trimmed: a space can be part of a password.
            val pw = r.getOrNull(password).orEmpty()
            if (pw.isEmpty()) return@mapNotNull null
            val link = cell(url).split(',', ' ', '\n').firstOrNull { it.isNotBlank() }.orEmpty()
            val host = host(link)
            SavedLogin(host ?: cell(title).ifEmpty { "Unnamed login" }, if (host != null) "https://$host" else "", cell(user).ifEmpty { cell(email) }, pw)
        }
    }

    private fun host(url: String): String? {
        if (url.startsWith("android://", true)) return null
        val h = url.substringAfter("://").substringBefore('/').substringBefore('?').substringAfterLast('@').substringBefore(':').lowercase().removePrefix("www.")
        return h.takeIf { '.' in it && it.none(Char::isWhitespace) }
    }

    /** RFC 4180: quoted cells may hold commas, line breaks and doubled quotes. */
    internal fun rows(text: String): List<List<String>> {
        val out = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        fun endCell() { row += cell.toString(); cell.clear() }
        fun endRow() { endCell(); if (row.size > 1 || row[0].isNotEmpty()) out += row; row = mutableListOf() }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                quoted && c == '"' -> quoted = false
                quoted -> cell.append(c)
                c == '"' && cell.isEmpty() -> quoted = true
                c == ',' -> endCell()
                c == '\r' && text.getOrNull(i + 1) == '\n' -> Unit
                c == '\n' || c == '\r' -> endRow()
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return out
    }
}

/** A saved login with its password reduced to a hash and a verdict, so the password itself can be let go of right after reading. */
class AuditLogin(val site: String, val url: String, val user: String, internal val hash: String, val weak: String?)

/** Logins that share one password. [seen] is how often it appears in breaches: null when that couldn't be checked. */
class PasswordGroup(val logins: List<AuditLogin>, val seen: Long?)

data class AuditReport(
    val total: Int,
    /** Passwords found in breaches, most seen first. */
    val leaked: List<PasswordGroup>,
    /** One password on two or more different sites. */
    val reused: List<PasswordGroup>,
    val weak: List<AuditLogin>,
    /** Logins whose password couldn't be looked up. They are not counted as fine. */
    val unchecked: Int,
    val fine: Int,
) {
    val leakedLogins: Int get() = leaked.sumOf { it.logins.size }
    val reusedLogins: Int get() = reused.sumOf { it.logins.size }
}

object PasswordAudit {
    fun reduce(logins: List<SavedLogin>, hash: (String) -> String): List<AuditLogin> =
        logins.map { AuditLogin(it.site, it.url, it.user, hash(it.password), weakness(it.password)) }

    /** Why a password is easy to guess, or null. Being in a breach is reported on its own. */
    fun weakness(p: String): String? = when {
        p.toSet().size <= 2 -> "One or two characters, repeated"
        p.all { it.isDigit() } && p.length < 16 -> "Only digits"
        p.length < 10 -> "Only ${p.length} characters"
        else -> null
    }

    /** [seen] maps a password hash to how often it was breached; a hash that is missing couldn't be checked. */
    fun report(logins: List<AuditLogin>, seen: Map<String, Long>): AuditReport {
        val groups = logins.groupBy { it.hash }.map { (h, l) -> PasswordGroup(l, seen[h]) }
        val (reused, single) = groups.partition { g -> g.logins.map(::service).distinct().size > 1 }
        return AuditReport(
            total = logins.size,
            leaked = groups.filter { (it.seen ?: 0) > 0 }.sortedByDescending { it.seen },
            reused = reused.sortedByDescending { it.logins.size },
            weak = logins.filter { it.weak != null }.sortedBy { it.site },
            unchecked = groups.filter { it.seen == null }.sumOf { it.logins.size },
            fine = single.filter { it.seen == 0L }.flatMap { it.logins }.count { it.weak == null },
        )
    }

    /** accounts.example.com and www.example.com are one service: sharing a password between them is not reuse. */
    private fun service(l: AuditLogin) = if (l.url.isEmpty()) l.site.lowercase() else DomainNames.registrable(l.site)
}
