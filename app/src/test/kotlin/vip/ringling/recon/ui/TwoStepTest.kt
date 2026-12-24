package vip.ringling.recon.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vip.ringling.recon.data.HandledRepository
import vip.ringling.recon.domain.Fact
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.domain.TwoStep
import vip.ringling.recon.domain.TwoStepChoice
import vip.ringling.recon.domain.TwoStepGroup
import vip.ringling.recon.domain.registryRecord
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.twostep.TwoStepScreen
import vip.ringling.recon.ui.twostep.TwoStepUiState

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h914dp", application = android.app.Application::class)
class TwoStepTest {
    @get:Rule val rule = createComposeRule()

    private val jane = ScanInput("jane", InputType.USERNAME)
    private fun email(a: String, vararg f: Finding) = ScanRecord(a, ScanInput(a, InputType.EMAIL), 1, f.toList())
    private fun breach(name: String, site: String) = Finding("BREACH-hibp-$name", ModuleId.BREACH, "$name \u00b7 2020", "d", Severity.EXPOSED, facts = listOf(Fact("Website", site)))
    private fun account(site: String, severity: Severity = Severity.INFO) = Finding("IDENTITY-$site", ModuleId.IDENTITY, site, "d", severity, url = "https://www.$site/jane")
    private fun next(vararg r: ScanRecord) = TwoStep.plan(r.toList()).next.map { it.service.id }

    @Test fun mailboxesComeFirstThenLeaksThenAccounts() {
        val r = arrayOf(email("jane@gmail.com", breach("LinkedIn", "linkedin.com")), ScanRecord("u", jane, 1, listOf(account("github.com"), account("reddit.com", Severity.CLEAN))))
        assertEquals(listOf("google", "linkedin", "github"), next(*r))
        val i = TwoStep.plan(r.toList()).next
        assertEquals(listOf("Mailbox of jane@gmail.com", "In the LinkedIn breach", "Account found: jane"), i.flatMap { it.reasons })
    }

    @Test fun mailboxesUnderCountryEndingsCount() {
        assertEquals(listOf("yahoo"), next(email("a@yahoo.co.uk"))); assertEquals(listOf("microsoft"), next(email("a@hotmail.fr")))
        assertEquals(emptyList(), next(email("a@yahoo.example.com"))); assertEquals(emptyList(), next(email("a@example.com")))
    }

    @Test fun closedAccountsAndOtherPeoplesTargetsAreLeftOut() {
        val r = listOf(ScanRecord("u", jane, 1, listOf(account("github.com"), account("reddit.com"))))
        assertEquals(listOf("github"), TwoStep.plan(r, closed = setOf(jane to "reddit.com")).next.map { it.service.id })
        assertTrue(TwoStep.plan(r, hidden = setOf(jane)).next.isEmpty())
    }

    @Test fun onlyTheLatestScanOfATargetCounts() {
        assertEquals(listOf("reddit"), next(ScanRecord("old", jane, 1, listOf(account("github.com"))), ScanRecord("new", jane, 2, listOf(account("reddit.com")))))
    }

    @Test fun oneLockedCarrierTakesTheOthersOffTheList() {
        val open = TwoStep.plan(emptyList()); assertEquals(3, open.todo.count { it.service.group == TwoStepGroup.CARRIER })
        val p = TwoStep.plan(emptyList()) { if (it == "att") TwoStepChoice.ON else null }
        assertEquals(listOf("att"), p.items.filter { it.service.group == TwoStepGroup.CARRIER }.map { it.service.id })
    }

    @Test fun theListIsSound() {
        assertEquals(TwoStep.services.size, TwoStep.services.map { it.id }.distinct().size)
        assertEquals(TwoStep.services.sumOf { it.hosts.size }, TwoStep.services.flatMap { it.hosts }.distinct().size)
        assertTrue(TwoStep.services.all { it.url.startsWith("https://") })
    }

    @Test fun marksAreStoredAsHashesAndCanBeUndone() = runBlocking {
        val repo = HandledRepository(ApplicationProvider.getApplicationContext()); repo.clear()
        repo.setTwoStep("github", TwoStepChoice.UNUSED); repo.setTwoStep("github", TwoStepChoice.ON)
        assertEquals(mapOf("github" to TwoStepChoice.ON), repo.twoStep.first())
        assertTrue(repo.doneSteps.first().single().matches(Regex("[0-9a-f]{24}:0")), "the shape a backup accepts")
        repo.setTwoStep("github", null); assertTrue(repo.twoStep.first().isEmpty()); repo.clear()
    }

    @Test fun aServiceCanBeOpenedAndMarked() {
        val seen = mutableListOf<Any?>()
        rule.setContent { ReconTheme { TwoStepScreen(TwoStepUiState(TwoStep.plan(listOf(email("jane@gmail.com")))), { id, c -> seen += id to c }, { seen += it }, {}) } }
        assertTrue(seen.isEmpty(), "nothing opens on its own")
        rule.onNodeWithText("How to turn it on").performClick(); rule.onNodeWithText("It\u2019s on").performClick()
        assertEquals(listOf<Any?>(TwoStep.find("google")!!.url, "google" to TwoStepChoice.ON), seen)
    }

    @Test fun aTemporarySessionCannotMark() {
        rule.setContent { ReconTheme { TwoStepScreen(TwoStepUiState(TwoStep.plan(listOf(email("jane@gmail.com"))), canMark = false), { _, _ -> }, {}, {}) } }
        rule.onNodeWithText("How to turn it on").assertExists(); rule.onNodeWithText("It\u2019s on").assertDoesNotExist()
    }

    private fun record(detail: String, id: String = "REGISTRY-ID-1", meters: Double? = null) = Finding(id, ModuleId.REGISTRY, "SAMPLE, ALEX Q", detail, Severity.INFO, fromSearchMeters = meters)

    @Test fun aRegistryRecordIsTakenApart() {
        val r = record("100 FICTION AVE, BOISE\n0.4 mi from the searched address\nStatus: Compliant \u00b7 Last registered: Mar 15, 2026\nOffenses (2):\n\u2022 18-0000 \u2013 FICTIONAL \u2013 WITH A DASH \u2013 Jun 01, 2010 \u2013 ADA CO\n\u2022 FICTIONAL TWO\nConvictions on 2 separate dates.", meters = 600.0).registryRecord()!!
        assertEquals("100 FICTION AVE, BOISE", r.address); assertEquals("Compliant", r.status); assertEquals("Mar 15, 2026", r.lastRegistered)
        assertEquals(listOf("FICTIONAL \u2013 WITH A DASH", "FICTIONAL TWO"), r.offenses.map { it.text })
        assertEquals(listOf("18-0000", "Jun 01, 2010", "ADA CO"), r.offenses[0].let { listOf(it.statute, it.date, it.place) })
        assertEquals(listOf("Convictions on 2 separate dates."), r.notes)
    }

    @Test fun nothingInARegistryRecordIsDropped() {
        val r = record("1 A ST\nOffense details unavailable (open the official record).\nSomething new").registryRecord()!!
        assertNull(r.status); assertTrue(r.offenses.isEmpty()); assertEquals(listOf("Offense details unavailable (open the official record).", "Something new"), r.notes)
        assertEquals("FICTIONAL", record("1 A ST\nOffense (as listed): 18-0000 \u2013 FICTIONAL").registryRecord()!!.offenses.single().text)
        assertNull(record("12 matches", id = "REGISTRY-summary").registryRecord())
    }
}
