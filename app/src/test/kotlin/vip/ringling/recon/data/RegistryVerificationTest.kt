package vip.ringling.recon.data

import java.time.ZoneId
import kotlin.test.*
import vip.ringling.recon.domain.ModuleStatus
import vip.ringling.recon.ui.results.confirmedEmpty
import vip.ringling.recon.ui.results.responseTime

class RegistryVerificationTest {
    @Test fun onlyCompletedExplicitZeroIsEmpty() {
        assertTrue(confirmedEmpty("REGISTRY-none", ModuleStatus.DONE, false))
        assertFalse(confirmedEmpty("REGISTRY-none", ModuleStatus.DONE, true))
        for (status in listOf(null, ModuleStatus.FAILED, ModuleStatus.RUNNING, ModuleStatus.QUEUED))
            assertFalse(confirmedEmpty("REGISTRY-none", status, false))
        for (header in listOf(null, "REGISTRY-summary", "REGISTRY-incomplete", "REGISTRY-nostate"))
            assertFalse(confirmedEmpty(header, ModuleStatus.DONE, false))
    }

    @Test fun localTimeIncludesDateAndDaylightOffset() {
        val zone = ZoneId.of("America/Boise")
        assertEquals("Response received Jul 1, 2026 · 23:04 MDT", responseTime("2026-07-02T05:04:03Z", zone))
        assertEquals("Response received Jan 1, 2026 · 22:04 MST", responseTime("2026-01-02T05:04:03Z", zone))
        assertEquals("Lookup time unavailable", responseTime(null))
        assertEquals("Lookup time unavailable", responseTime("invalid"))
    }
}
