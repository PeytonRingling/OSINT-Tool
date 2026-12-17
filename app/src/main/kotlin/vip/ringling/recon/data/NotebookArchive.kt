package vip.ringling.recon.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import vip.ringling.recon.data.db.NotebookEntry

/** Only the selected case's private entries. Local row IDs are never portable. */
internal object NotebookArchive {
    @Serializable private data class Archive(val format: String, val rows: List<Row>)
    @Serializable private data class Row(val source: String, val body: String, val rating: String, val ts: Long)
    private const val FORMAT = "recon-notebook-v1"

    fun seal(entries: List<NotebookEntry>, pass: CharArray): String {
        require(entries.isNotEmpty() && entries.size <= 5000 && entries.all { it.caseId == entries.first().caseId })
        require(entries.sumOf { it.body.length.toLong() + it.source.length } <= MAX_BACKUP_BYTES)
        val rows = entries.map { Row(it.source, it.body, it.confidence, it.ts) }
        val text = Json.encodeToString(Archive.serializer(), Archive(FORMAT, rows))
        require(text.toByteArray().size < MAX_BACKUP_BYTES * 3 / 4)
        return BackupCrypto.seal(text, pass).also { require(it.length <= MAX_BACKUP_BYTES) }
    }

    fun open(text: String, pass: CharArray, caseId: String): List<NotebookEntry> {
        require(text.length <= MAX_BACKUP_BYTES)
        val archive = Json.decodeFromString(Archive.serializer(), BackupCrypto.open(text, pass))
        require(archive.format == FORMAT && archive.rows.size in 1..5000)
        return archive.rows.map {
            require(it.source.isNotBlank() && it.source.length <= 1024 && it.body.isNotBlank() && it.body.length <= 12000)
            require(it.ts >= 0 && it.rating in listOf("Unverified", "Supported", "Disputed"))
            NotebookEntry(0, caseId, it.source, it.body, it.rating, it.ts)
        }
    }
}
