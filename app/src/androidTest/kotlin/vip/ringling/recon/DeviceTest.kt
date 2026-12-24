package vip.ringling.recon

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import kotlinx.coroutines.flow.first
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import vip.ringling.recon.data.BackupManager
import vip.ringling.recon.data.db.HistoryDb
import vip.ringling.recon.data.db.ScanEntity
import vip.ringling.recon.ui.LockGate
import vip.ringling.recon.ui.LockScreen
import vip.ringling.recon.ui.rememberReconActions
import vip.ringling.recon.ui.theme.ReconTheme

@RunWith(AndroidJUnit4::class)
class DeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun lockedContentStaysHiddenAcrossBackgrounding() {
        val locked = mutableStateOf(true)
        compose.setContent {
            ReconTheme {
                LockGate(locked.value, { LockScreen { locked.value = false } }) { Text("Private record") }
            }
        }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.onNodeWithText("Private record").assertDoesNotExist()
        compose.onNodeWithText("Unlock").performClick()
        compose.onNodeWithText("Private record").assertExists()
    }

    @Test fun phoneCheckReadsTheRealDevice() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val facts = runBlocking { vip.ringling.recon.data.phone.PhoneInspector(instrumentation.targetContext).read() }
        assertTrue("sees more than the apps with an icon", facts.apps.count { it.system } > 50)
        assertTrue("the tests run over USB debugging", facts.usbDebugging)
        assertTrue(facts.patch, facts.patch.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        // The test package itself: installed by a computer, no icon.
        val own = facts.apps.single { it.id == instrumentation.context.packageName }
        assertTrue(!own.system && !own.fromStore && !own.hasIcon)
        assertTrue(facts.apps.none { it.id == instrumentation.targetContext.packageName })
    }

    @Test fun encryptedRestoreThroughDocumentResult() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val db = Room.inMemoryDatabaseBuilder(context, HistoryDb::class.java).build()
        val manager = BackupManager(db)
        val resolver = context.contentResolver
        val values = android.content.ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "recon-test-${System.nanoTime()}.recon")
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
        }
        val uri = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        val monitor = instrumentation.addMonitor(
            IntentFilter(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                addDataType("*/*")
            }, Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri)), true,
        )
        try {
            val payload = runBlocking {
                db.scans().insert(ScanEntity("sample", "example.org", "DOMAIN", 1, "[]", 1))
                manager.exportEncrypted("device fixture".toCharArray()).toByteArray()
            }
            val saved = java.util.concurrent.atomic.AtomicBoolean()
            compose.setContent {
                val snackbar = remember { SnackbarHostState() }
                val actions = rememberReconActions(snackbar, onBackupSaved = { partial -> saved.set(!partial) })
                androidx.compose.material3.Button(onClick = { actions.saveBackup("fixture.recon", payload, false) }) { Text("Save test") }
            }
            compose.onNodeWithText("Save test").performClick()
            compose.waitUntil(15_000L) { saved.get() }
            assertTrue(monitor.hits > 0)
            val restored = requireNotNull(resolver.openInputStream(uri)).bufferedReader().use { it.readText() }
            runBlocking {
                db.scans().clear()
                manager.import(restored, "device fixture".toCharArray()).getOrThrow()
                assertEquals("example.org", db.scans().find("sample")?.query)
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            resolver.delete(uri, null, null)
            db.close()
        }
    }
}

@RunWith(AndroidJUnit4::class)
class MainActivityLockTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun immediateLockHidesUnlockedContentOnReturn() {
        val policies = compose.activity.policies
        val previous = runBlocking { policies.settings.first() }
        try {
            compose.waitUntil(30_000L) {
                compose.onAllNodesWithTag("unlocked-content").fetchSemanticsNodes().isNotEmpty()
            }
            runBlocking {
                policies.setLockSeconds(0)
                policies.setAppLock(true)
                policies.settings.first { it.appLock && it.lockSeconds == 0 }
            }
            compose.onNodeWithTag("unlocked-content").assertExists()
            compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            compose.onNodeWithText("Unlock").assertExists()
            compose.onNodeWithTag("unlocked-content").assertDoesNotExist()
        } finally {
            runBlocking {
                policies.setAppLock(previous.appLock)
                policies.setLockSeconds(previous.lockSeconds)
            }
        }
    }
}
