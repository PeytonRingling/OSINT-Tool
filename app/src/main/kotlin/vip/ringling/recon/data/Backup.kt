package vip.ringling.recon.data

import androidx.room.withTransaction
import vip.ringling.recon.data.db.HistoryDb
import vip.ringling.recon.data.db.WatchEntity
import vip.ringling.recon.data.db.WatchEventEntity
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.InputDetector
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.ModuleId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import vip.ringling.recon.data.db.CaseFileEntity
import vip.ringling.recon.data.db.CaseNoteEntity
import vip.ringling.recon.data.db.CaseTargetEntity
import vip.ringling.recon.data.db.ScanEntity
import vip.ringling.recon.data.db.SnapshotEntity

@Serializable data class BScan(val id: String, val query: String, val type: String, val ts: Long, val findingsJson: String, val scoreVersion: Int)
@Serializable data class BSnap(val id: String, val type: String, val value: String, val ts: Long, val risk: Int, val exposed: Int, val info: Int, val findingIds: String)
@Serializable data class BTarget(val type: String, val value: String, val addedAt: Long)
@Serializable data class BNote(val text: String, val ts: Long)
@Serializable data class BCase(val id: String, val name: String, val createdAt: Long, val targets: List<BTarget>, val notes: List<BNote>, val tags: List<String> = emptyList())
@Serializable data class BWatch(
    val id: String, val raw: String, val type: String, val knownJson: String, val lastChecked: Long, val lastChange: Long,
)
@Serializable data class BAlert(val watchId: String, val raw: String, val type: String, val what: String, val items: String, val ts: Long, val seen: Boolean)
@Serializable data class BackupFile(
    val format: String, val version: Int = 1, val createdAt: Long, val scans: List<BScan>, val snapshots: List<BSnap>, val cases: List<BCase>, val watch: List<String>,
    val watches: List<BWatch>? = null,
    /** Added later. Older versions of the app skip both, so the file version stays the same. */
    val alerts: List<BAlert> = emptyList(),
    val progress: BProgress? = null,
) { companion object { const val FORMAT = "recon-backup" } }

const val MAX_BACKUP_BYTES = 16 * 1024 * 1024
class BackupLimit : Exception("Backup exceeds the 16 MiB limit.")

internal suspend fun readBackup(input: java.io.InputStream, limit: Int = MAX_BACKUP_BYTES): String {
    val result = java.io.ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (true) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val n = input.read(chunk)
        if (n < 0) break
        if (n > limit - result.size()) throw BackupLimit()
        result.write(chunk, 0, n)
    }
    return result.toString("UTF-8")
}

internal data class MatchingRows(
    val scans: Set<ScanEntity>, val snapshots: Set<SnapshotEntity>, val cases: Set<CaseFileEntity>,
    val targets: Set<CaseTargetEntity>, val notes: Set<CaseNoteEntity>, val watches: Set<WatchEntity>,
) {
    val count get() = scans.size + snapshots.size + cases.size + watches.size
}

class ReviewChanged(val updated: RestorePlan) : Exception("Local records changed. Review the updated backup preview.")

class RestorePlan internal constructor(
    internal val file: BackupFile, internal val watches: List<WatchEntity>,
    internal val matching: MatchingRows,
    val refreshed: Boolean = false,
) {
    val conflicts get() = matching.count
    val total get() = file.scans.size + file.snapshots.size + file.cases.size + watches.size
    val description get() = "${file.scans.size} scans, ${file.snapshots.size} log entries, ${file.cases.size} cases, ${watches.size} watches. " +
        "${total - conflicts} new, $conflicts matching IDs. Merge updates matching scans and case details, combines notes and targets, and keeps newer watch checks." +
        progress?.let { "\n\nAlso adds $it. Marks you made on this phone stay." }.orEmpty()

    private val progress: String? get() = listOfNotNull(
        file.progress?.size?.takeIf { it > 0 }?.let { if (it == 1) "1 done or clean-up mark" else "$it done and clean-up marks" },
        file.alerts.size.takeIf { it > 0 }?.let { if (it == 1) "1 watchlist alert" else "$it watchlist alerts" },
    ).takeIf { it.isNotEmpty() }?.joinToString(" and ")
}

data class ImportSummary(val scans: Int, val cases: Int, val watch: Int, val schedulingFailed: Boolean = false, /** The records are in, but the done and clean-up marks could not be saved. */ val marksFailed: Boolean = false)
class BackupExport(val contents: String, val skipped: Int)

/**
 * Local backup so a reinstall doesn't lose scans, cases and the watchlist. The file is written where the user chooses (system file picker).
 * It also carries what was marked done or decided in Clean up ([ProgressStore]).
 * It NEVER contains API keys, tokens, settings or which addresses are the user's own, and registry findings are not in it because they are never stored in the first place.
 * Exports are always passphrase-encrypted ([BackupCrypto]); import also reads older plaintext backups. Import merges (same ids are
 * overwritten, nothing is deleted).
 */
@Singleton
class BackupManager @Inject constructor(private val db: HistoryDb, private val progress: ProgressStore? = null) {
    private val scans = db.scans()
    private val snapshots = db.snapshots()
    private val caseDao = db.caseFiles()
    private val watch = db.watches()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private class ExportRows(
        val scans: List<ScanEntity>, val snapshots: List<SnapshotEntity>, val cases: List<CaseFileEntity>,
        val targets: List<CaseTargetEntity>, val notes: List<CaseNoteEntity>, val watches: List<WatchEntity>,
        val alerts: List<WatchEventEntity>,
    )

    internal suspend fun prepareExport(now: Long = System.currentTimeMillis()): BackupExport {
        var skipped = 0
        fun <T> valid(row: T, check: (T) -> Unit): T? = try {
            check(row)
            row
        } catch (_: IllegalArgumentException) {
            skipped++
            null
        }
        // Copy all the tables at one point in time. Validate and encrypt after releasing Room.
        val rows = db.withTransaction {
            ExportRows(scans.scanRows(), snapshots.snapshot(), caseDao.caseRows(), caseDao.targetRows(), caseDao.noteRows(), watch.snapshot(), watch.eventRows())
        }
        val targets = rows.targets.groupBy { it.caseId }
        val notes = rows.notes.groupBy { it.caseId }
        val b = BackupFile(
            format = BackupFile.FORMAT, version = 2, createdAt = now,
            scans = rows.scans.mapNotNull {
                valid(BScan(it.id, it.query, it.type, it.timestamp, it.findingsJson, it.scoreVersion), ::checkScan)
            },
            snapshots = rows.snapshots.mapNotNull {
                valid(BSnap(it.id, it.targetType, it.targetValue, it.ts, it.risk, it.exposedCount, it.infoCount, it.findingIds), ::checkSnapshot)
            },
            cases = rows.cases.mapNotNull { c ->
                val entries = targets[c.id].orEmpty().mapNotNull {
                    valid(BTarget(it.type, it.value, it.addedAt), ::checkTarget)
                }
                val comments = notes[c.id].orEmpty().mapNotNull { valid(BNote(it.text, it.ts), ::checkNote) }
                valid(BCase(c.id, c.name, c.createdAt, entries, comments, CaseFileRepository.normalizeTags(c.tags.split(','))), ::checkCase)
            },
            watch = emptyList(),
            watches = rows.watches.mapNotNull {
                valid(BWatch(it.id, it.raw, it.type, it.knownJson, it.lastChecked, it.lastChange), ::checkWatch)
            },
            alerts = rows.alerts.mapNotNull { valid(BAlert(it.watchId, it.raw, it.type, it.what, it.items, it.ts, it.seen), ::checkAlert) },
            progress = progress?.read(),
        )
        return BackupExport(json.encodeToString(BackupFile.serializer(), b), skipped)
    }

    suspend fun export(now: Long = System.currentTimeMillis()): String = prepareExport(now).contents

    suspend fun prepareEncrypted(passphrase: CharArray, now: Long = System.currentTimeMillis()): BackupExport {
        val result = prepareExport(now)
        val sealed = BackupCrypto.seal(result.contents, passphrase)
        if (sealed.toByteArray().size > MAX_BACKUP_BYTES) throw BackupLimit()
        val reopened = BackupCrypto.open(sealed, passphrase)
        check(reopened == result.contents) { "Backup verification failed" }
        val verified = json.decodeFromString(BackupFile.serializer(), reopened)
        check(verified.format == BackupFile.FORMAT)
        validate(verified)
        return BackupExport(sealed, result.skipped)
    }

    suspend fun exportEncrypted(passphrase: CharArray, now: Long = System.currentTimeMillis()): String =
        prepareEncrypted(passphrase, now).contents

    class PassphraseNeeded : Exception("This backup is encrypted. Enter its passphrase.")

    /** Imports a backup; an encrypted one needs [passphrase] (else fails with [PassphraseNeeded]). */
    suspend fun import(
        text: String,
        passphrase: CharArray? = null,
        scheduleWatches: () -> Unit = {},
    ): Result<ImportSummary> = preview(text, passphrase).fold(
        onSuccess = { restore(it, true, scheduleWatches) }, onFailure = { Result.failure(it) },
    )

    // Compare values too. A name, note or baseline can change without changing its ID.
    private suspend fun matching(b: BackupFile, watches: List<WatchEntity>): MatchingRows {
        val scanIds = b.scans.map { it.id }.toSet()
        val snapshotIds = b.snapshots.map { it.id }.toSet()
        val caseIds = b.cases.map { it.id }.toSet()
        val watchIds = watches.map { it.id }.toSet()
        return MatchingRows(
            scans.scanRows().filterTo(mutableSetOf()) { it.id in scanIds },
            snapshots.snapshot().filterTo(mutableSetOf()) { it.id in snapshotIds },
            caseDao.caseRows().filterTo(mutableSetOf()) { it.id in caseIds },
            caseDao.targetRows().filterTo(mutableSetOf()) { it.caseId in caseIds },
            caseDao.noteRows().filterTo(mutableSetOf()) { it.caseId in caseIds },
            watch.snapshot().filterTo(mutableSetOf()) { it.id in watchIds },
        )
    }

    suspend fun preview(text: String, passphrase: CharArray?): Result<RestorePlan> = runCatching {
        if (text.length > MAX_BACKUP_BYTES || text.toByteArray().size > MAX_BACKUP_BYTES) throw BackupLimit()
        val plain = if (BackupCrypto.isSealed(text)) BackupCrypto.open(text, passphrase ?: throw PassphraseNeeded()) else text
        val b = json.decodeFromString(BackupFile.serializer(), plain)
        require(b.format == BackupFile.FORMAT) { "Not a Recon backup" }
        val watches = validate(b)
        RestorePlan(b, watches, db.withTransaction { matching(b, watches) })
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }

    suspend fun restore(plan: RestorePlan, merge: Boolean, scheduleWatches: () -> Unit = {}): Result<ImportSummary> = runCatching {
        val (rows, hasWatches) = db.withTransaction {
            val current = matching(plan.file, plan.watches)
            if (current != plan.matching) throw ReviewChanged(RestorePlan(plan.file, plan.watches, current, refreshed = true))
            val ids = listOf(current.scans.map { it.id }.toSet(), current.snapshots.map { it.id }.toSet(),
                current.cases.map { it.id }.toSet(), current.watches.map { it.id }.toSet())
            val b = if (merge) plan.file else plan.file.copy(
                scans = plan.file.scans.filterNot { it.id in ids[0] },
                snapshots = plan.file.snapshots.filterNot { it.id in ids[1] },
                cases = plan.file.cases.filterNot { it.id in ids[2] },
            )
            val watches = plan.watches.filter { merge || it.id !in ids[3] }
            b.scans.forEach { scans.insert(ScanEntity(it.id, it.query, it.type, it.ts, it.findingsJson, it.scoreVersion)) }
            snapshots.insertAll(b.snapshots.map { SnapshotEntity(it.id, it.type, it.value, it.ts, it.risk, it.exposed, it.info, it.findingIds) })
            b.cases.forEach { c ->
                caseDao.upsertCase(CaseFileEntity(c.id, c.name, c.createdAt, CaseFileRepository.normalizeTags(c.tags).joinToString(",")))
                c.targets.forEach { caseDao.addTarget(CaseTargetEntity(c.id, it.type, it.value, it.addedAt)) }
                val have = caseDao.notesFor(c.id).map { it.text to it.ts }.toMutableSet()
                c.notes.filter { have.add(it.text to it.ts) }.forEach {
                    caseDao.addNote(CaseNoteEntity(caseId = c.id, text = it.text, ts = it.ts))
                }
            }
            val local = watch.snapshot().associateBy { it.id }
            watches.forEach { row ->
                val existing = local[row.id]
                if (existing == null || (b.version == 2 && existing.lastChecked <= row.lastChecked)) watch.upsert(row)
            }
            // An alert belongs to its watch, so one whose watch isn't here is left out.
            val watched = watch.snapshot().map { it.id }.toSet()
            val have = watch.eventRows().map { Triple(it.watchId, it.ts, it.what) }.toMutableSet()
            b.alerts.filter { it.watchId in watched && have.add(Triple(it.watchId, it.ts, it.what)) }.forEach {
                watch.addEvent(WatchEventEntity(watchId = it.watchId, raw = it.raw, type = it.type, what = it.what, items = it.items, ts = it.ts, seen = it.seen))
            }
            watch.trimEvents()
            ImportSummary(b.scans.size, b.cases.size, watches.size) to watched.isNotEmpty()
        }
        val summary = plan.file.progress?.let { saved ->
            try { progress?.restore(saved.clean(), merge); rows } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (_: Exception) { rows.copy(marksFailed = true) }
        } ?: rows
        // WorkManager runs outside Room. A scheduling error cannot roll back the committed data.
        if (!hasWatches) summary else try {
            scheduleWatches()
            summary
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            summary.copy(schedulingFailed = true)
        }
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }

    private val supported = setOf(InputType.EMAIL, InputType.DOMAIN, InputType.USERNAME)

    private fun checkTarget(t: BTarget) {
        require(InputType.entries.any { it.name == t.type } && t.value.isNotBlank() && t.addedAt >= 0) { "Invalid backup target" }
    }

    private fun checkScan(s: BScan) {
        require(s.id.isNotBlank() && s.scoreVersion >= 0)
        checkTarget(BTarget(s.type, s.query, s.ts))
        val findings = json.decodeFromString<List<Finding>>(s.findingsJson)
        require(findings.none { it.module == ModuleId.REGISTRY || it.module == ModuleId.PEOPLE || it.paid != null }) {
            "Backup contains findings excluded from history"
        }
    }

    private fun checkSnapshot(s: BSnap) {
        checkTarget(BTarget(s.type, s.value, s.ts))
        require(s.id.isNotBlank() && s.risk in 0..100 && s.exposed >= 0 && s.info >= -1)
    }

    private fun checkNote(n: BNote) { require(n.ts >= 0 && n.text.isNotBlank()) }

    private fun checkCase(c: BCase) {
        require(c.id.isNotBlank() && c.name.isNotBlank() && c.createdAt >= 0)
        c.targets.forEach(::checkTarget)
        c.notes.forEach(::checkNote)
    }

    private fun checkWatch(w: BWatch) {
        require(w.id.isNotBlank() && w.id == w.raw.trim().lowercase() && w.lastChecked >= 0 && w.lastChange >= 0)
        require(supported.any { it.name == w.type })
        json.decodeFromString<List<String>?>(w.knownJson)
    }

    private fun checkAlert(a: BAlert) {
        require(a.watchId.isNotBlank() && a.raw.isNotBlank() && a.what.isNotBlank() && a.ts >= 0)
        require(supported.any { it.name == a.type })
    }

    private fun validate(b: BackupFile): List<WatchEntity> {
        require(b.version in 1..2) { "Unsupported Recon backup version" }
        require(b.createdAt >= 0)
        fun ids(values: List<String>) {
            require(values.none { it.isBlank() } && values.distinct().size == values.size) { "Missing or duplicate backup ID" }
        }
        ids(b.scans.map { it.id })
        ids(b.snapshots.map { it.id })
        ids(b.cases.map { it.id })
        b.scans.forEach(::checkScan)
        b.snapshots.forEach(::checkSnapshot)
        b.cases.forEach(::checkCase)
        b.alerts.forEach(::checkAlert)
        val rows = if (b.version == 1) {
            require(b.watches == null)
            // V1 only stored text. Do not replace a local type or baseline with this guess.
            b.watch.map {
                val raw = it.trim().lowercase()
                require(raw.isNotEmpty())
                val type = InputDetector.detect(raw)?.takeIf { t -> t in supported } ?: InputType.USERNAME
                WatchEntity(raw, raw, type.name, "null", 0L, b.createdAt)
            }
        } else {
            require(b.watch.isEmpty())
            requireNotNull(b.watches).map { w ->
                checkWatch(w)
                WatchEntity(w.id, w.raw, w.type, w.knownJson, w.lastChecked, w.lastChange)
            }
        }
        ids(rows.map { it.id })
        return rows
    }
}
