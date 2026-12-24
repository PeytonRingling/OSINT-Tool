package vip.ringling.recon.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import java.time.LocalDate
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
import vip.ringling.recon.data.phone.PhoneCheckStore
import vip.ringling.recon.data.phone.PhoneInspector
import vip.ringling.recon.domain.Grant
import vip.ringling.recon.domain.PhoneApp
import vip.ringling.recon.domain.PhoneCheck
import vip.ringling.recon.domain.PhoneFacts
import vip.ringling.recon.domain.Power
import vip.ringling.recon.ui.phone.PhoneActions
import vip.ringling.recon.ui.phone.PhoneScreen
import vip.ringling.recon.ui.phone.PhoneUiState
import vip.ringling.recon.ui.radar.HomeStatus
import vip.ringling.recon.ui.radar.RadarActions
import vip.ringling.recon.ui.radar.RadarScreen
import vip.ringling.recon.ui.radar.RadarUiState
import vip.ringling.recon.ui.radar.Standing
import vip.ringling.recon.ui.theme.ReconTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h914dp")
class PhoneScreenTest {
    @get:Rule val rule = createComposeRule()
    private val facts = PhoneFacts(true, "2026-12-01", false, listOf(PhoneApp("com.example.x", "Example X", grants = setOf(Grant.CAMERA), reads = setOf(Power.NOTIFICATIONS))))
    private fun state(canMark: Boolean = true) = PhoneUiState(PhoneCheck.report(facts, emptySet(), null, LocalDate.of(2026, 12, 24), PhoneCheckStore::key), canMark = canMark)

    @Test fun anAppCanBeVouchedForAndOpened() {
        val seen = mutableListOf<Any>()
        rule.setContent { ReconTheme { PhoneScreen(state(), PhoneActions(onApp = { seen += it }, onAccess = { seen += it }, onKnown = { a, on -> seen += a.app.id to on }), {}) } }
        rule.onNodeWithText("Change access").performClick(); rule.onNodeWithText("App settings").performClick(); rule.onNodeWithText("I know it").performClick()
        assertEquals(listOf<Any>(Power.NOTIFICATIONS, "com.example.x", "com.example.x" to true), seen)
    }

    @Test fun aFailedReadIsNeverAllClear() {
        rule.setContent { ReconTheme { PhoneScreen(PhoneUiState(failed = true), PhoneActions(), {}) } }
        rule.onNodeWithText("so nothing was checked", substring = true).assertExists(); rule.onNodeWithText("Nothing to look at").assertDoesNotExist()
    }

    @Test fun aTemporarySessionCannotVouch() {
        rule.setContent { ReconTheme { PhoneScreen(state(canMark = false), PhoneActions(), {}) } }
        rule.onNodeWithText("App settings").assertExists(); rule.onNodeWithText("I know it").assertDoesNotExist()
    }

    @Test fun theBreachListIsOnlyFetchedOnATap() {
        var asked = 0
        rule.setContent { ReconTheme { PhoneScreen(state(), PhoneActions(onCompare = { asked++ }), {}) } }
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Compare my apps")); assertEquals(0, asked)
        rule.onNodeWithText("Compare my apps").performClick(); assertEquals(1, asked)
    }

    @Test fun homeLeadsToEveryTool() {
        val opened = mutableListOf<String>()
        rule.setContent {
            ReconTheme {
                RadarScreen(RadarUiState(), RadarActions(onKnown = { opened += "known" }, onCleanup = { opened += "cleanup" }, onPhone = { opened += "phone" }, onWatch = { opened += "watch" }, onBreaches = { opened += "breaches" }, onPasswords = { opened += "passwords" }, onTwoStep = { opened += "twostep" }, onGuides = { opened += "guides" }),
                    standing = Standing(null), status = HomeStatus(phoneOpen = 2, newAlerts = 1))
            }
        }
        rule.onNodeWithText("2 to review").assertExists(); rule.onNodeWithText("1 new alert").assertExists()
        listOf("What\u2019s out there", "Clean up", "Phone check-up", "Watchlist", "Breach feed", "Passwords", "Two-step sign-in", "Get help").forEach { rule.onNodeWithText(it).performScrollTo().assertIsDisplayed().performClick() }
        assertEquals(listOf("known", "cleanup", "phone", "watch", "breaches", "passwords", "twostep", "guides"), opened)
    }

    @Test fun theStoreKeepsOnlyHashes() = runBlocking {
        val store = PhoneCheckStore(ApplicationProvider.getApplicationContext()); store.clear()
        assertNull(store.lastSeen()); assertNull(store.status.first())
        val k = PhoneCheckStore.key("com.example.x", listOf(Power.SCREEN)); assertTrue("example" !in k)
        store.record(setOf(k), 3, now = 5); store.setKnown(k, true)
        assertEquals(setOf(k), store.lastSeen()); assertEquals(3, store.status.first()?.open); assertEquals(setOf(k), store.known.first())
        store.setKnown(k, false); assertTrue(store.known.first().isEmpty()); store.clear()
    }

    @Test fun thisDeviceCanBeRead() = runBlocking {
        val r = PhoneInspector(ApplicationProvider.getApplicationContext()).read()
        assertTrue(r.apps.none { it.id == "vip.ringling.recon" })
    }
}
