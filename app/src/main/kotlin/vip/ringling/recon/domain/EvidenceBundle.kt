package vip.ringling.recon.domain

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A case as one ZIP someone else can check: the report, the latest stored scan of each target as JSON (registry and people findings are
 * never included, see [Export.exportable]), a manifest with when each scan was captured, and `SHA256SUMS` in the format `sha256sum -c`
 * reads. Any edit to any file, the manifest included, shows up as a mismatch. It proves the files are unchanged since export, not that the
 * sources were right. The checks are internal consistency checks, not a digital signature.
 */
object EvidenceBundle {
    @Serializable data class FileEntry(val name: String, val sha256: String, val bytes: Int, val capturedAt: String? = null)
    @Serializable data class Manifest(val format: String = "recon-evidence", val version: Int = 1, val case: String, val createdAt: String, val files: List<FileEntry>)

    private val json = Json { prettyPrint = true; encodeDefaults = true }

    fun build(caseName: String, reportMarkdown: String, scans: List<ScanRecord>, createdAtMillis: Long): ByteArray {
        val files = linkedMapOf<String, Pair<ByteArray, String?>>("report.md" to (reportMarkdown.toByteArray() to null))
        scans.forEachIndexed { index, r ->
            val stamp = Instant.ofEpochMilli(r.timestampMillis).toString()
            val base = "scans/${r.input.type.name.lowercase()}-${slug(r.input.raw)}-${stamp.take(19).replace(':', '-')}.json"
            // Slugs can collide (punctuation, truncation) within the same second.
            val name = if (base in files) base.removeSuffix(".json") + "-${index + 1}.json" else base
            files[name] = Export.scan(r.input, r.findings).toByteArray() to stamp
        }
        val manifest = Manifest(case = caseName, createdAt = Instant.ofEpochMilli(createdAtMillis).toString(),
            files = files.map { (n, v) -> FileEntry(n, sha256(v.first), v.first.size, v.second) })
        val manifestBytes = json.encodeToString(Manifest.serializer(), manifest).toByteArray()
        val all = files.mapValues { it.value.first } + ("manifest.json" to manifestBytes)
        val sums = all.entries.joinToString("") { (n, b) -> "${sha256(b)}  $n\n" }.toByteArray()
        return ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z -> (all + ("SHA256SUMS" to sums)).forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        }.toByteArray()
    }

    /** Problems found when re-checking a bundle (empty = every file matches SHA256SUMS and the manifest). */
    fun verify(zip: ByteArray): List<String> {
        return try {
            checkEntries(zip)
        } catch (_: java.io.IOException) {
            listOf("Unreadable ZIP")
        } catch (_: IllegalArgumentException) {
            listOf("Invalid bundle metadata")
        }
    }

    private fun checkEntries(zip: ByteArray): List<String> {
        val files = mutableMapOf<String, FileEntry>()
        val metadata = mutableMapOf<String, ByteArray>()
        val buffer = ByteArray(8192)
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            while (true) {
                val name = z.nextEntry?.name ?: break
                if (name in files) return listOf("Duplicate entry: $name")
                val text = if (name == "SHA256SUMS" || name == "manifest.json") ByteArrayOutputStream() else null
                val hash = MessageDigest.getInstance("SHA-256")
                var size = 0
                while (true) {
                    val n = z.read(buffer)
                    if (n < 0) break
                    if (size > Int.MAX_VALUE - n) return listOf("Oversized file")
                    size += n
                    if (text != null && size > 4 * 1024 * 1024) return listOf("Oversized metadata")
                    text?.write(buffer, 0, n)
                    hash.update(buffer, 0, n)
                }
                if (text != null) metadata[name] = text.toByteArray()
                files[name] = FileEntry(name, hex(hash.digest()), size)
            }
        }
        val sums = metadata["SHA256SUMS"]?.decodeToString() ?: return listOf("SHA256SUMS missing")
        val problems = mutableListOf<String>()
        val listed = mutableSetOf<String>()
        val pattern = Regex("([0-9a-f]{64})  (.+)")
        for (line in sums.lineSequence().filter { it.isNotBlank() }) {
            val match = pattern.matchEntire(line) ?: return listOf("Malformed SHA256SUMS")
            val (digest, name) = match.destructured
            if (!listed.add(name)) problems += "$name listed twice"
            val actual = files[name]
            if (actual == null) problems += "$name missing"
            else if (actual.sha256 != digest) problems += "$name changed"
        }
        if ("report.md" !in files) problems += "report.md missing"
        (files.keys - listed - "SHA256SUMS").forEach { problems += "$it not listed" }
        val raw = metadata["manifest.json"] ?: return problems + "manifest.json missing"
        val manifest = json.decodeFromString(Manifest.serializer(), raw.decodeToString())
        if (manifest.format != "recon-evidence" || manifest.version != 1) problems += "Unsupported manifest"
        val members = mutableSetOf<String>()
        for (entry in manifest.files) {
            val actual = files[entry.name]
            if (!members.add(entry.name) || actual == null || actual.sha256 != entry.sha256 || actual.bytes != entry.bytes) {
                problems += "${entry.name} doesn't match the manifest"
            }
        }
        if (members != files.keys - metadata.keys) problems += "Manifest file list differs"
        return problems.distinct()
    }

    fun fileName(caseName: String, createdAtMillis: Long) = "recon-evidence-${slug(caseName)}-${Instant.ofEpochMilli(createdAtMillis).toString().take(10)}.zip"

    private fun slug(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifEmpty { "target" }
    private fun sha256(b: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(b))
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
}
