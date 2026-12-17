package vip.ringling.recon.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import vip.ringling.recon.ui.cases.ChangeFilter
import vip.ringling.recon.ui.cases.filtered

class CaseReviewTest {
    private val first = ScanSnapshot("one", InputType.EMAIL, "private@example.test", 100, 12, 1, 0, listOf("A"))
    private val swap = first.copy(id = "two", ts = 200, findingIds = listOf("B"))

    @Test fun equalScoresCanHideDifferentFindings() {
        val change = CaseChanges.describe(first, swap)
        assertEquals(ChangeKind.CHANGED, change.kind)
        assertTrue("1 new finding" in change.summary)
        assertEquals(listOf(change), CaseChanges.review(listOf(change)))
        assertEquals(ChangeKind.SAME, CaseChanges.describe(first, first.copy(findingIds = listOf("A", "A"))).kind)
    }

    @Test fun reviewChoosesNewestPerTargetAndExcludesCountOnlyScans() {
        val area = first.copy(type = InputType.ZIP, value = "00000")
        val older = CaseChanges.describe(null, first)
        val latest = CaseChanges.describe(swap, swap.copy(ts = 300))
        val other = CaseChanges.describe(null, first.copy(value = "other@example.test"))
        val events = listOf(older, latest, other, CaseChanges.describe(null, area), CaseChanges.describe(first, swap))
        assertEquals(listOf(other), events.filtered(ChangeFilter.REVIEW))
        assertTrue(CaseChanges.review(listOf(CaseChanges.describe(null, first.copy(exposed = 0)))).isEmpty())
    }

    @Test fun shareRespectsFilterAndNeverIncludesHiddenRows() {
        val worse = CaseChanges.describe(first, swap.copy(risk = 22))
        val better = CaseChanges.describe(first, swap.copy(value = "hidden@example.test", risk = 0))
        val rows = listOf(worse, better).filtered(ChangeFilter.WORSE)
        val shared = CaseReport.timeline(rows, redacted = false)
        assertTrue(first.value in shared && "UTC" in shared)
        assertFalse("hidden" in shared)
        assertEquals("# Recon case changes\n\n- Targets · 1\n- Matching scans · 1\n", CaseReport.timeline(rows, true))
        val summary = CaseReport.summary(2, listOf(worse))
        assertTrue("Awaiting first scan · 1" in summary)
        assertFalse(first.value in summary || worse.summary in summary)
    }
}
