package vip.ringling.recon.data

import java.net.URI
import java.security.MessageDigest
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.jsoup.Jsoup
import vip.ringling.recon.data.db.NotebookEntry
import vip.ringling.recon.data.lab.LinkTracer
import vip.ringling.recon.data.net.Http
import vip.ringling.recon.data.net.Opsec
import vip.ringling.recon.data.net.await
import vip.ringling.recon.data.sources.image.ImageSource

internal fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    .joinToString("") { "%02x".format(it) }

/** A single explicit HTTPS request. Do not execute scripts, load subresources or follow redirects. */
class WebCapture @Inject constructor(private val http: Http) {
    suspend fun read(raw: String, caseId: String) = withContext(Dispatchers.IO) {
        check(Opsec.blockReason() == null)
        val url = validated(raw)
        val client = http.client.newBuilder().followRedirects(false).followSslRedirects(false)
            .dns(object : okhttp3.Dns {
                override fun lookup(hostname: String) = okhttp3.Dns.SYSTEM.lookup(hostname).also { ips ->
                    if (ips.any { LinkTracer.isPrivate(it) }) throw java.net.UnknownHostException()
                }
            }).build()
        val request = Request.Builder().url(url).header("Accept", "text/html,text/plain").build()
        client.newCall(request).await().use { result ->
            require(result.code == 200)
            val type = requireNotNull(result.body.contentType())
            require(type.type == "text" && type.subtype in setOf("html", "plain"))
            val bytes = ImageSource.readCapped(result.body.byteStream(), 2_000_001)
            require(bytes.size <= 2_000_000)
            snapshot(caseId, url, bytes, type.subtype == "html", type.charset()?.name(), System.currentTimeMillis())
        }
    }

    companion object {
        internal fun validated(raw: String): String {
            val url = requireNotNull(LinkTracer.normalize(raw))
            val uri = URI(url)
            val host = requireNotNull(uri.host).lowercase().trimEnd('.')
            require(url.length <= 1024 && uri.scheme.equals("https", true) && uri.port in setOf(-1,443))
            require(uri.userInfo == null && uri.fragment == null && host.contains('.') && !LinkTracer.blockedHost(host))
            require(host.substringAfterLast('.').any { it.isLetter() } && !host.endsWith("isp.idaho.gov"))
            return url
        }

        internal fun snapshot(caseId: String, url: String, bytes: ByteArray, html: Boolean, charset: String?, now: Long): NotebookEntry {
            val text = if (html) {
                val page = Jsoup.parse(bytes.inputStream(), charset, url)
                page.select("script,style,noscript,template,form").remove()
                listOf(page.title(), page.body().text()).filter { it.isNotBlank() }.joinToString("\n")
            } else bytes.toString(charset?.let { java.nio.charset.Charset.forName(it) } ?: Charsets.UTF_8)
            require(text.isNotBlank())
            val body = "Web text · ${Instant.ofEpochMilli(now)}\nResponse SHA-256 · ${digest(bytes)}\n\n" +
                text.take(11600) + if (text.length > 11600) "\n[Excerpt truncated]" else ""
            return NotebookEntry(0, caseId, url, body, "Unverified", now)
        }
    }
}
