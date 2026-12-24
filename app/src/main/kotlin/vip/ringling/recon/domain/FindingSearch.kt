package vip.ringling.recon.domain

/** Findings whose title, detail, tags or facts contain every word of [query]. */
fun List<Finding>.matching(query: String): List<Finding> {
    val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return this
    return filter { f ->
        val text = buildString {
            append(f.title).append('\n').append(f.detail)
            f.tags.forEach { append('\n').append(it) }
            f.facts.forEach { append('\n').append(it.label).append(' ').append(it.value) }
        }.lowercase()
        words.all { it in text }
    }
}

/** Exposed first, then info, then clean; the order within each stays as it was. */
fun List<Finding>.riskiestFirst(): List<Finding> = sortedByDescending { it.severity.ordinal }
