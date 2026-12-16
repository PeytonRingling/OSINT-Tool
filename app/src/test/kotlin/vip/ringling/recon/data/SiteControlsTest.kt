package vip.ringling.recon.data

import android.app.Application
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.onEach
import okhttp3.mockwebserver.MockResponse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import vip.ringling.recon.data.net.Http
import vip.ringling.recon.data.sources.identity.IdentitySource
import vip.ringling.recon.data.sources.identity.InMemorySiteChoices
import vip.ringling.recon.data.sources.identity.InMemorySiteHealth
import vip.ringling.recon.data.sources.identity.PrefsSiteChoices
import vip.ringling.recon.data.sources.identity.RateLimiter
import vip.ringling.recon.data.sources.identity.Site
import vip.ringling.recon.data.sources.identity.SiteControls
import vip.ringling.recon.data.sources.identity.SiteHealth
import vip.ringling.recon.data.sources.identity.SiteStatus
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ScanInput

class SiteControlsTest {
    @Test fun statusRefreshesWithoutChangingChoices() = runTest {
        val health = InMemorySiteHealth()
        val sites = vip.ringling.recon.data.sources.identity.SiteListProvider {
            listOf(Site("Example", "https://example.org/{u}"))
        }
        val states = vip.ringling.recon.ui.settings.siteRows(sites, InMemorySiteChoices(), health)
            .take(2).onEach {
                repeat(SiteHealth.STREAK_LIMIT) { health.record("Example", false) }
            }.toList()
        assertEquals(listOf(SiteStatus.WORKING, SiteStatus.BLOCKED), states.map { it.single().status })
    }

    @Test fun statusComesFromTheBundledListThenThisPhonesHealth() {
        val health = InMemorySiteHealth().apply { repeat(SiteHealth.STREAK_LIMIT) { record("Walled", conclusive = false, now = 1_000) } }
        val sites = listOf(Site("zeta", "https://z.example/{u}"), Site("Walled", "https://w.example/{u}"), Site("Gone", "https://g.example/{u}", disabled = "Shut down in 2021 (checked 2026-12-16)"))
        val rows = SiteControls.rows(sites, off = setOf("zeta"), health = health, now = 2_000)
        assertEquals(listOf("Gone", "Walled", "zeta"), rows.map { it.name }, "sorted by name, ignoring case")
        val (gone, walled, zeta) = rows
        assertEquals(SiteStatus.DRIFTED, gone.status); assertFalse(gone.on); assertFalse(gone.canTurnOn); assertTrue("Shut down" in gone.note)
        assertEquals(SiteStatus.BLOCKED, walled.status); assertTrue(walled.on && walled.canTurnOn, "blocked sites stay the user's choice")
        assertEquals(SiteStatus.WORKING, zeta.status); assertFalse(zeta.on, "turned off by the user"); assertTrue(zeta.canTurnOn)
        assertEquals(SiteStatus.WORKING, SiteControls.rows(sites, emptySet(), health, now = 2_000 + SiteHealth.RETRY_AFTER_MS)[1].status, "retried after a week")
    }

    @Test fun searchIsCaseInsensitiveAndBlankShowsAll() {
        val rows = SiteControls.rows(listOf(Site("GitHub", "u"), Site("GitLab", "u"), Site("Reddit", "u")), emptySet(), InMemorySiteHealth())
        assertEquals(listOf("GitHub", "GitLab"), SiteControls.search(rows, "  git ").map { it.name })
        assertEquals(3, SiteControls.search(rows, " ").size)
        assertTrue(SiteControls.search(rows, "nope").isEmpty())
    }

    @Test fun aTurnedOffSiteIsNeverProbedAndTheSummarySaysSo() = runTest {
        directNetworkForTests()
        val (srv, router) = server("/s/" to { MockResponse().setResponseCode(200).setBody("profile") })
        try {
            val base = srv.url("/").toString().trimEnd('/')
            val list = listOf(Site("On", "$base/s/on/{u}"), Site("Off", "$base/s/off/{u}"))
            val choices = InMemorySiteChoices(setOf("Off"))
            val out = IdentitySource(Http(), srv.endpoints(), { list }, choices = choices).also { it.limiter = RateLimiter(2, 0) }.collect(ScanInput("testuser", InputType.USERNAME))
            assertTrue(router.seen.none { "/s/off/" in it.path!! }, router.seen.map { it.path }.toString())
            assertTrue(router.seen.any { "/s/on/" in it.path!! })
            val summary = out.first { it.id == "IDENTITY-summary" }
            assertTrue("Checked 1 site" in summary.detail && "1 turned off in System → Username sites" in summary.detail, summary.detail)
            choices.setEnabled("Off", true)
            IdentitySource(Http(), srv.endpoints(), { list }, choices = choices).also { it.limiter = RateLimiter(2, 0) }.collect(ScanInput("testuser", InputType.USERNAME))
            assertTrue(router.seen.any { "/s/off/" in it.path!! }, "turned back on, it is checked again")
        } finally { srv.shutdown() }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PrefsSiteChoicesTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test fun choicesSurviveARestartAndResetTurnsEverythingBackOn() {
        val first = PrefsSiteChoices(context)
        first.setEnabled("Reddit", false); first.setEnabled("GitHub", false); first.setEnabled("GitHub", true); first.setEnabled("Reddit", false)
        assertEquals(setOf("Reddit"), first.off.value)
        assertEquals(setOf("Reddit"), PrefsSiteChoices(context).off.value, "a new instance (app restart) reads the saved choice")
        first.reset()
        assertTrue(first.off.value.isEmpty() && PrefsSiteChoices(context).off.value.isEmpty())
    }
}
