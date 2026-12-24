package vip.ringling.recon.domain

/** One place a detail turned up, with the saved finding that says so. */
data class DataSpot(val input: ScanInput, val recordId: String, val finding: Finding, val where: String, /** ISO date or part of one; empty when unknown. */ val date: String = "")

data class LeakedKind(val name: String, val risky: Boolean, val spots: List<DataSpot>) {
    val places: Int get() = spots.map { it.where.lowercase() to it.date }.distinct().size
    val latestYear: String? get() = spots.maxOfOrNull { it.date }?.take(4)?.takeIf { it.isNotEmpty() }
}

data class PublicValue(val value: String, val spots: List<DataSpot>)
data class PublicKind(val label: String, val values: List<PublicValue>)

/** [targets] is every target that could be picked, whichever ones [leaked] and [public] cover. */
data class ExposureProfile(val targets: List<ScanInput>, val leaked: List<LeakedKind>, val public: List<PublicKind>)

/**
 * Turns the latest scan of each target around: instead of "this breach held these details", which details are out, and where.
 * Pure: it reads what scans already stored and contacts nobody.
 */
object ExposureProfiles {
    private const val UNLISTED = "LeakCheck, source not listed"
    private val publicLabels = listOf("Name", "Email", "Location", "Company", "Website", "Bio")

    /** [only] narrows it to one target. [hidden] targets are not the user's; an account in [closed] is no longer theirs. */
    fun build(records: List<ScanRecord>, only: ScanInput? = null, hidden: Set<ScanInput> = emptySet(), closed: Set<Pair<ScanInput, String>> = emptySet()): ExposureProfile {
        fun key(i: ScanInput) = i.type to i.raw.trim().lowercase()
        val hiddenKeys = hidden.map(::key).toSet(); val closedKeys = closed.map { (i, site) -> key(i) to site }.toSet()
        val latest = records.filter { !it.input.type.countsOnly && it.input.type != InputType.IMAGE && key(it.input) !in hiddenKeys }
            .groupBy { key(it.input) }.values.map { l -> l.maxBy { it.timestampMillis } }
        val used = if (only == null) latest else latest.filter { key(it.input) == key(only) }

        val leaked = used.flatMap { r ->
            val report = BreachReports.build(r.findings, null)
            val listed = report.events.flatMap { e -> e.reports.flatMap { row -> row.fields.map { it to DataSpot(r.input, r.id, row.finding, row.name, row.date) } } }
            val source = r.findings.firstOrNull { it.id == "BREACH-leakcheck" }
            listed + if (source == null) emptyList() else report.combined.map { it to DataSpot(r.input, r.id, source, UNLISTED) }
        }.groupBy({ it.first }, { it.second }).map { (name, spots) ->
            // The same breach reported by two providers is one place.
            LeakedKind(name, risky(name), spots.distinctBy { Triple(key(it.input), it.where.lowercase(), it.date) }.sortedByDescending { it.date })
        }.sortedWith(compareByDescending<LeakedKind> { it.risky }.thenByDescending { it.places }.thenBy { it.name })

        val facts = used.flatMap { r ->
            r.findings.filter { it.module == ModuleId.IDENTITY && it.scorable && (key(r.input) to it.title) !in closedKeys }
                .flatMap { f -> f.facts.filter { it.label in publicLabels && it.value.isNotBlank() }.map { Triple(it.label, it.value.trim(), DataSpot(r.input, r.id, f, f.title)) } }
        }
        val public = publicLabels.mapNotNull { label ->
            val values = facts.filter { it.first == label }.groupBy { it.second.lowercase() }.values
                .map { l -> PublicValue(l.first().second, l.map { it.third }.distinctBy { it.where to it.input }) }.sortedByDescending { it.spots.size }
            PublicKind(label, values).takeIf { values.isNotEmpty() }
        }
        return ExposureProfile(latest.map { it.input }.sortedBy { it.raw.lowercase() }, leaked, public)
    }

    private fun risky(name: String) = BreachSeverity.isExposedClass(name) || name == "Password hashes"
}
