package vip.ringling.recon.security

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.ClipDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.NotificationCompat
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import vip.ringling.recon.R
import vip.ringling.recon.data.PrivacyCheck
import vip.ringling.recon.data.db.DbStatus
import vip.ringling.recon.data.watch.Notifier
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.ui.radar.RadarActions
import vip.ringling.recon.ui.radar.RadarScreen
import vip.ringling.recon.ui.radar.RadarUiState
import vip.ringling.recon.ui.sensitiveClip
import vip.ringling.recon.ui.theme.ReconTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PrivacyHardeningTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private val nm get() = context.getSystemService(NotificationManager::class.java)

    private fun allowNotifications() = shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    @Test fun copiedFindingsAndLinksAreMarkedSensitive() {
        val clip = sensitiveClip("Link", "https://example.com/u/testuser")
        assertEquals("https://example.com/u/testuser", clip.getItemAt(0).text.toString())
        assertTrue(clip.description.extras!!.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE), "keyboards and clipboard previews must hide it")
    }

    @Test fun caseRescanNotificationIsPrivateOnTheLockScreen() {
        allowNotifications()
        Notifier.rescan(context, "1 target changed: jo…@example.org")
        val n = nm.activeNotifications.single().notification
        assertEquals(NotificationCompat.VISIBILITY_PRIVATE, n.visibility)
        assertEquals("1 target changed: jo…@example.org", n.extras.getCharSequence(NotificationCompat.EXTRA_TEXT).toString())
    }

    @Test fun watchNotificationMasksAnEmailAndStaysPrivate() {
        allowNotifications()
        Notifier.watch(context, "jordan.lee@example.org", InputType.EMAIL, "New breach: Example")
        val n = nm.activeNotifications.single().notification
        assertEquals(NotificationCompat.VISIBILITY_PRIVATE, n.visibility)
        assertEquals("Watched target changed: jo…@example.org", n.extras.getCharSequence(NotificationCompat.EXTRA_TITLE).toString())
    }

    @Test fun withoutNotificationPermissionNothingIsPosted() {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifier.rescan(context, "1 target changed: x")
        assertTrue(nm.activeNotifications.isEmpty())
    }

    @Test fun backupAndDeviceTransferExcludeEverything() {
        fun excluded(res: Int): Map<String, Set<String>> {
            val out = mutableMapOf<String, MutableSet<String>>()
            var section = ""
            val xml = context.resources.getXml(res)
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType != XmlPullParser.START_TAG) continue
                when (xml.name) {
                    "cloud-backup", "device-transfer", "full-backup-content" -> section = xml.name
                    "include" -> error("nothing may be included in $section")
                    "exclude" -> out.getOrPut(section) { mutableSetOf() } += xml.getAttributeValue(null, "domain")
                }
            }
            return out
        }
        val all = setOf("root", "file", "database", "sharedpref", "external")
        assertEquals(mapOf("cloud-backup" to all, "device-transfer" to all), excluded(R.xml.data_extraction_rules))
        assertEquals(mapOf("full-backup-content" to all), excluded(R.xml.backup_rules))
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue("android:dataExtractionRules=\"@xml/data_extraction_rules\"" in manifest)
        assertTrue("android:allowBackup=\"false\"" in manifest, "older Android keeps backups off")
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StorageBannerTest {
    @get:Rule val rule = createComposeRule()

    @Test fun radarPinsTheWarningWhileHistoryIsPlaintextAndDetailsOpensSystem() {
        var details = 0
        val warning = PrivacyCheck.storageWarning(DbStatus(encrypted = false, reason = "SQLCipher failed to load."))
        rule.setContent { ReconTheme { RadarScreen(RadarUiState(), RadarActions(onStorageDetails = { details++ }), storage = warning) } }
        rule.onNodeWithText("Scan history isn't encrypted").assertIsDisplayed()
        rule.onNodeWithText("DETAILS").performClick() // mono buttons render uppercase
        assertEquals(1, details)
    }

    @Test fun noBannerWhileHistoryIsEncrypted() {
        rule.setContent { ReconTheme { RadarScreen(RadarUiState(), RadarActions(), storage = PrivacyCheck.storageWarning(DbStatus(encrypted = true))) } }
        rule.onNodeWithText("Scan history isn't encrypted").assertDoesNotExist()
        rule.onNodeWithText("This session isn't being saved").assertDoesNotExist()
    }
}
