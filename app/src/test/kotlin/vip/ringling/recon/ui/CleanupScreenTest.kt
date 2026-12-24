package vip.ringling.recon.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vip.ringling.recon.data.CleanupView
import vip.ringling.recon.domain.AccountChoice
import vip.ringling.recon.domain.AccountCleanup
import vip.ringling.recon.domain.BrokerState
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.RadarTarget
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.ui.cleanup.CleanupActions
import vip.ringling.recon.ui.cleanup.CleanupScreen
import vip.ringling.recon.ui.cleanup.CleanupUiState
import vip.ringling.recon.ui.radar.RadarActions
import vip.ringling.recon.ui.radar.RadarScreen
import vip.ringling.recon.ui.radar.RadarUiState
import vip.ringling.recon.ui.settings.SettingsActions
import vip.ringling.recon.ui.settings.SettingsScreen
import vip.ringling.recon.ui.settings.SettingsUiState
import vip.ringling.recon.ui.settings.SysPart
import vip.ringling.recon.ui.theme.ReconTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h914dp-xhdpi")
class CleanupScreenTest {
    @get:Rule val rule = createComposeRule()
    private val jane = ScanInput("jane", InputType.USERNAME)
    private val rows = listOf("GitHub" to "https://github.com/jane", "Forum" to "https://forum.example/jane").map { (n, u) -> Finding("IDENTITY-$n", ModuleId.IDENTITY, n, "d", Severity.INFO, u) }
    private val view = CleanupView(AccountCleanup.build(listOf(ScanRecord("1", jane, 1, rows))) { _, _ -> null }, 0, emptyMap())
    private fun tap(text: String) = rule.onNodeWithText(text, ignoreCase = true).performClick()

    @Test fun anAccountOpensItsOfficialStepsAndCanBeMarkedClosed() {
        val opened = mutableListOf<String>(); val marked = mutableListOf<Pair<String, AccountChoice?>>()
        rule.setContent { ReconTheme { CleanupScreen(CleanupUiState(view), CleanupActions(onOpen = { opened += it }, onMark = { a, c -> marked += a.site to c })) } }
        tap("GitHub"); tap("How to close it"); tap("I closed it")
        assertTrue(opened.single().startsWith("https://docs.github.com/")); assertEquals(listOf<Pair<String, AccountChoice?>>("GitHub" to AccountChoice.CLOSED), marked)
        tap("GitHub"); tap("Forum"); tap("Search how to close it")
        assertTrue("jane" !in opened.last(), "a web search never carries the account name")
    }

    @Test fun brokersOpenTheirOwnPageAndKeepProgress() {
        val opened = mutableListOf<String>(); val states = mutableListOf<BrokerState?>()
        rule.setContent { ReconTheme { CleanupScreen(CleanupUiState(view), CleanupActions(onOpen = { opened += it }, onBroker = { _, s -> states += s }), initialTab = 1) } }
        tap("Spokeo"); tap("Open opt-out page"); tap("I asked")
        assertEquals("https://www.spokeo.com/optout", opened.single()); assertEquals(listOf<BrokerState?>(BrokerState.REQUESTED), states)
    }

    @Test fun aTemporarySessionOffersNoMarks() {
        rule.setContent { ReconTheme { CleanupScreen(CleanupUiState(view, canMark = false), CleanupActions()) } }
        tap("GitHub"); rule.onNodeWithText("I closed it", ignoreCase = true).assertDoesNotExist(); rule.onNodeWithText("Not mine").assertDoesNotExist()
    }

    @Test fun aPastTargetCanBeReopenedWhileTyping() {
        val opened = mutableListOf<String>()
        val t = RadarTarget(jane, 40, null, 1, 1, "rec")
        rule.setContent { ReconTheme { RadarScreen(RadarUiState(query = "jan", matches = listOf(t)), RadarActions(onTarget = { opened += it.recordId!! })) } }
        tap("jane"); assertEquals(listOf("rec"), opened)
    }

    @Test fun systemOpensThePartAnotherScreenAskedFor() {
        var done = 0
        rule.setContent { ReconTheme { SettingsScreen(SettingsUiState(), SettingsActions(), openPart = SysPart.DATA, onOpened = { done++ }) } }
        rule.onNodeWithText("Wipe everything").assertExists(); assertEquals(1, done)
        tap("Sources"); rule.onNodeWithText("Username sites").assertExists(); rule.onNodeWithText("Wipe everything").assertDoesNotExist()
    }

    @Test fun theLetterGoesToTheMailAppWithWhatIsKnown() {
        val sent = mutableListOf<vip.ringling.recon.domain.DeletionRequest>()
        val start = vip.ringling.recon.domain.DeletionRequest("GitHub", broker = false, username = "jane")
        rule.setContent { ReconTheme { vip.ringling.recon.ui.cleanup.RequestForm(start, CleanupActions(onMail = { sent += it }), {}) } }
        tap("California"); tap("Open in mail")
        assertEquals(vip.ringling.recon.domain.PrivacyLaw.CALIFORNIA, sent.single().law); assertEquals("jane", sent.single().username)
    }

    @Test fun theDueCountAndReminderSwitchShowOnceSomethingWasAsked() {
        val on = mutableListOf<Boolean>()
        val asked = view.copy(brokers = mapOf("spokeo" to vip.ringling.recon.domain.BrokerMark(BrokerState.REQUESTED, 0)))
        rule.setContent { ReconTheme { CleanupScreen(CleanupUiState(asked), CleanupActions(onReminders = { on += it }), now = 40L * 86_400_000) } }
        rule.onNodeWithText("1 request to check again").assertIsDisplayed()
        rule.onNode(androidx.compose.ui.test.hasContentDescription("Clean up reminders")).performClick()
        assertEquals(listOf(true), on)
    }
}
