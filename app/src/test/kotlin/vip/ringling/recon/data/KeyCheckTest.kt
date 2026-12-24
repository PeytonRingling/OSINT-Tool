package vip.ringling.recon.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import vip.ringling.recon.data.net.Endpoints
import vip.ringling.recon.data.net.Http
import vip.ringling.recon.data.net.KeyCheck
import vip.ringling.recon.data.net.KeyStatus
import vip.ringling.recon.data.secret.InMemoryApiKeys
import vip.ringling.recon.domain.ApiKeyId

/** HIBP field names are from its documentation; the other success shapes are from each service's documentation. Every service's answer to a wrong key was checked live in December 2026: 401, or 403 from the FEC. */
class KeyCheckTest {
    private val sid = "AC" + "0".repeat(32)
    private fun check(base: String, vararg keys: Pair<ApiKeyId, String>) = KeyCheck(Http(), InMemoryApiKeys(keys.toMap()), Endpoints(
        hibp = "$base/hibp", github = "$base/gh", virusTotal = "$base/vt", fec = "$base/fec", openAlex = "$base/oa", twilioAccount = "$base/tw", twilio = "$base/paid", leakCheckApi = "$base/lc", veriphone = "$base/vp", veriphoneCredits = "$base/credits",
    ))

    @Test fun aGoodKeySaysWhatTheServiceKnowsAboutIt() = runTest {
        val (srv, router) = server(
            "/hibp/subscription/status" to { json("""{"SubscriptionName":"Core 1","SubscribedUntil":"2027-03-01T00:00:00","Rpm":10}""") },
            "/gh/rate_limit" to { json("""{"rate":{"limit":5000,"remaining":4990}}""") },
            "/tw/Accounts/" to { json("""{"type":"Full","status":"active"}""") },
            "/vt/domains/" to { json("{}") }, "/fec/" to { json("{}") }, "/oa/rate-limit" to { json("{}") }, "/credits" to { json("{}") },
        )
        srv.use {
            val c = check(srv.url("/").toString().trimEnd('/'), ApiKeyId.HIBP to "k", ApiKeyId.GITHUB to "k", ApiKeyId.TWILIO_SID to sid, ApiKeyId.TWILIO_TOKEN to "t", ApiKeyId.VIRUSTOTAL to "k", ApiKeyId.FEC to "k", ApiKeyId.OPENALEX to "k", ApiKeyId.VERIPHONE to "k")
            assertEquals("This key works. Core 1 · 10 lookups a minute · paid until 2027-03-01.", KeyCheck.describe(c.test(ApiKeyId.HIBP)))
            assertEquals("4990 of 5000 requests left this hour", assertIs<KeyStatus.Works>(c.test(ApiKeyId.GITHUB)).detail)
            assertEquals("Full account · active", assertIs<KeyStatus.Works>(c.test(ApiKeyId.TWILIO_TOKEN)).detail)
            listOf(ApiKeyId.VIRUSTOTAL, ApiKeyId.FEC, ApiKeyId.OPENALEX, ApiKeyId.VERIPHONE).forEach { assertIs<KeyStatus.Works>(c.test(it), it.name) }
            assertTrue(router.seen.none { "/paid" in it.path!! || "/lc" in it.path!! }, "a test never uses a paid lookup")
        }
    }

    @Test fun onlyTheServiceCanCallAKeyBad() = runTest {
        suspend fun answer(code: Int, body: String = "{}"): KeyStatus {
            val (srv, _) = server("/" to { MockResponse().setResponseCode(code).setBody(body) })
            return srv.use { check(srv.url("/").toString().trimEnd('/'), ApiKeyId.HIBP to "k").test(ApiKeyId.HIBP) }
        }
        assertIs<KeyStatus.Rejected>(answer(401)); assertIs<KeyStatus.Rejected>(answer(403))
        listOf(429, 500, 404).forEach { assertIs<KeyStatus.Unknown>(answer(it), "$it") }
        assertIs<KeyStatus.Unknown>(answer(200, "<html>sign in to the wifi</html>"))
        assertIs<KeyStatus.Unknown>(check("http://127.0.0.1:1", ApiKeyId.HIBP to "k").test(ApiKeyId.HIBP))
    }

    @Test fun keysThatCannotBeTestedSendNothing() = runTest {
        val (srv, router) = server("/" to { json("{}") })
        srv.use {
            val base = srv.url("/").toString().trimEnd('/')
            val c = check(base, ApiKeyId.LEAKCHECK to "k", ApiKeyId.TWILIO_SID to sid, ApiKeyId.HIBP to "bad\nkey")
            listOf(ApiKeyId.LEAKCHECK, ApiKeyId.TWILIO_SID, ApiKeyId.FEC).forEach { assertIs<KeyStatus.Unknown>(c.test(it), it.name) }
            val broken = assertIs<KeyStatus.Rejected>(c.test(ApiKeyId.HIBP)); assertTrue("bad" !in broken.reason, "the key itself is never shown")
            assertIs<KeyStatus.Rejected>(check(base, ApiKeyId.TWILIO_SID to "../x", ApiKeyId.TWILIO_TOKEN to "t").test(ApiKeyId.TWILIO_SID))
            assertEquals(0, router.seen.size)
        }
    }

    @Test fun aTokenGitHubIgnoresIsNotReportedAsWorking() = runTest {
        val (srv, _) = server("/gh/rate_limit" to { json("""{"rate":{"limit":60,"remaining":59}}""") })
        srv.use { assertIs<KeyStatus.Rejected>(check(srv.url("/").toString().trimEnd('/'), ApiKeyId.GITHUB to "k").test(ApiKeyId.GITHUB)) }
    }
}
