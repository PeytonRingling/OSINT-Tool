package vip.ringling.recon.domain

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TargetToolsTest {
    private fun kinds(l: TargetList) = l.inputs.map { it.type to it.raw }

    @Test fun `a pasted list becomes one target per entry`() {
        val l = TargetList.parse("Ann@Example.com\nexample.org, @ann_dev; +1 (208) 555-0142\n\n192.0.2.7")
        assertEquals(
            listOf(InputType.EMAIL to "ann@example.com", InputType.DOMAIN to "example.org", InputType.USERNAME to "ann_dev", InputType.PHONE to "+12085550142", InputType.IP to "192.0.2.7"),
            kinds(l),
        )
        assertTrue(l.skipped.isEmpty())
    }

    @Test fun `spaces only separate things that are clearly targets`() {
        assertEquals(listOf(InputType.EMAIL to "a@example.com", InputType.EMAIL to "b@example.com"), kinds(TargetList.parse("a@example.com b@example.com")))
        val name = TargetList.parse("Jane Doe")
        assertTrue(name.inputs.isEmpty(), "a name must not turn into two username searches")
        assertEquals("Jane Doe", name.skipped.single().text)
    }

    @Test fun `repeats are dropped and areas and extras are reported`() {
        val l = TargetList.parse("a@example.com\nA@EXAMPLE.COM\n83702")
        assertEquals(1, l.inputs.size)
        assertEquals("83702", l.skipped.single().text)
        val many = TargetList.parse((1..30).joinToString("\n") { "user$it@example.com" })
        assertEquals(TargetList.MAX, many.inputs.size)
        assertEquals(5, many.skipped.size)
    }

    private fun f(id: String, sev: Severity = Severity.INFO, title: String = id) = Finding(id, ModuleId.IDENTITY, title, "d", sev)
    private val me = ScanInput("ann", InputType.USERNAME)
    private fun rec(id: String, ts: Long, vararg f: Finding, input: ScanInput = me) = ScanRecord(id, input, ts, f.toList())

    @Test fun `history lists what appeared and what is missing, newest first`() {
        val h = TargetHistory.build(me, listOf(
            rec("2", 200, f("a"), f("c", Severity.EXPOSED)), rec("1", 100, f("a"), f("b")),
            rec("x", 150, f("z"), input = ScanInput("bob", InputType.USERNAME)),
        ))
        assertEquals(listOf("2", "1"), h.steps.map { it.recordId })
        val (now, first) = h.steps
        assertEquals(listOf("c"), now.appeared); assertEquals(listOf("b"), now.missing)
        assertEquals(10, now.delta); assertEquals(10, h.total); assertEquals(18, h.highest)
        assertNull(first.delta); assertFalse(first.changed); assertTrue(first.appeared.isEmpty())
        assertEquals(listOf(8, 18), h.risks)
    }

    @Test fun `a failed source never makes a finding look gone`() {
        val h = TargetHistory.build(me, listOf(rec("1", 1, f("a"), f("b")), rec("2", 2, f("a"), f("IDENTITY-error")), rec("3", 3, f("a"), f("b"))))
        val (third, second) = h.steps
        assertTrue(second.incomplete); assertTrue(second.missing.isEmpty())
        assertTrue(third.afterIncomplete); assertEquals(listOf("b"), third.appeared)
    }

    @Test fun `areas have no history`() {
        val zip = ScanInput("83702", InputType.ZIP)
        assertTrue(TargetHistory.build(zip, listOf(rec("1", 1, input = zip))).steps.isEmpty())
    }

    @Test fun `made passwords have every kind of character and no look-alikes`() {
        repeat(200) { i ->
            val p = PasswordMaker.make(PasswordMaker.MIN, true, Random(i))
            assertEquals(PasswordMaker.MIN, p.length)
            assertTrue(p.any(Char::isLowerCase) && p.any(Char::isUpperCase) && p.any(Char::isDigit) && p.any { !it.isLetterOrDigit() }, p)
            assertTrue(p.none { it in "Il1O0" }, p)
            assertTrue(PasswordMaker.make(16, false, Random(i)).all(Char::isLetterOrDigit))
        }
        assertEquals(PasswordMaker.MAX, PasswordMaker.make(500).length)
        assertEquals(20, List(20) { PasswordMaker.make() }.toSet().size)
        assertTrue(PasswordMaker.bits(20, true) > PasswordMaker.bits(20, false))
    }

    @Test fun `finding search looks at tags and facts and needs every word`() {
        val list = listOf(f("1", title = "Adobe").copy(tags = listOf("Passwords")), f("2", title = "Canva").copy(facts = listOf(Fact("Domain", "canva.com"))), f("3", Severity.EXPOSED, "Adobe two"))
        assertEquals(listOf("1"), list.matching("adobe pass").map { it.id })
        assertEquals(listOf("2"), list.matching("CANVA.com").map { it.id })
        assertEquals(3, list.matching("  ").size)
        assertEquals("3", list.riskiestFirst().first().id)
    }
}
