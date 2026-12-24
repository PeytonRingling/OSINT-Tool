package vip.ringling.recon.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExposureProfileTest {
    private val ann = ScanInput("ann@x.example", InputType.EMAIL)
    private val bob = ScanInput("bob@x.example", InputType.EMAIL)
    private val handle = ScanInput("ann_x", InputType.USERNAME)
    private fun hibp(name: String, date: String, vararg classes: String) = Finding("BREACH-hibp-$name", ModuleId.BREACH, "$name · ${date.take(4)}", "d", Severity.EXPOSED, tags = classes.toList(), facts = listOf(Fact("Breach date", date), Fact("Verified", "Yes")))
    private fun account(site: String, vararg facts: Pair<String, String>) = Finding("IDENTITY-$site", ModuleId.IDENTITY, site, "d", Severity.INFO, url = "https://$site.example/ann", facts = facts.map { Fact(it.first, it.second) })

    @Test fun groupsBreachesByWhatTheyHeld() {
        val p = ExposureProfiles.build(listOf(
            ScanRecord("old", ann, 1, listOf(hibp("Gone", "2001-01-01", "Passwords"))),
            ScanRecord("a", ann, 2, listOf(hibp("Adobe", "2013-10-04", "Email addresses", "Passwords"), hibp("Forum", "2019-01-01", "Email addresses", "Phone numbers"))),
            ScanRecord("b", bob, 2, listOf(hibp("Adobe", "2013-10-04", "Email addresses", "Passwords"))),
        ))
        assertEquals(listOf("Passwords", "Phone numbers", "Email addresses"), p.leaked.map { it.name }, "risky ones first; only the latest scan of a target counts")
        val mail = p.leaked.last()
        assertEquals(2, mail.places, "the same breach for two targets is one place"); assertEquals(3, mail.spots.size); assertEquals("2019", mail.latestYear)
        assertEquals("a", p.leaked[1].spots.single().recordId)
        assertTrue(p.leaked[0].risky && !mail.risky)
        assertEquals(listOf("Email addresses", "Passwords"), ExposureProfiles.build(listOf(ScanRecord("b", bob, 2, listOf(hibp("Adobe", "2013-10-04", "Email addresses", "Passwords"))), ScanRecord("a", ann, 2, emptyList())), only = bob).leaked.map { it.name }.sorted())
    }

    @Test fun publicDetailsSayWhichProfilesShowThem() {
        val p = ExposureProfiles.build(listOf(ScanRecord("h", handle, 1, listOf(
            account("GitHub", "Name" to "Ann Example", "Location" to "Springfield", "Followers" to "3"), account("GitLab", "Name" to "ann example"), account("Dev", "Name" to "A. Example"),
            Finding("IDENTITY-profile", ModuleId.IDENTITY, "Identity profile", "d", Severity.INFO, facts = listOf(Fact("Name", "Ann Example (GitHub, GitLab)"))),
        ))))
        assertEquals(listOf("Name", "Location"), p.public.map { it.label })
        assertEquals(listOf("Ann Example" to 2, "A. Example" to 1), p.public.first().values.map { it.value to it.spots.size })
    }

    @Test fun targetsAndAccountsThatAreNotTheUsersStayOut() {
        val records = listOf(ScanRecord("h", handle, 1, listOf(account("GitHub", "Name" to "Ann"), account("Forum", "Name" to "Someone"))), ScanRecord("b", bob, 1, listOf(hibp("Adobe", "2013-10-04", "Passwords"))))
        val p = ExposureProfiles.build(records, hidden = setOf(bob), closed = setOf(handle to "Forum"))
        assertEquals(emptyList(), p.leaked); assertEquals(listOf(handle), p.targets)
        assertEquals(listOf("Ann"), p.public.single().values.map { it.value })
    }

    @Test fun areaAndNameSearchesNeverCount() {
        assertEquals(emptyList(), ExposureProfiles.build(listOf(ScanRecord("z", ScanInput("83702", InputType.ZIP), 1, emptyList()), ScanRecord("n", ScanInput("Ann Example", InputType.PERSON), 1, emptyList()))).targets)
    }
}
