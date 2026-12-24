package vip.ringling.recon.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vip.ringling.recon.data.lab.LinkIntel
import vip.ringling.recon.data.lab.LinkTracer
import vip.ringling.recon.data.lab.VirusTotal
import vip.ringling.recon.data.net.Endpoints
import vip.ringling.recon.data.net.Http
import vip.ringling.recon.data.secret.ApiKeys
import vip.ringling.recon.data.sources.breach.PwnedPasswords
import vip.ringling.recon.domain.ApiKeyId
import vip.ringling.recon.domain.Guides
import vip.ringling.recon.ui.guides.GuideScreen
import vip.ringling.recon.ui.lab.LabActions
import vip.ringling.recon.ui.lab.LabScreen
import vip.ringling.recon.ui.lab.LabViewModel
import vip.ringling.recon.ui.theme.ReconTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h914dp")
class LabGuidesTest {
    @get:Rule val rule = createComposeRule()

    private fun vm(): LabViewModel {
        val http = Http(); val e = Endpoints()
        val keys = object : ApiKeys { override val keys = kotlinx.coroutines.flow.MutableStateFlow(emptyMap<ApiKeyId, String>()); override fun set(id: ApiKeyId, value: String) = Unit }
        return LabViewModel(LinkTracer(http), PwnedPasswords(http), LinkIntel(http, e), VirusTotal(http, keys, e))
    }

    @Test fun aPastedMessageIsCheckedAndBackReturnsToTheBox() {
        var guides = 0
        val vm = vm()
        rule.setContent { ReconTheme { LabScreen(vm, LabActions(onGuides = { guides++ })) } }
        rule.onNode(hasSetTextAction()).performTextReplacement("URGENT: your account is suspended, verify your password at http://paypal.com.account-check.example/login")
        rule.onNodeWithText("Check this message").performClick()
        rule.onNodeWithText("Very likely a scam", ignoreCase = true).assertExists()
        rule.onNodeWithText("Already clicked, replied or paid?").performScrollTo().performClick()
        assertEquals(1, guides)
        rule.onNodeWithContentDescription("Back").performScrollTo().performClick()
        rule.onNodeWithText("Is this safe?").assertExists(); rule.onNodeWithText("Check it").assertExists()
    }

    @Test fun aPastedLinkIsOnlyPutInTheBox() {
        val vm = vm()
        rule.setContent { ReconTheme { LabScreen(vm, LabActions()) } }
        rule.onNode(hasSetTextAction()).performTextReplacement("https://example.com/a")
        rule.onNodeWithText("Look at this link").performClick()
        rule.onNodeWithText("https://example.com/a").assertExists(); rule.onNodeWithText("Follow link").assertExists()
    }

    @Test fun guideStepsTickAndLinksOpen() {
        val g = checkNotNull(Guides.find("identity")); val seen = mutableListOf<Any>()
        rule.setContent { ReconTheme { GuideScreen(g, setOf(0), true, {}, { i, on -> seen += i to on }, {}, { seen += it }) } }
        rule.onNodeWithText(g.steps[1].title).performClick(); rule.onNodeWithText(g.steps[0].title).performClick()
        rule.onNodeWithText("Freeze pages on USA.gov").performClick()
        assertEquals(listOf<Any>(1 to true, 0 to false, "https://www.usa.gov/credit-freeze"), seen)
    }
}
