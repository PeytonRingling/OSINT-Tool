package vip.ringling.recon.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import vip.ringling.recon.ui.cases.timelineRows
import vip.ringling.recon.domain.isRegistryRecord
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vip.ringling.recon.data.mock.MockData
import vip.ringling.recon.data.settings.AppSettings
import vip.ringling.recon.data.settings.ThemeMode
import androidx.compose.runtime.CompositionLocalProvider
import vip.ringling.recon.data.update.ReleaseInfo
import vip.ringling.recon.data.update.UpdateState
import vip.ringling.recon.domain.GeoPoint
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.ui.components.LocalImagesEnabled
import vip.ringling.recon.ui.map.FullscreenMapContent
import vip.ringling.recon.ui.map.LocalMapLayer
import vip.ringling.recon.ui.map.MapLayerState
import vip.ringling.recon.ui.map.LocalPinMode
import vip.ringling.recon.data.settings.PinMode
import vip.ringling.recon.ui.components.LocalUserLocation
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.ModuleStatus
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.domain.ScanSession
import vip.ringling.recon.ui.AppShell
import vip.ringling.recon.ui.ReconActions
import vip.ringling.recon.ui.signal.Tab
import vip.ringling.recon.ui.log.LogActions
import vip.ringling.recon.ui.log.LogMode
import vip.ringling.recon.ui.log.LogScreen
import vip.ringling.recon.ui.log.LogUiState
import vip.ringling.recon.ui.results.AreaScreen
import vip.ringling.recon.ui.results.ExposureScreen
import vip.ringling.recon.ui.results.FindingsList
import vip.ringling.recon.ui.results.ResultsActions
import vip.ringling.recon.ui.results.ResultsUiState
import vip.ringling.recon.ui.detail.DetailActions
import vip.ringling.recon.ui.detail.FindingDetail
import vip.ringling.recon.domain.ApiKeyId
import vip.ringling.recon.ui.settings.SettingsActions
import vip.ringling.recon.ui.settings.SettingsScreen
import vip.ringling.recon.ui.settings.SettingsUiState
import vip.ringling.recon.ui.theme.ReconTheme

/**
 * Renders every screen on the JVM at phone and Pixel Fold (unfolded) sizes in dark and light.
 * Record with: ./gradlew recordRoborazziDebug  → docs/screenshots/<device>-<theme>/<screen>.png
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ScreenshotTest(private val device: Device, private val dark: Boolean) {

    enum class Device(val dir: String, val qualifiers: String, val expanded: Boolean) {
        PHONE("phone", "w411dp-h914dp-port-xhdpi", false),
        FOLD("fold", "w841dp-h701dp-land-xhdpi", true),
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-dark={1}")
        fun params(): List<Array<Any>> = listOf<Array<Any>>(
            arrayOf<Any>(Device.PHONE, true), arrayOf<Any>(Device.PHONE, false),
            arrayOf<Any>(Device.FOLD, true), arrayOf<Any>(Device.FOLD, false),
        )

        private const val NOW = 1_760_000_000_000L
        private val email = ScanInput("alex.moreno@proton.me", InputType.EMAIL)
        private val domain = ScanInput("northwind-labs.io", InputType.DOMAIN)
        private val user = ScanInput("ghost_in_shell", InputType.USERNAME)
        private val zip = ScanInput("83702", InputType.ZIP)

        private val streaming = ScanSession(
            email,
            statuses = mapOf(ModuleId.BREACH to ModuleStatus.DONE, ModuleId.IDENTITY to ModuleStatus.RUNNING),
            findings = MockData.breach(email) + MockData.identity(email).take(2),
        )
        private val domainDone = ScanSession(
            domain, statuses = mapOf(ModuleId.DOMAIN to ModuleStatus.DONE), findings = MockData.domain(domain),
        )
        private val userDone = ScanSession(
            user,
            statuses = mapOf(ModuleId.BREACH to ModuleStatus.DONE, ModuleId.IDENTITY to ModuleStatus.DONE),
            findings = MockData.breach(user) + MockData.identity(user),
        )
        private val zipDone = ScanSession(
            zip, statuses = mapOf(ModuleId.REGISTRY to ModuleStatus.DONE), findings = MockData.registry(zip),
        )
        private val history = MockData.history(NOW)
        private val recents = history
        private val adobe = MockData.breach(email).first()
        private val noActions = ReconActions(DetailActions(), { _, _ -> })
    }

    @get:Rule val rule = createComposeRule()

    @Before fun setUp() {
        RuntimeEnvironment.setQualifiers(device.qualifiers)
    }

    private fun shot(name: String, tab: Tab? = Tab.HOME, me: GeoPoint? = null, tap: String? = null, content: @Composable (expanded: Boolean, pad: PaddingValues) -> Unit) {
        rule.setContent {
            ReconTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) {
              CompositionLocalProvider(LocalImagesEnabled provides false, LocalUserLocation provides me) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val expanded = maxWidth >= 840.dp
                        val snackbar = remember { SnackbarHostState() }
                        AppShell(tab, useRail = maxWidth >= 600.dp, snackbar = snackbar, onTab = {}) { pad ->
                            content(expanded, pad)
                        }
                    }
                }
              }
            }
        }
        tap?.let { rule.onNodeWithText(it).performClick(); rule.waitForIdle() }
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(2_500)
        rule.onRoot().captureRoboImage("../docs/screenshots/${device.dir}-${if (dark) "dark" else "light"}/$name.png")
    }

    private val radarTargets = listOf(
        vip.ringling.recon.domain.RadarTarget(ScanInput("test.user@example.com", InputType.EMAIL), 100, null, NOW - 7 * 60_000, 4, "a"),
        vip.ringling.recon.domain.RadarTarget(ScanInput("5555550123", InputType.PHONE), 12, null, NOW - 9 * 60_000, 2, "b"),
        vip.ringling.recon.domain.RadarTarget(ScanInput("testuser", InputType.USERNAME), 10, null, NOW - 12 * 3_600_000, 1, "c"),
        vip.ringling.recon.domain.RadarTarget(ScanInput("test.user2@example.com", InputType.EMAIL), 0, null, NOW - 11 * 3_600_000, 1, "d"),
        vip.ringling.recon.domain.RadarTarget(ScanInput("83338", InputType.ZIP), 0, 68, NOW - 11 * 60_000, 3, null),
        vip.ringling.recon.domain.RadarTarget(ScanInput("83301", InputType.ZIP), 0, 0, NOW - 11 * 3_600_000, 1, null),
    )

    @Test fun radar_idle() = shot("01_radar_idle") { expanded, pad ->
        vip.ringling.recon.ui.radar.RadarScreen(vip.ringling.recon.ui.radar.RadarUiState(targets = radarTargets), vip.ringling.recon.ui.radar.RadarActions(), contentPadding = pad, wide = expanded, standing = vip.ringling.recon.ui.radar.Standing(plan), status = vip.ringling.recon.ui.radar.HomeStatus(leakedKinds = 9, toCleanUp = 14, watching = 3, newAlerts = 1, phoneOpen = 2))
    }

    @Test fun radar_typing() = shot("02_radar_typing") { expanded, pad ->
        vip.ringling.recon.ui.radar.RadarScreen(
            vip.ringling.recon.ui.radar.RadarUiState(
                query = "test.user@example.com", detected = InputType.EMAIL,
                modules = listOf(ModuleId.BREACH, ModuleId.IDENTITY, ModuleId.EMAILINTEL, ModuleId.CODE), targets = radarTargets,
                matches = vip.ringling.recon.domain.pastMatches("test.user", radarTargets, 2),
            ),
            vip.ringling.recon.ui.radar.RadarActions(), contentPadding = pad, wide = expanded, standing = vip.ringling.recon.ui.radar.Standing(plan),
        )
    }

    @Test fun scan_several() = shot("02c_scan_several", tab = null) { _, pad ->
        Box(Modifier.fillMaxSize().padding(pad).padding(20.dp)) {
            vip.ringling.recon.ui.radar.ScanSeveralForm({ _, _ -> }, {}, initial = "test.user@example.com\ntestuser\n(208) 555-0142\nexample.com\n83702")
        }
    }

    private fun form(name: String, body: @Composable () -> Unit) = shot(name, tab = null) { _, pad ->
        Box(Modifier.fillMaxSize().padding(pad).padding(20.dp), contentAlignment = androidx.compose.ui.Alignment.Center) { androidx.compose.material3.Surface(color = ReconTheme.signal.panel, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), content = body) }
    }
    @Test fun name_search() = form("02d_name_search") { vip.ringling.recon.ui.radar.PersonSearchForm({}, {}, initial = "Alex Example") }
    @Test fun address_search() = form("02e_address_search") { vip.ringling.recon.ui.radar.AddressSearchForm({}, {}, initialStreet = "700 W Jefferson St", initialCity = "Boise") }

    @Test fun loadout_sheet() = shot("02b_loadout", tab = null) { _, pad ->
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF070A08)).padding(pad)) {
            vip.ringling.recon.ui.radar.LoadoutContent(ModuleId.entries.toSet(), true, { _, _ -> }, {}, {})
        }
    }

    private val hibpSamples = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        .decodeFromString<List<vip.ringling.recon.data.sources.breach.HibpBreach>>(vip.ringling.recon.data.fixture("hibp_samples.json"))
        .map { vip.ringling.recon.data.sources.breach.HibpMapper.breachFinding(it) }
        .let { l -> l.mapIndexed { i, f -> if (i == 0) f.copy(facts = f.facts + vip.ringling.recon.domain.Fact("Flags", "Stealer log — malware-harvested credentials")) else f } }

    private val exposureEmail = ResultsUiState(
        input = email,
        statuses = mapOf(ModuleId.BREACH to ModuleStatus.DONE, ModuleId.IDENTITY to ModuleStatus.DONE, ModuleId.EMAILINTEL to ModuleStatus.DONE, ModuleId.CODE to ModuleStatus.DONE),
        findings = hibpSamples + MockData.identity(email).take(1) + vip.ringling.recon.data.sources.emailintel.EmailAnalysis.analyze(email.raw, false, listOf("mx.google.com")),
    )

    private fun results(state: ResultsUiState): @Composable (Boolean, PaddingValues) -> Unit = { wide, pad ->
        val st = if (wide) state.copy(selectedId = state.selectedId ?: state.findings.firstOrNull { it.severity == vip.ringling.recon.domain.Severity.EXPOSED || it.isRegistryRecord }?.id) else state
        if (st.input?.type == InputType.ZIP) AreaScreen(st, ResultsActions(), contentPadding = pad, split = wide)
        else if (wide) vip.ringling.recon.ui.results.ExposureWide(st, ResultsActions(), pad)
        else ExposureScreen(st, ResultsActions(), contentPadding = pad)
    }

    @Test fun results_email() = shot("03_results_email", tab = null, content = results(exposureEmail))

    @Test fun findings_list() = shot("03b_findings_list", tab = null) { _, pad -> FindingsList(exposureEmail, ResultsActions(), contentPadding = pad, onBack = {}) }

    @Test fun results_username() = shot("04_results_username", tab = null, content = results(ResultsUiState(input = user, statuses = userDone.statuses, findings = userDone.findings)))

    @Test fun results_domain() = shot("05_results_domain", tab = null, content = results(ResultsUiState(input = domain, statuses = domainDone.statuses, findings = domainDone.findings)))

    @Test fun evidence_connections() {
        val rows = listOf("Public notice", "Meeting minutes", "Agenda PDF").mapIndexed { i, source ->
            vip.ringling.recon.data.db.NotebookEntry(i + 1L, "example", source, "[ ] Verify date #meeting /public", "Unverified", NOW)
        }
        rule.setContent {
            ReconTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                    androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) {
                        vip.ringling.recon.ui.signal.SubHeader("Private notebook", "Notebook", {})
                        vip.ringling.recon.ui.cases.ReviewTools(vip.ringling.recon.ui.cases.indexEntries(rows),
                            listOf(rows.first()), {}, {}, { _, _ -> })
                    }
                }
            }
        }
        rule.onRoot().captureRoboImage("../docs/screenshots/${device.dir}-${if (dark) "dark" else "light"}/11h_connections.png")
        rule.onNodeWithText("Review selected PDF").performClick()
        rule.onNodeWithText("Export private text?").assertExists()
        rule.onNodeWithText("Cancel").performClick()
    }

    @Test fun evidence_studio() {
        rule.setContent {
            ReconTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                    androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) {
                        vip.ringling.recon.ui.signal.SubHeader("Private notebook", "Evidence Studio", {})
                        vip.ringling.recon.ui.cases.Studio(
                            "example", emptyList(), { _, _ -> }, { _, _ -> error("No network in preview") }, { 0 }, {},
                        )
                    }
                }
            }
        }
        rule.onRoot().captureRoboImage("../docs/screenshots/${device.dir}-${if (dark) "dark" else "light"}/11g_studio.png")
    }

    @Test fun area_failed_lookup_guidance() {
        val failed = ResultsUiState(input = zip, statuses = mapOf(ModuleId.REGISTRY to ModuleStatus.FAILED), registryAck = true)
        rule.setContent {
            ReconTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) {
                vip.ringling.recon.ui.results.AreaSheetList(failed, ResultsActions(), emptyList(), null)
            }
        }
        rule.onNodeWithText("LOOKUP FAILED").assertExists()
        rule.onNodeWithText("No records", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Show distances").assertDoesNotExist()
        rule.onNodeWithText("Verify with Idaho").assertExists()
        rule.onNodeWithText("Spot an error?").performClick()
        rule.onNodeWithText("request a review", substring = true).assertExists()
        rule.onNodeWithText("Hide guidance").performClick()
        rule.onNodeWithText("request a review", substring = true).assertDoesNotExist()
    }

    @Test fun area_layer_touch_targets_with_system_insets() {
        val satellite = androidx.compose.runtime.mutableStateOf(false)
        rule.setContent {
            ReconTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) {
                CompositionLocalProvider(LocalImagesEnabled provides false,
                    LocalMapLayer provides MapLayerState(satellite.value) { satellite.value = it }) {
                    AreaScreen(ResultsUiState(input = zip, registryAck = true, findings = zipDone.findings),
                        ResultsActions(), contentPadding = PaddingValues(top = 48.dp), split = device.expanded)
                }
            }
        }
        val layer = rule.onNodeWithContentDescription("Switch to satellite")
        val zoom = rule.onNodeWithContentDescription("Zoom in")
        check(layer.fetchSemanticsNode().boundsInRoot.bottom <= zoom.fetchSemanticsNode().boundsInRoot.top)
        layer.performTouchInput { click() }
        rule.onNodeWithContentDescription("Switch to street map").performTouchInput { click() }
        layer.assertExists()
    }

    @Test fun area_group_legend_and_list() {
        val pair = zipDone.findings.filter { it.isRegistryRecord }.take(2)
        val entries = pair.map { it.copy(geo = pair.first().geo) }
        val mode = androidx.compose.runtime.mutableStateOf(PinMode.SMART)
        var picked: String? = null
        rule.setContent {
            ReconTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) {
                CompositionLocalProvider(LocalImagesEnabled provides false, LocalPinMode provides (mode.value to { m: PinMode -> mode.value = m })) {
                    AreaScreen(ResultsUiState(input = zip, statuses = zipDone.statuses, findings = entries, registryAck = true),
                        ResultsActions(onSelect = { picked = it.id }), split = device.expanded)
                }
            }
        }
        val group = rule.onNodeWithContentDescription("Choose from 2 overlapping pins")
        group.assertDoesNotExist()
        val pin = rule.onNodeWithContentDescription(entries.last().title)
        pin.performClick()
        rule.onNodeWithContentDescription("Collapse pins").assertExists()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("../docs/screenshots/${device.dir}-${if (dark) "dark" else "light"}/06g_smart_spread.png")
        pin.performTouchInput { click() }
        rule.runOnIdle { check(picked == entries.last().id); picked = null }
        rule.onNodeWithContentDescription("Map legend").performClick()
        rule.onNodeWithText("Classic").performClick()
        rule.onNodeWithText("Done").performClick()
        pin.performClick()
        rule.runOnIdle { check(picked == entries.last().id); picked = null }
        rule.onNodeWithContentDescription("Map legend").performClick()
        rule.onNodeWithText("Grouped").performClick()
        rule.onNodeWithText("Done").performClick()
        group.performClick()
        rule.onNodeWithText("Overlapping pins").assertExists()
        rule.onNode(hasText(entries.last().title) and hasAnyAncestor(isDialog())).performClick()
        rule.runOnIdle { check(picked == entries.last().id) }
        rule.onNodeWithContentDescription("Map legend").performClick()
        rule.onNodeWithText("Smart spread").assertExists()
        rule.onNodeWithText("Done").performClick()
        if (!device.expanded) {
            rule.onNodeWithContentDescription("Expand list").performClick()
            rule.waitForIdle()
            group.assertDoesNotExist()
            rule.onNodeWithContentDescription("Show map").performClick()
            group.assertExists()
        }
    }

    @Test fun area_fullscreen_panel() {
        rule.setContent {
            ReconTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) {
                CompositionLocalProvider(LocalImagesEnabled provides false) {
                    AreaScreen(ResultsUiState(input = zip, findings = zipDone.findings, registryAck = true, selectedId = zipDone.findings.first { it.isRegistryRecord }.id),
                        ResultsActions(), split = device.expanded)
                }
            }
        }
        val expand = rule.onNodeWithContentDescription("Expand map to full screen")
        expand.performTouchInput { click() }
        rule.onNodeWithText("Results (12)").performClick()
        rule.onNodeWithText("Hide results").performClick()
        rule.onNodeWithContentDescription("Close full screen map").performClick()
        expand.assertExists()
    }

    @Test fun area_gate() {
        val first = zipDone.findings.first { it.isRegistryRecord }
        shot("06_area_legal_notice", tab = null, content = results(ResultsUiState(input = zip,
            statuses = zipDone.statuses, findings = zipDone.findings, registryAck = false, selectedId = first.id)))
        rule.onNodeWithText(first.title).assertDoesNotExist()
        rule.onNodeWithText("Open record", ignoreCase = true).assertDoesNotExist()
    }

    @Test fun area_results() = shot("06b_area_results_distance", tab = null, me = GeoPoint(43.6125, -116.2105), content = results(ResultsUiState(input = zip, statuses = zipDone.statuses, findings = zipDone.findings, registryAck = true)))

    @Test fun area_pin_preview() = shot("06f_area_pin_preview", tab = null, me = GeoPoint(43.6125, -116.2105), content = results(ResultsUiState(input = zip, statuses = zipDone.statuses, findings = zipDone.findings, registryAck = true, selectedId = zipDone.findings.first { it.isRegistryRecord }.id)))

    @Test fun person_results() = shot("12_person_results", tab = null) { _, pad ->
        val p = ScanInput("Jordan Example", InputType.PERSON)
        vip.ringling.recon.ui.results.PersonScreen(ResultsUiState(input = p, findings = MockData.people(p) + vip.ringling.recon.domain.Finding("PEOPLE-court-error", ModuleId.PEOPLE, "Court dockets unavailable", "Rate-limited; try again in a minute", vip.ringling.recon.domain.Severity.INFO), statuses = mapOf(ModuleId.PEOPLE to ModuleStatus.DONE)), ResultsActions(), contentPadding = pad)
    }

    @Test fun area_results_no_location() = shot("06c_area_results_no_location", tab = null, content = results(ResultsUiState(input = zip, statuses = zipDone.statuses, findings = zipDone.findings, registryAck = true)))

    @Test fun registry_fullscreen_map_satellite_selected() = shot("06d_registry_fullscreen_map", tab = null, me = GeoPoint(43.6125, -116.2105)) { _, _ ->
        androidx.compose.runtime.CompositionLocalProvider(LocalMapLayer provides MapLayerState(true) {}) {
            FullscreenMapContent(zipDone.findings.filter { it.isRegistryRecord }, GeoPoint(43.6125, -116.2105), "REGISTRY-ID-1", onDismiss = {}, onOpen = {})
        }
    }

    @Test fun detail_registry() = shot("07b_detail_registry", tab = null, me = GeoPoint(43.6125, -116.2105)) { _, pad ->
        FindingDetail(zipDone.findings.first { it.id == "REGISTRY-ID-0" }, DetailActions(), onBack = {}, contentPadding = pad)
    }

    @Test fun detail() = shot("07_detail", tab = null) { _, pad ->
        FindingDetail(adobe, DetailActions(), onBack = {}, contentPadding = pad)
    }

    @Test fun leak_reveal_card() = shot("07e_leak_reveal_card", tab = null) { _, pad ->
        FindingDetail(adobe, DetailActions(), onBack = {}, contentPadding = pad, reveal = {
            vip.ringling.recon.ui.detail.LeakRevealCard(vip.ringling.recon.ui.detail.LeakRevealState(email.raw, hasKey = true, own = true), {}, {})
        })
    }

    /** Invented values. */
    @Test fun leak_reveal_values() = shot("07f_leak_reveal_values", tab = null) { _, _ ->
        fun v(label: String, value: String, secret: Boolean = false, note: String? = null) = vip.ringling.recon.data.sources.breach.RevealedValue(label, value, secret, note)
        vip.ringling.recon.ui.detail.RevealedLeaks(email.raw, listOf(
            vip.ringling.recon.data.sources.breach.RevealedLeak("Example Forum", "2019-01", listOf(v("Password", "example-only", true), v("Username", "alex_example"), v("IP address", "203.0.113.7"))),
            vip.ringling.recon.data.sources.breach.RevealedLeak("Example Shop", "2016-05", listOf(v("Password hash", "example-only", true, "Scrambled: this is not the password itself."), v("Phone", "555-0100"))),
            vip.ringling.recon.data.sources.breach.RevealedLeak("Example List", null, emptyList()),
        ), {})
    }

    /** Two addresses share a breach, a domain has a mail problem, and one breach is already dealt with. */
    private val planRecords by lazy {
        listOf(
            ScanRecord("p1", ScanInput("test.user@example.com", InputType.EMAIL), NOW, hibpSamples),
            ScanRecord("p2", ScanInput("test.user2@example.com", InputType.EMAIL), NOW, hibpSamples.filter { "Adobe" in it.title }),
            ScanRecord("p3", domain, NOW, domainDone.findings),
            ScanRecord("p4", ScanInput("testuser", InputType.USERNAME), NOW, listOf(Finding("IDENTITY-Adobe Portfolio", ModuleId.IDENTITY, "Adobe Portfolio", "Account found", Severity.INFO, url = "https://portfolio.adobe.com/testuser"))),
        )
    }
    private val plan by lazy { vip.ringling.recon.domain.CheckupBuilder.build(planRecords) { "LinkedIn" in it.finding.title } }

    @Test fun radar_first_run() = shot("01b_radar_first_run") { expanded, pad ->
        vip.ringling.recon.ui.radar.RadarScreen(vip.ringling.recon.ui.radar.RadarUiState(), vip.ringling.recon.ui.radar.RadarActions(), contentPadding = pad, wide = expanded, standing = vip.ringling.recon.ui.radar.Standing(null))
    }

    @Test fun action_plan() = shot("13_action_plan", tab = null) { _, pad ->
        vip.ringling.recon.ui.plan.PlanScreen(vip.ringling.recon.ui.plan.PlanUiState(true, plan), {}, { _, _ -> }, {}, contentPadding = pad)
    }

    private val feedState by lazy {
        val list = vip.ringling.recon.data.BreachFeedRepository.parse(vip.ringling.recon.data.fixture("hibp_samples.json"))
        vip.ringling.recon.ui.breaches.BreachFeedUiState(false, null, vip.ringling.recon.domain.BreachFeedBuilder.build(list, planRecords))
    }

    @Test fun breach_feed_yours() = shot("14_breach_feed_yours", tab = null) { _, pad ->
        vip.ringling.recon.ui.breaches.BreachFeedScreen(feedState, {}, {}, {}, {}, contentPadding = pad)
    }

    @Test fun breach_feed_latest() = shot("14b_breach_feed_latest", tab = null) { _, pad ->
        vip.ringling.recon.ui.breaches.BreachFeedScreen(feedState.copy(feed = feedState.feed!!.copy(yours = emptyList(), stale = emptyList())), {}, {}, {}, {}, contentPadding = pad)
    }

    private fun snap(id: String, input: ScanInput, ago: Long, risk: Int, exposed: Int = 0, info: Int = 0) =
        vip.ringling.recon.domain.ScanSnapshot(id, input.type, input.raw, NOW - ago, risk, exposed, info, emptyList())

    private val logSnapshots = listOf(
        snap("e1", email, 12 * 3_600_000, 34, 3, 5), snap("e2", email, 11 * 3_600_000, 100, 12, 10), snap("e3", email, 3 * 3_600_000, 100, 12, 10), snap("e4", email, 7 * 60_000, 100, 12, 10),
        snap("p1", ScanInput("5555550123", InputType.PHONE), 9 * 60_000, 12, 0, 3), snap("p0", ScanInput("5555550123", InputType.PHONE), 20 * 3_600_000, 8, 0, 2),
        snap("z1", zip, 11 * 60_000, 0, 0, 68), snap("z2", zip, 9 * 3_600_000, 0, 0, 68), snap("z3", zip, 30 * 3_600_000, 0, 0, 66),
        snap("z4", ScanInput("83301", InputType.ZIP), 11 * 3_600_000, 0, 0, 0),
        snap("c1", ScanInput("test.user2@example.com", InputType.EMAIL), 11 * 3_600_000, 0),
        snap("u1", ScanInput("testuser", InputType.USERNAME), 12 * 3_600_000, 10, 1, 4),
    )

    @Test fun log_by_target() = shot("09_log", tab = Tab.HISTORY) { _, pad ->
        LogScreen(LogUiState(vip.ringling.recon.domain.LogMath.targets(logSnapshots), logSnapshots.sortedByDescending { it.ts }, LogMode.BY_TARGET, NOW, checkup = plan), LogActions(), contentPadding = pad)
    }

    @Test fun log_search() = shot("09d_log_search", tab = Tab.HISTORY) { _, pad ->
        val hits = vip.ringling.recon.domain.LogSearch.find(planRecords, "password")
        LogScreen(LogUiState(vip.ringling.recon.domain.LogMath.targets(logSnapshots), logSnapshots.sortedByDescending { it.ts }, LogMode.BY_TARGET, NOW, hits = hits), LogActions(), contentPadding = pad, startQuery = "password")
    }

    @Test fun breach_feed_search() = shot("14c_breach_feed_search", tab = null) { _, pad ->
        vip.ringling.recon.ui.breaches.BreachFeedScreen(feedState, {}, {}, {}, {}, contentPadding = pad, startQuery = "adobe")
    }

    @Test fun target_history() = shot("09c_target_history", tab = null) { _, pad ->
        val old = ResultsUiState(findings = hibpSamples)
        fun rec(id: String, days: Long, f: List<vip.ringling.recon.domain.Finding>) = vip.ringling.recon.domain.ScanRecord(id, email, NOW - days * 86_400_000, f)
        val h = vip.ringling.recon.domain.TargetHistory.build(email, listOf(
            rec("1", 400, old.findings.take(2)), rec("2", 190, old.findings.take(4)), rec("3", 35, old.findings.drop(1)), rec("4", 2, old.findings.drop(1)),
        ))
        vip.ringling.recon.ui.log.TargetHistoryScreen(h, {}, {}, {}, contentPadding = pad, now = NOW)
    }

    @Test fun log_timeline() = shot("09b_log_timeline", tab = Tab.HISTORY) { _, pad ->
        LogScreen(LogUiState(vip.ringling.recon.domain.LogMath.targets(logSnapshots), logSnapshots.sortedByDescending { it.ts }, LogMode.TIMELINE, NOW), LogActions(), contentPadding = pad)
    }

    private val caseEmail = ScanInput("test.user@example.com", InputType.EMAIL)
    private val casePhone = ScanInput("5555550123", InputType.PHONE)
    private val caseUser = ScanInput("testuser", InputType.USERNAME)
    private val caseSnaps = listOf(
        snap("c1", caseEmail, 12 * 3_600_000, 34, 3, 8), snap("c2", caseEmail, 11 * 3_600_000 + 30 * 60_000, 100, 12, 8), snap("c3", caseEmail, 7 * 60_000, 100, 12, 10),
        snap("c4", caseUser, 12 * 3_600_000, 10, 1, 4), snap("c5", casePhone, 20 * 3_600_000, 8, 0, 2), snap("c6", casePhone, 9 * 60_000, 12, 0, 3),
        snap("c7", ScanInput("test.user2@example.com", InputType.EMAIL), 11 * 3_600_000, 0),
        snap("c8", zip, 11 * 60_000, 0, 0, 68), snap("c9", ScanInput("83301", InputType.ZIP), 11 * 3_600_000, 0, 0, 0),
    )

    private fun caseView(number: Int, name: String, targets: List<ScanInput>, pivots: List<vip.ringling.recon.domain.CasePivot> = emptyList(), notes: List<vip.ringling.recon.domain.CaseNote> = emptyList()): vip.ringling.recon.ui.cases.CaseView {
        val file = vip.ringling.recon.domain.CaseFile("case$number", name, NOW, number, targets.map { vip.ringling.recon.domain.CaseTarget(it.type, it.raw, NOW) }, notes)
        val by = caseSnaps.groupBy { it.key }
        val states = file.targets.map { t -> by[t.key].orEmpty().sortedBy { it.ts }.let { vip.ringling.recon.domain.CaseTargetState(t, it.lastOrNull(), it) } }
        return vip.ringling.recon.ui.cases.CaseView(file, states, vip.ringling.recon.domain.CaseLogic.edges(file.targets), pivots, vip.ringling.recon.domain.CaseChanges.events(states), vip.ringling.recon.domain.CaseChanges.exposureSeries(states))
    }

    private val footprint = caseView(
        1, "My footprint", listOf(caseEmail, caseUser, casePhone),
        pivots = listOf(
            vip.ringling.recon.domain.CasePivot("pal@work.io", "Breach check pal@work.io", "Found in Code footprint for test.user@example.com."),
            vip.ringling.recon.domain.CasePivot("octo_x", "Search @octo_x", "Found in Identity for testuser."),
        ),
    )
    private val casesState = vip.ringling.recon.ui.cases.CasesUiState(
        listOf(footprint, caseView(2, "example.com", listOf(ScanInput("test.user2@example.com", InputType.EMAIL))), caseView(3, "Jerome area", listOf(zip, ScanInput("83301", InputType.ZIP)))),
        watching = 3, newAlerts = 1,
    )

    private val watchState = vip.ringling.recon.ui.watch.WatchUiState(
        true,
        listOf(
            vip.ringling.recon.data.watch.WatchItem("northwind-labs.io", "14 known subdomains", NOW - 3 * 3_600_000, InputType.DOMAIN),
            vip.ringling.recon.data.watch.WatchItem("test.user@example.com", "7 known breaches", NOW - 3 * 3_600_000, InputType.EMAIL),
            vip.ringling.recon.data.watch.WatchItem("testuser", "9 known accounts", NOW - 6L * 86_400_000, InputType.USERNAME),
        ),
        listOf(
            vip.ringling.recon.data.watch.WatchAlert(3, "test.user@example.com", InputType.EMAIL, "1 new breach", listOf("Suno (Have I Been Pwned)"), NOW - 3 * 3_600_000, false),
            vip.ringling.recon.data.watch.WatchAlert(2, "northwind-labs.io", InputType.DOMAIN, "2 new subdomains (api.northwind-labs.io, dev.northwind-labs.io)", listOf("api.northwind-labs.io", "dev.northwind-labs.io"), NOW - 5L * 86_400_000, true),
            vip.ringling.recon.data.watch.WatchAlert(1, "testuser", InputType.USERNAME, "New account on Chess.com", listOf("Account on Chess.com"), NOW - 21L * 86_400_000, true),
        ),
    )

    @Test fun watchlist() = shot("17_watchlist", tab = null) { _, pad -> vip.ringling.recon.ui.watch.WatchScreen(watchState, vip.ringling.recon.ui.watch.WatchActions(), {}, contentPadding = pad, now = NOW) }
    @Test fun watch_alerts() = shot("17b_watch_alerts", tab = null) { _, pad -> vip.ringling.recon.ui.watch.WatchScreen(watchState, vip.ringling.recon.ui.watch.WatchActions(), {}, contentPadding = pad, now = NOW, initialTab = 1) }

    private val knownRecords by lazy {
        fun account(site: String, vararg facts: Pair<String, String>) = Finding("IDENTITY-$site", ModuleId.IDENTITY, site, "Account found", Severity.INFO, url = "https://example.com/$site", facts = facts.map { vip.ringling.recon.domain.Fact(it.first, it.second) })
        planRecords + ScanRecord("k1", ScanInput("testuser", InputType.USERNAME), NOW + 1, listOf(
            account("GitHub", "Name" to "Alex Example", "Location" to "Springfield", "Website" to "https://example.com"), account("GitLab", "Name" to "Alex Example"),
            account("Chess.com", "Name" to "Alex E.", "Location" to "United States"), account("Mastodon", "Bio" to "Tinkers with radios and old maps."),
        ))
    }
    @Test fun whats_out_there() = shot("18_whats_out_there", tab = null) { _, pad ->
        vip.ringling.recon.ui.known.KnownScreen(vip.ringling.recon.ui.known.KnownUiState(vip.ringling.recon.domain.ExposureProfiles.build(knownRecords)), {}, {}, {}, contentPadding = pad)
    }
    @Test fun whats_public() = shot("18b_whats_public", tab = null) { _, pad ->
        vip.ringling.recon.ui.known.KnownScreen(vip.ringling.recon.ui.known.KnownUiState(vip.ringling.recon.domain.ExposureProfiles.build(knownRecords)), {}, {}, {}, contentPadding = pad, initialTab = 1)
    }

    @Test fun password_checkup_start() = shot("19_password_checkup", tab = null) { _, pad ->
        vip.ringling.recon.ui.passwords.PasswordAuditScreen(vip.ringling.recon.ui.passwords.AuditUiState.Start(), {}, {}, {}, {}, {}, contentPadding = pad)
    }
    @Test fun password_checkup_report() = shot("19b_password_report", tab = null) { _, pad ->
        fun l(site: String, hash: String, user: String = "alex@example.com") = vip.ringling.recon.domain.SavedLogin(site, "https://$site", user, hash)
        val logins = listOf(l("shop.example", "one-shared-example"), l("forum.example", "one-shared-example", "alex_example"), l("mail.example", "one-shared-example"), l("games.example", "example"), l("news.example", "two-shared-example"), l("music.example", "two-shared-example")) +
            (1..31).map { l("site$it.example", "a long and unique example $it") }
        val report = vip.ringling.recon.domain.PasswordAudit.report(vip.ringling.recon.domain.PasswordAudit.reduce(logins) { it }, logins.associate { it.password to 0L } + mapOf("one-shared-example" to 1284L, "example" to 93_402L))
        vip.ringling.recon.ui.passwords.PasswordAuditScreen(vip.ringling.recon.ui.passwords.AuditUiState.Done(report), {}, {}, {}, {}, {}, contentPadding = pad)
    }

    @Test fun breach_report() = shot("03c_breach_report", tab = null) { _, pad ->
        val report = vip.ringling.recon.domain.BreachReports.build(hibpSamples, hibpSamples.drop(1), java.time.LocalDate.of(2025, 12, 1))
        vip.ringling.recon.ui.results.BreachReportScreen(report, email, emptySet(), ResultsActions(), {}, androidx.compose.ui.Modifier.padding(pad))
    }

    @Test fun startup_stalled() = shot("00b_startup", tab = null) { _, _ -> vip.ringling.recon.ui.StartupScreen(stalled = true) {} }
    @Test fun welcome() = shot("00_welcome", tab = null) { _, _ -> vip.ringling.recon.ui.settings.WelcomeScreen({}, {}) }

    @Test fun cases_list() = shot("11_cases", tab = Tab.CASES) { _, pad -> vip.ringling.recon.ui.cases.CasesScreen(casesState, vip.ringling.recon.ui.cases.CasesActions(), contentPadding = pad) }

    @Test fun case_detail_pivots() = shot("11b_case_detail", tab = Tab.CASES) { wide, pad ->
        val detail: @Composable () -> Unit = {
            vip.ringling.recon.ui.cases.CaseDetailScreen(
                footprint, if (wide) vip.ringling.recon.ui.cases.CaseTab.CHANGES else vip.ringling.recon.ui.cases.CaseTab.PIVOTS, vip.ringling.recon.ui.cases.CaseDetailActions(), contentPadding = pad,
                graphHeight = if (wide) 380.dp else 300.dp,
                changesContent = if (wide) { { item { vip.ringling.recon.ui.cases.ExposurePanel(footprint) }; timelineRows(footprint.events, NOW, vip.ringling.recon.ui.cases.ChangeFilter.ALL) } } else null,
            )
        }
        if (wide) androidx.compose.foundation.layout.Row(Modifier.fillMaxSize()) {
            androidx.compose.foundation.layout.Box(Modifier.width(280.dp).fillMaxSize()) {
                vip.ringling.recon.ui.cases.CasesScreen(casesState, vip.ringling.recon.ui.cases.CasesActions(), contentPadding = pad, selectedId = footprint.file.id, compact = true)
            }
            androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxSize()) { detail() }
        } else detail()
    }

    @Test fun case_detail_targets() = shot("11c_case_targets", tab = Tab.CASES) { _, pad ->
        vip.ringling.recon.ui.cases.CaseDetailScreen(footprint, vip.ringling.recon.ui.cases.CaseTab.TARGETS, vip.ringling.recon.ui.cases.CaseDetailActions(), contentPadding = pad)
    }

    @Test fun case_timeline() = shot("11d_case_changes", tab = Tab.CASES) { _, pad ->
        vip.ringling.recon.ui.cases.CaseTimelineScreen(footprint, vip.ringling.recon.ui.cases.ChangeFilter.ALL, {}, {}, {}, NOW, contentPadding = pad)
    }

    @Test fun case_review() = shot("11f_case_review", tab = Tab.CASES) { _, pad ->
        vip.ringling.recon.ui.cases.CaseTimelineScreen(footprint, vip.ringling.recon.ui.cases.ChangeFilter.REVIEW, {}, {}, {}, NOW, contentPadding = pad)
    }

    @Test fun case_timeline_worse() = shot("11e_case_changes_worse", tab = Tab.CASES) { _, pad ->
        vip.ringling.recon.ui.cases.CaseTimelineScreen(footprint, vip.ringling.recon.ui.cases.ChangeFilter.WORSE, {}, {}, {}, NOW, contentPadding = pad)
    }

    @Test fun settings_update_available() = shot("10b_settings_update_available", tab = Tab.SETTINGS) { _, pad ->
        val info = ReleaseInfo(12, "u", "Recon.apk", 4_057_192, null, "2026-10-15T01:02:03Z", null)
        SettingsScreen(
            SettingsUiState(AppSettings(), mapOf(ApiKeyId.HIBP to "demo-hibp-key-0000", ApiKeyId.GITHUB to "github_pat_demo"), history.size, "0.1.11", 11, UpdateState.Available(info)),
            SettingsActions(), contentPadding = pad, initialPart = vip.ringling.recon.ui.settings.SysPart.APP,
        )
    }

    private fun system(name: String, part: vip.ringling.recon.ui.settings.SysPart, settings: AppSettings = AppSettings()) = shot(name, tab = Tab.SETTINGS) { _, pad ->
        SettingsScreen(
            SettingsUiState(settings, mapOf(ApiKeyId.HIBP to "demo-hibp-key-0000"), history.size, "0.1.0", dbStatus = vip.ringling.recon.data.db.DbStatus(true)),
            SettingsActions(), contentPadding = pad, initialPart = part,
        )
    }

    @Test fun settings_sources() = system("10c_settings_sources", vip.ringling.recon.ui.settings.SysPart.SOURCES)
    @Test fun settings_key() = shot("10f_settings_key", tab = Tab.SETTINGS) { _, pad ->
        SettingsScreen(SettingsUiState(AppSettings(), mapOf(ApiKeyId.HIBP to "demo-hibp-key-0000"), history.size, "0.1.0"), SettingsActions(), contentPadding = pad, initiallyExpandedKey = ApiKeyId.HIBP)
    }
    @Test fun settings_data() = system("10d_settings_data", vip.ringling.recon.ui.settings.SysPart.DATA)
    @Test fun settings_locked() = system("10e_settings_app_lock", vip.ringling.recon.ui.settings.SysPart.PRIVACY, AppSettings(appLock = true, opsec = true))

    @Test fun account_detail() = shot("07c_detail_account", tab = null) { _, pad ->
        FindingDetail(
            Finding(
                "IDENTITY-GitLab", ModuleId.IDENTITY, "GitLab", "Name: Test User · Location: Exampleville", Severity.INFO, "https://gitlab.com/testuser", """{"site":"GitLab"}""", vip.ringling.recon.domain.Confidence.HIGH,
                facts = listOf(vip.ringling.recon.domain.Fact("Name", "Test User"), vip.ringling.recon.domain.Fact("Location", "Exampleville"), vip.ringling.recon.domain.Fact("Joined", "2016")),
                pivots = listOf(vip.ringling.recon.domain.Pivot("Search @testuser_dev", "@testuser_dev")), tags = listOf("Public profile"),
            ),
            DetailActions(), onBack = {}, contentPadding = pad,
        )
    }

    private val cleanupView by lazy {
        fun hit(name: String, host: String) = Finding("IDENTITY-$name", ModuleId.IDENTITY, name, "d", Severity.INFO, "https://$host/testuser")
        val rows = listOf(hit("GitHub", "github.com"), hit("Tumblr", "testuser.tumblr.com"), hit("Chess.com", "chess.com"), hit("Old Forum", "forum.example.org"), hit("Flickr", "flickr.com"), hit("Reddit", "reddit.com"))
        val t = ScanInput("testuser", InputType.USERNAME)
        val marks = mapOf("Flickr" to vip.ringling.recon.domain.AccountMark(vip.ringling.recon.domain.AccountChoice.CLOSED, NOW), "Reddit" to vip.ringling.recon.domain.AccountMark(vip.ringling.recon.domain.AccountChoice.KEEP, NOW),
            "Tumblr" to vip.ringling.recon.domain.AccountMark(vip.ringling.recon.domain.AccountChoice.ASKED, NOW - 34 * 86_400_000L))
        val day = 86_400_000L
        vip.ringling.recon.data.CleanupView(
            vip.ringling.recon.domain.AccountCleanup.build(listOf(vip.ringling.recon.domain.ScanRecord("c", t, NOW, rows))) { _, s -> marks[s] }, 1,
            mapOf("spokeo" to vip.ringling.recon.domain.BrokerMark(vip.ringling.recon.domain.BrokerState.REMOVED, NOW - 9 * day), "whitepages" to vip.ringling.recon.domain.BrokerMark(vip.ringling.recon.domain.BrokerState.REQUESTED, NOW - 3 * day),
                "nuwber" to vip.ringling.recon.domain.BrokerMark(vip.ringling.recon.domain.BrokerState.REQUESTED, NOW - 40 * day)),
        )
    }

    @Test fun cleanup_accounts() = shot("15_cleanup_accounts", tab = null, tap = "GitHub") { _, pad ->
        vip.ringling.recon.ui.cleanup.CleanupScreen(vip.ringling.recon.ui.cleanup.CleanupUiState(cleanupView), vip.ringling.recon.ui.cleanup.CleanupActions(), contentPadding = pad, now = NOW)
    }

    @Test fun cleanup_letter() = shot("15c_cleanup_letter", tab = null) { _, pad ->
        androidx.compose.foundation.layout.Box(Modifier.padding(pad)) {
            vip.ringling.recon.ui.cleanup.RequestForm(vip.ringling.recon.domain.DeletionRequest("Tumblr", broker = false, name = "Test User", email = "testuser@example.com", username = "testuser", law = vip.ringling.recon.domain.PrivacyLaw.EU_UK), vip.ringling.recon.ui.cleanup.CleanupActions(), {})
        }
    }

    @Test fun cleanup_brokers() = shot("15b_cleanup_brokers", tab = null, tap = "Whitepages") { _, pad ->
        vip.ringling.recon.ui.cleanup.CleanupScreen(vip.ringling.recon.ui.cleanup.CleanupUiState(cleanupView), vip.ringling.recon.ui.cleanup.CleanupActions(), contentPadding = pad, initialTab = 1, now = NOW)
    }

    private fun lab(name: String, tool: vip.ringling.recon.domain.LabTool?, text: String = "") = shot(name, tab = Tab.LAB) { _, pad ->
        val http = vip.ringling.recon.data.net.Http(); val e = vip.ringling.recon.data.net.Endpoints()
        val keys = object : vip.ringling.recon.data.secret.ApiKeys { override val keys = kotlinx.coroutines.flow.MutableStateFlow(emptyMap<ApiKeyId, String>()); override fun set(id: ApiKeyId, value: String) = Unit }
        vip.ringling.recon.ui.lab.LabScreen(
            remember { vip.ringling.recon.ui.lab.LabViewModel(vip.ringling.recon.data.lab.LinkTracer(http), vip.ringling.recon.data.sources.breach.PwnedPasswords(http), vip.ringling.recon.data.lab.LinkIntel(http, e), vip.ringling.recon.data.lab.VirusTotal(http, keys, e)) },
            vip.ringling.recon.ui.lab.LabActions(), contentPadding = pad, initialTool = tool, initialText = text,
        )
    }

    @Test fun lab_start() = lab("16_lab", null)
    @Test fun lab_message() = lab("16b_lab_message", vip.ringling.recon.domain.LabTool.MESSAGE, "URGENT: your PayPal account will be suspended today. Verify your password now at http://paypal.com.account-check.example/login")

    @Test fun lab_password() = lab("16c_lab_password", vip.ringling.recon.domain.LabTool.PASSWORD)

    @Test fun lab_paste() = lab("16d_lab_paste", null, "https://paypal.com.account-check.example/login")

    @Test fun lab_photo() = shot("16e_lab_photo", tab = Tab.LAB) { _, pad ->
        val photo = remember { vip.ringling.recon.data.lab.PhotoClean.clean(checkNotNull(javaClass.getResourceAsStream("/fixtures/exif_gps.jpg")).readBytes()) }
        androidx.compose.foundation.layout.Column(Modifier.padding(pad).padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
            vip.ringling.recon.ui.signal.SubHeader("Lab", "Clean a photo", {})
            vip.ringling.recon.ui.lab.PhotoToolContent(vip.ringling.recon.ui.lab.PhotoState.Ready(photo), {}, {}, {})
        }
    }

    private val phoneApps = listOf(
        vip.ringling.recon.domain.PhoneApp("com.example.service", "System Service", fromStore = false, hasIcon = false, grants = setOf(vip.ringling.recon.domain.Grant.BACKGROUND_LOCATION, vip.ringling.recon.domain.Grant.MICROPHONE, vip.ringling.recon.domain.Grant.SMS), reads = setOf(vip.ringling.recon.domain.Power.SCREEN)),
        vip.ringling.recon.domain.PhoneApp("com.example.watch", "Example Watch", grants = setOf(vip.ringling.recon.domain.Grant.CONTACTS, vip.ringling.recon.domain.Grant.LOCATION), reads = setOf(vip.ringling.recon.domain.Power.NOTIFICATIONS)),
        vip.ringling.recon.domain.PhoneApp("com.example.maps", "Example Maps", grants = setOf(vip.ringling.recon.domain.Grant.LOCATION, vip.ringling.recon.domain.Grant.MICROPHONE)),
        vip.ringling.recon.domain.PhoneApp("com.example.chat", "Example Chat", grants = setOf(vip.ringling.recon.domain.Grant.CAMERA, vip.ringling.recon.domain.Grant.MICROPHONE, vip.ringling.recon.domain.Grant.CONTACTS)),
        vip.ringling.recon.domain.PhoneApp("com.adobe.reader", "Adobe Acrobat"),
    )

    private fun phoneReport(apps: List<vip.ringling.recon.domain.PhoneApp>, seen: Set<String>?) =
        vip.ringling.recon.domain.PhoneCheck.report(vip.ringling.recon.domain.PhoneFacts(true, "2025-06-05", false, apps), emptySet(), seen, java.time.LocalDate.of(2025, 10, 9)) { a, _ -> a }

    @Test fun phone_checkup() = shot("21_phone_checkup", tab = null) { _, pad ->
        vip.ringling.recon.ui.phone.PhoneScreen(vip.ringling.recon.ui.phone.PhoneUiState(phoneReport(phoneApps, setOf("com.example.watch"))), vip.ringling.recon.ui.phone.PhoneActions(), {}, contentPadding = pad)
    }

    @Test fun phone_checkup_clear() = shot("21b_phone_apps", tab = null) { _, pad ->
        val list = vip.ringling.recon.data.BreachFeedRepository.parse(vip.ringling.recon.data.fixture("hibp_samples.json"))
        vip.ringling.recon.ui.phone.PhoneScreen(vip.ringling.recon.ui.phone.PhoneUiState(phoneReport(phoneApps.drop(2), null), breaches = vip.ringling.recon.ui.phone.AppBreaches.Ready(vip.ringling.recon.domain.PhoneCheck.breached(phoneApps, list))), vip.ringling.recon.ui.phone.PhoneActions(), {}, contentPadding = pad)
    }

    private val twoStepScans = listOf(
        vip.ringling.recon.domain.ScanRecord("e", ScanInput("test.user@gmail.com", InputType.EMAIL), NOW, listOf(
            vip.ringling.recon.domain.Finding("BREACH-hibp-LinkedIn", ModuleId.BREACH, "LinkedIn \u00b7 2012", "d", vip.ringling.recon.domain.Severity.EXPOSED, facts = listOf(vip.ringling.recon.domain.Fact("Website", "linkedin.com"))),
        )),
        vip.ringling.recon.domain.ScanRecord("u", ScanInput("testuser", InputType.USERNAME), NOW, listOf("GitHub" to "https://github.com/testuser", "Reddit" to "https://www.reddit.com/user/testuser").map { (n, u) ->
            vip.ringling.recon.domain.Finding("IDENTITY-$n", ModuleId.IDENTITY, n, "d", vip.ringling.recon.domain.Severity.INFO, url = u)
        }),
    )

    @Test fun two_step() = shot("22_two_step", tab = null) { _, pad ->
        val marks = mapOf("github" to vip.ringling.recon.domain.TwoStepChoice.ON, "yahoo" to vip.ringling.recon.domain.TwoStepChoice.UNUSED)
        vip.ringling.recon.ui.twostep.TwoStepScreen(vip.ringling.recon.ui.twostep.TwoStepUiState(vip.ringling.recon.domain.TwoStep.plan(twoStepScans) { marks[it] }), { _, _ -> }, {}, {}, contentPadding = pad)
    }

    @Test fun guides() = shot("20_guides", tab = null) { _, pad ->
        vip.ringling.recon.ui.guides.GuidesScreen(mapOf("identity" to setOf(0, 1), "clicked" to (0..5).toSet()), {}, {}, contentPadding = pad)
    }

    @Test fun guide_identity() = shot("20b_guide", tab = null) { _, pad ->
        vip.ringling.recon.ui.guides.GuideScreen(checkNotNull(vip.ringling.recon.domain.Guides.find("identity")), setOf(0), true, {}, { _, _ -> }, {}, {}, contentPadding = pad)
    }

    @Test fun settings() = shot("10_settings", tab = Tab.SETTINGS) { _, pad ->
        SettingsScreen(
            SettingsUiState(AppSettings(ThemeMode.DARK, dynamicColor = false, haptics = true), mapOf(ApiKeyId.HIBP to "demo-hibp-key-0000"), history.size, "0.1.0"),
            SettingsActions(), contentPadding = pad,
        )
    }
}
