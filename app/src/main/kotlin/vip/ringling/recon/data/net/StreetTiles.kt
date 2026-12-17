package vip.ringling.recon.data.net

import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import vip.ringling.recon.BuildConfig
import java.io.IOException

internal const val STREET_HOST = "tile.openstreetmap.org"

// Keep the viewed area out of persistent storage. Only public street tiles enter this cache.
internal class StreetTiles(
    private val clock: () -> Long = System::currentTimeMillis,
    private val limit: Int = 12 * 1024 * 1024,
) : Interceptor {
    private class Tile(val headers: Headers, val bytes: ByteArray, val expires: Long) {
        fun response(request: Request) = Response.Builder().request(request)
            .protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK").headers(headers)
            .body(bytes.toResponseBody("image/png".toMediaType())).build()
    }

    private val tiles = LinkedHashMap<String, Tile>(32, 0.75f, true)
    private var size = 0
    @Volatile private var blockedUntil = 0L

    @Synchronized private fun replace(key: String, tile: Tile?) {
        size -= tiles.remove(key)?.bytes?.size ?: 0
        if (tile == null || tile.bytes.size > limit) return
        tiles[key] = tile
        size += tile.bytes.size
        while (size > limit) size -= tiles.remove(tiles.keys.first())!!.bytes.size
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != STREET_HOST || !request.url.isHttps || request.method != "GET") {
            return chain.proceed(request.newBuilder().header("User-Agent", USER_AGENT).build())
        }
        return fetch(request, chain::proceed)
    }

    internal fun fetch(request: Request, network: (Request) -> Response): Response {
        val key = request.url.toString()
        val old = synchronized(this) { tiles[key] }
        val now = clock()
        if (old != null && now < old.expires) return old.response(request)
        if (now < blockedUntil) throw IOException("Street tiles temporarily unavailable")
        // Coil sets no-cache, no-store when its file cache is disabled. This cache owns freshness.
        val builder = request.newBuilder().removeHeader("Cache-Control").removeHeader("Pragma")
            .header("User-Agent", "Recon-Android/${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})")
        old?.headers?.get("ETag")?.let { builder.header("If-None-Match", it) }
        old?.headers?.get("Last-Modified")?.let { builder.header("If-Modified-Since", it) }
        val result = network(builder.build())
        val received = clock()
        if (result.code == 403 || result.code == 429) {
            val delay = result.header("Retry-After")?.toLongOrNull()?.coerceIn(60, 86400)?.times(1000)
            blockedUntil = maxOf(received + (delay ?: 300_000L), result.headers.getDate("Retry-After")?.time ?: 0L)
            result.close()
            throw IOException("Street tile access restricted")
        }
        val refreshed = result.code == 304 && old != null
        if (!refreshed && (result.code != 200 || result.body.contentType()?.subtype != "png")) return result
        val headers = if (refreshed) {
            val merged = old.headers.newBuilder().removeAll("Age").removeAll("Date")
            for ((name, value) in result.headers) if (!name.equals("Content-Length", true)) merged.set(name, value)
            result.close()
            merged.build()
        } else result.headers
        val control = okhttp3.CacheControl.parse(headers)
        val date = headers.getDate("Date")?.time ?: received
        val age = maxOf(received - date, (headers["Age"]?.toLongOrNull() ?: 0L).coerceIn(0, Int.MAX_VALUE.toLong()) * 1000)
        val lifetime = when {
            control.noCache -> 0L
            control.maxAgeSeconds >= 0 -> control.maxAgeSeconds * 1000L
            else -> headers.getDate("Expires")?.let { it.time - date } ?: 604_800_000L
        }
        val bytes = if (refreshed) old.bytes else try {
            result.peekBody(512 * 1024L + 1).bytes()
        } catch (e: IOException) {
            result.close()
            throw e
        }
        val tile = Tile(headers, bytes, received + lifetime - age)
        replace(key, tile.takeIf { !control.noStore && headers["Vary"] != "*" && bytes.size in 1..512 * 1024 })
        return if (refreshed) tile.response(request) else result
    }
}
