package vip.ringling.recon.data

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import vip.ringling.recon.data.db.HistoryDb
import vip.ringling.recon.data.db.WatchEntity
import vip.ringling.recon.data.net.Http
import vip.ringling.recon.data.watch.WatchChecker
import vip.ringling.recon.data.watch.WatchRepository
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.OsintSource
import vip.ringling.recon.domain.PaidAction
import vip.ringling.recon.domain.PaidLookups
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord
import vip.ringling.recon.domain.ScanRunner
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.ui.DetailViewModel

/** Regressions: answers reaching the wrong scan, cancelled work carrying on, and saved data overwritten by a race. */
@RunWith(RobolectricTestRunner::class)
class ReliabilityTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val phoneA = ScanInput("+12025550101", InputType.PHONE)
    private val phoneB = ScanInput("+12025550102", InputType.PHONE)

    private fun finding(id: String, detail: String, module: ModuleId = ModuleId.DOMAIN) = Finding(id, module, id, detail, Severity.INFO)
    private fun offer() = Finding("PHONE-twilio-offer", ModuleId.PHONE, "Paid", "d", Severity.INFO, paid = PaidAction("twilio", "Look up", "$0.018", "x"))

    private class Source(override val id: ModuleId, private val type: InputType, private val out: (ScanInput) -> Flow<Finding>) : OsintSource {
        override val supportedInputTypes = setOf(type)
        override suspend fun run(input: ScanInput) = out(input)
    }

    private fun controller(source: OsintSource, history: HistoryRepository = InMemoryHistoryRepository(), paid: Set<PaidLookups> = emptySet()) =
        ScanController(ScanRunner(setOf(source)), history, SnapshotRepository(FakeSnapshotDao()), paid)

    @Test fun aPaidAnswerNeverLandsInAnotherTargetsScanAndIsBoughtOnce() = runBlocking<Unit> {
        val gates = mapOf(phoneA to CompletableDeferred<Unit>(), phoneB to CompletableDeferred())
        val bought = java.util.concurrent.CopyOnWriteArrayList<String>()
        val paid = object : PaidLookups {
            override suspend fun runPaid(actionId: String, input: ScanInput): List<Finding> {
                bought += input.raw
                gates.getValue(input).await()
                return listOf(finding("PHONE-twilio", "owner of ${input.raw}", ModuleId.PHONE))
            }
        }
        val c = controller(Source(ModuleId.PHONE, InputType.PHONE) { flowOf(offer()) }, paid = setOf(paid))
        withTimeout(10_000) {
            for (p in listOf(phoneA, phoneB)) {
                c.start(p)
                c.session.first { it?.input == p && it.complete }
                c.runPaid(offer()); c.runPaid(offer())
            }
            gates.getValue(phoneA).complete(Unit)
            delay(200)
            assertEquals(listOf("PHONE-twilio-pending"), c.session.value!!.findings.map { it.id }, "A's answer must not show up under B")
            gates.getValue(phoneB).complete(Unit)
            val done = c.session.first { s -> s!!.findings.any { it.id == "PHONE-twilio" } }
            assertEquals("owner of ${phoneB.raw}", done!!.findings.single().detail)
        }
        assertEquals(listOf(phoneA.raw, phoneB.raw), bought.sorted(), "a double tap buys once")
    }

    @Test fun aScanStillRunningDoesNotUndoAPaidAnswer() = runBlocking<Unit> {
        val more = CompletableDeferred<Unit>()
        val paid = object : PaidLookups { override suspend fun runPaid(actionId: String, input: ScanInput) = listOf(finding("PHONE-twilio", "owner", ModuleId.PHONE)) }
        val c = controller(Source(ModuleId.PHONE, InputType.PHONE) { kotlinx.coroutines.flow.flow { emit(offer()); more.await(); emit(finding("PHONE-late", "x", ModuleId.PHONE)) } }, paid = setOf(paid))
        withTimeout(10_000) {
            c.start(phoneA)
            c.session.first { s -> s?.findings?.any { it.id == "PHONE-twilio-offer" } == true }
            c.runPaid(offer())
            c.session.first { s -> s!!.findings.any { it.id == "PHONE-twilio" } }
            more.complete(Unit)
            val done = c.session.first { s -> s!!.complete && s.findings.any { it.id == "PHONE-late" } }
            assertEquals(setOf("PHONE-twilio", "PHONE-late"), done!!.findings.map { it.id }.toSet(), "the paid answer stays and the offer does not come back")
        }
    }

    @Test fun cancellingABatchStopsItAndLeavesNoResults() = runBlocking<Unit> {
        val started = java.util.concurrent.CopyOnWriteArrayList<String>()
        val c = controller(Source(ModuleId.DOMAIN, InputType.DOMAIN) { i -> flow { started += i.raw; awaitCancellation() } })
        c.rescanAll(listOf("a.com", "b.com", "c.com").map { ScanInput(it, InputType.DOMAIN) })
        withTimeout(10_000) { while (started.isEmpty()) delay(5) }
        c.cancelBatch()
        delay(200)
        assertEquals(listOf("a.com"), started.toList(), "the remaining targets are not scanned")
        assertEquals(BatchState(), c.batch.value)
    }

    @Test fun everyBatchRowPointsAtTheScanItSaved() = runBlocking<Unit> {
        val history = InMemoryHistoryRepository()
        val c = controller(Source(ModuleId.DOMAIN, InputType.DOMAIN) { i -> flowOf(finding("DOMAIN-rdap", i.raw)) }, history)
        c.rescanAll(listOf("a.com", "b.com").map { ScanInput(it, InputType.DOMAIN) }, fresh = true)
        val done = withTimeout(10_000) { c.batch.first { it.active && !it.running } }
        assertTrue(done.fresh)
        done.results.forEach { d -> assertEquals(d.input.raw, history.find(d.recordId!!)!!.input.raw) }
        assertEquals(2, done.results.map { it.recordId }.toSet().size)
    }

    @Test fun aFindingOpenedFromASavedScanShowsThatScansData() = runBlocking<Unit> {
        val history = InMemoryHistoryRepository()
        history.add(ScanRecord("old", ScanInput("old.com", InputType.DOMAIN), 1, listOf(finding("DOMAIN-rdap", "old.com registration"))))
        val c = controller(Source(ModuleId.DOMAIN, InputType.DOMAIN) { flowOf(finding("DOMAIN-rdap", "live.com registration")) }, history)
        withTimeout(10_000) {
            c.start(ScanInput("live.com", InputType.DOMAIN))
            c.session.first { it!!.complete }
            suspend fun shown(vararg args: Pair<String, Any?>) = DetailViewModel(SavedStateHandle(mapOf(*args)), c, history, HandledRepository(ctx)).finding.filterNotNull().first().detail
            assertEquals("old.com registration", shown("id" to "DOMAIN-rdap", "record" to "old"))
            assertEquals("live.com registration", shown("id" to "DOMAIN-rdap"))
        }
    }

    @Test fun aMarkOnTheDetailScreenStaysWithItsTarget() = runBlocking<Unit> {
        val history = InMemoryHistoryRepository(); val repo = HandledRepository(ctx).apply { clear() }
        val hit = finding("BREACH-hibp-Adobe", "d", ModuleId.BREACH)
        listOf("a@b.com", "c@d.com").forEach { history.add(ScanRecord(it, ScanInput(it, InputType.EMAIL), 1, listOf(hit))) }
        val c = controller(Source(ModuleId.BREACH, InputType.EMAIL) { flowOf(hit) }, history)
        fun vm(record: String) = DetailViewModel(SavedStateHandle(mapOf("id" to hit.id, "record" to record)), c, history, repo)
        withTimeout(10_000) {
            val a = vm("a@b.com"); val b = vm("c@d.com")
            a.setHandled(hit, true); b.setStep(hit, 1, true, 3)
            // The view models work on the main thread, which this test is running on.
            suspend fun until(done: () -> Boolean) { while (!done()) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); delay(5) } }
            val collecting = listOf(launch(Dispatchers.Default) { a.handled.collect {} }, launch(Dispatchers.Default) { b.doneSteps.collect {} }, launch(Dispatchers.Default) { b.handled.collect {} })
            until { a.handled.value && b.doneSteps.value == setOf(1) }
            assertEquals(false, b.handled.value)
            collecting.forEach { it.cancel() }
            assertEquals(setOf(HandledRepository.keyOf(ScanInput("a@b.com", InputType.EMAIL), hit)), repo.handled.first())
            assertEquals(1, repo.doneSteps.first().size)
        }
        repo.clear()
    }

    @Test fun theRevealTargetIsTheAddressOfTheScanTheFindingCameFrom() = runBlocking<Unit> {
        val history = InMemoryHistoryRepository()
        val hit = finding("BREACH-leakcheck", "d", ModuleId.BREACH)
        history.add(ScanRecord("old", ScanInput("old@b.com", InputType.EMAIL), 1, listOf(hit)))
        val c = controller(Source(ModuleId.BREACH, InputType.EMAIL) { flowOf(hit) }, history)
        withTimeout(10_000) {
            c.start(ScanInput("live@b.com", InputType.EMAIL))
            c.session.first { it!!.complete }
            suspend fun target(vararg args: Pair<String, Any?>) = DetailViewModel(SavedStateHandle(mapOf(*args)), c, history, HandledRepository(ctx)).revealTarget.filterNotNull().first()
            assertEquals("old@b.com", target("id" to "BREACH-leakcheck", "record" to "old"))
            assertEquals("live@b.com", target("id" to "BREACH-leakcheck"))
        }
    }

    @Test fun removingAWatchDuringItsCheckDoesNotBringItBack() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        val repo = WatchRepository(db.watches())
        db.watches().upsert(WatchEntity("a@b.com", "a@b.com", "EMAIL", "[]", 1, 1))
        val source = Source(ModuleId.BREACH, InputType.EMAIL) { flow { repo.remove("a@b.com"); emit(finding("BREACH-hibp-Adobe", "d", ModuleId.BREACH)) } }
        assertEquals(emptyMap(), WatchChecker(repo, source).run(10), "nothing to alert about")
        assertEquals(emptyList(), repo.all())
        db.close()
    }

    @Test fun previousScanIsTheNewestOlderOneOfTheSameTarget() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        for (repo in listOf(RoomHistoryRepository(db.scans()), InMemoryHistoryRepository())) {
            fun rec(id: String, raw: String, ts: Long, type: InputType = InputType.EMAIL) = ScanRecord(id, ScanInput(raw, type), ts, listOf(finding("x", id)))
            listOf(rec("1", "a@b.com", 10), rec("2", "A@B.com", 20), rec("3", "a@b.com", 30), rec("4", "c@d.com", 25), rec("5", "a@b.com", 26, InputType.USERNAME)).forEach { repo.add(it) }
            assertEquals("2", repo.previous(ScanInput("a@b.com", InputType.EMAIL), 30)?.id)
            assertNull(repo.previous(ScanInput("a@b.com", InputType.EMAIL), 10))
            assertEquals(setOf("1", "2", "3", "4", "5"), repo.ids().toSet())
            // A row saved again under the same id (backup import) must not be served from the decoded copy.
            assertEquals("3", repo.records.first().first().id)
            repo.delete("3"); repo.add(rec("3", "a@b.com", 30).copy(findings = listOf(finding("x", "changed"))))
            assertEquals("changed", repo.records.first().first { it.id == "3" }.findings.single().detail)
        }
        db.close()
    }

    @Test fun cancellingCutsOffABodyThatIsStillDownloading() = runBlocking<Unit> {
        vip.ringling.recon.data.net.ProxyState.apply(vip.ringling.recon.data.net.ProxyMode.OFF, "", 0)
        MockWebServer().use { srv ->
            srv.enqueue(MockResponse().setBody(Buffer().write(ByteArray(64 * 1024))).throttleBody(1024, 1, TimeUnit.SECONDS))
            srv.start()
            val reading = CompletableDeferred<Unit>()
            val job = launch(Dispatchers.Default) { Http().execute(Request.Builder().url(srv.url("/")).build()) { r -> reading.complete(Unit); r.body.bytes() } }
            withTimeout(10_000) { reading.await() }
            val t = System.nanoTime()
            job.cancelAndJoin()
            assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - t) < 5, "a stopped scan must not wait for the rest of the body")
        }
    }
}
