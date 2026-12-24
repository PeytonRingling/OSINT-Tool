package vip.ringling.recon.data

import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Test
import vip.ringling.recon.data.lab.LinkTracer
import vip.ringling.recon.data.net.Http
import vip.ringling.recon.data.net.textCapped
import vip.ringling.recon.data.sources.code.GithubAnalysis
import vip.ringling.recon.data.sources.domain.DomainAnalysis
import vip.ringling.recon.data.sources.emailintel.EmailAnalysis
import vip.ringling.recon.data.sources.image.ImageSource
import vip.ringling.recon.data.sources.network.IpAnalysis
import vip.ringling.recon.data.sources.people.PeopleParsers
import vip.ringling.recon.data.sources.phone.Notes800
import vip.ringling.recon.domain.DomainNames
import vip.ringling.recon.domain.Exposure
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.IncomingText
import vip.ringling.recon.domain.InputDetector
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.RiskScore
import vip.ringling.recon.domain.ScamCheck
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.domain.Verdict
import vip.ringling.recon.ui.lab.localPreview

/** Regressions: wrong answers, and failures that used to read as "nothing found". */
class CorrectnessTest {
    @Test fun registrableDomains() {
        assertEquals("example.co.uk", DomainNames.registrable("login.example.co.uk"))
        assertEquals("example.com", DomainNames.registrable("A.B.Example.com."))
        assertEquals("co.uk", DomainNames.registrable("co.uk"))
        assertNull(DomainNames.split("localhost"))
    }

    @Test fun ipv6IsNotAnyTextWithColons() {
        listOf("2001:db8::1", "::1", "fe80::1", "::ffff:192.0.2.1").forEach { assertEquals(InputType.IP, InputDetector.detect(it), it) }
        listOf("12:30", "00:1a:2b:3c:4d:5e", "1:2:3", "a::b::c").forEach { assertFalse(InputDetector.detect(it) == InputType.IP, it) }
    }

    @Test fun handlesThatLookLikeDomainsAreSearchedAsHandles() {
        assertEquals("jane", InputDetector.handleQuery("@jane"))
        assertEquals("@john.smith", InputDetector.handleQuery("john.smith"))
        assertEquals(InputType.USERNAME, InputDetector.detect(InputDetector.handleQuery("john.smith")))
    }

    @Test fun spfFollowsRedirectAndIgnoresCase() {
        assertEquals("_spf.example.net", DomainAnalysis.spfRedirectTarget(listOf("v=spf1 redirect=_spf.example.net")))
        assertNull(DomainAnalysis.spfRedirectTarget(listOf("v=spf1 redirect=_spf.example.net -all")), "an 'all' of its own wins")
        assertEquals(Severity.CLEAN, DomainAnalysis.spf(listOf("v=spf1 redirect=_spf.example.net"), listOf("v=spf1 ip4:192.0.2.0/24 -all")).severity)
        assertEquals(Severity.CLEAN, DomainAnalysis.spf(listOf("V=SPF1 MX -ALL")).severity)
    }

    @Test fun subdomainsInheritTheOrganisationsDmarcPolicy() {
        val rec = listOf("v=DMARC1; p=reject; sp=none")
        assertEquals(Severity.CLEAN, DomainAnalysis.dmarc(rec).severity)
        assertEquals(Severity.EXPOSED, DomainAnalysis.dmarc(rec, inheritedFrom = "example.com").severity)
        assertEquals(Severity.CLEAN, DomainAnalysis.dmarc(listOf("v=DMARC1; p=reject"), inheritedFrom = "example.com").severity)
    }

    @Test fun nullMxMeansNoMail() {
        val f = EmailAnalysis.analyze("a.person@example.com", false, listOf(""))
        assertTrue("No mail servers" in f.tags); assertEquals(Severity.EXPOSED, f.severity)
        assertFalse("No mail servers" in EmailAnalysis.analyze("a.person@example.com", false, listOf("example.com")).tags, "a domain with only an address record still takes mail")
        assertFalse("No mail servers" in EmailAnalysis.analyze("a.person@example.com", false, null).tags, "a failed lookup says nothing")
    }

    @Test fun unexpectedPagesAreFailuresNotCleanResults() {
        assertFailsWith<IOException> { Notes800.parse("<html><title>Just a moment...</title><body>checking</body></html>") }
        assertFailsWith<IOException> { IpAnalysis.tor("192.0.2.1", "<html>maintenance</html>") }
        assertFailsWith<IOException> { PeopleParsers.orcid("""{"error":"rate limited"}""") }
        assertFailsWith<IOException> { PeopleParsers.npi("""{"Errors":[{"description":"bad"}]}""") }
    }

    @Test fun reservedAddresses() {
        assertNotNull(IpAnalysis.reservedReason("fd00::1")); assertNotNull(IpAnalysis.reservedReason("example.com"))
        assertNull(IpAnalysis.reservedReason("8.8.8.8"))
    }

    @Test fun namesInAnyScriptAndWithSuffixes() {
        assertTrue(PeopleParsers.nameMatches("Иван Петров", "иван петров")); assertFalse(PeopleParsers.nameMatches("Пётр Иванов", "Иван Петров"))
        assertTrue(PeopleParsers.nameMatches("Martin Luther King", "Martin Luther King Jr."))
        assertFalse(PeopleParsers.nameMatches("Anyone", "..."), "a query without words matches nobody")
        assertEquals("Martin" to "King", PeopleParsers.givenAndFamily("Martin Luther King Jr."))
        assertEquals("Jane" to "Doe", PeopleParsers.givenAndFamily("Jane Doe, PhD")); assertNull(PeopleParsers.givenAndFamily("Cher"))
    }

    @Test fun pushEventsWithoutCommitsAreLookedUp() {
        val sha = "a".repeat(40)
        val events = """[{"type":"PushEvent","repo":{"name":"octo/app"},"payload":{"head":"$sha"}},{"type":"PushEvent","repo":{"name":"octo/app"},"payload":{"head":"${"b".repeat(40)}"}},{"type":"PushEvent","repo":{"name":"octo/../x"},"payload":{"head":"$sha"}}]"""
        assertEquals(listOf("octo/app" to sha), GithubAnalysis.pushHeads(events))
        fun commit(login: String, mail: String) = """{"author":{"login":"$login"},"commit":{"author":{"name":"N","email":"$mail"}}}"""
        val f = assertNotNull(GithubAnalysis.commitEmails("octo", events, listOf(commit("Octo", "octo@example.com"), commit("other", "other@example.com"))))
        assertTrue(f.pivots.any { it.query == "octo@example.com" }); assertTrue(f.pivots.none { it.query == "other@example.com" }, "someone else's commit")
    }

    @Test fun badLinksNeverCrash() {
        for (l in listOf("http://example.com:99999/", "https://exa_mple.com/a", "https://user:pw@example.com/?q=1", "http://[::1", "not a link", "https://")) localPreview(l)
        assertNull(LinkTracer.normalize("http://example.com:99999/"))
        assertTrue("credentials" in localPreview("https://user:pw@example.com/"))
        assertEquals("No supported HTTP link detected", localPreview("http://example.com:99999/"))
    }

    @Test fun scamCuesAreWholeWords() {
        assertEquals(Verdict.CLEAN, ScamCheck.analyze("Pineapple upside-down cake for the amazonian parrot group, see you Sunday").verdict)
    }

    @Test fun longSharedLinksAreNotCut() {
        val link = "https://example.com/?u=" + "x".repeat(3000)
        assertEquals(link, IncomingText.clean(link)); assertEquals(200, IncomingText.clean("y".repeat(900))!!.length)
    }

    @Test fun hugeAnswersAreRefused() = runTest {
        directNetworkForTests()
        val s = MockWebServer().apply { enqueue(MockResponse().setBody("x".repeat(2000))); enqueue(MockResponse().setBody("x".repeat(1000))); start() }
        try {
            val req = Request.Builder().url(s.url("/")).build()
            assertFailsWith<IOException> { Http().execute(req) { it.textCapped(1000) } }
            assertEquals(1000, Http().execute(req) { it.textCapped(1000) }.length)
        } finally { s.shutdown() }
    }

    @Test fun photoHashCoversTheWholeFile() {
        val bytes = ByteArray(200_000) { (it % 251).toByte() }
        val r = ImageSource.read(bytes.inputStream(), 1000)
        assertEquals(1000, r.head.size); assertEquals(200_000, r.size)
        assertEquals(java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }, r.sha256)
    }

    @Test fun aMissingKeyNoticeDoesNotRaiseTheScore() =
        assertEquals(0, RiskScore.compute(listOf(Finding("BREACH-hibp-nokey", ModuleId.BREACH, "No key", "d", Severity.INFO))))

    @Test fun anExposedProfileOrDnsSettingIsNeverPasswordAdvice() {
        val leak = Finding("BREACH-leakcheck", ModuleId.BREACH, "LeakCheck", "2 dumps", Severity.INFO)
        val profile = Finding("IDENTITY-GitHub", ModuleId.IDENTITY, "GitHub", "Profile exists", Severity.EXPOSED)
        assertEquals(listOf("GitHub"), Exposure.fixFirst(listOf(leak, profile)).map { it.title })
        val dmarc = Finding("DOMAIN-dmarc", ModuleId.DOMAIN, "DMARC · p=none", "v=DMARC1; p=none — monitoring only, spoofed mail is still delivered.", Severity.EXPOSED)
        assertEquals("Monitoring only, spoofed mail is still delivered.", Exposure.fixFirst(listOf(dmarc)).single().detail)
    }

    @Test fun anEmptyAreaSearchIsACountNotAVerdict() {
        val t = vip.ringling.recon.domain.RadarTarget(vip.ringling.recon.domain.ScanInput("83301", InputType.ZIP), 0, 0, 1, 1, null)
        assertEquals(false, t.clean); assertEquals("0 RECORDS", vip.ringling.recon.ui.radar.blipStatus(t)); assertEquals("ZIP 83301, 0 records", vip.ringling.recon.ui.radar.blipDescription(t))
    }

    @Test fun passwordAdviceOnlyForExposedCredentials() {
        fun breach(id: String, hot: String) = Finding(id, ModuleId.BREACH, id, "d", Severity.EXPOSED, tags = listOf(hot), hotTags = setOf(hot))
        val steps = Exposure.fixFirst(listOf(breach("a", "Passwords"), breach("b", "Phone numbers")))
        assertEquals(listOf("a"), steps.first { it.title == "Rotate exposed passwords" }.findingIds)
        assertEquals(listOf("b"), steps.first { it.title == "Review exposed personal details" }.findingIds)
    }

    @Test fun handledKeysKeepTheirFormat() {
        val f = Finding("i", ModuleId.BREACH, "t", "d", Severity.INFO)
        val old = java.security.MessageDigest.getInstance("SHA-256").digest("BREACH|i|t|d".toByteArray()).take(12).joinToString("") { "%02x".format(it) }
        assertEquals(old, HandledRepository.keyOf(f), "saved marks must keep matching")
    }
}
