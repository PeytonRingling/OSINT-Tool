package vip.ringling.recon.domain

import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class LabRouterTest {
    @Test fun pastedTextGoesToTheToolThatReadsIt() {
        mapOf(
            "" to null, "  \n" to null,
            " https://example.com/a%20b?x=1 " to LabTool.LINK, "bit.ly/abc123" to LabTool.LINK, "example.com" to LabTool.LINK,
            "Your parcel is waiting: https://example.com/pay" to LabTool.MESSAGE, "hello" to LabTool.MESSAGE, "ann@example.com" to LabTool.MESSAGE,
            "From: Ann\nTo the bank: please pay" to LabTool.MESSAGE,
            "Received: from a.example by b.example; Mon, 1 Jan 2024\nFrom: Ann <ann@example.com>" to LabTool.HEADERS,
            "From: Ann <ann@example.com>\nSubject: Hi\nDate: Mon, 1 Jan 2024" to LabTool.HEADERS,
            "aGVsbG8gd29ybGQ=" to LabTool.DECODE, "1700000000" to LabTool.DECODE, "68656c6c6f" to LabTool.DECODE,
        ).forEach { (text, tool) -> assertEquals(tool, LabRouter.detect(text), text) }
    }

    @Test fun guidesLinkOnlyToSecurePagesAndFitWhatLeaked() {
        assertEquals(Guides.all.size, Guides.all.map { it.id }.toSet().size)
        Guides.all.forEach { g -> assertTrue(g.steps.size >= 4, g.id); g.steps.mapNotNull { it.link }.forEach { assertTrue(it.url.startsWith("https://"), it.url) } }
        assertEquals("identity", Guides.forLeak(listOf("Credit cards", "Social security numbers"))?.id)
        assertEquals("card", assertNotNull(Guides.forLeak(listOf("Bank account numbers", "Passwords"))).id)
        assertNull(Guides.forLeak(listOf("Passwords", "Partial credit card data")))
    }

    @Test fun onlyAnotherAppsPictureIsAccepted() {
        fun p(uri: String?, type: String? = "image/jpeg", action: String = "android.intent.action.SEND") = IncomingText.photo(action, type, uri, "vip.ringling.recon")
        assertEquals(Incoming.Photo("content://media/external/images/1"), p("content://media/external/images/1"))
        assertNotNull(p("content://0@media/external/images/1"))
        listOf("file:///data/data/x", "content://vip.ringling.recon.share/share/photo.jpg", "content://0@vip.ringling.recon.share/share/photo.jpg", "https://example.com/a.jpg", null).forEach { assertNull(p(it), it) }
        assertNull(p("content://media/1", type = "text/plain")); assertNull(p("content://media/1", action = "android.intent.action.VIEW"))
    }
}
