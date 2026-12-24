package vip.ringling.recon.domain

/** One saved scan of a target and how it differs from the one before it. */
data class HistoryStep(
    val recordId: String,
    val ts: Long,
    val risk: Int,
    /** Null for the first saved scan. */
    val delta: Int?,
    val appeared: List<String>,
    /** Listed by the scan before and not by this one. Empty when a source failed this time: its findings would only look gone. */
    val missing: List<String>,
    /** A source failed in this scan. */
    val incomplete: Boolean,
    /** A source failed in the scan before, so what appeared here may have been there all along. */
    val afterIncomplete: Boolean,
) {
    val first: Boolean get() = delta == null
    val changed: Boolean get() = !first && (delta != 0 || appeared.isNotEmpty() || missing.isNotEmpty())
}

/** Every saved scan of one target, newest first. Pure: derived only from the saved findings, with no guessed causes. */
data class TargetHistory(val input: ScanInput, val steps: List<HistoryStep>) {
    /** Oldest first, for the chart. */
    val risks: List<Int> get() = steps.asReversed().map { it.risk }
    val latest: HistoryStep? get() = steps.firstOrNull()
    val highest: Int get() = steps.maxOfOrNull { it.risk } ?: 0
    val total: Int? get() = if (steps.size < 2) null else steps.first().risk - steps.last().risk

    companion object {
        fun build(input: ScanInput, records: List<ScanRecord>): TargetHistory {
            if (input.type.countsOnly) return TargetHistory(input, emptyList())
            val mine = records.filter { it.input.type == input.type && it.input.raw.trim().equals(input.raw.trim(), ignoreCase = true) }.sortedBy { it.timestampMillis }
            val steps = mine.mapIndexed { i, now ->
                val prev = mine.getOrNull(i - 1)
                val cur = now.findings.filter { it.scorable }
                val before = prev?.findings?.filter { it.scorable }.orEmpty()
                val curIds = cur.mapTo(HashSet()) { it.id }; val beforeIds = before.mapTo(HashSet()) { it.id }
                val incomplete = now.failed
                HistoryStep(
                    now.id, now.timestampMillis, now.risk, prev?.let { now.risk - it.risk },
                    appeared = if (prev == null) emptyList() else cur.filter { it.id !in beforeIds }.sortedByDescending { it.severity.ordinal }.map { it.title },
                    missing = if (incomplete) emptyList() else before.filter { it.id !in curIds }.map { it.title },
                    incomplete = incomplete, afterIncomplete = prev?.failed == true,
                )
            }
            return TargetHistory(input, steps.asReversed())
        }

        private val ScanRecord.failed: Boolean get() = findings.any { it.id.endsWith("-error") }
    }
}
