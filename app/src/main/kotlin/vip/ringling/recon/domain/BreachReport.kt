package vip.ringling.recon.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

data class BreachEvidence(
    val finding: Finding, val provider: String, val name: String, val date: String,
    val fields: Set<String>, val confidence: String, val compilation: Boolean = false,
    val matched: Boolean = false,
) {
    val identity = name.trim().lowercase().removePrefix("www.") + "|" + date
}

data class BreachEvent(val reports: List<BreachEvidence>, val fresh: Boolean, val added: Set<String>) {
    val first = reports.first()
    val fields = reports.flatMap { it.fields }.toSortedSet()
    val changed = fresh || added.isNotEmpty()

    // Scope remediation to the target and the exposed categories. Only its digest goes to DataStore.
    fun tracking(input: ScanInput) = Finding(
        "review-" + first.identity, ModuleId.BREACH, input.type.name + "|" + input.raw.trim().lowercase(),
        fields.joinToString(), Severity.INFO,
    )
}

data class BreachReport(
    val events: List<BreachEvent>, val combined: Set<String>, val addedCombined: Set<String>,
    val score: Int, val comparable: Boolean,
) {
    val changes = events.count { it.changed } + if (addedCombined.isEmpty()) 0 else 1
    val categories = (events.flatMap { it.fields } + combined).toSortedSet()
}

object BreachReports {
    private val displayDate = DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.ENGLISH)
    private fun date(value: String?): String {
        val s = value.orEmpty()
        return runCatching {
            when (s.length) {
                4 -> java.time.Year.parse(s).toString()
                7 -> YearMonth.parse(s).toString()
                else -> if (s.firstOrNull()?.isDigit() == true) LocalDate.parse(s.take(10)).toString()
                    else LocalDate.parse(s, displayDate).toString()
            }
        }.getOrDefault("")
    }

    private fun field(raw: String) = when (val s = raw.lowercase().trim().replace('_', ' ')) {
        "password", "pass", "passwords" -> "Passwords"
        "password hash", "passwordhash", "hash", "passhash", "hashed password" -> "Password hashes"
        "email", "email address", "email addresses" -> "Email addresses"
        "username", "usernames", "login" -> "Usernames"
        "phone", "phone number", "phone numbers" -> "Phone numbers"
        "dob", "date of birth", "birthdate", "dates of birth" -> "Dates of birth"
        "address", "physical addresses" -> "Physical addresses"
        "ip", "ip addresses" -> "IP addresses"
        "ssn" -> "Social security numbers"
        else -> s.replaceFirstChar { it.uppercase() }
    }

    private fun Finding.value(label: String) = facts.firstOrNull { it.label == label }?.value

    // Older scans only stored the formatted source rows, capped at 60.
    private fun Finding.sources(): List<LeakDetail> = leaks.ifEmpty {
        facts.dropWhile { it.label != "Endpoint" }.drop(1).filterNot {
            it.label == "Queries left" || it.label.startsWith("…")
        }.map { fact ->
            val parts = fact.value.split(" · ")
            val flags = parts.last().split(", ")
            val fields = parts.getOrNull(1)?.takeUnless {
                it == "fields not listed" || it.split(", ").all { flag -> flag in listOf("combo list", "unverified", "no password") }
            }?.split(", ").orEmpty()
            LeakDetail(fact.label, parts.first(), fields, "unverified" in flags, "combo list" in flags)
        }
    }

    private class Snapshot(findings: List<Finding>) {
        val checked = mutableSetOf<String>()
        val combined = sortedSetOf<String>()
        val rows = buildList {
            for (f in findings) {
                when {
                    f.id == "BREACH-hibp-none" -> checked.add("HIBP")
                    f.id.startsWith("BREACH-hibp-") && f.value("Breach date") != null -> {
                        checked.add("HIBP")
                        add(BreachEvidence(f, "HIBP", f.title.substringBeforeLast(" · "), date(f.value("Breach date")),
                            f.tags.map(::field).toSet(), if (f.value("Verified") == "Yes") "Verified" else "Unverified"))
                    }
                    f.id == "BREACH-leakcheck" -> {
                        checked.add("LeakCheck")
                        if (f.severity == Severity.CLEAN) continue
                        val public = f.value("Endpoint")?.startsWith("Public") == true
                        val sources = f.sources()
                        if (public || sources.none { it.fields.isNotEmpty() }) combined.addAll(f.tags.map(::field))
                        for (s in sources.ifEmpty { listOf(LeakDetail("Unknown source", null, emptyList())) }) {
                            add(BreachEvidence(f, "LeakCheck", s.name, date(s.date),
                                if (public) emptySet() else s.fields.map(::field).toSet(),
                                if (s.unverified) "Unverified" else "Verification unspecified",
                                s.compilation, s.queryMatched))
                        }
                    }
                }
            }
        }
    }

    fun build(findings: List<Finding>, previous: List<Finding>?, today: LocalDate = LocalDate.now()): BreachReport {
        val now = Snapshot(findings)
        val old = Snapshot(previous.orEmpty())
        val prior = old.rows.groupBy { it.identity }
        val events = now.rows.groupBy { it.identity }.map { (key, reports) ->
            val before = prior[key].orEmpty()
            val comparable = reports.filter { it.provider in old.checked }
            val fresh = before.isEmpty() && comparable.isNotEmpty()
            val added = comparable.flatMap { report ->
                val same = before.filter { it.provider == report.provider }
                if (same.none { it.fields.isNotEmpty() }) emptySet()
                else report.fields - same.flatMap { it.fields }.toSet()
            }.toSet()
            BreachEvent(reports, fresh, added)
        }.sortedByDescending { it.first.date }
        val fields = events.flatMap { it.fields } + now.combined
        val sensitivity = when {
            fields.any { it in setOf("Passwords", "Password hashes", "Auth tokens", "Historical passwords") } -> 60
            fields.any(BreachSeverity::isExposedClass) -> 45
            fields.isNotEmpty() -> 20
            else -> 0
        }
        val recent = events.any {
            val month = it.first.date.take(7)
            month >= YearMonth.from(today.minusYears(2)).toString() && month <= YearMonth.from(today).toString()
        }
        val frequency = events.count { e -> e.reports.any { !it.compilation } }.coerceAtMost(5)
        val added = if (old.combined.isEmpty()) emptySet() else now.combined - old.combined
        return BreachReport(events, now.combined, added, sensitivity + frequency * 4 + if (recent) 20 else 0,
            now.checked.intersect(old.checked).isNotEmpty())
    }
}
