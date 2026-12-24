package vip.ringling.recon.data

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import vip.ringling.recon.data.net.Http
import vip.ringling.recon.data.net.HttpException
import vip.ringling.recon.domain.BreachFeedBuilder
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord
import vip.ringling.recon.domain.Severity

@RunWith(RobolectricTestRunner::class)
class BreachFeedTest {
    private val list = BreachFeedRepository.parse(fixture("hibp_samples.json"))
    private fun rec(raw: String, type: InputType, ts: Long, vararg f: Finding) = ScanRecord("$raw$ts", ScanInput(raw, type), ts, f.toList())
    private fun account(site: String, url: String?, id: String = "IDENTITY-$site") = Finding(id, ModuleId.IDENTITY, site, "d", Severity.INFO, url = url)

    @Test fun theListLoadsOnceWithoutAKeyOrAnythingAboutTheUser() = runBlocking {
        val (srv, router) = server("/hibp/breaches" to { json(fixture("hibp_samples.json")) })
        srv.use {
            val repo = BreachFeedRepository(Http(), srv.endpoints())
            assertEquals(list.map { it.name }, repo.load().map { it.name })
            repo.load()
            val seen = router.seen.single()
            assertEquals("/hibp/breaches", seen.path); assertNull(seen.getHeader("hibp-api-key"))
            repo.load(force = true)
            assertEquals(2, router.seen.size)
        }
    }

    @Test fun aFailedOrEmptyAnswerIsAnErrorNotAnEmptyFeed() = runBlocking<Unit> {
        val (srv, _) = server("/hibp/breaches" to { MockResponse().setResponseCode(503) })
        srv.use { assertFailsWith<HttpException> { BreachFeedRepository(Http(), srv.endpoints()).load() } }
        listOf("[]", "<html>", "{}").forEach { assertFailsWith<HttpException> { BreachFeedRepository.parse(it) } }
    }

    @Test fun newestPublishedComesFirst() {
        val f = BreachFeedBuilder.build(list, emptyList())
        assertEquals(list.map { it.addedMillis }.sortedDescending(), f.latest.map { it.breach.addedMillis })
        assertTrue(f.latest.first().breach.addedMillis > 0 && f.yours.isEmpty() && f.stale.isEmpty())
    }

    @Test fun accountsAndDomainsFromSavedScansAreMatched() {
        val f = BreachFeedBuilder.build(list, listOf(
            rec("ghost", InputType.USERNAME, 1, account("Creative board", "https://profiles.adobe.com/ghost"), account("Notadobe", "https://notadobe.com/ghost"), account("summary", "https://adobe.com", id = "IDENTITY-summary")),
            rec("cocospy.com", InputType.DOMAIN, 1),
        ))
        assertEquals(mapOf("Adobe" to listOf("ghost" to "Creative board account"), "Cocospy" to listOf("cocospy.com" to "domain you scanned")), f.yours.associate { r -> r.breach.name to r.matches.map { it.target to it.what } })
    }

    @Test fun anArchivedCopyOfAnotherSiteIsNotAnArchiveAccount() {
        val archive = list.first().copy(name = "InternetArchive", title = "Internet Archive", domain = "archive.org")
        val copy = account("Instagram_archives", "https://archive.org/wayback/available?url=https://instagram.com/ghost/")
        assertTrue(BreachFeedBuilder.build(listOf(archive), listOf(rec("ghost", InputType.USERNAME, 1, copy))).yours.isEmpty())
    }

    @Test fun onlyTheLatestScanCountsAndStaleEmailsAreListed() {
        val hit = Finding("BREACH-hibp-Adobe", ModuleId.BREACH, "Adobe · 2013", "d", Severity.EXPOSED)
        val f = BreachFeedBuilder.build(list, listOf(
            rec("old@x.com", InputType.EMAIL, 5, hit), rec("new@x.com", InputType.EMAIL, Long.MAX_VALUE), rec("new@x.com", InputType.EMAIL, 4, hit),
        ))
        assertEquals(listOf("old@x.com"), f.latest.single { it.breach.name == "Adobe" }.inResults); assertEquals(listOf("old@x.com"), f.stale)
    }
}
