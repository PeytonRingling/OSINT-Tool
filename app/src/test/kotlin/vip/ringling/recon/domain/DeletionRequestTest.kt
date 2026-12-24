package vip.ringling.recon.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DeletionRequestTest {
    @Test fun aLetterHoldsOnlyWhatWasTyped() {
        val r = DeletionRequest("Tumblr", broker = false, username = "testuser")
        assertEquals("Request to close my account and delete my data", r.subject)
        assertTrue("close my Tumblr account" in r.body && "Username: testuser" in r.body)
        assertFalse("Name:" in r.body || "E-mail" in r.body || "GDPR" in r.body || "California" in r.body)
        assertTrue(r.body.endsWith("Thank you")); assertTrue(r.copy(name = " Test User ").body.endsWith("Thank you,\nTest User"))
    }

    @Test fun theLawIsTheOneTheUserPicked() {
        val r = DeletionRequest("Spokeo", broker = true, link = "https://example.com/p")
        val eu = r.copy(law = PrivacyLaw.EU_UK).body; val ca = r.copy(law = PrivacyLaw.CALIFORNIA).body
        assertTrue("Article 17" in eu && "Article 21" in eu && "one month" in eu && "California" !in eu)
        assertTrue("1798.105" in ca && "1798.120" in ca && "45 days" in ca && "GDPR" !in ca)
        assertTrue("remove every listing about me from Spokeo" in ca && "Listing: https://example.com/p" in ca)
        assertFalse("1798.120" in DeletionRequest("X", broker = false, law = PrivacyLaw.CALIFORNIA).body, "an account holder's letter is only about deletion")
    }

    @Test fun lookingForTheAddressNamesOnlyTheCompany() {
        assertTrue("Spokeo" in DeletionRequest.contactSearch("Spokeo")); assertTrue(DeletionRequest.contactSearch("A&B").contains("A%26B"))
        assertFalse(Brokers.all.first { it.id == "drop" }.letter, "the state's own service has no listing to delete")
    }

    @Test fun anAskedAccountWaitsUntilAScanNoLongerFindsIt() {
        val t = ScanInput("jane", InputType.USERNAME)
        fun scan(at: Long, vararg sites: String) = ScanRecord("$at", t, at, (sites.toList() + "Other").map { Finding("IDENTITY-$it", ModuleId.IDENTITY, it, "d", Severity.INFO, "https://$it.example/jane") })
        val asked = AccountMark(AccountChoice.ASKED, 5)
        fun group(vararg s: ScanRecord) = AccountCleanup.build(s.toList()) { _, site -> asked.takeIf { site == "Forum" } }.single()
        group(scan(9, "Forum")).let { assertEquals(listOf("Forum"), it.waiting.map { a -> a.site }); assertEquals(listOf("Other"), it.toReview.map { a -> a.site }); assertTrue(it.decided.isEmpty()) }
        group(scan(1, "Forum"), scan(9)).let { assertTrue(it.waiting.isEmpty()); assertTrue(it.decided.single().gone) }
        assertFalse(asked.due(5 + 30 * 86_400_000L)); assertTrue(asked.due(6 + 30 * 86_400_000L)); assertFalse(AccountMark(AccountChoice.CLOSED, 0).due(Long.MAX_VALUE))
    }
}
