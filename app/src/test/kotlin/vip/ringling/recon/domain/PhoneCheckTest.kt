package vip.ringling.recon.domain

import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class PhoneCheckTest {
    private val today = LocalDate.of(2026, 12, 24)
    private fun app(id: String, vararg reads: Power, store: Boolean = true, icon: Boolean = true, grants: Set<Grant> = emptySet(), system: Boolean = false) = PhoneApp(id, id, system, store, icon, grants, reads.toSet())
    private fun check(vararg apps: PhoneApp, known: Set<String> = emptySet(), seen: Set<String>? = null, lock: Boolean = true, patch: String = "2026-12-01", usb: Boolean = false) =
        PhoneCheck.report(PhoneFacts(lock, patch, usb, apps.toList()), known, seen, today) { a, p -> "$a:$p" }

    @Test fun onlyAppsWithRealPowerAreFlagged() {
        val r = check(
            app("plain", grants = setOf(Grant.CAMERA)), app("reader", Power.SCREEN), app("hidden", icon = false, grants = setOf(Grant.LOCATION)), app("harmless", icon = false, store = false),
            app("file", store = false, grants = setOf(Grant.CONTACTS)), app("system", Power.SCREEN, system = true, grants = setOf(Grant.SMS)),
        )
        assertEquals(mapOf("hidden" to true, "file" to false, "reader" to false), r.apps.associate { it.app.id to it.risky })
        assertEquals("hidden", r.apps.first().app.id)
        assertTrue(r.grants.none { g -> g.apps.any { it.id == "system" } }); assertEquals(3, r.open)
    }

    @Test fun anAppFromOutsideAStoreThatReadsTheScreenIsUnusual() {
        val f = check(app("x", Power.SCREEN, store = false)).apps.single()
        assertTrue(f.risky); assertEquals(listOf(Power.SCREEN, Power.OUTSIDE), f.powers)
    }

    @Test fun knowingAnAppCoversOnlyWhatItCouldDoThen() {
        val before = check(app("x", Power.NOTIFICATIONS)).apps.single()
        val same = check(app("x", Power.NOTIFICATIONS), known = setOf(before.key))
        assertEquals(0, same.open); assertEquals(1, same.known.size)
        assertEquals(1, check(app("x", Power.NOTIFICATIONS, Power.SCREEN), known = setOf(before.key)).open)
    }

    @Test fun nothingIsNewOnTheFirstCheck() {
        assertFalse(check(app("x", Power.SCREEN)).apps.single().isNew)
        assertTrue(check(app("x", Power.SCREEN), seen = emptySet()).apps.single().isNew)
    }

    @Test fun locationIsListedOnceUnderItsWidestForm() {
        val r = check(app("a", grants = setOf(Grant.LOCATION, Grant.BACKGROUND_LOCATION)), app("b", grants = setOf(Grant.LOCATION)))
        assertEquals(listOf(Grant.BACKGROUND_LOCATION to listOf("a"), Grant.LOCATION to listOf("b")), r.grants.map { g -> g.grant to g.apps.map { it.id } })
    }

    @Test fun settingsPutTheWorstFirst() {
        val bad = check(lock = false, patch = "2026-01-05", usb = true)
        assertEquals(3, bad.open); assertTrue(bad.settings.all { it.risky })
        assertEquals(0, check().open)
        val old = check(patch = "2026-08-01").settings.first(); assertEquals(PhoneSetting.UPDATE, old.setting); assertFalse(old.ok || old.risky)
        assertFalse(check(patch = "").settings.first().ok, "an unknown date isn't called up to date")
    }

    @Test fun appsAreMatchedToBreachedServicesByTheirAddress() {
        fun b(name: String, domain: String, at: Long) = PublicBreach(name, name, domain, at, Finding("b-$name", ModuleId.BREACH, name, "", Severity.INFO))
        val list = listOf(b("Adobe", "adobe.com", 1), b("Adobe2", "adobe.com", 5), b("Shop", "shop.co.uk", 9), b("GitHub", "github.com", 3), b("Blank", "", 4))
        val hits = PhoneCheck.breached(listOf(app("com.adobe.reader"), app("uk.co.shop.app"), app("com.github.someone.tool"), app("com.other.app"), app("com.adobe.system", system = true)), list)
        assertEquals(listOf("shop.co.uk" to 1, "adobe.com" to 2), hits.map { it.service to it.breaches.size }); assertEquals("Adobe2", hits[1].breaches.first().name)
    }
}
