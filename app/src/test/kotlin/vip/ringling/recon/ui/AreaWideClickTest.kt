package vip.ringling.recon.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.onNodeWithContentDescription
import vip.ringling.recon.domain.Geo
import vip.ringling.recon.domain.GeoPoint
import vip.ringling.recon.domain.MapMemory
import vip.ringling.recon.ui.components.LocalUserLocation
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.performScrollTo
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vip.ringling.recon.data.mock.MockData
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.ui.components.LocalImagesEnabled
import vip.ringling.recon.ui.results.AreaScreen
import vip.ringling.recon.ui.results.ResultsActions
import vip.ringling.recon.ui.results.ResultsUiState
import vip.ringling.recon.ui.theme.ReconTheme

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w841dp-h701dp-land-xhdpi")
class AreaWideClickTest {
    @get:Rule val rule = createComposeRule()

    @Test fun zipFollowsTheSearchAndPinsUntilTheUserMovesTheMap() {
        MapMemory.reset()
        val zip = ScanInput("83814", InputType.ZIP)
        val state = mutableStateOf(ResultsUiState(input = zip, registryAck = true))
        val gps = mutableStateOf(GeoPoint(43.61, -116.2))
        rule.setContent {
            ReconTheme(vip.ringling.recon.data.settings.ThemeMode.DARK, dynamicColor = false) {
                CompositionLocalProvider(LocalImagesEnabled provides false, LocalUserLocation provides gps.value) {
                    AreaScreen(state.value, ResultsActions(), split = true)
                }
            }
        }
        fun expectCenter(lat: Double, lng: Double) = rule.runOnIdle {
            val camera = MapMemory.camera("area:" + state.value.input!!.raw)
            assertEquals(lat, Geo.latAt(camera.cy, camera.zoom), 0.00001)
            assertEquals(lng, Geo.lngAt(camera.cx, camera.zoom), 0.00001)
        }
        expectCenter(47.69066, -116.654917)
        val pin = MockData.registry(zip).first { it.id.startsWith("REGISTRY-ID") }.copy(geo = GeoPoint(47.68, -116.78))
        rule.runOnIdle { state.value = state.value.copy(findings = listOf(pin)) }
        expectCenter(47.68, -116.78)
        rule.runOnIdle { gps.value = GeoPoint(42.9, -112.4) }
        expectCenter(47.68, -116.78)
        rule.onNodeWithContentDescription("Zoom in").performClick()
        rule.runOnIdle { state.value = state.value.copy(findings = listOf(pin.copy(geo = GeoPoint(47.7, -116.8)))) }
        expectCenter(47.68, -116.78)
        rule.onNodeWithContentDescription("Fit all").performClick()
        expectCenter(47.7, -116.8)
        rule.onNodeWithContentDescription("Zoom in").performClick()
        rule.runOnIdle { state.value = ResultsUiState(input = ScanInput("83201", InputType.ZIP), registryAck = true) }
        expectCenter(42.90602, -112.373628)
        MapMemory.reset()
    }

    @Test fun openRecordInTheWidePaneOpensTheSelectedRecord() {
        val zip = ScanInput("83702", InputType.ZIP)
        val findings = MockData.registry(zip)
        val sel = findings.first { it.id.startsWith("REGISTRY-ID") }
        var opened: Finding? = null; var selected: Finding? = null
        rule.setContent {
            ReconTheme(vip.ringling.recon.data.settings.ThemeMode.DARK, dynamicColor = false) {
                CompositionLocalProvider(LocalImagesEnabled provides false) {
                    AreaScreen(
                        ResultsUiState(input = zip, findings = findings, registryAck = true, selectedId = sel.id),
                        ResultsActions(onFinding = { selected = it }, onOpenFinding = { opened = it }), split = true,
                    )
                }
            }
        }
        rule.onNodeWithText("Open record", ignoreCase = true).performClick()
        assertEquals(sel.id, opened?.id, "Open record must navigate to the record's detail")
    }

    @Test fun chevronOnARecordRowOpensItWhileTheRowOnlySelects() {
        val zip = ScanInput("83702", InputType.ZIP)
        val findings = MockData.registry(zip)
        var opened: Finding? = null; var selected: Finding? = null
        rule.setContent {
            ReconTheme(vip.ringling.recon.data.settings.ThemeMode.DARK, dynamicColor = false) {
                CompositionLocalProvider(LocalImagesEnabled provides false) {
                    AreaScreen(
                        ResultsUiState(input = zip, findings = findings, registryAck = true),
                        ResultsActions(onFinding = { selected = it }, onOpenFinding = { opened = it }), split = true,
                    )
                }
            }
        }
        val chevron = rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("has onClickLabel Open record details") { n ->
            n.config.getOrNull(SemanticsActions.OnClick)?.label == "Open record details"
        })
        chevron[0].performClick()
        assertEquals(true, opened != null && selected == null, "chevron opens, it does not just select")
    }

    @Test fun phonePinPreviewShowsTheRecordAndOpensItFromDetails() {
        val zip = ScanInput("83702", InputType.ZIP)
        val findings = MockData.registry(zip)
        val sel = findings.first { it.id.startsWith("REGISTRY-ID") }
        var opened: Finding? = null
        rule.setContent {
            ReconTheme(vip.ringling.recon.data.settings.ThemeMode.DARK, dynamicColor = false) {
                CompositionLocalProvider(LocalImagesEnabled provides false) {
                    AreaScreen(ResultsUiState(input = zip, findings = findings, registryAck = true, selectedId = sel.id), ResultsActions(onOpenFinding = { opened = it }), split = false)
                }
            }
        }
        rule.onNodeWithText(sel.title).assertIsDisplayed()
        rule.onNodeWithText("Details", ignoreCase = true).performClick()
        assertEquals(sel.id, opened?.id)
    }
}
