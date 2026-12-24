package vip.ringling.recon.domain

import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class LogSearchTest {
    private fun f(id: String, title: String, module: ModuleId = ModuleId.BREACH, severity: Severity = Severity.INFO, detail: String = "", facts: List<Fact> = emptyList()) =
        Finding(id, module, title, detail, severity, facts = facts)
    private fun rec(raw: String, ts: Long, vararg f: Finding, type: InputType = InputType.EMAIL) = ScanRecord("$raw$ts", ScanInput(raw, type), ts, f.toList())

    @Test fun findsTextInsideTheLatestScanAndSaysWhereItWas() {
        val hits = LogSearch.find(listOf(
            rec("ann@example.com", 1, f("a", "Old forum", detail = "Boise")),
            rec("ann@example.com", 2, f("b", "Shop", facts = listOf(Fact("Location", "Boise, Idaho"))), f("c", "Boise club", severity = Severity.EXPOSED)),
        ), " BOISE ")
        assertEquals("boise", hits.query)
        assertEquals(listOf("c", "b"), hits.shown.map { it.finding.id })
        assertNull(hits.shown[0].snippet); assertEquals("Location: Boise, Idaho", hits.shown[1].snippet)
        assertEquals("ann@example.com2", hits.shown[0].recordId)
    }

    @Test fun linksFailuresAndAreasAreNotResults() {
        val hits = LogSearch.find(listOf(
            rec("ann@example.com", 1, f("x-error", "Acme unavailable"), f("d", "Acme dork", ModuleId.DORKS), f("r", "Acme", ModuleId.REGISTRY), f("IDENTITY-profile", "Acme profile", ModuleId.IDENTITY)),
            rec("83702", 1, f("z", "Acme"), type = InputType.ZIP),
        ), "acme")
        assertEquals(listOf("IDENTITY-profile"), hits.shown.map { it.finding.id })
    }

    @Test fun oneLetterFindsNothingAndLongListsAreCapped() {
        val many = listOf(rec("ann@example.com", 1, *Array(60) { f("$it", "Acme $it") }))
        assertTrue(LogSearch.find(many, "a").shown.isEmpty())
        LogSearch.find(many, "acme").let { assertEquals(40, it.shown.size); assertEquals(60, it.total) }
    }
}
