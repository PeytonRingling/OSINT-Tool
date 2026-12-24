package vip.ringling.recon.domain

data class RegistryOffense(val text: String, val statute: String = "", val date: String = "", val place: String = "")

/** A registry record taken apart for display. Every line of the detail ends up in one of these, so nothing the registry said is dropped. */
data class RegistryRecord(
    val address: String, val status: String?, val lastRegistered: String?, val offenses: List<RegistryOffense>,
    /** Lines that fit nowhere else: what is missing, and how "multiple convictions" was worked out. */
    val notes: List<String>,
)

private val STATUTE = Regex("[0-9]{1,3}-[0-9][0-9A-Za-z.()-]*")
private val OFFENSE_DATE = Regex("[A-Z][a-z]{2} \\d{1,2}, \\d{4}|\\d{1,2}/\\d{1,2}/\\d{4}|\\d{4}")
private val OFFENSE_COUNT = Regex("Offenses \\(\\d+\\):")

/** Null for anything that isn't a registrant's record. */
fun Finding.registryRecord(): RegistryRecord? {
    if (!isRegistryRecord) return null
    val lines = detail.lines().map { it.trim() }.filter { it.isNotEmpty() }
    var status: String? = null; var last: String? = null
    val offenses = mutableListOf<RegistryOffense>(); val notes = mutableListOf<String>()
    lines.drop(1).forEach { l ->
        when {
            l.startsWith("Status: ") || l.startsWith("Last registered: ") -> l.split(" \u00b7 ").forEach { p ->
                when {
                    p.startsWith("Status: ") -> status = p.removePrefix("Status: ")
                    p.startsWith("Last registered: ") -> last = p.removePrefix("Last registered: ")
                    else -> notes += p
                }
            }
            l.startsWith("\u2022 ") -> offenses += offense(l.removePrefix("\u2022 "))
            l.startsWith("Offense (as listed): ") -> offenses += offense(l.removePrefix("Offense (as listed): "))
            OFFENSE_COUNT.matches(l) -> Unit
            // The page shows the distance on its own.
            fromSearchMeters != null && l.endsWith(" from the searched address") -> Unit
            else -> notes += l
        }
    }
    return RegistryRecord(lines.firstOrNull().orEmpty(), status, last, offenses, notes)
}

/** "statute – description – date – place", where the registry can leave any part out. */
private fun offense(line: String): RegistryOffense {
    val parts = line.split(" \u2013 ").map { it.trim() }.filter { it.isNotEmpty() }
    val statute = parts.firstOrNull()?.takeIf { parts.size > 1 && STATUTE.matches(it) }.orEmpty()
    val rest = if (statute.isEmpty()) parts else parts.drop(1)
    val at = rest.indexOfLast { OFFENSE_DATE.matches(it) }
    if (at <= 0) return RegistryOffense(rest.joinToString(" \u2013 "), statute)
    return RegistryOffense(rest.take(at).joinToString(" \u2013 "), statute, rest[at], rest.drop(at + 1).joinToString(" \u2013 "))
}
