package vip.ringling.recon.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class PasswordAuditTest {
    private fun read(text: String) = PasswordExport.parse(text)
    private fun audit(vararg l: SavedLogin, seen: Map<String, Long> = l.associate { it.password to 0L }) = PasswordAudit.report(PasswordAudit.reduce(l.toList()) { it }, seen)
    private fun login(site: String, pw: String, user: String = "me") = SavedLogin(site, "https://$site", user, pw)

    @Test fun readsTheExportsOfTheCommonManagers() {
        val chrome = read("name,url,username,password,note\nexample.com,https://www.example.com/login?a=1,ann,one-example,\n").single()
        assertEquals(listOf("example.com", "https://example.com", "ann", "one-example"), listOf(chrome.site, chrome.url, chrome.user, chrome.password))
        val bitwarden = read("folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp\n,,login,Shop,,,0,https://shop.example,bob,two-example,\n,,note,Wifi,text,,0,,,,\n").single()
        assertEquals(listOf("shop.example", "bob", "two-example"), listOf(bitwarden.site, bitwarden.user, bitwarden.password))
        val firefox = read("\"url\",\"username\",\"password\",\"httpRealm\"\r\n\"https://a.example\",\"cy\",\"three-example\",\r\n").single()
        assertEquals(listOf("a.example", "cy", "three-example"), listOf(firefox.site, firefox.user, firefox.password))
        val proton = read("type,name,url,email,username,password\nlogin,Forum,\"https://f.example, https://g.example\",d@x.example,,four-example\n").single()
        assertEquals(listOf("f.example", "d@x.example"), listOf(proton.site, proton.user), "the first address, and the e-mail when there is no user name")
        val app = read("name,url,username,password\nBank app,android://abc==@com.bank.app/,eve,five-example\n").single()
        assertEquals(listOf("Bank app", ""), listOf(app.site, app.url), "an app login has a name but nothing to open")
    }

    @Test fun quotedCellsKeepCommasQuotesAndLineBreaks() {
        val rows = read("\uFEFFTitle,Url,Username,Password,Notes\nX,https://x.example,u,\"a,\"\"b\"\"\nc \",\"two\nlines\"\nY,https://y.example,v,plain,")
        assertEquals(listOf("a,\"b\"\nc ", "plain"), rows.map { it.password })
        assertEquals(listOf("x.example", "y.example"), rows.map { it.site })
    }

    @Test fun otherFilesAreRefusedInsteadOfLookingEmpty() {
        assertFailsWith<PasswordExport.NotAnExport> { read("date,amount\n1,2") }
        assertFailsWith<PasswordExport.NotAnExport> { read("") }
    }

    @Test fun leakedReusedAndWeakAreCountedApart() {
        val r = audit(login("a.example", "shared-password"), login("b.example", "shared-password"), login("c.example", "12345"), login("d.example", "long and fine phrase"),
            seen = mapOf("shared-password" to 9L, "12345" to 700L, "long and fine phrase" to 0L))
        assertEquals(listOf(700L, 9L), r.leaked.map { it.seen }); assertEquals(3, r.leakedLogins)
        assertEquals(listOf("a.example", "b.example"), r.reused.single().logins.map { it.site })
        assertEquals("Only digits", r.weak.single().weak)
        assertEquals(1, r.fine); assertEquals(0, r.unchecked)
    }

    @Test fun aFailedLookupIsNeverCountedAsFine() {
        val r = audit(login("a.example", "long and fine phrase"), login("b.example", "another fine phrase"), seen = mapOf("another fine phrase" to 0L))
        assertEquals(1, r.unchecked); assertEquals(1, r.fine); assertEquals(0, r.leakedLogins)
        assertNull(audit(login("a.example", "same-password"), login("b.example", "same-password"), seen = emptyMap()).reused.single().seen, "reuse is known even when the lookup failed")
    }

    @Test fun oneServiceOnTwoAddressesIsNotReuse() {
        val r = audit(login("accounts.example.com", "long and fine phrase"), login("mail.example.com", "long and fine phrase"))
        assertEquals(emptyList(), r.reused); assertEquals(2, r.fine)
    }

    @Test fun nothingPrintsAPassword() {
        val l = login("a.example", "secret-example")
        assertFalse("secret-example" in l.toString())
        assertFalse("secret-example" in audit(l).toString())
    }
}
