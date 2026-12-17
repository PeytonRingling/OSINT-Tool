package vip.ringling.recon.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import vip.ringling.recon.data.sources.image.ImageSource
import kotlin.math.roundToInt

internal data class StudioImage(val bitmap: Bitmap, val description: String, val page: Int = 0, val pages: Int = 1, val fileHash: String = "") {
    /** Always render onto a fresh opaque raster. Never pass the original or a reversible overlay to export or OCR. */
    fun flattened(masks: List<RectF>): Bitmap {
        val out = createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(bitmap, null, android.graphics.Rect(0, 0, out.width, out.height), null)
        val ink = android.graphics.Paint().apply { color = Color.BLACK }
        for (mask in masks) {
            val box = android.graphics.Rect()
            RectF(mask.left * out.width, mask.top * out.height, mask.right * out.width, mask.bottom * out.height).roundOut(box)
            canvas.drawRect(box, ink)
        }
        return out
    }

    companion object {
        fun load(context: Context, uri: Uri, page: Int = 0): StudioImage {
            val resolver = context.contentResolver
            require(uri.scheme == "content")
            if (resolver.getType(uri) == "application/pdf") {
                return requireNotNull(resolver.openFileDescriptor(uri, "r")).use { descriptor ->
                    require(descriptor.statSize in 1..40L * 1024 * 1024)
                    val hash = java.security.MessageDigest.getInstance("SHA-256")
                    // Read the exact descriptor rendered below, without moving its file offset.
                    val buffer = ByteArray(65536)
                    var offset = 0L
                    while (offset < descriptor.statSize) {
                        val n = android.system.Os.pread(descriptor.fileDescriptor, buffer, 0, buffer.size, offset)
                        require(n > 0)
                        hash.update(buffer, 0, n)
                        offset += n
                        require(offset <= 40L * 1024 * 1024)
                    }
                    val fingerprint = hash.digest().joinToString("") { "%02x".format(it) }
                    PdfRenderer(descriptor).use { renderer ->
                        renderer.openPage(page).use { p ->
                            val scale = 2200f / maxOf(p.width, p.height).coerceAtLeast(1)
                            val b = createBitmap((p.width * scale).roundToInt().coerceAtLeast(1),
                                (p.height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                            b.eraseColor(Color.WHITE)
                            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            StudioImage(b, "PDF · page ${page + 1} of ${renderer.pageCount} · ${p.width} × ${p.height} pt · ${descriptor.statSize} bytes", page, renderer.pageCount, fingerprint)
                        }
                    }
                }
            }
            val data = requireNotNull(resolver.openInputStream(uri)).use { ImageSource.readCapped(it, ImageSource.MAX_BYTES + 1) }
            require(data.size <= ImageSource.MAX_BYTES)
            val image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data))) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = minOf(1f, 2200f / maxOf(info.size.width, info.size.height))
                decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1),
                    (info.size.height * scale).roundToInt().coerceAtLeast(1))
            }
            val meta = runCatching {
                val exif = ExifInterface(data.inputStream())
                listOfNotNull(exif.getAttribute(ExifInterface.TAG_SOFTWARE)?.take(80)?.let { "Software tag · $it (does not prove editing)" },
                    exif.getAttribute(ExifInterface.TAG_MODEL)?.take(80),
                    exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.take(32),
                    if (exif.latLong != null) "GPS present" else "No GPS tag detected").joinToString(" · ")
            }.getOrDefault("Metadata unavailable")
            return StudioImage(image, "Image · ${data.size} bytes · $meta", fileHash = digest(data))
        }

        fun png(bitmap: Bitmap): ByteArray = ByteArrayOutputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            it.toByteArray()
        }

        @Synchronized
        fun recognize(context: Context, bitmap: Bitmap): String {
            val root = File(context.noBackupFilesDir, "ocr")
            val model = File(root, "tessdata/eng.traineddata")
            if (!model.exists()) {
                model.parentFile?.mkdirs()
                val temp = File(root, "model.tmp")
                context.assets.open("tessdata/eng.traineddata").use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                }
                check(temp.renameTo(model))
            }
            val engine = TessBaseAPI()
            return try {
                check(engine.init(root.absolutePath, "eng"))
                engine.setImage(bitmap)
                engine.getUTF8Text().orEmpty().trim()
            } finally { engine.recycle() }
        }
    }
}
