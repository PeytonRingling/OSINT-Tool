package vip.ringling.recon.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vip.ringling.recon.data.sources.identity.InMemorySiteHealth
import vip.ringling.recon.data.sources.identity.Site
import vip.ringling.recon.data.sources.identity.SiteControls
import vip.ringling.recon.ui.settings.SitesScreen
import vip.ringling.recon.ui.settings.SitesUiState
import vip.ringling.recon.ui.theme.ReconTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SitesScreenTest {
    @get:Rule val rule = createComposeRule()

    private val sites = listOf(Site("GitHub", "u"), Site("Periscope", "u", disabled = "Shut down in 2021 (checked 2026-12-16)"))

    private fun state(s: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, s)

    @Test fun togglingASiteReportsTheChoiceAndDriftedSitesHaveNoSwitch() {
        val toggles = mutableListOf<Pair<String, Boolean>>()
        var off by mutableStateOf(emptySet<String>())
        rule.setContent {
            ReconTheme {
                SitesScreen(SitesUiState(rows = SiteControls.rows(sites, off, InMemorySiteHealth()), loaded = true), {}, { s, on -> toggles += s to on; off = if (on) off - s else off + s }, {})
            }
        }
        rule.onNodeWithText("1 of 2 on · 1 drifted · 0 blocked").assertExists()
        rule.onNodeWithContentDescription("Check GitHub in username sweeps").assert(state("On")).performClick()
        assertEquals(listOf("GitHub" to false), toggles)
        rule.onNodeWithContentDescription("Check GitHub in username sweeps").assert(state("Off"))
        rule.onNodeWithText("0 of 2 on · 1 drifted · 0 blocked").assertExists()
        rule.onNodeWithContentDescription("Check Periscope in username sweeps").assertDoesNotExist()
        rule.onNodeWithText("Shut down in 2021 (checked 2026-12-16)").assertExists()
    }

    @Test fun searchFiltersAndSaysWhenNothingMatches() {
        rule.setContent { ReconTheme { SitesScreen(SitesUiState(query = "zzz", rows = SiteControls.rows(sites, emptySet(), InMemorySiteHealth()), loaded = true), {}, { _, _ -> }, {}) } }
        rule.onNodeWithText("GitHub").assertDoesNotExist()
        rule.onNodeWithText("No site matches “zzz”.").assertExists()
    }
}
