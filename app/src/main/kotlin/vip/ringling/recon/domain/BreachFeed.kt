package vip.ringling.recon.domain

import java.time.Instant

/** A breach from Have I Been Pwned's public list, not tied to anyone. */
data class PublicBreach(
    val name: String, val title: String, val domain: String,
    /** When HIBP published it (epoch millis), 0 when unknown. */
    val addedMillis: Long,
    val finding: Finding,
)

/** An account or domain from a saved scan that belongs to a breached service. */
data class FeedMatch(val target: String, val what: String)

data class FeedRow(val breach: PublicBreach, val matches: List<FeedMatch>, /** E-mails whose saved scan already lists this breach. */ val inResults: List<String>)

data class BreachFeed(
    /** Breached services the saved scans show an account on, newest first. */
    val yours: List<FeedRow>,
    val latest: List<FeedRow>,
    /** E-mails last scanned before the newest breach was published, so their results can't include it. */
    val stale: List<String>,
    /** The whole list, newest first, for searching. */
    val all: List<FeedRow> = latest,
) {
    /** Every listed breach whose name, address or kind of leaked data contains all words of [query]. */
    fun search(query: String): List<FeedRow> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return all.filter { r ->
            val text = (listOf(r.breach.title, r.breach.name, r.breach.domain) + r.breach.finding.tags).joinToString("\n").lowercase()
            words.all { it in text }
        }
    }

    /** Breaches published after [since] at a service where a saved scan found an account. */
    fun newSince(since: Long): List<FeedRow> = yours.filter { it.breach.addedMillis > since }
}

/** Compares the public breach list with what saved scans found. Pure: the list is downloaded whole and nothing about the user is sent. */
object BreachFeedBuilder {
    private const val LATEST = 40
    private const val PREFIX = "BREACH-hibp-"

    /** Its pages are copies of other sites, so a hit there isn't an account on it. */
    private const val ARCHIVE = "archive.org"

    fun build(all: List<PublicBreach>, records: List<ScanRecord>): BreachFeed {
        val latestScans = records.filter { !it.input.type.countsOnly }
            .groupBy { it.input.type to it.input.raw.trim().lowercase() }.values.map { l -> l.maxBy { it.timestampMillis } }
        val byHost = mutableMapOf<String, MutableSet<FeedMatch>>(); val byTitle = mutableMapOf<String, MutableSet<FeedMatch>>()
        val listed = mutableMapOf<String, MutableSet<String>>()
        latestScans.forEach { r ->
            if (r.input.type == InputType.DOMAIN) byHost.getOrPut(DomainNames.registrable(r.input.raw)) { linkedSetOf() } += FeedMatch(r.input.raw, "domain you scanned")
            r.findings.forEach { f ->
                if (f.module == ModuleId.BREACH && f.id.startsWith(PREFIX)) listed.getOrPut(f.id.removePrefix(PREFIX)) { linkedSetOf() } += r.input.raw
                if (f.module == ModuleId.IDENTITY && f.scorable && f.severity != Severity.CLEAN) {
                    val m = FeedMatch(r.input.raw, "${f.title} account")
                    host(f.url)?.let(DomainNames::registrable)?.takeIf { it != ARCHIVE }?.let { byHost.getOrPut(it) { linkedSetOf() } += m }
                    byTitle.getOrPut(f.title.trim().lowercase()) { linkedSetOf() } += m
                }
            }
        }
        fun row(b: PublicBreach): FeedRow {
            val byDomain = if (b.domain.isBlank()) emptySet() else byHost[DomainNames.registrable(b.domain)].orEmpty()
            return FeedRow(b, (byDomain + byTitle[b.title.trim().lowercase()].orEmpty()).toList(), listed[b.name].orEmpty().toList())
        }
        val rows = all.sortedByDescending { it.addedMillis }.map(::row)
        val newest = rows.firstOrNull()?.breach?.addedMillis ?: 0
        return BreachFeed(
            yours = rows.filter { it.matches.isNotEmpty() }, latest = rows.take(LATEST),
            stale = latestScans.filter { it.input.type == InputType.EMAIL && it.timestampMillis < newest }.map { it.input.raw },
            all = rows,
        )
    }

    private fun host(url: String?): String? = url?.let { runCatching { java.net.URI(it).host }.getOrNull() }?.takeIf { it.isNotBlank() }

    fun parseAdded(iso: String): Long = runCatching { Instant.parse(iso).toEpochMilli() }.getOrDefault(0)
}
