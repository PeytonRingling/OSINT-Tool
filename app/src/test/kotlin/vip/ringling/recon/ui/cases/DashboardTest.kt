package vip.ringling.recon.ui.cases

import kotlin.test.Test
import kotlin.test.assertEquals
import vip.ringling.recon.data.db.NotebookEntry
import vip.ringling.recon.domain.*

class DashboardTest {
    @Test fun filterAndSortRespectSearchAndLatestScan() {
        val pending = buildCaseView(CaseFile("1", "Alpha", 2, 1, emptyList(), emptyList()), emptyMap()) { emptyList() }
        val target = CaseTarget(InputType.EMAIL, "demo@example.test", 1)
        val file = CaseFile("2", "Zulu", 1, 2, listOf(target), emptyList())
        val scan = ScanSnapshot("id", target.type, target.value, 3, 14, 1, 0, listOf("id"))
        val review = buildCaseView(file, mapOf(target.key to listOf(scan))) { emptyList() }
        val cases = listOf(pending, review)
        assertEquals(listOf(review, pending), cases.dashboard("", CaseFocus.ALL, CaseOrder.RECENT))
        assertEquals(cases, cases.reversed().dashboard("", CaseFocus.ALL, CaseOrder.NAME))
        assertEquals(listOf(review), cases.dashboard("demo", CaseFocus.REVIEW, CaseOrder.REVIEW))
        assertEquals(listOf(pending), cases.dashboard("", CaseFocus.PENDING, CaseOrder.NAME))
    }

    @Test fun notebookSearchCombinesSourceOrBodyWithAssessment() {
        val entry = NotebookEntry(1, "case", "Archive", "Invoice date", "Supported", 200)
        val rows = listOf(entry, entry.copy(id = 2, confidence = "Disputed"))
        assertEquals(rows, rows.matching("ARCHIVE", null))
        assertEquals(listOf(entry), rows.matching(" date ", "Supported"))
        assertEquals(emptyList(), rows.matching("invoice", "Unverified"))
    }
}
