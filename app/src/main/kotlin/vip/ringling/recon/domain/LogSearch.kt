package vip.ringling.recon.domain

/** A finding from a target's latest saved scan that matches a search. [snippet] shows where, when the title doesn't. */
data class LogHit(val recordId: String, val input: ScanInput, val finding: Finding, val snippet: String?)

data class LogHits(val query: String = "", val shown: List<LogHit> = emptyList(), val total: Int = 0)

/** Searches inside saved results. Areas and names are never saved, so they can't show up here. */
object LogSearch {
    const val MIN = 2
    private const val MAX = 40

    fun find(records: List<ScanRecord>, query: String): LogHits {
        val q = query.trim().lowercase()
        if (q.length < MIN) return LogHits(q)
        val words = q.split(Regex("\\s+"))
        val all = records.filter { !it.input.type.countsOnly }
            .groupBy { it.input.type to it.input.raw.trim().lowercase() }.values.map { l -> l.maxBy { it.timestampMillis } }
            .sortedByDescending { it.timestampMillis }
            // Links, notes and failed lookups aren't results; the profile that sums up accounts is.
            .flatMap { r -> r.findings.filter { it.scorable || it.id.endsWith("-profile") }.matching(q).map { f -> LogHit(r.id, r.input, f, snippet(f, words)) } }
            .sortedByDescending { it.finding.severity.ordinal }
        return LogHits(q, all.take(MAX), all.size)
    }

    private fun snippet(f: Finding, words: List<String>): String? {
        val missing = words.filter { it !in f.title.lowercase() }
        if (missing.isEmpty()) return null
        return (f.facts.map { "${it.label}: ${it.value}" } + f.detail.lines() + f.tags).firstOrNull { l -> missing.any { it in l.lowercase() } }?.replace('\n', ' ')?.trim()
    }
}
