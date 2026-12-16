package vip.ringling.recon.data

import androidx.room.withTransaction
import vip.ringling.recon.data.db.HistoryDb
import vip.ringling.recon.data.db.WatchEntity
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.InputDetector
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.ModuleId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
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
@Serializable data class BackupFile(
    val format: String, val version: Int = 1, val createdAt: Long, val scans: List<BScan>, val snapshots: List<BSnap>, val cases: List<BCase>, val watch: List<String>,
    val watches: List<BWatch>? = null,
) { companion object { const val FORMAT = "recon-backup" } }

data class ImportSummary(val scans: Int, val cases: Int, val watch: Int)

/**
 * Local backup so a reinstall doesn't lose scans, cases and the watchlist. The file is written where the user chooses (system file picker).
 * It NEVER contains API keys, tokens or settings, and registry findings are not in it because they are never stored in the first place.
 * Exports are always passphrase-encrypted ([BackupCrypto]); import also reads older plaintext backups. Import merges (same ids are
 * overwritten, nothing is deleted).
 */
@Singleton
class BackupManager @Inject constructor(private val db: HistoryDb) {
    private val scans = db.scans()
    private val snapshots = db.snapshots()
    private val caseDao = db.caseFiles()
    private val caseRepo = CaseFileRepository(caseDao)
    private val watch = db.watches()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun export(now: Long = System.currentTimeMillis()): String {
        val cases = caseRepo.cases.first()
        val b = BackupFile(
            format = BackupFile.FORMAT, version = 2, createdAt = now,
            scans = scans.all().first().map { BScan(it.id, it.query, it.type, it.timestamp, it.findingsJson, it.scoreVersion) },
            snapshots = snapshots.snapshot().map { BSnap(it.id, it.targetType, it.targetValue, it.ts, it.risk, it.exposedCount, it.infoCount, it.findingIds) },
            cases = cases.map { c -> BCase(c.id, c.name, c.createdAt, c.targets.map { BTarget(it.type.name, it.value, it.addedAt) }, c.notes.map { BNote(it.text, it.ts) }, c.tags) },
            watch = emptyList(),
            watches = watch.snapshot().map { BWatch(it.id, it.raw, it.type, it.knownJson, it.lastChecked, it.lastChange) },
        )
        return json.encodeToString(BackupFile.serializer(), b)
    }

    /** What Settings → Backup → Export writes: the backup sealed with [passphrase]. */
    suspend fun exportEncrypted(passphrase: CharArray, now: Long = System.currentTimeMillis()): String = BackupCrypto.seal(export(now), passphrase)

    class PassphraseNeeded : Exception("This backup is encrypted. Enter its passphrase.")

    /** Imports a backup; an encrypted one needs [passphrase] (else fails with [PassphraseNeeded]). */
    suspend fun import(text: String, passphrase: CharArray? = null): Result<ImportSummary> = runCatching {
        val plain = if (BackupCrypto.isSealed(text)) BackupCrypto.open(text, passphrase ?: throw PassphraseNeeded()) else text
        val b = json.decodeFromString(BackupFile.serializer(), plain)
        require(b.format == BackupFile.FORMAT) { "Not a Recon backup" }
        val watches = validate(b)
        db.withTransaction {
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
            ImportSummary(b.scans.size, b.cases.size, watches.size)
        }
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }

    private fun validate(b: BackupFile): List<WatchEntity> {
        require(b.version in 1..2) { "Unsupported Recon backup version" }
        require(b.createdAt >= 0)
        fun target(type: String, value: String, timestamp: Long) {
            require(InputType.entries.any { it.name == type } && value.isNotBlank() && timestamp >= 0) { "Invalid backup target" }
        }
        fun ids(values: List<String>) {
            require(values.none { it.isBlank() } && values.distinct().size == values.size) { "Missing or duplicate backup ID" }
        }
        ids(b.scans.map { it.id })
        ids(b.snapshots.map { it.id })
        ids(b.cases.map { it.id })
        b.scans.forEach { s ->
            target(s.type, s.query, s.ts)
            require(s.scoreVersion >= 0)
            val findings = json.decodeFromString<List<Finding>>(s.findingsJson)
            require(findings.none { it.module == ModuleId.REGISTRY || it.module == ModuleId.PEOPLE || it.paid != null }) {
                "Backup contains findings excluded from history"
            }
        }
        b.snapshots.forEach { s ->
            target(s.type, s.value, s.ts)
            require(s.risk in 0..100 && s.exposed >= 0 && s.info >= -1)
        }
        b.cases.forEach { c ->
            require(c.name.isNotBlank() && c.createdAt >= 0)
            c.targets.forEach { target(it.type, it.value, it.addedAt) }
            c.notes.forEach { require(it.ts >= 0 && it.text.isNotBlank()) }
        }
        val supported = setOf(InputType.EMAIL, InputType.DOMAIN, InputType.USERNAME)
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
                require(w.id == w.raw.trim().lowercase() && w.lastChecked >= 0 && w.lastChange >= 0)
                require(supported.any { it.name == w.type })
                json.decodeFromString<List<String>?>(w.knownJson)
                WatchEntity(w.id, w.raw, w.type, w.knownJson, w.lastChecked, w.lastChange)
            }
        }
        ids(rows.map { it.id })
        return rows
    }
}
