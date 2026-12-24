package vip.ringling.recon.data.net

import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit


fun buildHttpClient(meter: QuotaMeter = QuotaMeter.shared): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .callTimeout(40, TimeUnit.SECONDS)
    .followRedirects(true)
    .proxySelector(ProxyState.selector)
    // Deliberately no logging interceptor: request headers carry API keys. The quota meter keeps only counts and status codes.
    .addInterceptor(SourceHealth)
    .addInterceptor(QuotaInterceptor(meter))
    .build()

/** Suspends until the response headers arrive; cancelling the coroutine cancels the call. */
suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            cont.resume(response) { _, _, _ -> response.close() }
        }

        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}

/** Thin wrapper so sources are testable and never touch OkHttp directly. */
class Http(val client: OkHttpClient = buildHttpClient()) {
    /**
     * Runs [block] (usually reading the body) on an IO thread. Without this, a caller on the main thread (a button's coroutine) would read the
     * response there and Android throws NetworkOnMainThreadException.
     */
    suspend fun <T> execute(request: Request, block: (Response) -> T): T = execute(client, request, block)

    /** For big downloads: the whole call may take as long as it needs, while a stalled connection still times out. */
    suspend fun <T> download(request: Request, block: (Response) -> T): T = execute(downloads, request, block)

    private val downloads by lazy { client.newBuilder().callTimeout(0, TimeUnit.SECONDS).build() }

    private suspend fun <T> execute(client: OkHttpClient, request: Request, block: (Response) -> T): T = withContext(Dispatchers.IO) {
        val call = client.newCall(if (request.header("User-Agent") == null) request.newBuilder().header("User-Agent", USER_AGENT).build() else request)
        var finished = false
        // await() only covers the wait for the headers. [block] reads the body with blocking IO, so a stopped scan has to cut that off too.
        val watcher = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { if (!finished) call.cancel() } }
        try {
            call.await().use(block)
        } catch (e: IOException) {
            ensureActive() // cut off by cancellation: not a failed lookup
            throw e
        } finally {
            finished = true
            watcher.cancel()
        }
    }
}

/** Largest text answer a lookup will hold in memory. A certificate log for a big domain can run to hundreds of megabytes. */
const val MAX_TEXT_BYTES = 16L * 1024 * 1024

/** The body as text, refusing (instead of running out of memory on) anything over [max] bytes. */
fun Response.textCapped(max: Long = MAX_TEXT_BYTES): String {
    if (body.source().request(max + 1)) throw IOException("The answer is too large to load on a phone (over ${max / (1024 * 1024)} MB)")
    return body.string()
}

/** Browser-like UA for site probes: many sites 403 non-browser agents. Requests run from the user's own device. */
const val BROWSER_USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"

/**
 * Sent on every request that doesn't set its own. A common browser string on purpose: anything naming Recon or its repo would tell every
 * service, and every target whose avatar or page is fetched, which tool (and whose GitHub) is looking.
 */
const val USER_AGENT = BROWSER_USER_AGENT

class HttpException(val code: Int, message: String) : IOException(message)
