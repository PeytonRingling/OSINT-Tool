package vip.ringling.recon.data

import java.io.IOException
import kotlin.test.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import vip.ringling.recon.data.net.StreetTiles

class StreetTilesTest {
    private val request = Request.Builder().url("https://tile.openstreetmap.org/1/1/1.png")
        .header("Cache-Control", "no-cache, no-store").header("Pragma", "no-cache").build()
    private fun reply(code: Int = 200, policy: String = "max-age=60") =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
            .header("Cache-Control", policy).header("ETag", "v1").header("Last-Modified", "Thu, 01 Jan 2026 00:00:00 GMT")
            .header("Content-Type", "image/png").body("tile".toResponseBody("image/png".toMediaType())).build()

    @Test fun identifiesAppAndRevalidatesOnlyAfterExpiry() {
        var now = 0L
        val cache = StreetTiles({ now })
        cache.fetch(request) {
            assertTrue(it.header("User-Agent")!!.startsWith("Recon-Android/"))
            assertNull(it.header("Cache-Control"))
            assertNull(it.header("Pragma"))
            reply()
        }.close()
        now = 59999
        assertEquals("tile", cache.fetch(request) { error("fresh") }.body.string())
        now++
        val updated = cache.fetch(request) {
            assertEquals("v1", it.header("If-None-Match"))
            assertNotNull(it.header("If-Modified-Since"))
            reply(304)
        }
        assertEquals("tile", updated.body.string())
        cache.fetch(request) { error("revalidated") }.close()
    }

    @Test fun respectsNoStoreAndBacksOffAcrossTiles() {
        var now = 0L
        val cache = StreetTiles({ now })
        cache.fetch(request) { reply(policy = "no-store") }.close()
        assertFailsWith<IOException> {
            cache.fetch(request) {
                assertNull(it.header("If-None-Match"))
                reply(429).newBuilder().header("Retry-After", "600").build()
            }
        }
        now = 599999
        val other = request.newBuilder().url("https://tile.openstreetmap.org/1/1/0.png").build()
        assertFailsWith<IOException> { cache.fetch(other) { error("backoff") } }
        now++
        cache.fetch(other) { reply() }.close()
    }
}
