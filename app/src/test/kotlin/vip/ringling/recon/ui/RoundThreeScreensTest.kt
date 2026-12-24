package vip.ringling.recon.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vip.ringling.recon.data.watch.WatchAlert
import vip.ringling.recon.data.watch.WatchItem
import vip.ringling.recon.domain.BreachReports
import vip.ringling.recon.domain.ExposureProfiles
import vip.ringling.recon.domain.Fact
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.PasswordAudit
import vip.ringling.recon.domain.SavedLogin
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.ui.known.KnownScreen
import vip.ringling.recon.ui.known.KnownUiState
import vip.ringling.recon.ui.passwords.AuditUiState
import vip.ringling.recon.ui.passwords.PasswordAuditScreen
import vip.ringling.recon.ui.results.BreachReportScreen
import vip.ringling.recon.ui.results.ResultsActions
import vip.ringling.recon.ui.results.breachDate
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.watch.WatchActions
import vip.ringling.recon.ui.watch.WatchScreen
import vip.ringling.recon.ui.watch.WatchUiState

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h2000dp")
class RoundThreeScreensTest {
    @get:Rule val rule = createComposeRule()
    private val ann = ScanInput("ann@x.example", InputType.EMAIL)
    private fun hibp(name: String, date: String, vararg classes: String) = Finding("BREACH-hibp-$name", ModuleId.BREACH, "$name · ${date.take(4)}", "d", Severity.EXPOSED, tags = classes.toList(), facts = listOf(Fact("Breach date", date), Fact("Verified", "Yes")))
    private val breaches = listOf(hibp("Adobe", "2013-10-04", "Email addresses", "Passwords"), hibp("Forum", "2019-01-01", "Email addresses"))

    @Test fun alertsShowWhatIsNewAndOpenTheTarget() {
        val opened = mutableListOf<String>(); val removed = mutableListOf<String>(); var checks = 0
        val st = WatchUiState(true, listOf(WatchItem(ann.raw, "2 known breaches", 1_000, InputType.EMAIL)), listOf(WatchAlert(1, "x.example", InputType.DOMAIN, "1 new subdomain (api)", listOf("api.x.example"), 2_000, seen = false)))
        rule.setContent { ReconTheme { WatchScreen(st, WatchActions(onRemove = { removed += it.email }, onCheck = { checks++ }, onOpen = { opened += "${it.type} ${it.raw}" }), {}, now = 60_000) } }
        rule.onNodeWithText("2 known breaches", substring = true).performClick()
        rule.onNodeWithContentDescription("Stop watching ann@x.example").performClick()
        rule.onNodeWithContentDescription("Check now").performClick()
        rule.onNodeWithText("ALERTS · 1 NEW").performClick()
        rule.onNodeWithText("api.x.example").assertExists()
        rule.onNodeWithText("1 new subdomain (api)").performClick()
        assertEquals(listOf("EMAIL ann@x.example", "DOMAIN x.example"), opened); assertEquals(listOf(ann.raw), removed); assertEquals(1, checks)
    }

    @Test fun aStaleWatchSaysItsChecksAreFailing() {
        rule.setContent { ReconTheme { WatchScreen(WatchUiState(true, listOf(WatchItem(ann.raw, "2 known breaches", 1_000))), WatchActions(), {}, now = 5L * 86_400_000) } }
        rule.onNodeWithText("No full answer since then", substring = true).assertExists()
    }

    @Test fun aLeakedDetailListsItsPlaces() {
        val opened = mutableListOf<String>()
        val p = ExposureProfiles.build(listOf(ScanRecord("r1", ann, 1, breaches)))
        rule.setContent { ReconTheme { KnownScreen(KnownUiState(p), {}, { opened += "${it.recordId}/${it.finding.id}" }, {}) } }
        rule.onNodeWithText("Adobe").assertDoesNotExist()
        rule.onNodeWithText("Passwords").performClick()
        rule.onNodeWithText("Adobe").performClick()
        rule.onNodeWithText("PUBLIC · 0").performClick()
        rule.onNodeWithText("Nothing public found").assertExists()
        assertEquals(listOf("r1/BREACH-hibp-Adobe"), opened)
    }

    @Test fun thePasswordReportNeverShowsAPassword() {
        val logins = listOf(SavedLogin("a.example", "https://a.example", "ann", "shared-example"), SavedLogin("b.example", "https://b.example", "ann", "shared-example"), SavedLogin("c.example", "", "ann", "unchecked-example"))
        val report = PasswordAudit.report(PasswordAudit.reduce(logins) { it }, mapOf("shared-example" to 12L))
        val opened = mutableListOf<String>(); var deletes = 0
        val st = mutableStateOf<AuditUiState>(AuditUiState.Start("That file couldn't be read."))
        rule.setContent { ReconTheme { PasswordAuditScreen(st.value, {}, {}, { deletes++ }, { opened += it }, {}) } }
        rule.onNodeWithText("That file couldn't be read.").assertExists()
        rule.runOnIdle { st.value = AuditUiState.Done(report) }
        rule.onNodeWithText("1 couldn't be checked", substring = true).assertExists()
        rule.onNodeWithText("a.example").performClick()
        rule.onNodeWithText("DELETE FILE").performClick()
        rule.onNodeWithText("REUSED · 2").performClick()
        rule.onNodeWithText("ONE PASSWORD ON 2 LOGINS, AND IT LEAKED").assertExists()
        assertEquals(0, rule.onAllNodesWithText("-example", substring = true).fetchSemanticsNodes().size)
        assertEquals(listOf("https://a.example"), opened); assertEquals(1, deletes)
    }

    @Test fun theBreachReportFiltersAndMarksBreaches() {
        val marked = mutableListOf<Boolean>(); val opened = mutableListOf<String>()
        val report = BreachReports.build(breaches, listOf(breaches[0]))
        val done = setOf(vip.ringling.recon.data.HandledRepository.keyOf(report.events.first { it.first.name == "Adobe" }.tracking(ann)))
        rule.setContent { ReconTheme { BreachReportScreen(report, ann, done, ResultsActions(onReview = { _, on -> marked += on }, onOpenFinding = { opened += it.id }), {}) } }
        rule.onNodeWithText("NEW · 1").performClick()
        rule.onNodeWithText("Adobe").assertDoesNotExist()
        rule.onNodeWithText("Forum").performClick()
        rule.onNodeWithText("Mark secured").performClick()
        rule.onNodeWithText("TO SECURE · 1").performClick()
        rule.onNodeWithText("Adobe").assertDoesNotExist()
        rule.onNodeWithText("ALL · 2").performClick()
        rule.onNodeWithText("Adobe").performClick()
        rule.onNodeWithText("Reopen").performClick()
        assertEquals(listOf(true, false), marked)
        assertEquals(listOf("Oct 4, 2013", "May 2016", "2011", "Date unknown"), listOf("2013-10-04", "2016-05", "2011", "").map(::breachDate))
    }
}
