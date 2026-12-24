package vip.ringling.recon.domain

import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class PhotoCleanerTest {
    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun String.l() = toByteArray(Charsets.ISO_8859_1)
    private fun seg(marker: Int, body: ByteArray) = b(0xFF, marker, (body.size + 2) shr 8, (body.size + 2) and 255) + body
    private val quant = seg(0xDB, ByteArray(65) { 7 })
    // A stuffed byte, a restart marker and a second scan: none of them ends the picture.
    private val picture = quant + seg(0xC2, b(8, 0, 1, 0, 1, 1, 1, 0x11, 0)) + seg(0xDA, b(1, 1, 0, 0, 0, 0)) + b(1, 0xFF, 0, 2, 0xFF, 0xD0, 3) + seg(0xDA, b(1, 1, 0, 1, 63, 0)) + b(4, 5)
    private val end = b(0xFF, 0xD9)
    private val soi = b(0xFF, 0xD8)
    private val secret = "SECRET-LOCATION"
    private fun ByteArray.has(s: String) = String(this, Charsets.ISO_8859_1).contains(s)

    @Test fun aJpegKeepsItsPictureAndLosesEverythingElse() {
        val icc = seg(0xE2, "ICC_PROFILE\u0000\u0001\u0001profile".l()); val adobe = seg(0xEE, "Adobe\u0000d\u0000\u0000\u0000\u0000\u0000".l())
        val data = soi + seg(0xE0, "JFIF\u0000".l() + b(1, 1, 0, 0, 1, 0, 1, 1, 1) + b(9, 9, 9)) + seg(0xE1, "Exif\u0000\u0000$secret".l()) + seg(0xE1, "http://ns.adobe.com/xap/1.0/\u0000$secret".l()) +
            icc + seg(0xE2, "MPF\u0000$secret".l()) + seg(0xED, "Photoshop 3.0\u0000$secret".l()) + adobe + seg(0xEB, "JP$secret".l()) + seg(0xFE, secret.l()) + picture + end + secret.l()
        val c = assertNotNull(PhotoCleaner.clean(data))
        assertContentEquals(soi + seg(0xE0, "JFIF\u0000".l() + b(1, 1, 0, 0, 1, 0, 1, 0, 0)) + icc + adobe + picture + end, c.bytes)
        assertEquals(setOf(PhotoCleaner.PREVIEW, PhotoCleaner.CAMERA, PhotoCleaner.XMP, PhotoCleaner.CAPTION, PhotoCleaner.OTHER, PhotoCleaner.COMMENT, PhotoCleaner.EXTRA), c.removed)
        assertTrue(assertNotNull(PhotoCleaner.clean(c.bytes)).removed.isEmpty())
    }

    @Test fun aTurnedJpegKeepsOnlyItsOrientation() {
        val c = assertNotNull(PhotoCleaner.clean(soi + seg(0xE1, "Exif\u0000\u0000$secret".l()) + picture + end, orientation = 6))
        assertFalse(c.bytes.has(secret)); assertTrue(c.bytes.has("Exif"))
        // Cleaned again: the orientation block isn't mistaken for something hidden, and nothing changes.
        val again = assertNotNull(PhotoCleaner.clean(c.bytes, orientation = 6))
        assertTrue(again.removed.isEmpty()); assertContentEquals(c.bytes, again.bytes)
    }

    @Test fun aPngLosesItsTextAndTags() {
        fun chunk(type: String, body: ByteArray) = b(0, 0, body.size shr 8, body.size and 255) + type.l() + body + b(1, 2, 3, 4)
        val sig = b(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A); val head = chunk("IHDR", ByteArray(13)); val data = chunk("IDAT", b(1, 2, 3)); val iend = chunk("IEND", ByteArray(0))
        val c = assertNotNull(PhotoCleaner.clean(sig + head + chunk("tEXt", secret.l()) + chunk("eXIf", secret.l()) + chunk("iTXt", "XML:com.adobe.xmp\u0000$secret".l()) + chunk("caBX", secret.l()) + data + iend + secret.l()))
        assertContentEquals(sig + head + data + iend, c.bytes)
        assertEquals(setOf(PhotoCleaner.COMMENT, PhotoCleaner.CAMERA, PhotoCleaner.XMP, PhotoCleaner.OTHER, PhotoCleaner.EXTRA), c.removed)
    }

    @Test fun aWebpLosesItsTagsAndSaysSoInItsHeader() {
        fun chunk(type: String, body: ByteArray) = type.l() + b(body.size, 0, 0, 0) + body + (if (body.size % 2 == 1) b(0) else b())
        fun file(body: ByteArray) = "RIFF".l() + b(body.size + 4, 0, 0, 0) + "WEBP".l() + body
        fun head(flags: Int) = chunk("VP8X", b(flags, 0, 0, 0, 1, 0, 0, 1, 0, 0))
        val pic = chunk("VP8L", b(0x2F, 1, 2))
        val data = file(head(0x2C) + pic + chunk("EXIF", secret.l()) + chunk("XMP ", secret.l())) + secret.l()
        val c = assertNotNull(PhotoCleaner.clean(data))
        assertContentEquals(file(head(0x20) + pic), c.bytes)
        assertEquals(setOf(PhotoCleaner.CAMERA, PhotoCleaner.XMP, PhotoCleaner.EXTRA), c.removed)
        val turned = assertNotNull(PhotoCleaner.clean(data, orientation = 3))
        assertFalse(turned.bytes.has(secret)); assertTrue(assertNotNull(PhotoCleaner.clean(turned.bytes, orientation = 3)).removed.isEmpty())
    }

    @Test fun damagedAndUnknownFilesAreNeverCalledClean() {
        val good = soi + quant + picture + end
        listOf(b(), "GIF89a".l(), "not a picture".l(), good.copyOf(good.size - 2), good.copyOf(40), soi + b(0xFF, 0xE1, 0xFF, 0xFF) + picture + end, "RIFF".l() + b(0xFF, 0xFF, 0xFF, 0xFF) + "WEBPVP8X".l())
            .forEach { assertNull(PhotoCleaner.clean(it), "size ${it.size}") }
        // Random damage may be refused, but must never crash or hang.
        val rnd = Random(1)
        repeat(3000) { val d = good.copyOf(); repeat(3) { d[rnd.nextInt(3, d.size)] = rnd.nextInt().toByte() }; PhotoCleaner.clean(d) }
    }
}
