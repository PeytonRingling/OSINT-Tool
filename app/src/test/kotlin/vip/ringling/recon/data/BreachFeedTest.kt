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
import vip.ringling.recon.data.watch.FeedAlertLogic
import vip.ringling.recon.data.watch.FeedCheck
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

    @Test fun theWholeListCanBeSearchedByNameAddressAndData() {
        val f = BreachFeedBuilder.build(list, emptyList())
        assertEquals(list.size, f.all.size)
        assertEquals(listOf("Adobe"), f.search(" adobe.COM ").map { it.breach.name })
        assertTrue(f.search("adobe password").isNotEmpty() && f.search("no such service").isEmpty() && f.search(" ").isEmpty())
    }

    private val adobeAt = list.single { it.name == "Adobe" }.addedMillis
    private val ghost = rec("ghost", InputType.USERNAME, 1, account("Adobe", "https://adobe.com/ghost"))

    @Test fun aNewBreachAlertsOnlyForAServiceWithAnAccount() = runBlocking {
        val newest = list.maxOf { it.addedMillis }
        suspend fun check(seen: Long, notMine: Set<ScanInput> = emptySet()) = FeedAlertLogic.check(seen, { newest }, { list }, { listOf(ghost) }, { notMine })
        assertEquals(FeedCheck(1, newest), check(adobeAt - 1))
        assertEquals(0, check(adobeAt).fresh)
        assertEquals(FeedCheck(0, newest), check(adobeAt - 1, setOf(ghost.input)))
        assertEquals(FeedCheck(0, newest), FeedAlertLogic.check(newest, { newest }, { error("must not download") }, { error("must not read") }, { error("must not read") }))
    }

    @Test fun aFailedCheckIsNotReadAsNothingNew() = runBlocking<Unit> {
        assertFailsWith<HttpException> { FeedAlertLogic.check(1, { 2 }, { throw HttpException(503, "down") }, { emptyList() }, { emptySet() }) }
        val (srv, _) = server("/hibp/latestbreach" to { json("{}") })
        srv.use { assertFailsWith<HttpException> { BreachFeedRepository(Http(), srv.endpoints()).newestPublished() } }
        val (ok, _) = server("/hibp/latestbreach" to { json("{\"Name\":\"X\",\"AddedDate\":\"2026-12-24T16:26:38Z\"}") })
        ok.use { assertEquals(BreachFeedBuilder.parseAdded("2026-12-24T16:26:38Z"), BreachFeedRepository(Http(), ok.endpoints()).newestPublished()) }
    }

    @Test fun onlyTheLatestScanCountsAndStaleEmailsAreListed() {
        val hit = Finding("BREACH-hibp-Adobe", ModuleId.BREACH, "Adobe · 2013", "d", Severity.EXPOSED)
        val f = BreachFeedBuilder.build(list, listOf(
            rec("old@x.com", InputType.EMAIL, 5, hit), rec("new@x.com", InputType.EMAIL, Long.MAX_VALUE), rec("new@x.com", InputType.EMAIL, 4, hit),
        ))
        assertEquals(listOf("old@x.com"), f.latest.single { it.breach.name == "Adobe" }.inResults); assertEquals(listOf("old@x.com"), f.stale)
    }
}
