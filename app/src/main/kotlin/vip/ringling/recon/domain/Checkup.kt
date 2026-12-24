package vip.ringling.recon.domain

import vip.ringling.recon.domain.Exposure.issue

/** One finding a fix would settle, with the saved scan it came from. */
data class FixItem(val input: ScanInput, val recordId: String, val finding: Finding) {
    val target: String get() = input.raw
}

/** One action that would improve several targets at once. */
data class CheckupFix(
    val title: String, val detail: String, val targets: List<String>, val urgent: Boolean,
    val items: List<FixItem> = emptyList(),
    /** False for advice that covers several breaches: it goes away once those are dealt with, so it has no tick of its own. */
    val closable: Boolean = true,
)

data class Checkup(
    val targetCount: Int, val worstRisk: Int, val exposedTotal: Int, val fixes: List<CheckupFix>,
    /** Fixes whose findings are all marked handled. */
    val done: List<CheckupFix> = emptyList(),
) {
    /** Share of the closable fixes that are done, 0..1. */
    val progress: Float get() { val open = fixes.count { it.closable }; return if (open + done.size == 0) 0f else done.size / (open + done.size).toFloat() }
}

/**
 * The "action plan": looks at the LATEST saved scan of every target and ranks the fixes by how many targets each one helps.
 * Handled findings move to [Checkup.done]. Pure and on-device, built only from what the scans already stored.
 */
object CheckupBuilder {
    private fun passwordish(f: Finding) = f.tags.any { it.contains("password", ignoreCase = true) }

    fun build(records: List<ScanRecord>, isHandled: (FixItem) -> Boolean = { false }): Checkup? {
        val latest = records.filter { !it.input.type.countsOnly && it.input.type != InputType.IMAGE }
            .groupBy { it.input.type to it.input.raw.trim().lowercase() }.values.map { l -> l.maxBy { it.timestampMillis } }
        if (latest.isEmpty()) return null
        // Hashing every finding is the slow part, so it happens once per exposed finding.
        val (closed, open) = latest.flatMap { r -> r.findings.filter { it.scorable && it.severity == Severity.EXPOSED }.map { FixItem(r.input, r.id, it) } }.partition(isHandled)
        val fixes = mutableListOf<CheckupFix>()
        val stealer = open.filter { Exposure.hasStealerLogs(listOf(it.finding)) }
        if (stealer.isNotEmpty()) fixes += CheckupFix("Treat a device as compromised", "Stealer logs come from infected devices: scan them, then change every password.", stealer.targets(), urgent = true, items = stealer, closable = false)
        fixes += grouped(open)
        val pw = open.filter { it.finding.module == ModuleId.BREACH && passwordish(it.finding) }
        if (pw.isNotEmpty()) fixes += CheckupFix("Move key accounts to passkeys", "Passwords leaked for these targets; a passkey leaves nothing to steal.", pw.targets(), urgent = false, items = pw, closable = false)
        val ranked = fixes.sortedWith(compareByDescending<CheckupFix> { it.urgent }.thenByDescending { it.targets.size })
        val openKeys = open.map { it.finding.module to it.finding.title }.toSet()
        // The same breach still open for another target is not done.
        val done = grouped(closed.filter { it.finding.module to it.finding.title !in openKeys })
        return Checkup(latest.size, latest.maxOf { RiskScore.compute(it.findings) }, open.size, ranked, done)
    }

    private fun List<FixItem>.targets() = map { it.target }.distinct()

    /** The same breach or finding across several targets collapses into one fix. */
    private fun grouped(items: List<FixItem>): List<CheckupFix> = items.groupBy { it.finding.module to it.finding.title }.map { (key, hits) ->
        val f = hits.first().finding
        val pw = hits.any { passwordish(it.finding) }
        when {
            key.first == ModuleId.BREACH && pw -> CheckupFix("Change passwords from ${f.title}", "Passwords or hints were exposed. Use a unique password and turn on 2FA.", hits.targets(), urgent = false, items = hits)
            key.first == ModuleId.BREACH -> CheckupFix("Review details leaked by ${f.title}", "Sensitive details were exposed; watch for phishing that uses them.", hits.targets(), urgent = false, items = hits)
            else -> CheckupFix("Fix: ${f.title}", f.issue().take(160), hits.targets(), urgent = false, items = hits)
        }
    }
}
