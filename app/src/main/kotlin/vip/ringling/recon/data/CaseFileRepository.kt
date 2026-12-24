package vip.ringling.recon.data

import java.util.UUID
import vip.ringling.recon.data.db.NotebookEntry
import vip.ringling.recon.data.db.DbEncryption
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import vip.ringling.recon.data.db.CaseFileDao
import vip.ringling.recon.data.db.CaseFileEntity
import vip.ringling.recon.data.db.CaseNoteEntity
import vip.ringling.recon.data.db.CaseTargetEntity
import vip.ringling.recon.domain.CaseFile
import vip.ringling.recon.domain.CaseNote
import vip.ringling.recon.domain.CaseTarget
import vip.ringling.recon.domain.InputType

/** Cases (dossiers): a name, a set of targets and notes. Room-backed, on-device only. Registry findings never enter a case: only the ZIP itself can. */
@Singleton
class CaseFileRepository @Inject constructor(private val stored: CaseFileDao) {
    private val dao: CaseFileDao get() = TemporarySession.database.value?.caseFiles() ?: stored
    val savedCases = observe(stored)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val cases = TemporarySession.database.flatMapLatest { db -> if (db == null) savedCases else observe(db.caseFiles()) }
    private fun observe(dao: CaseFileDao): Flow<List<CaseFile>> = combine(dao.cases(), dao.targets(), dao.notes()) { cs, ts, ns ->
        val targets = ts.groupBy { it.caseId }
        val notes = ns.groupBy { it.caseId }
        cs.mapIndexed { i, c ->
            CaseFile(
                c.id, c.name, c.createdAt, i + 1,
                targets[c.id].orEmpty().mapNotNull { t -> runCatching { CaseTarget(InputType.valueOf(t.type), t.value, t.addedAt) }.getOrNull() },
                notes[c.id].orEmpty().map { CaseNote(it.id, it.text, it.ts) },
                c.tags.split(',').map { it.trim() }.filter { it.isNotEmpty() },
            )
        }
    }.flowOn(kotlinx.coroutines.Dispatchers.Default)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun notebook(caseId: String): Flow<List<NotebookEntry>?> =
        combine(DbEncryption.statusFlow, TemporarySession.database) { status, temporary ->
            status?.encrypted == true && temporary == null
        }.flatMapLatest { enabled -> if (enabled) stored.notebook(caseId) else flowOf(null) }

    suspend fun restoreNotebook(caseId: String, entries: List<NotebookEntry>): Int {
        check(DbEncryption.status?.encrypted == true && !TemporarySession.active)
        return stored.mergeNotebook(caseId, entries)
    }

    suspend fun saveEntry(entry: NotebookEntry): Boolean {
        if (DbEncryption.status?.encrypted != true || TemporarySession.active) return false
        if (entry.source.isBlank() || entry.body.isBlank()) return false
        if (entry.id == 0L) {
            stored.insertEntry(entry)
            return true
        }
        return stored.reviseEntry(entry.caseId, entry.id, entry.source, entry.body, entry.confidence) == 1
    }

    suspend fun removeEntry(caseId: String, id: Long) {
        if (DbEncryption.status?.encrypted == true && !TemporarySession.active) stored.removeEntry(caseId, id)
    }

    suspend fun create(name: String, first: CaseTarget? = null, now: Long = System.currentTimeMillis()): String {
        val id = UUID.randomUUID().toString()
        // Pin multi-step writes to the same storage even if the session ends during suspension.
        val destination = dao
        destination.upsertCase(CaseFileEntity(id, name.trim().ifEmpty { "Untitled case" }, now))
        first?.takeUnless { it.type == InputType.IMAGE }?.let {
            destination.addTarget(CaseTargetEntity(id, it.type.name, it.value.trim(), now))
        }
        return id
    }

    suspend fun addTarget(caseId: String, type: InputType, value: String, now: Long = System.currentTimeMillis()) {
        if (type == InputType.IMAGE) return // a local photo path is not a durable target
        dao.addTarget(CaseTargetEntity(caseId, type.name, value.trim(), now))
    }

    suspend fun removeTarget(caseId: String, type: InputType, value: String) = dao.removeTarget(caseId, type.name, value)
    suspend fun addNote(caseId: String, text: String, now: Long = System.currentTimeMillis()) { if (text.isNotBlank()) dao.addNote(CaseNoteEntity(caseId = caseId, text = text.trim(), ts = now)) }
    suspend fun deleteNote(id: Long) = dao.deleteNote(id)
    /** Tags are lower-case, trimmed, de-duplicated, at most 8 of up to 24 characters each, and never contain commas. */
    suspend fun setTags(id: String, tags: List<String>) = dao.setTags(id, normalizeTags(tags).joinToString(","))

    suspend fun rename(id: String, name: String) { if (name.isNotBlank()) dao.rename(id, name.trim()) }
    suspend fun delete(id: String) {
        val destination = dao
        destination.deleteTargets(id)
        destination.deleteNotes(id)
        destination.deleteCase(id)
    }

    companion object {
        fun normalizeTags(raw: List<String>): List<String> = raw.flatMap { it.split(',') }.map { it.trim().lowercase().take(24) }.filter { it.isNotEmpty() }.distinct().take(8)
    }
}

/** Never persist this selection. Every new session gets an empty, independent database. */
object TemporarySession {
    private val current = kotlinx.coroutines.flow.MutableStateFlow<vip.ringling.recon.data.db.HistoryDb?>(null)
    val database: kotlinx.coroutines.flow.StateFlow<vip.ringling.recon.data.db.HistoryDb?> = current
    val active get() = current.value != null

    @Synchronized fun set(context: android.content.Context, enabled: Boolean) {
        if (enabled == active) return
        val old = current.value
        current.value = if (enabled) androidx.room.Room.inMemoryDatabaseBuilder(
            context.applicationContext, vip.ringling.recon.data.db.HistoryDb::class.java,
        ).build() else null
        old?.close()
    }
}
