package vip.ringling.recon.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vip.ringling.recon.data.net.ProxyMode
import vip.ringling.recon.data.settings.AppSettings
import vip.ringling.recon.data.settings.ThemeMode
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.ModuleStatus
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.ui.components.LocalImagesEnabled
import vip.ringling.recon.ui.results.ExposureScreen
import vip.ringling.recon.ui.results.ResultsActions
import vip.ringling.recon.ui.results.ResultsUiState
import vip.ringling.recon.ui.settings.SettingsActions
import vip.ringling.recon.ui.settings.SettingsScreen
import vip.ringling.recon.ui.settings.SettingsUiState
import vip.ringling.recon.ui.theme.ReconTheme

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h914dp-xhdpi")
class ScreenBehaviourTest {
    @get:Rule val rule = createComposeRule()

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) = rule.setContent {
        ReconTheme(ThemeMode.DARK, dynamicColor = false) { CompositionLocalProvider(LocalImagesEnabled provides false) { content() } }
    }

    @Test fun aRunningScanCanBeStopped() {
        android.provider.Settings.Global.putFloat(org.robolectric.RuntimeEnvironment.getApplication().contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        rule.mainClock.autoAdvance = false
        var stops = 0
        show { ExposureScreen(ResultsUiState(input = ScanInput("jane", InputType.USERNAME), statuses = mapOf(ModuleId.IDENTITY to ModuleStatus.RUNNING), running = true), ResultsActions(onStop = { stops++ })) }
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("STOP", ignoreCase = true).performClick()
        rule.mainClock.advanceTimeBy(500)
        assertEquals(1, stops)
    }

    @Test fun longGroupsStartShortAndOpenOnRequest() {
        val found = (1..80).map { Finding("IDENTITY-s$it", ModuleId.IDENTITY, "Site number $it", "d", Severity.INFO) }
        show { ExposureScreen(ResultsUiState(input = ScanInput("jane", InputType.USERNAME), findings = found, statuses = mapOf(ModuleId.IDENTITY to ModuleStatus.DONE)), ResultsActions()) }
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("SHOW ALL 80", ignoreCase = true))
        rule.onNodeWithText("Site number 26").assertDoesNotExist()
        rule.onNodeWithText("SHOW ALL 80", ignoreCase = true).performScrollTo().performClick()
        rule.onNodeWithText("Site number 80").assertExists()
    }

    @Test fun theProxyPortCanBeClearedAndRetyped() {
        val settings = mutableStateOf(AppSettings(proxyMode = ProxyMode.CUSTOM, proxyHost = "10.0.0.2", proxyPort = 9050))
        show { SettingsScreen(SettingsUiState(settings.value), SettingsActions(onProxyPort = { settings.value = settings.value.copy(proxyPort = it) })) }
        val port = rule.onNodeWithContentDescription("Proxy Port")
        port.performScrollTo().performTextClearance()
        port.assertTextEquals("")
        port.performTextInput("1080")
        port.assertTextEquals("1080")
        assertEquals(1080, settings.value.proxyPort)
    }
}
