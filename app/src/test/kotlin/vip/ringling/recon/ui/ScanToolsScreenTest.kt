package vip.ringling.recon.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.navigation.compose.composable
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.LogMath
import vip.ringling.recon.domain.LogTarget
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.ModuleStatus
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord
import vip.ringling.recon.domain.ScanSnapshot
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.domain.TargetHistory
import vip.ringling.recon.ui.log.HistoryRoute
import vip.ringling.recon.ui.log.LogActions
import vip.ringling.recon.ui.log.LogScreen
import vip.ringling.recon.ui.log.LogUiState
import vip.ringling.recon.ui.log.TargetHistoryScreen
import vip.ringling.recon.ui.radar.ScanSeveralForm
import vip.ringling.recon.ui.results.ExposureScreen
import vip.ringling.recon.ui.results.FindingFilter
import vip.ringling.recon.ui.results.FindingsList
import vip.ringling.recon.ui.results.ResultsActions
import vip.ringling.recon.ui.results.ResultsUiState
import vip.ringling.recon.ui.theme.ReconTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h914dp-xhdpi")
class ScanToolsScreenTest {
    @get:Rule val rule = createComposeRule()
    private val me = ScanInput("ann", InputType.USERNAME)
    private fun f(id: String, title: String, sev: Severity = Severity.INFO, module: ModuleId = ModuleId.IDENTITY) = Finding(id, module, title, "detail", sev)
    private val results = ResultsUiState(
        input = me, findings = listOf(f("1", "GitHub"), f("2", "Forum", Severity.EXPOSED), f("3", "Chess"), f("4", "Mastodon"), f("5", "Keybase")),
        statuses = mapOf(ModuleId.IDENTITY to ModuleStatus.DONE, ModuleId.BREACH to ModuleStatus.FAILED, ModuleId.CODE to ModuleStatus.DONE), errors = mapOf(ModuleId.BREACH to "timeout"),
    )

    @Test fun aPastedListIsScannedWithItsCaseName() {
        var got: Pair<List<ScanInput>, String>? = null
        rule.setContent { ReconTheme { ScanSeveralForm({ l, n -> got = l to n }, {}, initial = "ann@example.com\nexample.org\n83702") } }
        rule.onNodeWithText("1 email, 1 domain").assertExists()
        rule.onNodeWithText("Skipped, areas run one at a time: 83702").assertExists()
        rule.onNodeWithContentDescription("Save these to a new case, optional name").performTextInput("Mine")
        rule.onNodeWithText("Scan all 2").performClick()
        assertEquals(listOf("ann@example.com", "example.org") to "Mine", got!!.first.map { it.raw } to got!!.second)
    }

    @Test fun nothingStartsWhileAnotherRunIsGoing() {
        rule.setContent { ReconTheme { ScanSeveralForm({ _, _ -> error("must not start") }, {}, busy = true, initial = "ann@example.com") } }
        rule.onNodeWithText("Scan").assertIsNotEnabled()
    }

    @Test fun findingsCanBeSearchedAndAFailureIsNotAnEmptyResult() {
        rule.setContent { ReconTheme { FindingsList(results, ResultsActions(), onBack = {}) } }
        rule.onNodeWithText("Breach check failed: timeout").assertExists()
        rule.onNodeWithText("Nothing found by Code footprint").assertExists()
        rule.onNodeWithContentDescription("Search findings").performTextInput("chess")
        rule.onNodeWithText("1 finding").assertIsDisplayed()
        rule.onNodeWithText("Chess").assertExists(); rule.onNodeWithText("GitHub").assertDoesNotExist()
    }

    @Test fun theCountsUnderTheScoreOpenTheListTheyCount() {
        val calls = mutableListOf<Any>()
        rule.setContent { ReconTheme { ExposureScreen(results, ResultsActions(onFilter = { calls += it }, onShowFindings = { calls += "list" })) } }
        rule.onNodeWithContentDescription("1 Exposed").performClick()
        assertEquals(listOf<Any>(FindingFilter.EXPOSED, "list"), calls)
    }

    @Test fun aTargetWithSeveralScansOpensItsHistory() {
        val snaps = listOf(1L, 2L).map { ScanSnapshot("$it", InputType.USERNAME, "ann", it, 10, 0, 2, emptyList()) }
        var opened: LogTarget? = null
        rule.setContent { ReconTheme { LogScreen(LogUiState(LogMath.targets(snaps), snaps, now = 3), LogActions(onHistory = { opened = it })) } }
        rule.onNodeWithContentDescription("Risk over 2 scans", substring = true).performClick()
        assertEquals("ann", opened?.value)
    }

    @Test fun theHistoryRouteKeepsTheTargetIntact() {
        val seen = mutableListOf<String?>()
        lateinit var nav: androidx.navigation.NavHostController
        rule.setContent {
            nav = androidx.navigation.compose.rememberNavController()
            androidx.navigation.compose.NavHost(nav, "history") {
                composable("history") {}
                composable(HistoryRoute.PATTERN, arguments = HistoryRoute.arguments) { e -> androidx.compose.runtime.SideEffect { seen += e.arguments?.getString("type") + " " + e.arguments?.getString("value") } }
            }
        }
        val odd = listOf(ScanInput("+12085550142", InputType.PHONE), ScanInput("a+b&c=d@example.com", InputType.EMAIL), ScanInput("2001:db8::1", InputType.IP), ScanInput("50%_off/x", InputType.USERNAME))
        odd.forEach { i -> rule.runOnUiThread { nav.navigate(HistoryRoute.of(i)) }; rule.waitForIdle() }
        assertEquals(odd.map { "${it.type.name} ${it.raw}" }, seen.distinct())
    }

    @Test fun historyShowsEachChangeAndOpensThatScan() {
        val opened = mutableListOf<String>()
        val h = TargetHistory.build(me, listOf(ScanRecord("a", me, 1, listOf(f("1", "GitHub"))), ScanRecord("b", me, 2, listOf(f("2", "Forum", Severity.EXPOSED)))))
        rule.setContent { ReconTheme { TargetHistoryScreen(h, {}, { opened += it }, {}, now = 3) } }
        rule.onNodeWithText("Not in this scan: GitHub").assertExists()
        rule.onNodeWithText("New: Forum").performClick()
        assertEquals(listOf("b"), opened)
    }
}
