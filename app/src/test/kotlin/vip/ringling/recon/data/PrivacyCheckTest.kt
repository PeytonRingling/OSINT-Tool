package vip.ringling.recon.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import vip.ringling.recon.data.db.DbStatus
import vip.ringling.recon.data.settings.AppSettings

class PrivacyCheckTest {
    private val safe = AppSettings(opsec = true, secureScreen = true)

    @Test fun encryptedOrUnknownStorageShowsNoBanner() {
        assertNull(PrivacyCheck.storageWarning(null))
        assertNull(PrivacyCheck.storageWarning(DbStatus(encrypted = true)))
    }

    @Test fun plaintextStorageWarnsAndSaysWhyAndThatNothingWasLost() {
        val w = assertNotNull(PrivacyCheck.storageWarning(DbStatus(encrypted = false, reason = "SQLCipher failed to load.")))
        assertEquals("Scan history isn't encrypted", w.title)
        assertTrue("Nothing was lost" in w.detail && "SQLCipher failed to load." in w.detail, w.detail)
        assertFalse(w.sessionOnly)
        assertTrue("No reason was recorded." in PrivacyCheck.storageWarning(DbStatus(encrypted = false))!!.detail)
    }

    @Test fun aSessionOnlyDatabaseSaysWorkIsLostOnCloseButSavedScansAreNot() {
        val w = assertNotNull(PrivacyCheck.storageWarning(DbStatus(encrypted = false, sessionOnly = true)))
        assertTrue(w.sessionOnly)
        assertTrue("saved scans are untouched" in w.detail && "lost when Recon closes" in w.detail, w.detail)
    }

    @Test fun allClearOnlyWhenEverythingIsKnownToBeSafe() {
        val items = PrivacyCheck.evaluate(DbStatus(encrypted = true), safe)
        assertEquals(PrivacyCheck.Kind.entries.toList(), items.map { it.kind })
        assertTrue(items.all { it.ok })
        assertFalse(PrivacyCheck.evaluate(null, safe).first { it.kind == PrivacyCheck.Kind.STORAGE }.ok, "an unchecked database isn't claimed safe")
    }

    @Test fun flagsPlaintextStorageOpsecOffAndScreenshotsAllowed() {
        val items = PrivacyCheck.evaluate(DbStatus(encrypted = false, reason = "x"), AppSettings(opsec = false, secureScreen = false, appLock = false))
        assertTrue(items.none { it.ok })
        assertEquals(listOf("Scan history isn't encrypted", "OPSEC mode is off", "Screenshots are allowed"), items.map { it.title })
    }

    @Test fun appLockKeepsTheScreenSecureEvenWithTheSettingOff() {
        assertTrue(AppSettings().secureScreen, "screenshots are blocked by default")
        assertTrue(AppSettings(secureScreen = false, appLock = true).secureWindow)
        assertFalse(AppSettings(secureScreen = false, appLock = false).secureWindow)
        assertTrue(PrivacyCheck.evaluate(DbStatus(true), AppSettings(opsec = true, secureScreen = false, appLock = true)).all { it.ok })
    }
}
