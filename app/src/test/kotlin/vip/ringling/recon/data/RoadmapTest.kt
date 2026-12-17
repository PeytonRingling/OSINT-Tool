package vip.ringling.recon.data

import kotlin.test.*
import vip.ringling.recon.data.db.NotebookEntry
import vip.ringling.recon.data.net.SourceHealth
import vip.ringling.recon.ui.cases.connections
import vip.ringling.recon.ui.cases.indexEntries
import vip.ringling.recon.ui.lab.localPreview

class RoadmapTest {
    private val hash = digest("example".toByteArray())
    private val entry = NotebookEntry(1, "test", "https://example.org/?token=secret",
        "File SHA-256 · $hash\n#invoice /review #star\nuser@example.org +1 212 555 0123", "Unverified", 100)

    @Test fun reviewMasksContactsAndOmitsQueries() {
        val report = EvidenceReview.report(listOf(entry))
        assertFalse(report.contains("user@example.org"))
        assertFalse(report.contains("212 555"))
        assertFalse(report.contains("secret"))
        assertTrue(hash in report)
        assertTrue("1970-01-01" in report)
        assertEquals(entry.source, "https://example.org/?token=secret")
    }

    @Test fun labelsAndHashesConnectEntriesWithoutBookmarkNoise() {
        val cards = indexEntries(listOf(entry, entry.copy(id = 2, source = "copy"), entry.copy(id = 3, source = "other", body = "#star")))
        val edges = connections(cards.first(), cards)
        assertEquals(2L, edges.single().first.entry.id)
        assertTrue("shared SHA-256" in edges.single().second)
        assertTrue("/review" in edges.single().second)
        assertTrue("#invoice" in edges.single().second)
    }

    @Test fun archiveRequiresPublicUrlWithoutCredentialsOrQuery() {
        assertEquals("https://web.archive.org/web/*/https://example.org/page", EvidenceReview.archive("https://example.org/page"))
        for (url in listOf(entry.source, "https://localhost/", "https://user@example.org/", "https://apps.isp.idaho.gov/sor_id/"))
            assertFails { EvidenceReview.archive(url) }
    }

    @Test fun previewReportsActualHostWithoutShowingCredentialsOrQuery() {
        val warning = localPreview("http://fake.test:secret@example.org/?private")
        assertTrue("example.org" in warning)
        assertTrue("credentials" in warning && "Unencrypted" in warning)
        assertFalse("secret" in warning || "fake.test" in warning)
    }

    @Test fun activityUsesAggregateCountsAndTime() {
        val start = System.currentTimeMillis()
        SourceHealth.record("Fixture", SourceHealth.explanation(429), start, true)
        SourceHealth.record("Fixture", SourceHealth.explanation(200), start)
        val value = SourceHealth.entries.value.getValue("Fixture")
        assertEquals(2, value.count)
        assertEquals(1, value.issues)
        assertEquals("HTTP 200", value.last)
        assertTrue("denied" in SourceHealth.explanation(403))
        SourceHealth.entries.value = emptyMap()
    }
}
