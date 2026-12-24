package vip.ringling.recon.data.lab

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.sqrt
import vip.ringling.recon.data.sources.image.ImageAnalyzer
import vip.ringling.recon.data.sources.image.ImageSource
import vip.ringling.recon.domain.Fact
import vip.ringling.recon.domain.PhotoCleaner

/** A picture without its hidden data. [facts] is what the original gave away; [resaved] = the picture itself was written again as a JPEG. */
class CleanPhoto(val bytes: ByteArray, val format: PhotoCleaner.Format, val facts: List<Fact>, val hasLocation: Boolean, val removed: Set<String>, val resaved: Boolean) {
    /** Never the original name: that often holds the date and the phone's make. */
    val fileName: String get() = "photo.${format.extension}"
}

object PhotoClean {
    private val telling = setOf("Camera", "Lens", "Taken", "Software", "Owner / artist", "Camera serial", "Copyright", "User comment", "Description", "GPS", "Altitude", "GPS date")
    private const val MAX_PIXELS = 24_000_000.0

    /** Reads and cleans a picture on the phone. Throws when it can't be read, so a file that couldn't be cleaned is never offered as clean. */
    fun load(context: Context, uri: Uri): CleanPhoto {
        require(uri.scheme == "content")
        val data = requireNotNull(context.contentResolver.openInputStream(uri)).use { ImageSource.readCapped(it, ImageSource.MAX_BYTES + 1) }
        require(data.size <= ImageSource.MAX_BYTES)
        return clean(data)
    }

    fun clean(data: ByteArray): CleanPhoto {
        val seen = runCatching { ImageAnalyzer.analyze("photo", data.inputStream(), data) }.getOrNull()
        val facts = seen?.facts.orEmpty().filter { it.label in telling }
        val turn = runCatching { ExifInterface(data.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
        val kept = PhotoCleaner.clean(data, turn)
        val done = kept ?: checkNotNull(PhotoCleaner.clean(resave(data)))
        // Read the result again: nothing may be left to take out.
        check(checkNotNull(PhotoCleaner.clean(done.bytes, turn)).removed.isEmpty())
        return CleanPhoto(done.bytes, done.format, facts, seen?.geo != null, kept?.removed ?: setOf(PhotoCleaner.CAMERA).takeIf { facts.isNotEmpty() }.orEmpty(), resaved = kept == null)
    }

    /** For kinds of file this app can't take apart (HEIC, AVIF): only the visible picture is written to a new one. */
    private fun resave(data: ByteArray): ByteArray {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data))) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = sqrt(MAX_PIXELS / (info.size.width.toDouble() * info.size.height)).coerceAtMost(1.0)
            d.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
        }
        return try { ByteArrayOutputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)); it.toByteArray() } } finally { bitmap.recycle() }
    }

    private fun folder(context: Context) = File(context.cacheDir, "share")

    /** Puts the clean copy where the share sheet can read it. Only one is kept, until the next one or the next start of the app. */
    fun shareable(context: Context, photo: CleanPhoto): Uri {
        clear(context)
        val f = File(folder(context).apply { mkdirs() }, photo.fileName)
        f.writeBytes(photo.bytes)
        return FileProvider.getUriForFile(context, "${context.packageName}.share", f)
    }

    fun clear(context: Context) { folder(context).deleteRecursively() }
}
