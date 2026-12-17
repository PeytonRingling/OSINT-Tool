package vip.ringling.recon.data

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vip.ringling.recon.data.db.CaseFileEntity
import vip.ringling.recon.data.db.HistoryDb
import vip.ringling.recon.data.db.NotebookEntry
import kotlin.test.*

class EvidenceStudioTest {
    @Test fun backupRequiresThePassphraseAndRemapsLocalIds() {
        val row = NotebookEntry(12, "case-a", "Private reference", "Résumé", "Supported", 100)
        val pass = "a test phrase".toCharArray()
        val sealed = NotebookArchive.seal(listOf(row), pass)
        assertFalse(row.source in sealed || row.body in sealed)
        assertFails { NotebookArchive.open(sealed, "incorrect".toCharArray(), "case-b") }
        assertEquals(listOf(row.copy(id = 0, caseId = "case-b")), NotebookArchive.open(sealed, pass, "case-b"))
        assertFails { NotebookArchive.seal(listOf(row, row.copy(caseId = "other")), pass) }
    }

    @Test fun webTextOmitsScriptsAndFormsAndRecordsResponseHash() {
        val html = "<title>Source</title><script>private()</script><p>One &amp; two</p><form>secret</form>".toByteArray()
        val entry = WebCapture.snapshot("case", "https://example.test", html, true, "UTF-8", 0)
        assertTrue("One & two" in entry.body && digest(html) in entry.body)
        assertFalse("secret" in entry.body || "private" in entry.body)
        assertEquals("Unverified", entry.confidence)
        val large = WebCapture.snapshot("case", "https://example.test", ByteArray(20000) { 65 }, false, null, 0)
        assertTrue(large.body.length <= 12000 && large.body.endsWith("[Excerpt truncated]"))
    }

    @Test fun publicHttpsOnly() {
        assertEquals("https://example.test/article", WebCapture.validated("example.test/article"))
        for (url in listOf("http://example.test", "https://localhost", "https://user:password@example.test",
            "https://127.0.0.1", "https://192.168.1.1", "https://apps.isp.idaho.gov/sor_id", "file:///tmp/file")) {
            assertFails(url) { WebCapture.validated(url) }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StudioDeviceTest {
    @Test fun longOcrParagraphContinuesAcrossPages() {
        // Robolectric does not implement PdfDocument's native writer. Exercise the
        // production pagination logic against Android's native text layout instead.
        val text = "example ".repeat(1500)
        val paint = android.text.TextPaint().apply { textSize = 10f }
        val layout = android.text.StaticLayout.Builder.obtain(text, 0, text.length, paint, 515).build()
        assertEquals(0, PdfWriter.pageEnd(layout, 0, 1f))
        var line = 0
        var pages = 0
        while (line < layout.lineCount) {
            val next = PdfWriter.pageEnd(layout, line, 762f)
            assertTrue(next > line)
            assertTrue(layout.getLineBottom(next - 1) - layout.getLineTop(line) <= 762)
            line = next
            pages++
        }
        assertTrue(pages >= 2)
        assertEquals(text.length, layout.getLineEnd(line - 1))
    }

    @Test fun redactionSurvivesPngRoundTripAndLeavesOriginalIntact() {
        val src = createBitmap(40, 20)
        src.eraseColor(Color.RED)
        val preview = StudioImage(src, "test")
        val bytes = StudioImage.png(preview.flattened(listOf(RectF(.25f, .25f, .75f, .75f))))
        val rendered = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertEquals(Color.BLACK, rendered.getPixel(20, 10))
        assertEquals(Color.RED, rendered.getPixel(1, 1))
        assertEquals(Color.RED, src.getPixel(20, 10))
    }

    @Test fun mergeSkipsDuplicatesAndRollsBackAcrossCaseMismatch() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HistoryDb::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.caseFiles()
            dao.upsertCase(CaseFileEntity("case", "Example", 1))
            val row = NotebookEntry(0, "case", "Source", "Text", "Supported", 2)
            assertEquals(1, dao.mergeNotebook("case", listOf(row, row)))
            assertEquals(0, dao.mergeNotebook("case", listOf(row)))
            assertFails { dao.mergeNotebook("case", listOf(row.copy(body = "new"), row.copy(caseId = "other"))) }
            assertEquals(1, dao.notebookRows("case").size)
        } finally { db.close() }
    }
}
