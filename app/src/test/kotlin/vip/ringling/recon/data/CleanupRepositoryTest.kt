package vip.ringling.recon.data

import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import vip.ringling.recon.domain.AccountChoice
import vip.ringling.recon.domain.BrokerState
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.ScanRecord
import vip.ringling.recon.domain.Severity

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(application = android.app.Application::class)
class CleanupRepositoryTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val jane = ScanInput("secret.jane", InputType.USERNAME)
    private val bob = ScanInput("bob", InputType.USERNAME)
    private fun hit(site: String) = Finding("IDENTITY-$site", ModuleId.IDENTITY, site, "d", Severity.INFO, "https://$site/x")
    private val records = listOf(jane, bob).map { ScanRecord(it.raw, it, 1, listOf(hit("github.com"), hit("gitlab.com"))) }
    private val history = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(HistoryRepository::class.java)) { _, m, _ ->
        if (m.name == "getRecords") flowOf(records) else error(m.name)
    } as HistoryRepository

    @Test fun choicesBelongToOneTargetAndAreKeptWithoutNamingIt() = runBlocking {
        val repo = CleanupRepository(context, history); repo.clear()
        assertEquals(4, repo.view.first().toReview)
        repo.mark(jane.copy(raw = "Secret.Jane"), "github.com", AccountChoice.CLOSED, now = 7)
        repo.mark(jane, "github.com", AccountChoice.KEEP, now = 8)
        val v = repo.view.first()
        assertEquals(3, v.toReview, "a second choice replaces the first, and bob's account is untouched")
        assertEquals(AccountChoice.KEEP, v.groups.first { it.target == jane }.decided.single().mark?.choice)
        val saved = context.filesDir.walk().filter(File::isFile).joinToString { it.readBytes().toString(Charsets.ISO_8859_1) }.lowercase()
        assertTrue("keep|8" in saved && "secret.jane" !in saved && "github" !in saved)
        repo.mark(jane, "github.com", null); assertEquals(4, repo.view.first().toReview)
        repo.clear()
    }

    @Test fun targetsThatAreNotMineCanBeHiddenAndBroughtBack() = runBlocking {
        val repo = CleanupRepository(context, history); repo.clear()
        repo.hide(bob)
        repo.view.first().let { assertEquals(listOf(jane), it.groups.map { g -> g.target }); assertEquals(1, it.hidden) }
        repo.unhideAll(); assertEquals(2, repo.view.first().groups.size); repo.clear()
    }

    @Test fun brokerProgressIsSavedAndCleared() = runBlocking {
        val repo = CleanupRepository(context, history); repo.clear()
        repo.markBroker("spokeo", BrokerState.REQUESTED, 1); repo.markBroker("spokeo", BrokerState.REMOVED, 2)
        repo.view.first().brokers.getValue("spokeo").let { assertEquals(BrokerState.REMOVED, it.state); assertEquals(2, it.atMillis) }
        repo.markBroker("spokeo", null); assertNull(repo.view.first().brokers["spokeo"])
    }
}
