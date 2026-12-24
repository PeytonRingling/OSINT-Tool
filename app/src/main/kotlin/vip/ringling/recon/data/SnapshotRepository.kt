package vip.ringling.recon.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import vip.ringling.recon.data.db.SnapshotDao
import vip.ringling.recon.data.db.SnapshotEntity
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ScanSnapshot

/** The `scanSnapshot` table: one row per finished scan, read by the Log, the radar and every case timeline. On-device only. */
@Singleton
class SnapshotRepository @Inject constructor(private val dao: SnapshotDao) {
    val snapshots: Flow<List<ScanSnapshot>> = dao.all().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.Default)

    suspend fun add(s: ScanSnapshot) = dao.insert(s.toEntity())
    suspend fun clear() = dao.clear()
    suspend fun restore(list: List<ScanSnapshot>) = dao.insertAll(list.map { it.toEntity() })
    suspend fun deleteTarget(type: InputType, value: String) = dao.deleteTarget(type.name, value)

    /** Adds a snapshot for every History row that has none (builds that predate the table, or a scan that finished before it existed). */
    suspend fun backfill(history: HistoryRepository) {
        val missing = history.ids() - dao.ids().toSet()
        if (missing.isNotEmpty()) dao.insertAll(missing.mapNotNull { id -> history.find(id)?.let { ScanSnapshot.fromRecord(it).toEntity() } })
    }
}

private fun SnapshotEntity.toDomain() = ScanSnapshot(
    id, runCatching { InputType.valueOf(targetType) }.getOrDefault(InputType.USERNAME), targetValue, ts, risk, exposedCount, infoCount,
    findingIds.split(',').filter { it.isNotEmpty() },
)

private fun ScanSnapshot.toEntity() = SnapshotEntity(id, type.name, value, ts, risk, exposed, info, findingIds.joinToString(","))
