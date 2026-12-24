package vip.ringling.recon.domain

import java.io.ByteArrayOutputStream

/**
 * Takes hidden data out of a picture file without touching the picture itself: the compressed image is copied byte for byte.
 * It works from a list of what may stay, so a kind of data nobody thought of goes too. What the picture shows is not changed.
 */
object PhotoCleaner {
    enum class Format(val extension: String, val mime: String) { JPEG("jpg", "image/jpeg"), PNG("png", "image/png"), WEBP("webp", "image/webp") }

    /** [removed] names what was taken out, in plain words. */
    class Cleaned(val bytes: ByteArray, val format: Format, val removed: Set<String>)

    const val CAMERA = "Camera, date and location tags"
    const val XMP = "Editing history and app data"
    const val CAPTION = "Captions and keywords"
    const val COMMENT = "Text comments"
    const val PREVIEW = "Hidden preview pictures"
    const val EXTRA = "Extra data after the picture, such as a motion clip"
    const val OTHER = "Other embedded data"

    /** Null when the file isn't a picture of a supported kind, or is damaged. [orientation] is its EXIF orientation (1–8), kept so it still shows the right way up. */
    fun clean(data: ByteArray, orientation: Int = 1): Cleaned? = try {
        when {
            data.at(0, 0xFF, 0xD8, 0xFF) -> jpeg(data, orientation)
            data.at(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> png(data)
            data.size >= 12 && data.ascii(0, 4) == "RIFF" && data.ascii(8, 4) == "WEBP" -> webp(data, orientation)
            else -> null
        }
    } catch (_: IndexOutOfBoundsException) { null }

    private fun jpeg(d: ByteArray, orientation: Int): Cleaned? {
        val out = ByteArrayOutputStream(d.size); val removed = linkedSetOf<String>()
        out.write(d, 0, 2)
        // An orientation is one number and says nothing about anyone; without it the picture would lie on its side.
        val tag = orientationTag(orientation)
        // JFIF has to come first when there is one.
        var wrote = tag == null
        fun orient() { if (!wrote) { wrote = true; val body = "Exif\u0000\u0000".latin() + tag!!; out.write(0xFF); out.write(0xE1); out.write16(body.size + 2); out.write(body) } }
        var p = 2
        while (true) {
            if (d.u8(p) != 0xFF) return null
            while (d.u8(p + 1) == 0xFF) p++ // padding
            val marker = d.u8(p + 1)
            if (marker == 0xD9) { orient(); out.write(0xFF); out.write(0xD9); if (d.size > p + 2) removed += EXTRA; return Cleaned(out.toByteArray(), Format.JPEG, removed) }
            if (marker == 0x01 || marker in 0xD0..0xD8) return null // never valid here
            val len = d.u16(p + 2); val end = p + 2 + len
            if (len < 2 || end > d.size) return null
            val body = p + 4
            fun starts(s: String) = len - 2 >= s.length && d.ascii(body, s.length) == s
            when (marker) {
                0xE0 -> if (starts("JFIF\u0000") && len >= 16) {
                    // Fixed part only: a JFIF header can carry a small copy of the original picture.
                    out.write(0xFF); out.write(0xE0); out.write16(16); out.write(d, body, 12); out.write16(0)
                    if (d.u8(body + 12) != 0 || d.u8(body + 13) != 0) removed += PREVIEW
                } else removed += PREVIEW
                0xE1 -> { if (starts("Exif\u0000")) { if (!orientationOnly(d, body + 6, end)) removed += CAMERA } else removed += XMP }
                0xE2 -> if (starts("ICC_PROFILE\u0000")) { orient(); out.write(d, p, end - p) } else removed += if (starts("MPF\u0000")) PREVIEW else OTHER
                0xED -> removed += CAPTION
                0xEE -> if (starts("Adobe")) { orient(); out.write(d, p, end - p) } else removed += OTHER
                in 0xE3..0xEF -> removed += OTHER
                0xFE -> removed += COMMENT
                else -> { orient(); out.write(d, p, end - p) }
            }
            p = end
            if (marker == 0xDA) { // the compressed picture runs until the next real marker
                val from = p
                while (!(d.u8(p) == 0xFF && d.u8(p + 1).let { it != 0 && it != 0xFF && it !in 0xD0..0xD7 })) p++
                out.write(d, from, p - from)
            }
        }
    }

    private val pngKeep = setOf("IHDR", "PLTE", "IDAT", "IEND", "tRNS", "gAMA", "cHRM", "sRGB", "iCCP", "cICP", "mDCV", "cLLI", "sBIT", "bKGD", "hIST", "pHYs", "acTL", "fcTL", "fdAT")

    private fun png(d: ByteArray): Cleaned? {
        val out = ByteArrayOutputStream(d.size); val removed = linkedSetOf<String>()
        out.write(d, 0, 8)
        var p = 8
        while (true) {
            val len = d.u32(p); val type = d.ascii(p + 4, 4); val end = p + 12 + len
            if (len < 0 || end > d.size) return null
            if (type in pngKeep) out.write(d, p, (12 + len).toInt())
            else removed += when (type) { "eXIf", "tIME" -> CAMERA; "tEXt", "zTXt" -> COMMENT; "iTXt" -> if (len > 17 && d.ascii(p + 8, 17) == "XML:com.adobe.xmp") XMP else COMMENT; else -> OTHER }
            p = end.toInt()
            if (type == "IEND") { if (d.size > p) removed += EXTRA; return Cleaned(out.toByteArray(), Format.PNG, removed) }
        }
    }

    private fun webp(d: ByteArray, orientation: Int): Cleaned? {
        val end = 8 + d.u32le(4)
        if (end > d.size || end < 12) return null
        val body = ByteArrayOutputStream(d.size); val removed = linkedSetOf<String>()
        var extended = -1; var p = 12; var picture = false
        while (p + 8 <= end) {
            val type = d.ascii(p, 4); val len = d.u32le(p + 4); val next = p + 8 + len + (len and 1)
            // The last chunk's padding byte is sometimes missing.
            if (p + 8 + len > end) return null
            when (type) {
                "VP8X" -> { extended = body.size(); body.write(d, p, 18) }
                "VP8 ", "VP8L", "ALPH", "ANIM", "ANMF", "ICCP" -> { picture = true; body.write(d, p, (8 + len).toInt()); if (len and 1 == 1L) body.write(0) }
                "EXIF" -> if (!orientationOnly(d, p + 8, (p + 8 + len).toInt())) removed += CAMERA
                "XMP " -> removed += XMP
                else -> removed += OTHER
            }
            p = minOf(next, end).toInt()
        }
        if (!picture) return null
        if (d.size > end + (end and 1)) removed += EXTRA
        // The orientation needs the extended header; a plain file can't have had one.
        val tag = if (extended >= 0) orientationTag(orientation) else null
        if (tag != null) { body.write("EXIF".latin()); body.write32le(tag.size); body.write(tag) }
        val b = body.toByteArray()
        if (extended >= 0) b[extended + 8] = ((b[extended + 8].toInt() and (0x08 or 0x04).inv()) or if (tag != null) 0x08 else 0).toByte()
        val out = ByteArrayOutputStream(b.size + 12)
        out.write("RIFF".latin()); out.write32le(b.size + 4); out.write("WEBP".latin()); out.write(b)
        return Cleaned(out.toByteArray(), Format.WEBP, removed)
    }

    /** The smallest TIFF block that can say how a picture is turned; null when it isn't. 26 bytes. */
    private fun orientationTag(o: Int): ByteArray? = if (o !in 2..8) null else
        byteArrayOf(0x4D, 0x4D, 0, 0x2A, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, o.toByte(), 0, 0, 0, 0, 0, 0)

    /** Whether the block is exactly what [orientationTag] writes, so a cleaned file reads as clean. */
    private fun orientationOnly(d: ByteArray, from: Int, to: Int): Boolean = to - from == 26 && orientationTag(d.u8(from + 19))?.contentEquals(d.copyOfRange(from, to)) == true

    private fun ByteArray.u8(i: Int) = this[i].toInt() and 0xFF
    private fun ByteArray.u16(i: Int) = (u8(i) shl 8) or u8(i + 1)
    private fun ByteArray.u32(i: Int): Long = (u16(i).toLong() shl 16) or u16(i + 2).toLong()
    private fun ByteArray.u32le(i: Int): Long = u8(i).toLong() or (u8(i + 1).toLong() shl 8) or (u8(i + 2).toLong() shl 16) or (u8(i + 3).toLong() shl 24)
    private fun ByteArray.at(i: Int, vararg v: Int) = size >= i + v.size && v.indices.all { u8(i + it) == v[it] }
    private fun ByteArray.ascii(i: Int, n: Int) = String(this, i, n, Charsets.ISO_8859_1)
    private fun String.latin() = toByteArray(Charsets.ISO_8859_1)
    private fun ByteArrayOutputStream.write16(v: Int) { write(v shr 8); write(v) }
    private fun ByteArrayOutputStream.write32le(v: Int) { write(v); write(v shr 8); write(v shr 16); write(v shr 24) }
}
