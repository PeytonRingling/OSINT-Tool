package vip.ringling.recon.data

import androidx.test.core.app.ApplicationProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord
import vip.ringling.recon.domain.Severity

/** Runs without [vip.ringling.recon.ReconApp], whose own carry-over at launch would race the one tested here. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(application = android.app.Application::class)
class PlaybookTest {
    private val f = Finding("BREACH-hibp-X", ModuleId.BREACH, "Adobe · 2013", "d", Severity.EXPOSED, tags = listOf("Passwords"))

    private val mine = ScanInput("Me@x.com", InputType.EMAIL)
    private val other = ScanInput("other@x.com", InputType.EMAIL)
    private fun repo() = HandledRepository(ApplicationProvider.getApplicationContext())
    private suspend fun HandledRepository.has(t: ScanInput) = HandledRepository.keyOf(t, f) in handled.first()

    @Test fun theSameBreachIsMarkedPerAddress() = runBlocking {
        val repo = repo(); repo.clear()
        repo.set(mine, f, true); repo.setStep(mine, f, 0, true, 5); repo.set(mine, f, true)
        assertTrue(repo.has(mine.copy(raw = " me@X.com ")), "same address, typed differently"); assertFalse(repo.has(other))
        assertTrue(repo.doneSteps.first().none { it.startsWith(HandledRepository.keyOf(other, f)) })
        repo.set(other, f, true); repo.set(mine, f, false)
        assertTrue(repo.has(other)); assertFalse(repo.has(mine))
    }

    @Test fun olderMarksCarryOverOnceAndThenStandAlone() = runBlocking {
        val repo = repo(); repo.clear()
        val records = listOf(mine, other).map { ScanRecord(it.raw, it, 1, listOf(f)) }
        repo.setReview(f, true) // the key older versions saved
        repo.carryOver { null }
        assertFalse(repo.has(mine), "waits while the saved scans can't be read")
        repo.carryOver { records }
        assertTrue(repo.has(mine) && repo.has(other))
        repo.set(mine, f, false)
        repo.carryOver { error("must not run twice") }
        assertFalse(repo.has(mine)); assertTrue(repo.has(other))
        repo.clear()
    }

    @Test fun guideStepsAreKeptAndCanStartOver() = runBlocking {
        val repo = repo(); repo.clear()
        val k = HandledRepository.guideKey("sim")
        repo.setStep(mine, f, 0, true, 2); repo.setGuideStep("sim", 0, true); repo.setGuideStep("sim", 3, true); repo.setGuideStep("sim", 0, false)
        assertTrue("$k:3" in repo.doneSteps.first() && "$k:0" !in repo.doneSteps.first())
        repo.resetGuide("sim")
        assertEquals(setOf("${HandledRepository.keyOf(mine, f)}:0"), repo.doneSteps.first())
        repo.clear()
    }

    @Test fun finishingEveryStepMarksTheBreachHandledAndUntickingUndoesIt() = runBlocking {
        val repo = HandledRepository(ApplicationProvider.getApplicationContext())
        val k = HandledRepository.keyOf(mine, f)
        repo.setStep(mine, f, 0, true, 2)
        assertEquals(setOf("$k:0"), repo.doneSteps.first()); assertTrue(k !in repo.handled.first(), "one of two steps is not enough")
        repo.setStep(mine, f, 1, true, 2)
        assertTrue(k in repo.handled.first(), "all steps done")
        repo.setStep(mine, f, 0, false, 2)
        assertTrue(k !in repo.handled.first() && repo.doneSteps.first() == setOf("$k:1"))
        repo.clear(); assertTrue(repo.doneSteps.first().isEmpty())
    }
}
