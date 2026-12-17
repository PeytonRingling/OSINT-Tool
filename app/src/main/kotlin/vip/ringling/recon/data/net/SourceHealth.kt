package vip.ringling.recon.data.net

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

internal data class Observation(val count: Int, val issues: Int, val last: String, val time: Long, val duration: Long)

// Only fixed categories enter the in-memory dashboard. No hosts, input values or exception text.
internal object SourceHealth : Interceptor {
    val entries = MutableStateFlow<Map<String, Observation>>(emptyMap())

    fun record(source: String, result: String, start: Long, issue: Boolean = false) {
        val now = System.currentTimeMillis()
        entries.update { all ->
            val old = all[source]
            all + (source to Observation((old?.count ?: 0) + 1, (old?.issues ?: 0) + if (issue) 1 else 0,
                result, now, (now - start).coerceAtLeast(0)))
        }
    }

    fun explanation(code: Int) = when (code) {
        401 -> "Check credentials"
        403 -> "Access denied by provider"
        404 -> "Resource missing"
        429 -> "Rate limited · wait before retrying"
        in 500..599 -> "Provider error · retry later"
        else -> "HTTP $code"
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val category = when (request.url.host) {
            STREET_HOST -> "Street tiles"
            "server.arcgisonline.com" -> "Satellite imagery"
            "apps.isp.idaho.gov" -> "Idaho registry"
            else -> "Other HTTP requests"
        }
        val start = System.currentTimeMillis()
        try {
            return chain.proceed(request).also {
                record(category, explanation(it.code), start, it.code >= 400)
            }
        } catch (e: IOException) {
            if (!chain.call().isCanceled()) record(category, "Connection failed · check network and proxy", start, true)
            throw e
        }
    }
}
