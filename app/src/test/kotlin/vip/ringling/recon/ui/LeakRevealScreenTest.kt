package vip.ringling.recon.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vip.ringling.recon.data.sources.breach.RevealedLeak
import vip.ringling.recon.data.sources.breach.RevealedValue
import vip.ringling.recon.ui.detail.LeakRevealCard
import vip.ringling.recon.ui.detail.LeakRevealState
import vip.ringling.recon.ui.detail.RevealedLeaks
import vip.ringling.recon.ui.theme.ReconTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LeakRevealScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun theAddressMustBeConfirmedBeforeAnythingCanBeShown() {
        var state by mutableStateOf(LeakRevealState("a@b.com"))
        var reveals = 0
        rule.setContent { ReconTheme { LeakRevealCard(state, onOwn = { state = LeakRevealState("a@b.com", hasKey = true, own = it) }, onReveal = { reveals++ }) } }
        rule.onNodeWithText("add a paid LeakCheck key", substring = true).assertExists()
        rule.runOnIdle { state = LeakRevealState("a@b.com", hasKey = true) }
        rule.onNodeWithText("Show what leaked").assertDoesNotExist()
        rule.onNodeWithText("This is my address").performClick()
        rule.onNodeWithText("Cancel").performClick()
        rule.onNodeWithText("Show what leaked").assertDoesNotExist()
        rule.onNodeWithText("This is my address").performClick()
        rule.onNodeWithText("Yes, it's mine").performClick()
        rule.onNodeWithText("Show what leaked").performClick()
        assertEquals(1, reveals)
    }

    @Test fun passwordsStartHiddenAndShowInFullOnTap() {
        val leak = RevealedLeak("Example", "2019-01", listOf(RevealedValue("Password", "hunter2-FAKE", true), RevealedValue("Username", "neo", false)))
        rule.setContent { ReconTheme { RevealedLeaks("a@b.com", listOf(leak), {}) } }
        rule.onNodeWithText("neo").assertExists()
        rule.onAllNodesWithText("hunter2-FAKE").assertCountEquals(0)
        rule.onNodeWithText("tap to show", substring = true).performClick()
        rule.onNodeWithText("hunter2-FAKE").assertExists().performClick()
        rule.onAllNodesWithText("hunter2-FAKE").assertCountEquals(0)
    }
}
