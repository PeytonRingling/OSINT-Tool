package vip.ringling.recon.domain

/** A plain-English read-out of a scan: one headline sentence, supporting points and the first thing to do. Templated on-device from the findings, nothing is sent anywhere. */
data class Briefing(val headline: String, val points: List<String>, val firstStep: String?, /** How much each other source found. For reports: the screen's map already shows it. */ val modules: List<String> = emptyList())

object BriefingBuilder {
    private fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

    fun build(type: InputType?, findings: List<Finding>, ran: Collection<ModuleId>): Briefing {
        // A source that looked and found nothing is not something this target "has".
        val scored = findings.filter { it.scorable && it.severity != Severity.CLEAN }
        val exposed = scored.count { it.severity == Severity.EXPOSED }
        val breaches = scored.filter { it.module == ModuleId.BREACH && it.id != Exposure.PASTES_ID }
        val points = mutableListOf<String>()
        val events = Exposure.timeline(findings)
        if (breaches.isNotEmpty()) {
            val hot = breaches.count { it.severity == Severity.EXPOSED }
            val span = if (events.size >= 2) " from ${events.first().year} to ${events.last().year}" else events.firstOrNull()?.let { " in ${it.year}" }.orEmpty()
            points += "Appears in ${plural(breaches.size, "data breach", "data breaches")}$span" + if (hot > 0) "; $hot exposed passwords, financial, ID or contact details." else "; none exposed passwords or financial details."
            events.lastOrNull()?.let { points += "Most recent: ${it.title.substringBefore(" ·")} (${monthName(it.month)} ${it.year})." }
        }
        val modules = mutableListOf<String>()
        val other = scored.filter { it.module != ModuleId.BREACH }.groupBy { it.module }.entries.sortedByDescending { e -> e.value.count { it.severity == Severity.EXPOSED } * 100 + e.value.size }
        other.take(4).forEach { (m, list) ->
            val hot = list.count { it.severity == Severity.EXPOSED }
            modules += "${Exposure.label(m).lowercase().replaceFirstChar { it.uppercase() }}: ${plural(list.size, "finding")}" + if (hot > 0) ", $hot flagged as exposed." else "."
        }
        val failed = findings.count { it.id.endsWith("-error") }
        if (failed > 0) points += "${plural(failed, "source")} couldn't be reached, so this picture may be incomplete."
        val what = type?.label?.lowercase() ?: "target"
        val headline = when {
            scored.isEmpty() && ran.isNotEmpty() -> "Nothing exposed was found for this $what by the sources that ran."
            exposed > 0 -> "This $what has ${plural(exposed, "exposed finding")}" + (if (scored.size > exposed) " and ${scored.size - exposed} for information" else "") + ". Act on the exposed ones first."
            else -> "This $what shows ${plural(scored.size, "finding")}, none of them flagged as exposed."
        }
        return Briefing(headline, points, Exposure.fixFirst(findings).firstOrNull()?.let { step ->
            // A step named after a finding is something to look at, not an instruction.
            if (scored.any { it.id in step.findingIds && it.title == step.title }) "look at \u201c${step.title}\u201d" else "${step.title}: ${step.detail}"
        }, modules)
    }

    private fun monthName(m: Int) = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")[(m - 1).coerceIn(0, 11)]
}
