package vip.ringling.recon.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vip.ringling.recon.data.net.Http
import vip.ringling.recon.data.net.HttpException
import vip.ringling.recon.data.secret.InMemoryApiKeys
import vip.ringling.recon.data.sources.breach.LeakCheckClient
import vip.ringling.recon.data.sources.breach.LeakCheckMapper
import vip.ringling.recon.data.sources.breach.LeakReveal
import vip.ringling.recon.domain.ApiKeyId
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.InputType
import vip.ringling.recon.domain.ModuleId
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.ui.detail.LeakRevealViewModel
import vip.ringling.recon.ui.detail.revealTarget

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LeakRevealTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Before fun main() { Dispatchers.setMain(Dispatchers.Unconfined) }
    @After fun reset() { TemporarySession.set(ctx, false); Dispatchers.resetMain() }

    @Test fun valuesAreGroupedPerLeakWithPasswordsFirst() {
        val leaks = LeakReveal.parse(fixture("leakcheck_v2.json"), "A@b.com")
        assertEquals(listOf("Collection #1", "Naz.API"), leaks.map { it.source })
        assertEquals(listOf("Password" to "hunter2-FAKE", "Password" to "another-FAKE", "Username" to "neo"), leaks[0].values.map { it.label to it.value })
        assertTrue(leaks[0].values.take(2).all { it.secret } && !leaks[0].values[2].secret)
        assertEquals(listOf("IP address" to "203.0.113.7"), leaks[1].values.map { it.label to it.value })
    }

    @Test fun hashesListsAndSensitiveFields() {
        val leaks = LeakReveal.parse(
            """{"success":true,"result":[{"email":"a@b.com","password":"${"0a".repeat(16)}","ssn":"000-00-0000","phone":["5550100","5550101"],"zip":83702,"extra":{"x":"y"},"city":null,"source":{"name":"S"}},
               {"email":"a@b.com","password":"${'$'}2y${'$'}10${'$'}abcdefghijklmnopqrstuv","source":{"name":"T"}}]}""", "a@b.com",
        )
        val s = leaks.single { it.source == "S" }.values
        assertEquals(listOf("Password hash", "SSN", "Phone", "Phone", "ZIP"), s.map { it.label })
        assertTrue(s[0].note!!.contains("not the password") && s[1].secret)
        assertEquals("Password hash", leaks.single { it.source == "T" }.values.single().label)
    }

    @Test fun recordsOfAnotherAddressAreDropped() {
        val body = """{"success":true,"result":[{"email":"else@b.com","password":"theirs-FAKE","source":{"name":"S"}},{"email":"a@b.com","password":"mine-FAKE","source":{"name":"S"}}]}"""
        assertEquals(listOf("mine-FAKE"), LeakReveal.parse(body, "a@b.com").flatMap { l -> l.values.map { it.value } })
    }

    @Test fun nothingFoundIsEmptyAndBrokenAnswersFailWithoutQuotingThem() {
        assertEquals(emptyList(), LeakReveal.parse(fixture("leakcheck_notfound.json"), "a@b.com"))
        listOf("""{"password":"secret-FAKE" oops""", """{"success":true,"x":"secret-FAKE"}""", "[]").forEach { b ->
            val e = assertFailsWith<HttpException> { LeakReveal.parse(b, "a@b.com") }
            assertFalse("secret-FAKE" in e.toString() + e.cause)
        }
    }

    @Test fun valuesNeverPrintAndNeverReachAFinding() = runBlocking {
        val leaks = LeakReveal.parse(fixture("leakcheck_v2.json"), "a@b.com")
        assertFalse("FAKE" in leaks.toString() + leaks.flatMap { it.values })
        val f = LeakCheckMapper.finding(LeakCheckClient(Http(), "", "").parseV2(fixture("leakcheck_v2.json"), ScanInput("a@b.com", InputType.EMAIL)))
        assertFalse("FAKE" in f.toString() || "203.0.113.7" in f.toString())
    }

    @Test fun offeredOnlyForBreachHitsOfAnEmailScan() {
        val hit = Finding("BREACH-leakcheck", ModuleId.BREACH, "t", "d", Severity.EXPOSED)
        assertEquals("a@b.com", revealTarget(hit, ScanInput("a@b.com", InputType.EMAIL)))
        assertNull(revealTarget(hit, ScanInput("neo", InputType.USERNAME)))
        assertNull(revealTarget(hit.copy(severity = Severity.CLEAN), ScanInput("a@b.com", InputType.EMAIL)))
        assertNull(revealTarget(hit.copy(id = "BREACH-leakcheck-error"), ScanInput("a@b.com", InputType.EMAIL)))
    }

    @Test fun marksAreSavedAsHashesAndATemporarySessionForgetsThem() = runBlocking {
        val own = OwnAddresses(ctx)
        own.set("Keep@b.com", true)
        assertTrue(own.isOwn("keep@B.com ").first())
        assertFalse(own.isOwn("other@b.com").first())
        // The store keeps the folder of the first test that opened it, so look everywhere Robolectric writes.
        val files = java.io.File(System.getProperty("java.io.tmpdir")!!).walk().onFail { _, _ -> }.filter { it.isFile && it.name.startsWith("recon_own") }.toList()
        assertTrue(files.isNotEmpty() && files.none { "keep@b.com" in it.readText().lowercase() })
        TemporarySession.set(ctx, true)
        own.set("temp@b.com", true)
        assertTrue(own.isOwn("temp@b.com").first())
        TemporarySession.set(ctx, false)
        assertFalse(own.isOwn("temp@b.com").first())
        TemporarySession.set(ctx, true)
        assertFalse(own.isOwn("temp@b.com").first(), "a new temporary session starts without marks")
        TemporarySession.set(ctx, false)
        own.set("keep@b.com", false)
        assertFalse(own.isOwn("keep@b.com").first())
    }

    @Test fun onlyAnOwnAddressIsLookedUpAndHidingDropsTheValues() = runBlocking {
        val (srv, router) = server("/lc/v2/query/" to { json(fixture("leakcheck_v2.json")) })
        srv.use {
            val own = OwnAddresses(ctx)
            own.set("a@b.com", false)
            val vm = LeakRevealViewModel(Http(), srv.endpoints(), InMemoryApiKeys(mapOf(ApiKeyId.LEAKCHECK to "lk")), own)
            vm.setTarget("a@b.com")
            withTimeout(10_000) { vm.state.filterNotNull().first { it.hasKey && !it.own } }
            vm.reveal()
            assertNull(withTimeoutOrNull(700) { vm.state.first { it?.leaks != null } })
            assertEquals(0, router.seen.size, "an address not marked as the user's own must not be looked up")

            vm.setOwn(true)
            withTimeout(10_000) { vm.state.first { it?.own == true } }
            vm.reveal()
            assertEquals(2, withTimeout(10_000) { vm.state.first { it?.leaks != null } }!!.leaks!!.size)
            assertEquals("lk", router.seen.single().getHeader("X-API-Key"))
            vm.hide()
            withTimeout(10_000) { vm.state.first { it != null && it.leaks == null } }

            vm.reveal()
            withTimeout(10_000) { vm.state.first { it?.leaks != null } }
            vm.setTarget("c@d.com")
            assertNull(withTimeout(10_000) { vm.state.first { it?.email == "c@d.com" } }!!.leaks)
        }
    }
}
