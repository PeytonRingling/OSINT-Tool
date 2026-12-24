package vip.ringling.recon.data

import java.lang.ref.SoftReference
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import vip.ringling.recon.data.db.ScanDao
import vip.ringling.recon.data.db.toEntity
import vip.ringling.recon.data.db.toRecord
import vip.ringling.recon.data.mock.MockData
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord

interface HistoryRepository {
    val records: Flow<List<ScanRecord>>
    suspend fun add(record: ScanRecord)
    suspend fun delete(id: String)
    suspend fun clear()
    suspend fun find(id: String): ScanRecord?
    /** Ids of every saved scan, without reading (or decoding) the findings. */
    suspend fun ids(): List<String>
    /** Newest saved scan of [input] older than [before]. */
    suspend fun previous(input: ScanInput, before: Long): ScanRecord?
}

/** Room-backed history. Scans are only ever stored on this device. */
@Singleton
class RoomHistoryRepository @Inject constructor(private val dao: ScanDao) : HistoryRepository {
    private class Decoded(val row: Int, val record: SoftReference<ScanRecord>)

    /** Rows hardly ever change once saved, but every new scan re-reads the whole table for each open screen: decode each row once. */
    private val decoded = ConcurrentHashMap<String, Decoded>()

    // Decoding every stored finding is heavy: never on the collector's (main) thread.
    override val records: Flow<List<ScanRecord>> = dao.all().map { l ->
        decoded.keys.retainAll(l.mapTo(HashSet()) { it.id })
        l.mapNotNull { row ->
            val key = row.hashCode()
            decoded[row.id]?.takeIf { it.row == key }?.record?.get()
                ?: row.safeRecord()?.also { decoded[row.id] = Decoded(key, SoftReference(it)) }
        }
    }.flowOn(Dispatchers.Default)
    override suspend fun add(record: ScanRecord) = dao.insert(record.toEntity())
    override suspend fun delete(id: String) { dao.delete(id); decoded.remove(id) }
    override suspend fun clear() { dao.clear(); decoded.clear() }
    override suspend fun find(id: String) = withContext(Dispatchers.Default) { dao.find(id)?.safeRecord() }
    override suspend fun ids() = dao.ids()
    override suspend fun previous(input: ScanInput, before: Long) = withContext(Dispatchers.Default) { dao.previous(input.type.name, input.raw.trim(), before)?.safeRecord() }

    // Older imports could contain unrecognized types. Leave those rows intact for recovery.
    private fun vip.ringling.recon.data.db.ScanEntity.safeRecord(): ScanRecord? =
        if (vip.ringling.recon.domain.InputType.entries.any { it.name == type }) toRecord() else null
}

/** Test/preview stand-in, seeded with mock records. Phase 2 swaps in Room behind the same interface. */
@Singleton
class InMemoryHistoryRepository @Inject constructor() : HistoryRepository {
    private val state = MutableStateFlow(emptyList<ScanRecord>())
    override val records: Flow<List<ScanRecord>> = state.map { l -> l.sortedByDescending { it.timestampMillis } }
    override suspend fun add(record: ScanRecord) = state.update { listOf(record) + it }
    override suspend fun delete(id: String) = state.update { l -> l.filterNot { it.id == id } }
    override suspend fun clear() = state.update { emptyList() }
    override suspend fun find(id: String) = state.value.firstOrNull { it.id == id }
    override suspend fun ids() = state.value.map { it.id }
    override suspend fun previous(input: ScanInput, before: Long) = state.value
        .filter { it.timestampMillis < before && it.input.type == input.type && it.input.raw.trim().equals(input.raw.trim(), ignoreCase = true) }
        .maxByOrNull { it.timestampMillis }
}
