package vip.ringling.recon.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord

@Entity(tableName = "scans")
data class ScanEntity(
    @PrimaryKey val id: String,
    val query: String,
    val type: String,
    val timestamp: Long,
    val findingsJson: String,
    /** RiskScore.VERSION the row was saved under; 0 for rows from builds before versioning. */
    @androidx.room.ColumnInfo(defaultValue = "0") val scoreVersion: Int = 0,
)

data class StorageStats(
    val scans: Int = 0, val logs: Int = 0, val cases: Int = 0, val notes: Int = 0, val watches: Int = 0,
    val historyBytes: Long = 0, val fileBytes: Long = 0,
)

@Dao
interface StorageDao {
    @Query("""
        SELECT (SELECT COUNT(*) FROM scans) AS scans,
               (SELECT COUNT(*) FROM scan_snapshot) AS logs,
               (SELECT COUNT(*) FROM cases) AS cases,
               (SELECT COUNT(*) FROM case_notes) AS notes,
               (SELECT COUNT(*) FROM watch) AS watches,
               COALESCE((SELECT SUM(length(CAST(findingsJson AS BLOB)) + length(CAST(query AS BLOB))) FROM scans), 0)
               + COALESCE((SELECT SUM(length(CAST(findingIds AS BLOB)) + length(CAST(targetValue AS BLOB))) FROM scan_snapshot), 0) AS historyBytes,
               0 AS fileBytes
    """)
    fun stats(): Flow<StorageStats>
}

@Dao
interface ScanDao {
    @Query("SELECT id FROM scans")
    suspend fun ids(): List<String>

    @Query("SELECT * FROM scans ORDER BY timestamp DESC")
    suspend fun scanRows(): List<ScanEntity>

    @Query("SELECT * FROM scans ORDER BY timestamp DESC")
    fun all(): Flow<List<ScanEntity>>

    @Query("SELECT * FROM scans WHERE id = :id")
    suspend fun find(id: String): ScanEntity?

    @Query("SELECT * FROM scans WHERE type = :type AND TRIM(query) = :value COLLATE NOCASE AND timestamp < :before ORDER BY timestamp DESC LIMIT 1")
    suspend fun previous(type: String, value: String, before: Long): ScanEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(e: ScanEntity)

    @Query("DELETE FROM scans WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM scans WHERE timestamp < :cutoff")
    suspend fun deleteBefore(cutoff: Long)

    @Query("DELETE FROM scans")
    suspend fun clear()
}

/** A finding the user pinned to the case, plus their note. Registry findings are never added (see [vip.ringling.recon.domain.Export.exportable]). */
@Entity(tableName = "case_items")
data class CaseEntity(
    @PrimaryKey val id: String,
    val findingJson: String,
    val note: String,
    val addedAt: Long,
)

/** A watched email: the background worker alerts when a new breach shows up. [knownJson] is the list of breach names already seen. */
@Entity(tableName = "watch")
data class WatchEntity(
    @PrimaryKey val id: String,
    val raw: String,
    val type: String,
    val knownJson: String,
    val lastChecked: Long,
    val lastChange: Long,
)

/** Something a daily watch check found. [items] is one change per line. Newest [WatchDao.MAX_EVENTS] are kept. */
@Entity(tableName = "watch_event")
data class WatchEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val watchId: String,
    val raw: String,
    val type: String,
    val what: String,
    val items: String,
    val ts: Long,
    val seen: Boolean = false,
)

@Dao
interface CaseDao {
    @Query("SELECT * FROM case_items ORDER BY addedAt DESC")
    fun all(): Flow<List<CaseEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(e: CaseEntity)

    @Query("UPDATE case_items SET note = :note WHERE id = :id")
    suspend fun setNote(id: String, note: String)

    @Query("DELETE FROM case_items WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM case_items")
    suspend fun clear()
}

/** One finished scan of one target: the numbers needed for the Log, sparklines and the change timeline. ZIP scans store the record COUNT in [infoCount] (never the records). */
@Entity(tableName = "scan_snapshot")
data class SnapshotEntity(
    @PrimaryKey val id: String,
    val targetType: String,
    val targetValue: String,
    val ts: Long,
    val risk: Int,
    val exposedCount: Int,
    val infoCount: Int,
    /** Comma-separated finding ids (empty for ZIP scans). */
    val findingIds: String,
)

@Dao
interface SnapshotDao {
    @Query("SELECT * FROM scan_snapshot ORDER BY ts DESC")
    fun all(): Flow<List<SnapshotEntity>>

    @Query("SELECT id FROM scan_snapshot")
    suspend fun ids(): List<String>

    @Query("SELECT * FROM scan_snapshot")
    suspend fun snapshot(): List<SnapshotEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(e: SnapshotEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(e: List<SnapshotEntity>)

    @Query("DELETE FROM scan_snapshot WHERE ts < :cutoff")
    suspend fun deleteBefore(cutoff: Long)

    @Query("DELETE FROM scan_snapshot")
    suspend fun clear()

    @Query("DELETE FROM scan_snapshot WHERE targetType = :type AND targetValue = :value")
    suspend fun deleteTarget(type: String, value: String)
}

@Entity(tableName = "cases")
data class CaseFileEntity(@PrimaryKey val id: String, val name: String, val createdAt: Long, @androidx.room.ColumnInfo(defaultValue = "") val tags: String = "")

@Entity(tableName = "case_targets", primaryKeys = ["caseId", "type", "value"])
data class CaseTargetEntity(val caseId: String, val type: String, val value: String, val addedAt: Long)

@Entity(tableName = "case_notes")
data class CaseNoteEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val caseId: String, val text: String, val ts: Long)

// Private evidence is deliberately outside case_notes, reports and the backup schema.
@Entity(
    tableName = "notebook",
    indices = [androidx.room.Index("caseId")],
    foreignKeys = [androidx.room.ForeignKey(
        entity = CaseFileEntity::class, parentColumns = ["id"], childColumns = ["caseId"],
        onDelete = androidx.room.ForeignKey.CASCADE,
    )],
)
data class NotebookEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val caseId: String, val source: String, val body: String, val confidence: String, val ts: Long,
)

@Dao
interface CaseFileDao {
    @Query("SELECT id FROM cases")
    suspend fun ids(): List<String>

    @Query("SELECT * FROM cases ORDER BY createdAt ASC")
    suspend fun caseRows(): List<CaseFileEntity>

    @Query("SELECT * FROM cases ORDER BY createdAt ASC")
    fun cases(): Flow<List<CaseFileEntity>>

    @Query("SELECT * FROM case_targets ORDER BY addedAt ASC")
    suspend fun targetRows(): List<CaseTargetEntity>

    @Query("SELECT * FROM case_targets ORDER BY addedAt ASC")
    fun targets(): Flow<List<CaseTargetEntity>>

    @Query("SELECT * FROM case_notes ORDER BY ts DESC")
    suspend fun noteRows(): List<CaseNoteEntity>

    @Query("SELECT * FROM case_notes ORDER BY ts DESC")
    fun notes(): Flow<List<CaseNoteEntity>>

    @Query("SELECT * FROM case_notes WHERE caseId = :caseId")
    suspend fun notesFor(caseId: String): List<CaseNoteEntity>

    @Query("SELECT * FROM notebook WHERE caseId = :caseId ORDER BY ts DESC, id DESC")
    fun notebook(caseId: String): Flow<List<NotebookEntry>>

    @Query("SELECT * FROM notebook WHERE caseId = :caseId")
    suspend fun notebookRows(caseId: String): List<NotebookEntry>

    @androidx.room.Transaction
    suspend fun mergeNotebook(caseId: String, rows: List<NotebookEntry>): Int {
        val have = notebookRows(caseId).map { it.copy(id = 0) }.toMutableSet()
        var added = 0
        for (row in rows) {
            require(row.caseId == caseId && row.id == 0L)
            if (have.add(row)) {
                insertEntry(row)
                added++
            }
        }
        return added
    }

    @Insert
    suspend fun insertEntry(entry: NotebookEntry)

    @Query("UPDATE notebook SET source = :source, body = :body, confidence = :rating WHERE caseId = :caseId AND id = :id")
    suspend fun reviseEntry(caseId: String, id: Long, source: String, body: String, rating: String): Int

    @Query("DELETE FROM notebook WHERE caseId = :caseId AND id = :id")
    suspend fun removeEntry(caseId: String, id: Long)

    // REPLACE deletes and reinserts the parent, which would cascade into the notebook on backup merge.
    @androidx.room.Upsert
    suspend fun upsertCase(e: CaseFileEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTarget(e: CaseTargetEntity)

    @Query("DELETE FROM case_targets WHERE caseId = :caseId AND type = :type AND value = :value")
    suspend fun removeTarget(caseId: String, type: String, value: String)

    @Insert
    suspend fun addNote(e: CaseNoteEntity)

    @Query("DELETE FROM case_notes WHERE id = :id")
    suspend fun deleteNote(id: Long)

    @Query("UPDATE cases SET tags = :tags WHERE id = :id")
    suspend fun setTags(id: String, tags: String)

    @Query("UPDATE cases SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String)

    @Query("DELETE FROM cases WHERE id = :id")
    suspend fun deleteCase(id: String)

    @Query("DELETE FROM case_targets WHERE caseId = :id")
    suspend fun deleteTargets(id: String)

    @Query("DELETE FROM case_notes WHERE caseId = :id")
    suspend fun deleteNotes(id: String)
}

@Dao
interface WatchDao {
    @Query("SELECT * FROM watch ORDER BY lastChecked DESC")
    fun all(): Flow<List<WatchEntity>>

    @Query("SELECT * FROM watch")
    suspend fun snapshot(): List<WatchEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(e: WatchEntity)

    /** Stores a check's outcome. Does nothing when the watch was removed (or replaced by another type) while the check was running. */
    @Query("UPDATE watch SET knownJson = :known, lastChecked = :checked, lastChange = :change WHERE id = :id AND type = :type")
    suspend fun recordCheck(id: String, type: String, known: String, checked: Long, change: Long): Int

    @Query("DELETE FROM watch WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM watch_event ORDER BY ts DESC, id DESC")
    fun events(): Flow<List<WatchEventEntity>>

    @Insert
    suspend fun addEvent(e: WatchEventEntity)

    @Query("SELECT * FROM watch_event ORDER BY ts, id")
    suspend fun eventRows(): List<WatchEventEntity>

    @Query("DELETE FROM watch_event WHERE id NOT IN (SELECT id FROM watch_event ORDER BY ts DESC, id DESC LIMIT $MAX_EVENTS)")
    suspend fun trimEvents()

    @Query("UPDATE watch_event SET seen = 1 WHERE seen = 0")
    suspend fun markEventsSeen()

    @Query("DELETE FROM watch_event WHERE watchId = :watchId")
    suspend fun deleteEvents(watchId: String)

    @Query("DELETE FROM watch_event WHERE ts < :cutoff")
    suspend fun deleteEventsBefore(cutoff: Long)

    companion object { const val MAX_EVENTS = 200 }
}

@Database(entities = [ScanEntity::class, CaseEntity::class, WatchEntity::class, SnapshotEntity::class, CaseFileEntity::class, CaseTargetEntity::class, CaseNoteEntity::class, NotebookEntry::class, WatchEventEntity::class], version = 7, exportSchema = false)
abstract class HistoryDb : RoomDatabase() {
    abstract fun storage(): StorageDao
    abstract fun scans(): ScanDao
    abstract fun cases(): CaseDao
    abstract fun watches(): WatchDao
    abstract fun snapshots(): SnapshotDao
    abstract fun caseFiles(): CaseFileDao

    companion object {
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `watch_event` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `watchId` TEXT NOT NULL, `raw` TEXT NOT NULL, `type` TEXT NOT NULL, `what` TEXT NOT NULL, `items` TEXT NOT NULL, `ts` INTEGER NOT NULL, `seen` INTEGER NOT NULL)")
            }
        }
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE notebook (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, caseId TEXT NOT NULL, source TEXT NOT NULL, body TEXT NOT NULL, confidence TEXT NOT NULL, ts INTEGER NOT NULL, FOREIGN KEY(caseId) REFERENCES cases(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX index_notebook_caseId ON notebook(caseId)")
            }
        }
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) { db.execSQL("ALTER TABLE `cases` ADD COLUMN `tags` TEXT NOT NULL DEFAULT ''") }
        }
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `scan_snapshot` (`id` TEXT NOT NULL, `targetType` TEXT NOT NULL, `targetValue` TEXT NOT NULL, `ts` INTEGER NOT NULL, `risk` INTEGER NOT NULL, `exposedCount` INTEGER NOT NULL, `infoCount` INTEGER NOT NULL, `findingIds` TEXT NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `cases` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `case_targets` (`caseId` TEXT NOT NULL, `type` TEXT NOT NULL, `value` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`caseId`, `type`, `value`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `case_notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `caseId` TEXT NOT NULL, `text` TEXT NOT NULL, `ts` INTEGER NOT NULL)")
            }
        }
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `scans` ADD COLUMN `scoreVersion` INTEGER NOT NULL DEFAULT 0")
            }
        }
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `case_items` (`id` TEXT NOT NULL, `findingJson` TEXT NOT NULL, `note` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `watch` (`id` TEXT NOT NULL, `raw` TEXT NOT NULL, `type` TEXT NOT NULL, `knownJson` TEXT NOT NULL, `lastChecked` INTEGER NOT NULL, `lastChange` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            }
        }
    }
}

private val json = Json { ignoreUnknownKeys = true }

fun ScanRecord.toEntity() = ScanEntity(id, input.raw, input.type.name, timestampMillis, json.encodeToString(findings), scoreVersion)

fun ScanEntity.toRecord(): ScanRecord {
    val decoded = runCatching { json.decodeFromString<List<Finding>>(findingsJson) }.getOrDefault(emptyList())
    return ScanRecord(
        id = id,
        input = ScanInput(query, InputType.valueOf(type)),
        timestampMillis = timestamp,
        // Rows saved before the current scoring rules are re-scored on load (and labelled in History) so old and new scans compare fairly.
        findings = if (scoreVersion < vip.ringling.recon.domain.RiskScore.VERSION) decoded.map(vip.ringling.recon.domain.Rescore::finding) else decoded,
        scoreVersion = scoreVersion,
    )
}
