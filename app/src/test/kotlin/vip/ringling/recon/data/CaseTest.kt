package vip.ringling.recon.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vip.ringling.recon.data.db.HistoryDb
import vip.ringling.recon.domain.Fact
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.Link
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.Pivot
import vip.ringling.recon.domain.Severity

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CaseTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun f(id: String, module: ModuleId = ModuleId.IDENTITY, pivots: List<Pivot> = emptyList()) =
        Finding(id, module, "T-$id", "detail $id", Severity.INFO, url = "https://x/$id", facts = listOf(Fact("Name", "Jane\nDoe")), links = listOf(Link("L", "https://l")), pivots = pivots)

    @Test fun casesPersistTargetsNotesAndRenameDelete() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        val repo = vip.ringling.recon.data.CaseFileRepository(db.caseFiles())
        val id = repo.create("  My footprint ", vip.ringling.recon.domain.CaseTarget(vip.ringling.recon.domain.InputType.EMAIL, "a@b.com", 1), now = 5)
        repo.addTarget(id, vip.ringling.recon.domain.InputType.USERNAME, "ab"); repo.addTarget(id, vip.ringling.recon.domain.InputType.USERNAME, "ab")
        repo.addTarget(id, vip.ringling.recon.domain.InputType.IMAGE, "content://photo/1")
        repo.addNote(id, "  met at the expo "); repo.addNote(id, "   ")
        var c = repo.cases.first().single()
        assertEquals("My footprint", c.name); assertEquals(1, c.number)
        assertEquals(listOf("a@b.com", "ab"), c.targets.map { it.value }, "duplicates ignored; photos are not durable targets")
        assertEquals(listOf("met at the expo"), c.notes.map { it.text })
        repo.removeTarget(id, vip.ringling.recon.domain.InputType.USERNAME, "ab"); repo.rename(id, "Renamed"); repo.deleteNote(c.notes.single().id)
        c = repo.cases.first().single()
        assertEquals(listOf("a@b.com"), c.targets.map { it.value }); assertEquals("Renamed", c.name); assertTrue(c.notes.isEmpty())
        val second = repo.create("Jerome area", vip.ringling.recon.domain.CaseTarget(vip.ringling.recon.domain.InputType.ZIP, "83338", 1))
        assertEquals(listOf(1, 2), repo.cases.first().map { it.number })
        repo.delete(id)
        assertEquals(listOf(second), repo.cases.first().map { it.id }); assertTrue(db.caseFiles().targets().first().none { it.caseId == id })
        db.close()
    }

    @Test fun resetErrorsAndStaleUnlockCallbacksFailClosed() {
        assertTrue(requestReset { true })
        assertFalse(requestReset { false })
        assertFalse(requestReset { throw SecurityException() })
        val resumed = androidx.lifecycle.Lifecycle.State.RESUMED
        assertTrue(vip.ringling.recon.acceptUnlock(2, 2, resumed))
        assertFalse(vip.ringling.recon.acceptUnlock(1, 2, resumed))
        assertFalse(vip.ringling.recon.acceptUnlock(2, 2, androidx.lifecycle.Lifecycle.State.CREATED))
    }

    @Test fun typedWatchesKeepBaselinesAndLegacyImportsPreserveLocalState() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        val manager = BackupManager(db)
        val row = vip.ringling.recon.data.db.WatchEntity("a.bee", "a.bee", "USERNAME", """["seen"]""", 50, 20)
        db.watches().upsert(row)
        val backup = manager.export(100)
        db.clearAllTables()
        manager.import(backup).getOrThrow()
        assertEquals(row, db.watches().snapshot().single())
        manager.import("""{"format":"recon-backup","version":1,"createdAt":1,"scans":[],"snapshots":[],"cases":[],"watch":["a.bee","example.org","alice"]}""").getOrThrow()
        val restored = db.watches().snapshot().associateBy { it.id }
        assertEquals(row, restored["a.bee"])
        assertEquals("DOMAIN", restored["example.org"]?.type)
        assertEquals("USERNAME", restored["alice"]?.type)
        db.close()
    }

    @Test fun temporaryCasesNeverReachThePersistentDatabase() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        val cases = CaseFileRepository(db.caseFiles())
        cases.create("Saved")
        try {
            TemporarySession.set(ctx, true)
            val id = cases.create("Ephemeral")
            cases.addNote(id, "private")
            assertEquals("Ephemeral", cases.cases.first().single().name)
            assertEquals("Saved", cases.savedCases.first().single().name)
            assertTrue(db.caseFiles().noteRows().isEmpty())
        } finally {
            TemporarySession.set(ctx, false)
        }
        assertEquals("Saved", cases.cases.first().single().name)
        db.close()
    }

    @Test fun graceAndRedactionDefaultToPrivacy() {
        assertFalse(vip.ringling.recon.withinGrace(0, 0))
        assertTrue(vip.ringling.recon.withinGrace(100, 99))
        assertFalse(vip.ringling.recon.withinGrace(100, 100))
        val report = vip.ringling.recon.ui.redactedSummary(listOf(f("private@example.org")))
        assertFalse(report.contains("private"))
        assertTrue(report.contains("1"))
    }

    @Test fun storageAndReminderReflectSavedData() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        try {
            assertEquals(0L, db.storage().stats().first().historyBytes)
            db.scans().insert(vip.ringling.recon.data.db.ScanEntity("one", "alice", "USERNAME", 1, "[]", 1))
            val stats = db.storage().stats().first()
            assertEquals(1, stats.scans)
            assertEquals(7L, stats.historyBytes)
            val defaults = vip.ringling.recon.data.settings.AppSettings()
            assertFalse(defaults.backupDue(100L))
            val reminders = defaults.copy(backupReminders = true)
            assertTrue(reminders.backupDue(100L))
            assertTrue(reminders.copy(lastPartialBackup = 100L).backupDue(101L))
            val saved = reminders.copy(lastBackup = 100L)
            assertFalse(saved.backupDue(99L + 30L * 86_400_000L))
            assertTrue(saved.backupDue(100L + 30L * 86_400_000L))
        } finally {
            db.close()
        }
    }

    @Test fun retryCancelsAStalledRead() = runTest {
        val attempts = kotlinx.coroutines.flow.MutableStateFlow(0L)
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val source = kotlinx.coroutines.flow.flow {
            if (attempts.value == 0L) {
                started.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            }
            emit("loaded")
        }
        val loaded = async { vip.ringling.recon.data.settings.restartable(attempts, source).first() }
        started.await()
        attempts.value = 1L
        assertEquals("loaded", loaded.await())
    }

    @Test fun changedConflictRequiresANewReviewEvenWhenCountIsUnchanged() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        val manager = BackupManager(db)
        val row = vip.ringling.recon.data.db.ScanEntity("one", "original", "USERNAME", 1, "[]", 1)
        db.scans().insert(row)
        val preview = manager.preview(manager.export(), null).getOrThrow()
        db.scans().insert(row.copy(query = "changed"))
        val stale = manager.restore(preview, true).exceptionOrNull() as ReviewChanged
        assertEquals("changed", db.scans().find("one")?.query)
        assertTrue(stale.updated.refreshed)
        manager.restore(stale.updated, true).getOrThrow()
        assertEquals(row, db.scans().find("one"))
        db.close()
    }

    @Test fun boundedReadAndConflictPreviewProtectExistingRows() = runTest {
        assertEquals("abc", readBackup("abc".byteInputStream(), 3))
        kotlin.test.assertFailsWith<BackupLimit> { readBackup("abcd".byteInputStream(), 3) }
        val db = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        val manager = BackupManager(db)
        val row = vip.ringling.recon.data.db.ScanEntity("one", "original", "USERNAME", 1, "[]", 1)
        db.scans().insert(row)
        val text = manager.export()
        db.scans().insert(row.copy(query = "local"))
        val preview = manager.preview(text, null).getOrThrow()
        assertEquals(1, preview.conflicts)
        assertEquals(0, manager.restore(preview, false).getOrThrow().scans)
        assertEquals("local", db.scans().find("one")?.query)
        manager.restore(preview, true).getOrThrow()
        assertEquals(row, db.scans().find("one"))
        db.close()
    }

    @Test fun damagedRowsAreReportedAndTheRestCanBeRestored() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        val manager = BackupManager(db)
        val good = vip.ringling.recon.data.db.ScanEntity("ok", "alice", "USERNAME", 1, "[]", 1)
        db.scans().insert(good)
        db.scans().insert(good.copy(id = "legacy", type = "UNKNOWN"))
        db.scans().insert(good.copy(id = "broken", findingsJson = "{}"))
        db.watches().upsert(vip.ringling.recon.data.db.WatchEntity("alice", "alice", "USERNAME", "null", 0, 1))
        val file = manager.prepareEncrypted("backup passphrase".toCharArray())
        assertEquals(2, file.skipped)
        assertEquals(3, db.scans().all().first().size)
        db.clearAllTables()
        var scheduled = 0
        manager.import(file.contents, "backup passphrase".toCharArray()) { scheduled++ }.getOrThrow()
        assertEquals(1, scheduled)
        assertEquals(listOf(good), db.scans().all().first())
        val warning = manager.import(manager.export()) { error("WorkManager unavailable") }.getOrThrow()
        assertTrue(warning.schedulingFailed)
        val again = manager.preview(manager.export(), null).getOrThrow()
        val retry = manager.restore(again, false) { scheduled++ }.getOrThrow()
        assertEquals(0, retry.watch)
        assertEquals(2, scheduled)
        assertEquals(1, db.watches().snapshot().size)
        db.close()
    }

    @Test fun invalidRowsAndLateDatabaseFailuresDoNotPartiallyImport() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        val manager = BackupManager(db)
        val scan = BScan("s", "alice", "USERNAME", 1, "[]", 1)
        fun backup(last: BScan): String {
            val b = BackupFile(BackupFile.FORMAT, 1, 1, listOf(scan, last), emptyList(), emptyList(), listOf("alice"))
            return kotlinx.serialization.json.Json.encodeToString(BackupFile.serializer(), b)
        }
        val second = scan.copy(id = "second")
        assertTrue(manager.import(backup(second.copy(type = "UNKNOWN"))).isFailure)
        assertTrue(manager.import(backup(second.copy(findingsJson = "{}"))).isFailure)
        assertTrue(db.scans().all().first().isEmpty())
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_watch BEFORE INSERT ON watch BEGIN SELECT RAISE(ABORT, 'test'); END")
        var scheduled = false
        val failure = manager.import(backup(second)) { scheduled = true }.exceptionOrNull()
        assertFalse(scheduled)
        assertTrue(failure != null && failure.message.orEmpty().contains("test"))
        assertTrue(db.scans().all().first().isEmpty())
        db.scans().insert(vip.ringling.recon.data.db.ScanEntity("bad", "x", "UNKNOWN", 1, "[]", 1))
        val history = RoomHistoryRepository(db.scans())
        assertTrue(history.records.first().isEmpty())
        assertEquals(null, history.find("bad"))
        db.close()
    }

    @Test fun backupRoundTripsAndNeverContainsKeys() = runTest {
        fun mgr(db: HistoryDb): Pair<vip.ringling.recon.data.BackupManager, vip.ringling.recon.data.CaseFileRepository> {
            val repo = vip.ringling.recon.data.CaseFileRepository(db.caseFiles())
            return BackupManager(db) to repo
        }
        val a = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        val (ma, ra) = mgr(a)
        a.scans().insert(vip.ringling.recon.data.db.ScanEntity("s1", "ann@b.com", "EMAIL", 5, "[]", 2))
        a.snapshots().insert(vip.ringling.recon.data.db.SnapshotEntity("s1", "EMAIL", "ann@b.com", 5, 40, 1, 2, "x,y"))
        val id = ra.create("Case", vip.ringling.recon.domain.CaseTarget(vip.ringling.recon.domain.InputType.EMAIL, "ann@b.com", 1)); ra.addNote(id, "hello")
        vip.ringling.recon.data.watch.WatchRepository(a.watches()).add("ann@b.com")
        val text = ma.export()
        assertTrue("hibp" !in text.lowercase() && "api" !in text.lowercase().replace("apikey", ""), "no key material in the file")
        val b = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        val (mb, rb) = mgr(b)
        val sum = mb.import(text).getOrThrow(); mb.import(text).getOrThrow()
        assertEquals(1, sum.scans); assertEquals(1, sum.cases)
        assertEquals("ann@b.com", b.scans().find("s1")!!.query); assertEquals(40, b.snapshots().snapshot().single().risk)
        val c = rb.cases.first().single(); assertEquals("Case", c.name); assertEquals(listOf("hello"), c.notes.map { it.text }, "second import must not duplicate notes")
        assertEquals(listOf("ann@b.com"), b.watches().snapshot().map { it.raw })
        assertTrue(mb.import("{\"format\":\"other\",\"createdAt\":1,\"scans\":[],\"snapshots\":[],\"cases\":[],\"watch\":[]}").isFailure)
        assertTrue(mb.import("not json").isFailure)

        val sealed = ma.exportEncrypted("backup passphrase".toCharArray())
        assertTrue("ann@b.com" !in sealed && "hello" !in sealed, "encrypted backup hides targets and notes")
        val c2 = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        val (mc, rc) = mgr(c2)
        assertTrue(mc.import(sealed).exceptionOrNull() is vip.ringling.recon.data.BackupManager.PassphraseNeeded)
        assertTrue(mc.import(sealed, "wrong passphrase".toCharArray()).exceptionOrNull() is vip.ringling.recon.data.BackupCrypto.WrongPassphrase)
        assertEquals(1, mc.import(sealed, "backup passphrase".toCharArray()).getOrThrow().cases)
        assertEquals(listOf("hello"), rc.cases.first().single().notes.map { it.text })
        a.close(); b.close(); c2.close()
    }

    @Test fun ageBasedDeleteRemovesOnlyOldScansAndKeepsCases() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        db.scans().insert(vip.ringling.recon.data.db.ScanEntity("old", "a", "USERNAME", 1_000, "[]", 2)); db.scans().insert(vip.ringling.recon.data.db.ScanEntity("new", "b", "USERNAME", 9_000_000_000_000, "[]", 2))
        db.snapshots().insert(vip.ringling.recon.data.db.SnapshotEntity("old", "USERNAME", "a", 1_000, 0, 0, 0, "")); db.snapshots().insert(vip.ringling.recon.data.db.SnapshotEntity("new", "USERNAME", "b", 9_000_000_000_000, 0, 0, 0, ""))
        vip.ringling.recon.data.CaseFileRepository(db.caseFiles()).create("keep me")
        db.scans().deleteBefore(5_000); db.snapshots().deleteBefore(5_000)
        assertEquals(listOf("new"), db.scans().all().first().map { it.id }); assertEquals(listOf("new"), db.snapshots().snapshot().map { it.id })
        assertEquals(1, db.caseFiles().cases().first().size)
        db.clearAllTables()
        assertEquals(0, db.scans().all().first().size); assertEquals(0, db.caseFiles().cases().first().size)
        db.close()
    }

    @Test fun caseReportCarriesTargetsChangesPivotsAndNotes() {
        val file = vip.ringling.recon.domain.CaseFile("c", "My footprint", 1, 1, listOf(vip.ringling.recon.domain.CaseTarget(vip.ringling.recon.domain.InputType.EMAIL, "ann@b.com", 1), vip.ringling.recon.domain.CaseTarget(vip.ringling.recon.domain.InputType.USERNAME, "ann", 1)), listOf(vip.ringling.recon.domain.CaseNote(1, "check the old gmail", 1_700_000_000_000)))
        val s1 = vip.ringling.recon.domain.ScanSnapshot("1", vip.ringling.recon.domain.InputType.EMAIL, "ann@b.com", 1_700_000_000_000, 34, 3, 5, emptyList())
        val s2 = s1.copy(id = "2", ts = 1_700_000_100_000, risk = 100, exposed = 12)
        val states = listOf(vip.ringling.recon.domain.CaseTargetState(file.targets[0], s2, listOf(s1, s2)), vip.ringling.recon.domain.CaseTargetState(file.targets[1], null, emptyList()))
        val md = vip.ringling.recon.domain.CaseReport.markdown(file, states, vip.ringling.recon.domain.CaseChanges.events(states), listOf(vip.ringling.recon.domain.CasePivot("pal@work.io", "Breach check", "Found in Code footprint.")), "2026-10-15")
        assertTrue("# My footprint" in md && "- Case exposure: 100/100 (Critical exposure)" in md && "Since first scan: ▲ 66" in md, md)
        assertTrue("**ann@b.com** (Email): risk 100, 12 exposed" in md && "**ann** (Username): not scanned yet" in md && "same handle" in md, md)
        assertTrue("▲ 66 — Risk 34 → 100." in md && "pal@work.io" in md && "check the old gmail" in md && "never stored or included" in md, md)
    }

    @Test fun notebookIsIsolatedFromNotesAndBackupsAndFollowsCaseDeletion() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.caseFiles()
            val repo = CaseFileRepository(dao)
            val case = repo.create("Research")
            val entry = vip.ringling.recon.data.db.NotebookEntry(0, case, "Private source", "Private observation", "Unverified", 123)
            assertFalse(repo.saveEntry(entry), "No encrypted store in the test environment")
            assertEquals(null, repo.notebook(case).first())
            dao.insertEntry(entry)
            val saved = dao.notebook(case).first().single()
            assertEquals(0, dao.reviseEntry("another", saved.id, "x", "x", "Disputed"))
            assertEquals(1, dao.reviseEntry(case, saved.id, entry.source, entry.body, "Supported"))
            assertTrue(repo.savedCases.first().single().notes.isEmpty())
            val backup = BackupManager(db).export()
            assertFalse("Private source" in backup || "Private observation" in backup)
            dao.upsertCase(vip.ringling.recon.data.db.CaseFileEntity(case, "Merged", 1))
            assertEquals("Supported", dao.notebook(case).first().single().confidence)
            repo.delete(case)
            assertTrue(dao.notebook(case).first().isEmpty())
        } finally { db.close() }
    }

    @Test fun migrationFromV1KeepsHistoryAndCreatesNewTables() = runTest {
        val name = "mig-test.db"
        ctx.deleteDatabase(name)
        val raw = ctx.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        raw.execSQL("CREATE TABLE IF NOT EXISTS `scans` (`id` TEXT NOT NULL, `query` TEXT NOT NULL, `type` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `findingsJson` TEXT NOT NULL, PRIMARY KEY(`id`))")
        raw.execSQL("INSERT INTO scans VALUES('s1','jane','USERNAME',5,'[]')")
        raw.version = 1
        raw.close()
        val db = Room.databaseBuilder(ctx, HistoryDb::class.java, name).addMigrations(HistoryDb.MIGRATION_1_2, HistoryDb.MIGRATION_2_3, HistoryDb.MIGRATION_3_4, HistoryDb.MIGRATION_4_5, HistoryDb.MIGRATION_5_6, HistoryDb.MIGRATION_6_7).allowMainThreadQueries().build()
        assertEquals("jane", db.scans().find("s1")!!.query)
        assertEquals(0, db.scans().find("s1")!!.scoreVersion, "rows from before versioning are legacy (0)")
        assertEquals(0, db.cases().all().first().size); assertEquals(0, db.watches().all().first().size); assertEquals(0, db.watches().events().first().size)
        assertEquals(0, db.snapshots().all().first().size); assertEquals(0, db.caseFiles().cases().first().size)
        db.caseFiles().upsertCase(vip.ringling.recon.data.db.CaseFileEntity("c", "n", 1)); assertEquals("", db.caseFiles().cases().first().single().tags, "new tags column defaults to empty")
        db.close()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WatchTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun hibp(name: String) = Finding("BREACH-hibp-$name", ModuleId.BREACH, name, "d", Severity.INFO)

    @Test fun signatureIgnoresPastesAndFailsOnErrors() {
        val ok = listOf(hibp("Adobe"), hibp("LinkedIn"), Finding("BREACH-hibp-pastes", ModuleId.BREACH, "p", "d", Severity.INFO),
            Finding("BREACH-leakcheck", ModuleId.BREACH, "L", "d", Severity.INFO, facts = listOf(Fact("Records found", "2"), Fact("Endpoint", "x"), Fact("Combo Foo", "2020"))))
        assertEquals(setOf("hibp-Adobe", "hibp-LinkedIn", "leakcheck-combo foo"), vip.ringling.recon.data.watch.WatchLogic.signature(ok))
        assertEquals(null, vip.ringling.recon.data.watch.WatchLogic.signature(ok + Finding("BREACH-hibp-error", ModuleId.BREACH, "x", "d", Severity.INFO)))
        assertEquals(emptySet(), vip.ringling.recon.data.watch.WatchLogic.newItems(null, setOf("a")), "first run is a silent baseline")
        val hits = listOf(Finding("IDENTITY-github", ModuleId.IDENTITY, "GitHub", "d", Severity.INFO), Finding("IDENTITY-summary", ModuleId.IDENTITY, "s", "d", Severity.INFO), Finding("IDENTITY-gitlab", ModuleId.IDENTITY, "GitLab", "d", Severity.INFO))
        assertEquals(setOf("account:github", "account:gitlab", vip.ringling.recon.data.watch.WatchLogic.TYPED), vip.ringling.recon.data.watch.WatchLogic.signatureFor(vip.ringling.recon.domain.InputType.USERNAME, hits), "housekeeping rows are not findings")
        assertEquals(null, vip.ringling.recon.data.watch.WatchLogic.signatureFor(vip.ringling.recon.domain.InputType.DOMAIN, listOf(Finding("DOMAIN-x-error", ModuleId.DOMAIN, "x", "d", Severity.INFO))), "a run that learned nothing never alerts")
        assertEquals(setOf("b"), vip.ringling.recon.data.watch.WatchLogic.newItems(setOf("a"), setOf("a", "b")))
    }

    @Test fun checkerAlertsOnlyOnNewBreaches() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        val repo = vip.ringling.recon.data.watch.WatchRepository(db.watches())
        var current = listOf(hibp("Adobe"))
        val source = object : vip.ringling.recon.domain.OsintSource {
            override val id = ModuleId.BREACH
            override val supportedInputTypes = setOf(vip.ringling.recon.domain.InputType.EMAIL)
            override suspend fun run(input: vip.ringling.recon.domain.ScanInput) = kotlinx.coroutines.flow.flowOf(*current.toTypedArray())
        }
        val checker = vip.ringling.recon.data.watch.WatchChecker(repo, source)
        repo.add("Jane@X.com")
        assertEquals(emptyMap(), checker.run(10), "baseline is silent")
        assertEquals(emptyMap(), checker.run(20), "unchanged")
        current = listOf(hibp("Adobe"), hibp("Dropbox"))
        assertEquals(mapOf("jane@x.com" to setOf("hibp-Dropbox")), checker.run(30))
        assertEquals(emptyMap(), checker.run(40), "already reported")
        val alert = repo.alerts.first().single()
        assertEquals(listOf("jane@x.com", "1 new breach", listOf("Dropbox (Have I Been Pwned)"), 30L, false), listOf(alert.raw, alert.what, alert.items, alert.ts, alert.seen), "the alert outlives its notification")
        assertEquals("2 known breaches", repo.item(repo.all().single()).known)
        repo.markSeen(); assertTrue(repo.alerts.first().single().seen)
        repo.remove("jane@x.com"); assertEquals(emptyList(), repo.alerts.first(), "a removed watch takes its alerts along")
        db.close()
    }

    @Test fun oldAlertsAreTrimmedAndFollowTheRetentionSetting() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ctx, HistoryDb::class.java).allowMainThreadQueries().build()
        val repo = vip.ringling.recon.data.watch.WatchRepository(db.watches())
        val w = vip.ringling.recon.data.db.WatchEntity("x.example", "x.example", "DOMAIN", "null", 0, 0); val day = 86_400_000L
        val max = vip.ringling.recon.data.db.WatchDao.MAX_EVENTS
        for (i in 1..max + 5) repo.log(w, vip.ringling.recon.domain.InputType.DOMAIN, setOf("sub:s$i.x.example"), i * day)
        val kept = repo.alerts.first()
        assertEquals(max, kept.size); assertEquals(listOf("s${max + 5}.x.example"), kept.first().items); assertEquals(6 * day, kept.last().ts)
        vip.ringling.recon.data.DataGuard(ctx, db).purgeOlderThan(30, now = (max + 5) * day)
        assertEquals(31, repo.alerts.first().size)
        db.close()
    }

    @Test fun alertDetailsNameEachChange() {
        val l = vip.ringling.recon.data.watch.WatchLogic; val domain = vip.ringling.recon.domain.InputType.DOMAIN
        assertEquals(listOf("api.x.io", "Captured 2026-10-01", "Registrar: Gandi\nExpires: 2027-01-01"), l.details(domain, setOf("wayback:2026-10-01", "whois:Registrar=Gandi|Expires=2027-01-01|Status=", "sub:api.x.io")))
        assertEquals(listOf("Account on GitHub"), l.details(vip.ringling.recon.domain.InputType.USERNAME, setOf("account:GitHub")))
        assertEquals("1 known subdomain", l.knownLabel(domain, setOf(l.TYPED, "sub:a.x.io", "whois:r", "wayback:d")))
        assertEquals("0 known accounts", l.knownLabel(vip.ringling.recon.domain.InputType.USERNAME, setOf(l.TYPED)))
    }
}
