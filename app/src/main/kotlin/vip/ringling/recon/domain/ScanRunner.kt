package vip.ringling.recon.domain

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.launch

/** Runs every source that supports the input type in parallel, streaming events as they happen. */
@Singleton
class ScanRunner @Inject constructor(private val sources: Set<@JvmSuppressWildcards OsintSource>) {

    fun modulesFor(type: InputType): List<ModuleId> =
        sources.filter { type in it.supportedInputTypes }.map { it.id }.sortedBy { it.ordinal }

    fun events(input: ScanInput, enabled: Set<ModuleId>? = null): Flow<ScanEvent> = channelFlow {
        val targets = sources.filter { input.type in it.supportedInputTypes && (enabled == null || it.id in enabled) }
        targets.forEach { send(ScanEvent.Started(it.id)) }
        targets.forEach { source ->
            launch {
                val started = System.currentTimeMillis()
                val health = vip.ringling.recon.data.net.SourceHealth
                try {
                    source.run(input).collect { send(ScanEvent.Found(it)) }
                    health.record(source.id.label, "Completed", started)
                    send(ScanEvent.Finished(source.id))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    health.record(source.id.label, "Failed · check source availability and settings", started, true)
                    send(ScanEvent.Failed(source.id, e.message ?: e.javaClass.simpleName))
                }
            }
        }
    }

    /** Folds [events] into progressively complete [ScanSession] snapshots. */
    fun session(input: ScanInput, enabled: Set<ModuleId>? = null): Flow<ScanSession> =
        events(input, enabled).runningFold(ScanSession(input)) { s, e -> s.apply(e) }
}

fun ScanSession.apply(e: ScanEvent): ScanSession = when (e) {
    is ScanEvent.Started -> copy(statuses = statuses + (e.module to ModuleStatus.RUNNING))
    is ScanEvent.Found -> copy(
        // The pin checks compare registry records with each other, so only a new record can change their outcome.
        findings = if (e.finding.module != ModuleId.REGISTRY) findings + e.finding else flagApproximate(dropMislocated(findings + e.finding, e.finding)),
    )
    is ScanEvent.Finished -> copy(statuses = statuses + (e.module to ModuleStatus.DONE))
    is ScanEvent.Failed -> copy(
        statuses = statuses + (e.module to ModuleStatus.FAILED),
        errors = errors + (e.module to e.message),
    )
}

const val APPROXIMATE_TAG = "Approximate location"

/**
 * Different street addresses sharing identical coordinates means the registry's geocoder fell back to a town or city centre for them.
 * (Several people at the SAME address, or in different units of one building, legitimately share coordinates, so that is not flagged.)
 */
private val unitSuffix = Regex("""\s*,?\s*(?:#\s*|\b(?:apt|apartment|unit|ste|suite|lot|trlr|spc|space|rm|room|bldg)\b\.?\s*#?\s*)[a-z0-9-]+""")

private fun flagApproximate(all: List<Finding>): List<Finding> {
    val registry = all.filter { it.module == ModuleId.REGISTRY && it.geo != null }
    val approx = registry.groupBy { it.geo }.filter { (_, g) -> g.size >= 2 && g.map { it.detail.lineSequence().first().lowercase().replace(unitSuffix, "").trim() }.distinct().size >= 2 }.values.flatten().map { it.id }.toSet()
    if (approx.isEmpty()) return all
    return all.map { f ->
        if (f.id !in approx || APPROXIMATE_TAG in f.tags) f
        else {
            val lines = f.detail.lines()
            val note = "Map pin is approximate: the registry could not place this exact address, so it shows a town or city centre."
            f.copy(tags = f.tags + APPROXIMATE_TAG, detail = (listOf(lines.first(), note) + lines.drop(1)).joinToString("\n"))
        }
    }
}

/** A registry record whose coordinates are far from all the others in the same search was geocoded to the wrong place: keep the record, drop the bad pin. */
private fun dropMislocated(all: List<Finding>, added: Finding): List<Finding> {
    if (added.module != ModuleId.REGISTRY || added.geo == null) return all
    val bad = Geo.outliers(all.filter { it.module == ModuleId.REGISTRY }.mapNotNull { it.geo })
    if (bad.isEmpty()) return all
    return all.map { if (it.module == ModuleId.REGISTRY && it.geo in bad) it.copy(geo = null, tags = it.tags + "Location unverified") else it }
}
