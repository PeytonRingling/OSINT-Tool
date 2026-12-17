package vip.ringling.recon.data

import vip.ringling.recon.data.db.NotebookEntry
import java.time.Instant

internal object EvidenceReview {
    private val fingerprint = Regex("""(?m)^(?:File|PNG|Response) SHA-256 · ([a-fA-F0-9]{64})$""")
    private val sensitive = Regex("""(?i)\b[\w.+-]{1,64}@[\w.-]{1,128}\.[a-z]{2,24}\b|(?<!\d)\+?\d[\d ()-]{7,19}\d(?!\d)|(?<!\w)\d{3}-\d{2}-\d{4}\b""")
    private val label = Regex("""(?m)(?:^|\s)([#/][\p{L}\p{N}_-]{1,50})(?=\s|$)""")
    fun hashes(body: String) = fingerprint.findAll(body).map { it.groupValues[1].lowercase() }.toSet()
    fun tags(body: String) = label.findAll(body).map { it.groupValues[1].lowercase() }.toSet()
    fun redact(text: String) = text.lines().joinToString("\n") {
        if (fingerprint.matches(it)) it else sensitive.replace(it, "[redacted]")
    }
    fun archive(raw: String): String {
        val url = WebCapture.validated(raw)
        require(java.net.URI(url).rawQuery == null)
        return "https://web.archive.org/web/*/$url"
    }

    fun assessment(entry: NotebookEntry): String {
        val https = runCatching { java.net.URI(entry.source) }.getOrNull()
        return listOf(
            if (https?.scheme == "https" && https.host != null) "HTTPS source recorded" else "No HTTPS citation",
            if (hashes(entry.body).isEmpty()) "No file or response hash" else "Hash recorded",
            "Your rating · ${entry.confidence}. Verify claims with independent sources."
        ).joinToString(" · ")
    }

    fun report(rows: List<NotebookEntry>) = buildString {
        appendLine("# Selected evidence")
        appendLine("Generated ${Instant.now()} · Review redactions before sharing.")
        rows.forEachIndexed { i, entry ->
            appendLine("## [${i + 1}] ${redact(entry.source.substringBefore('?').substringBefore('#'))}")
            appendLine("${Instant.ofEpochMilli(entry.ts)} · ${entry.confidence}")
            appendLine(redact(entry.body))
        }
    }
}
