package vip.ringling.recon.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vip.ringling.recon.domain.CheckupBuilder
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.ui.plan.PlanScreen
import vip.ringling.recon.ui.plan.PlanUiState
import vip.ringling.recon.ui.theme.ReconTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h1600dp")
class PlanScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun plan(handled: Set<String> = emptySet()) = CheckupBuilder.build(listOf(ScanRecord("r1", ScanInput("a@x.com", InputType.EMAIL), 1, listOf("Adobe", "Zynga").map {
        Finding("BREACH-hibp-$it", ModuleId.BREACH, it, "d", Severity.EXPOSED)
    }))) { it.finding.title in handled }

    @Test fun fixesOpenTheirFindingAndCanBeMarkedDone() {
        val marked = mutableListOf<Pair<String, Boolean>>(); val opened = mutableListOf<String>()
        rule.setContent { ReconTheme { PlanScreen(PlanUiState(true, plan(setOf("Zynga"))), {}, { f, d -> marked += f.title to d }, { opened += "${it.recordId}/${it.finding.id}" }) } }
        rule.onNodeWithText("1 of 2 fixes done", substring = true).assertExists()
        rule.onNodeWithText("a@x.com").performClick()
        rule.onNodeWithText("MARK DONE").performClick()
        rule.onNodeWithText("DONE · 1").performClick()
        rule.onNodeWithText("MOVE BACK TO TO-DO").performClick()
        assertEquals(listOf("r1/BREACH-hibp-Adobe"), opened)
        assertEquals(listOf("Review details leaked by Adobe" to true, "Review details leaked by Zynga" to false), marked)
    }

    @Test fun loadingNothingScannedAndNothingLeftAreDifferent() {
        val st = androidx.compose.runtime.mutableStateOf(PlanUiState())
        rule.setContent { ReconTheme { PlanScreen(st.value, {}, { _, _ -> }, {}) } }
        rule.onNodeWithText("Nothing", substring = true).assertDoesNotExist()
        rule.runOnIdle { st.value = PlanUiState(true, null) }
        rule.onNodeWithText("Nothing scanned yet").assertExists()
        rule.runOnIdle { st.value = PlanUiState(true, plan(setOf("Adobe", "Zynga"))) }
        rule.onNodeWithText("Nothing left to do").assertExists()
    }
}
