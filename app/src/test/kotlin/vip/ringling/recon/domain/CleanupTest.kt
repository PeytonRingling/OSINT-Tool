package vip.ringling.recon.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CleanupTest {
    private val jane = ScanInput("jane", InputType.USERNAME)
    private fun hit(site: String, url: String? = "https://$site/jane", id: String = "IDENTITY-$site", severity: Severity = Severity.INFO) = Finding(id, ModuleId.IDENTITY, site, "d", severity, url)
    private fun scan(at: Long, vararg f: Finding, input: ScanInput = jane) = ScanRecord("$at-${input.raw}", input, at, f.toList())
    private fun build(vararg r: ScanRecord, marks: Map<String, AccountMark> = emptyMap()) = AccountCleanup.build(r.toList()) { _, site -> marks[site] }

    @Test fun listsAccountsOnlyAndNotHelperRowsArchivesOrOtherModules() {
        val g = build(scan(1, hit("github.com"), hit("archive.org"), hit("x", null, "IDENTITY-username-summary"), hit("y", null, "IDENTITY-email-summary", Severity.CLEAN),
            Finding("BREACH-hibp-Adobe", ModuleId.BREACH, "Adobe", "d", Severity.EXPOSED, "https://haveibeenpwned.com"))).single()
        assertEquals(listOf("github.com"), g.accounts.map { it.site })
    }

    @Test fun areasPhonesAndNamesNeverAppear() {
        assertTrue(build(scan(1, hit("github.com"), input = ScanInput("83702", InputType.ZIP)), scan(1, hit("github.com"), input = ScanInput("Jane Doe", InputType.PERSON))).isEmpty())
    }

    @Test fun theSameTargetTypedDifferentlyIsOneGroupUsingItsLatestScan() {
        val g = build(scan(1, hit("old.example")), scan(2, hit("github.com"), input = jane.copy(raw = " Jane "))).single()
        assertEquals(listOf("github.com"), g.accounts.map { it.site })
    }

    @Test fun aScanThatNeverCheckedAccountsDoesNotHideThem() {
        val breachOnly = scan(9, Finding("BREACH-x", ModuleId.BREACH, "X", "d", Severity.EXPOSED))
        assertEquals(1, build(scan(1, hit("github.com")), breachOnly).single().toReview.size)
    }

    @Test fun closedAccountsAreComparedWithLaterScans() {
        val closed = AccountMark(AccountChoice.CLOSED, 5)
        fun only(vararg r: ScanRecord) = build(*r, marks = mapOf("github.com" to closed)).single().decided.single()
        assertFalse(only(scan(1, hit("github.com"))).stillShowing, "no scan since it was closed")
        assertTrue(only(scan(1, hit("github.com")), scan(9, hit("github.com"))).stillShowing)
        val gone = only(scan(1, hit("github.com")), scan(9, hit("gitlab.com")))
        assertTrue(gone.gone && !gone.stillShowing)
    }

    @Test fun guidesMatchTheProfileAddressIncludingOldAndShortNames() {
        assertNotNull(CloseGuides.find("GitHub", "https://github.com/jane"))
        assertEquals(CloseGuides.find("X", "https://x.com/a"), CloseGuides.find("Twitter", "https://www.twitter.com/a"))
        assertNotNull(CloseGuides.find("Tumblr", "https://jane.tumblr.com"))
        assertNotNull(CloseGuides.find("Spotify", null), "e-mail checks carry no address")
        assertNull(CloseGuides.find("Forum", "https://notgithub.com/jane")); assertNull(CloseGuides.find("Forum", null)); assertNull(CloseGuides.find("Odd", "::not a url"))
    }

    @Test fun theSearchNamesTheServiceAndNeverTheAccount() {
        val u = CloseGuides.search("My Site & Co")
        assertTrue("My+Site+%26+Co" in u && "jane" !in u)
    }

    @Test fun everyBrokerOpensItsOwnSecurePage() {
        assertEquals(Brokers.all.size, Brokers.all.map { it.id }.toSet().size)
        Brokers.all.forEach { assertTrue(it.url.startsWith("https://") && '|' !in it.id, it.name) }
    }

    @Test fun requestsAreDueAfterAMonthAndRemovalsAfterThree() {
        val day = 86_400_000L
        assertFalse(BrokerMark(BrokerState.REQUESTED, 0).due(30 * day)); assertTrue(BrokerMark(BrokerState.REQUESTED, 0).due(31 * day))
        assertFalse(BrokerMark(BrokerState.REMOVED, 0).due(90 * day)); assertTrue(BrokerMark(BrokerState.REMOVED, 0).due(91 * day))
    }

    @Test fun pastTargetsMatchWhatIsTyped() {
        fun t(raw: String, type: InputType, at: Long) = RadarTarget(ScanInput(raw, type), 0, null, at, 1, "r$at")
        val all = listOf(t("jane.doe@example.com", InputType.EMAIL, 1), t("mary-jane", InputType.USERNAME, 9), t("JANE", InputType.USERNAME, 3), t("83702", InputType.ZIP, 4))
        assertEquals(listOf("JANE", "jane.doe@example.com", "mary-jane"), pastMatches("@jan", all).map { it.input.raw }, "names that start with it come first")
        assertEquals(1, pastMatches("837", all).size); assertTrue(pastMatches("j", all).isEmpty()); assertTrue(pastMatches("", all).isEmpty())
        assertEquals(2, pastMatches("jane", all, limit = 2).size)
    }
}
