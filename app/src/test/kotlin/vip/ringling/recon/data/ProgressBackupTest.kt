package vip.ringling.recon.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vip.ringling.recon.data.db.HistoryDb
import vip.ringling.recon.data.db.WatchEntity
import vip.ringling.recon.data.db.WatchEventEntity
import vip.ringling.recon.domain.AccountChoice
import vip.ringling.recon.domain.BrokerState
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord
import vip.ringling.recon.domain.Severity

/** Done marks, clean-up choices and watch alerts move to a new phone with the backup. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class ProgressBackupTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val jane = ScanInput("jane", InputType.USERNAME)
    private fun hit(site: String) = Finding("IDENTITY-$site", ModuleId.IDENTITY, site, "d", Severity.INFO, "https://$site/x")
    private val history = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(HistoryRepository::class.java)) { _, m, _ ->
        if (m.name == "getRecords") flowOf(listOf(ScanRecord("1", jane, 1, listOf(hit("github.com"), hit("gitlab.com"))))) else error(m.name)
    } as HistoryRepository
    private val handled by lazy { HandledRepository(ctx) }
    private val cleanup by lazy { CleanupRepository(ctx, history) }

    private fun withDb(block: suspend (HistoryDb, BackupManager) -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        handled.clear(); cleanup.clear()
        try { block(db, BackupManager(db, ProgressStore(handled, cleanup))) } finally { db.close(); handled.clear(); cleanup.clear() }
    }

    @Test fun marksChoicesAndAlertsComeBack() = withDb { db, manager ->
        handled.set(jane, hit("github.com"), true); handled.setStep(jane, hit("gitlab.com"), 0, true, 2)
        cleanup.mark(jane, "github.com", AccountChoice.CLOSED, 5); cleanup.markBroker("spokeo", BrokerState.REMOVED, 6); cleanup.hide(ScanInput("bob", InputType.USERNAME))
        db.watches().upsert(WatchEntity("jane", "jane", "USERNAME", "null", 1, 1))
        db.watches().addEvent(WatchEventEntity(watchId = "jane", raw = "jane", type = "USERNAME", what = "New account on GitLab", items = "Account on GitLab", ts = 9, seen = true))
        val file = manager.export()
        assertFalse("github" in file, "marks are hashes")
        val (marks, steps) = handled.saved(); val choices = cleanup.saved()
        db.clearAllTables(); handled.clear(); cleanup.clear()
        val plan = manager.preview(file, null).getOrThrow()
        assertTrue("5 done and clean-up marks and 1 watchlist alert" in plan.description, plan.description)
        repeat(2) { assertFalse(manager.import(file).getOrThrow().marksFailed) }
        assertEquals(marks to steps, handled.saved()); assertEquals(choices, cleanup.saved())
        assertEquals("New account on GitLab" to true, db.watches().eventRows().single().let { it.what to it.seen })
    }

    @Test fun aLaterChoiceHereIsNotOverwritten() = withDb { _, manager ->
        cleanup.markBroker("spokeo", BrokerState.REQUESTED, 5); cleanup.markBroker("nuwber", BrokerState.REQUESTED, 5)
        val file = manager.export()
        cleanup.markBroker("spokeo", BrokerState.REMOVED, 8); cleanup.markBroker("nuwber", BrokerState.REMOVED, 3)
        suspend fun states() = cleanup.view.first().brokers.mapValues { it.value.state }
        manager.restore(manager.preview(file, null).getOrThrow(), merge = false).getOrThrow()
        assertEquals(mapOf("spokeo" to BrokerState.REMOVED, "nuwber" to BrokerState.REMOVED), states(), "import new only changes nothing that is here")
        manager.import(file).getOrThrow()
        assertEquals(mapOf("spokeo" to BrokerState.REMOVED, "nuwber" to BrokerState.REQUESTED), states(), "a merge follows the later choice")
    }

    @Test fun olderFilesStillOpenAndMadeUpRowsAreDropped() = withDb { db, manager ->
        fun file(extra: String) = """{"format":"recon-backup","version":2,"createdAt":1,"scans":[],"snapshots":[],"cases":[],"watch":[],"watches":[]$extra}"""
        manager.import(file("")).getOrThrow()
        val hash = "0123456789abcdef01234567"
        manager.import(file(""","progress":{"handled":["$hash","jane@example.com"],"steps":["$hash:x"],"accounts":["$hash|CLOSED|1","jane|CLOSED|1"],"brokers":["spokeo|REMOVED|now"],"hidden":["x"]}""")).getOrThrow()
        assertEquals(setOf(hash) to emptySet(), handled.saved())
        assertEquals(Triple(setOf("$hash|CLOSED|1"), emptySet<String>(), emptySet<String>()), cleanup.saved())
        val orphan = ""","alerts":[{"watchId":"gone","raw":"gone","type":"USERNAME","what":"New","items":"","ts":1,"seen":false}]"""
        manager.import(file(orphan)).getOrThrow()
        assertTrue(db.watches().eventRows().isEmpty(), "an alert without its watch is left out")
        assertTrue(manager.import(file(orphan.replace("USERNAME", "ZIP"))).isFailure)
    }

    @Test fun aReminderMentionsEachRequestOnce() = withDb { _, _ ->
        val day = 86_400_000L
        cleanup.mark(jane, "github.com", AccountChoice.ASKED, 0); cleanup.markBroker("spokeo", BrokerState.REQUESTED, 0); cleanup.markBroker("nuwber", BrokerState.REMOVED, 0)
        assertEquals(emptySet(), cleanup.newlyDue(29 * day))
        assertEquals(2, cleanup.view.first().due(31 * day))
        val due = cleanup.newlyDue(31 * day); assertEquals(2, due.size)
        cleanup.reminded(due); assertEquals(emptySet(), cleanup.newlyDue(40 * day))
        assertEquals(1, cleanup.newlyDue(91 * day).size, "the removal is worth another look later")
        cleanup.markBroker("spokeo", BrokerState.REQUESTED, 40 * day)
        assertEquals(2, cleanup.newlyDue(91 * day).size, "asking again starts a new wait")
        cleanup.hide(jane); assertEquals(2, cleanup.view.first().due(91 * day), "a target that isn't mine never reminds")
    }
}
