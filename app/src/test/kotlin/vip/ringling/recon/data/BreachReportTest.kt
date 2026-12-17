package vip.ringling.recon.data

import java.time.LocalDate
import kotlin.test.*
import kotlinx.serialization.json.Json
import vip.ringling.recon.data.net.Http
import vip.ringling.recon.data.sources.breach.*
import vip.ringling.recon.domain.*

class BreachReportTest {
    private val input = ScanInput("sample@example.test", InputType.EMAIL)
    private val today = LocalDate.parse("2026-03-01")
    private val hibp = HibpMapper.breachFinding(HibpBreach("Example", breachDate = "2025-01-02", dataClasses = listOf("Passwords")))
    private val client = LeakCheckClient(Http(), "http://x", "http://y")
    private val leak = LeakCheckMapper.finding(client.parseV2("""
        {"success":true,"result":[
          {"source":{"name":"example","breach_date":"2025-01-02"},"fields":["email","hash"],"email":"sample@example.test","phone":1234567890,"hash":"secret"},
          {"source":{"name":"example","breach_date":"2019-01","compilation":true},"fields":["username"],"email":"other@example.test"}
        ]}
    """, input))

    @Test fun keepsDatesSeparateAndScopesFieldsToProviders() {
        val report = BreachReports.build(listOf(hibp, leak), null, today)
        assertEquals(2, report.events.size)
        assertEquals(84, report.score)
        assertEquals(0, report.changes)
        val pair = report.events.first().reports
        assertEquals(setOf("Passwords"), pair.first().fields)
        assertEquals(setOf("Email addresses", "Password hashes"), pair.last().fields)
        assertTrue(pair.last().matched)
        assertFalse(report.events.last().first.matched)
        assertTrue(report.events.last().first.compilation)
        val encoded = Json.encodeToString(Finding.serializer(), leak)
        for (value in listOf("1234567890", "secret", "@example.test")) assertFalse(value in encoded)
        assertEquals(leak, Json.decodeFromString(Finding.serializer(), encoded))
    }

    @Test fun onlyCompareSuccessfulProvidersAndSupportOldScans() {
        assertEquals(0, BreachReports.build(listOf(hibp), listOf(leak)).changes)
        assertEquals(1, BreachReports.build(listOf(hibp), listOf(HibpMapper.noBreaches())).changes)
        assertEquals(0, BreachReports.build(listOf(leak), listOf(leak.copy(leaks = emptyList()))).changes)
        val before = hibp.copy(tags = listOf("Email addresses"))
        val event = BreachReports.build(listOf(hibp), listOf(before)).events.single()
        assertEquals(setOf("Passwords"), event.added)
        assertNotEquals(HandledRepository.keyOf(event.tracking(input)),
            HandledRepository.keyOf(event.tracking(input.copy(raw = "other@example.test"))))
    }

    @Test fun publicFieldsStayAggregate() {
        val public = LeakCheckMapper.finding(client.parsePublic("""
            {"success":true,"found":2,"fields":["email","phone"],"sources":[{"name":"A"},{"name":"B"}]}
        """))
        val report = BreachReports.build(listOf(public), listOf(public.copy(tags = listOf("email"))))
        assertEquals(setOf("Phone numbers"), report.addedCombined)
        assertTrue(report.events.all { it.fields.isEmpty() && !it.changed })
    }
}
