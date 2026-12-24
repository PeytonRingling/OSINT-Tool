package vip.ringling.recon.domain

/** ASKED: a deletion request was sent, and the company has yet to act on it. */
enum class AccountChoice { KEEP, CLOSED, ASKED }

private const val DAY = 86_400_000L

data class AccountMark(val choice: AccountChoice, val atMillis: Long) {
    /** A company gets a month to answer. */
    fun due(now: Long): Boolean = choice == AccountChoice.ASKED && now - atMillis > 30 * DAY
}

/** Where to close an account: the service's own help page. */
data class CloseGuide(val url: String, val note: String? = null)

/** An account a scan found, with what the user decided about it. */
data class FoundAccount(
    val target: ScanInput, val site: String, val profileUrl: String?, val guide: CloseGuide?, val mark: AccountMark?,
    /** Marked closed, but a scan made after that still found it. */
    val stillShowing: Boolean = false,
    /** Marked closed or asked for, and the latest scan no longer lists it. */
    val gone: Boolean = false,
) {
    val isWaiting: Boolean get() = mark?.choice == AccountChoice.ASKED && !gone
}

data class AccountGroup(val target: ScanInput, val accounts: List<FoundAccount>) {
    val toReview: List<FoundAccount> get() = accounts.filter { it.mark == null }
    /** Asked to be deleted, and still found. */
    val waiting: List<FoundAccount> get() = accounts.filter { it.isWaiting }
    val decided: List<FoundAccount> get() = accounts.filter { it.mark != null && !it.isWaiting }
}

/** Lists the accounts saved scans found, so old ones can be closed. Pure: it reads what is stored and contacts nobody. */
object AccountCleanup {
    /** Pages about a name rather than accounts of it. */
    private val notAccounts = setOf("archive.org", "hudsonrock.com")

    fun build(records: List<ScanRecord>, mark: (ScanInput, String) -> AccountMark?): List<AccountGroup> =
        records.filter { it.input.type == InputType.USERNAME || it.input.type == InputType.EMAIL }
            .groupBy { it.input.type to it.input.raw.trim().lowercase() }.values
            .mapNotNull { all ->
                // A scan that never looked at accounts (module off, offline) says nothing about them.
                val scans = all.filter { r -> r.findings.any { it.module == ModuleId.IDENTITY } }.sortedByDescending { it.timestampMillis }
                val target = scans.firstOrNull()?.input ?: return@mapNotNull null
                val seen = mutableSetOf<String>(); val found = mutableListOf<FoundAccount>()
                scans.forEachIndexed { i, r ->
                    r.findings.filter(::isAccount).forEach { f ->
                        if (!seen.add(f.title)) return@forEach
                        val m = mark(target, f.title); val closed = m?.choice == AccountChoice.CLOSED
                        if (i == 0) found += FoundAccount(target, f.title, f.url, CloseGuides.find(f.title, f.url), m, stillShowing = closed && r.timestampMillis > m!!.atMillis)
                        else if (closed || m?.choice == AccountChoice.ASKED) found += FoundAccount(target, f.title, f.url, null, m, gone = true)
                    }
                }
                AccountGroup(target, found.sortedWith(compareBy({ it.guide == null }, { it.site.lowercase() }))).takeIf { found.isNotEmpty() }
            }.sortedByDescending { it.toReview.size }

    private fun isAccount(f: Finding) = f.module == ModuleId.IDENTITY && f.scorable && f.severity != Severity.CLEAN && CloseGuides.site(f.url) !in notAccounts
}

/** Official "delete my account" help pages, looked up in December 2026. Sites change them, so a site without one here gets a web search instead. */
object CloseGuides {
    private val bySite = mapOf(
        "github.com" to CloseGuide("https://docs.github.com/en/account-and-profile/how-tos/account-management/deleting-your-personal-account", "Copy your repositories first. They can't be restored."),
        "gitlab.com" to CloseGuide("https://docs.gitlab.com/ee/user/profile/account/delete_account.html"),
        "bitbucket.org" to CloseGuide("https://support.atlassian.com/bitbucket-cloud/docs/delete-an-account/", "Also removes the Bitbucket repositories you own."),
        "trello.com" to CloseGuide("https://support.atlassian.com/atlassian-account/docs/delete-your-atlassian-account/", "Deletes your whole Atlassian account. You can cancel for 14 days."),
        "reddit.com" to CloseGuide("https://support.reddithelp.com/hc/en-us/articles/204579509-How-do-I-delete-my-account", "Posts and comments stay up unless you delete them first."),
        "spotify.com" to CloseGuide("https://support.spotify.com/us/article/how-can-i-close-my-spotify-account/", "You can undo it for 7 days."),
        "x.com" to CloseGuide("https://help.x.com/en/managing-your-account/how-to-deactivate-x-account", "Signing in within 30 days brings it back."),
        "tiktok.com" to CloseGuide("https://support.tiktok.com/en/account-and-privacy/deleting-an-account/deleting-an-account"),
        "snapchat.com" to CloseGuide("https://help.snapchat.com/hc/en-us/articles/7012328360596-How-do-I-deactivate-or-delete-my-Snapchat-account", "Deactivated for 30 days, then deleted."),
        "roblox.com" to CloseGuide("https://en.help.roblox.com/hc/en-us/articles/203313050-How-do-I-deactivate-or-delete-my-account", "Needs a verified e-mail address. Robux and creations may be lost."),
        "patreon.com" to CloseGuide("https://support.patreon.com/hc/en-us/articles/204605915-How-to-erase-your-Patreon-account-account-deletion", "Cancel memberships first."),
        "tumblr.com" to CloseGuide("https://help.tumblr.com/hc/en-us/articles/226264628-Deleting-your-account-or-blog", "Permanent after 30 days."),
        "soundcloud.com" to CloseGuide("https://help.soundcloud.com/hc/en-us/articles/115003563188-How-can-I-delete-my-account", "Deletes your uploads too."),
        "wattpad.com" to CloseGuide("https://support.wattpad.com/hc/en-us/articles/201456110-Close-or-Delete-Account", "Signing in again reopens it."),
        "chess.com" to CloseGuide("https://support.chess.com/en/articles/9829268-how-do-i-delete-my-chess-com-account", "Signing in within 10 days cancels it."),
        "disqus.com" to CloseGuide("https://help.disqus.com/en/articles/1717233-delete-account-or-access-account-data"),
        "figma.com" to CloseGuide("https://help.figma.com/hc/en-us/articles/360039826814-Delete-your-Figma-account", "Cancel subscriptions first."),
        "behance.net" to CloseGuide("https://helpx.adobe.com/manage-account/using/delete-adobe-account.html", "Deletes your whole Adobe account. Cancel plans first."),
        "deviantart.com" to CloseGuide("https://www.deviantartsupport.com/kb/en/article/how-do-i-deactivate-my-deviantart-account", "Permanent after 21 days."),
        "flickr.com" to CloseGuide("https://www.flickrhelp.com/hc/en-us/articles/4404071373588-Delete-your-Flickr-account", "Your photos can't be recovered."),
        "dailymotion.com" to CloseGuide("https://faq.dailymotion.com/hc/en-us/articles/360011642280-Delete-my-Dailymotion-account"),
        "substack.com" to CloseGuide("https://support.substack.com/hc/en-us/articles/360060692511-How-do-I-delete-my-Substack-account"),
        "t.me" to CloseGuide("https://my.telegram.org/auth?to=deactive", "Deletes your messages and contacts."),
        "paypal.com" to CloseGuide("https://www.paypal.com/us/cshelp/article/how-do-i-close-my-paypal-account-help247", "Move your balance out first."),
        "wordpress.com" to CloseGuide("https://apps.wordpress.com/support/mobile/my-account/how-do-i-delete-my-account/", "Deletes your sites too. Cancel plans and domains first."),
    )
    private val aliases = mapOf("twitter.com" to "x.com", "paypal.me" to "paypal.com", "telegram.me" to "t.me", "adobe.com" to "behance.net")

    /** Checks on an e-mail address have no profile link, only the service's name. */
    private val byName = mapOf("spotify" to "spotify.com", "wordpress.com" to "wordpress.com")

    fun site(url: String?): String? = url?.let { runCatching { java.net.URI(it).host }.getOrNull() }?.takeIf { it.isNotBlank() }?.let(DomainNames::registrable)

    fun find(name: String, url: String?): CloseGuide? = (site(url) ?: byName[name.lowercase()])?.let { bySite[aliases[it] ?: it] }

    /** A web search for the steps. It names the service only, never the account. */
    fun search(site: String): String = "https://duckduckgo.com/?q=" + java.net.URLEncoder.encode("how to delete $site account", "UTF-8")
}

enum class BrokerState { REQUESTED, REMOVED }

data class BrokerMark(val state: BrokerState, val atMillis: Long) {
    /** Requests take weeks, and removed listings come back, so both are worth another look after a while. */
    fun due(now: Long): Boolean = now - atMillis > (if (state == BrokerState.REQUESTED) 30 else 90) * DAY
}

/** A people-search company and its own opt-out page. Recon opens the page and never fills in or sends anything. */
data class Broker(val id: String, val name: String, val url: String, val note: String, /** A government service has no listing to ask about. */ val letter: Boolean = true)

object Brokers {
    /** Collected in December 2026 from published opt-out guides. The companies move these pages now and then. */
    val all = listOf(
        Broker("drop", "California DROP", "https://privacy.ca.gov/drop/", "California residents only. One request goes to every data broker registered in the state.", letter = false),
        Broker("peopleconnect", "PeopleConnect", "https://suppression.peopleconnect.us/", "Covers Intelius, TruthFinder, Instant Checkmate and US Search."),
        Broker("spokeo", "Spokeo", "https://www.spokeo.com/optout", "Paste the link to your listing, then confirm by e-mail."),
        Broker("whitepages", "Whitepages", "https://www.whitepages.com/suppression-requests", "May ask to verify you by phone."),
        Broker("beenverified", "BeenVerified", "https://www.beenverified.com/app/optout/search", "Allows one opt-out per e-mail address."),
        Broker("truepeoplesearch", "TruePeopleSearch", "https://www.truepeoplesearch.com/removal", "The confirmation link expires after 24 hours."),
        Broker("fastpeoplesearch", "FastPeopleSearch", "https://www.fastpeoplesearch.com/removal", "The confirmation link expires after 24 hours."),
        Broker("nuwber", "Nuwber", "https://nuwber.com/removal/link", "Paste the link to your listing, then confirm by e-mail."),
        Broker("familytreenow", "FamilyTreeNow", "https://www.familytreenow.com/optout", "Search for your record, then ask for it to be removed."),
        Broker("thatsthem", "That's Them", "https://thatsthem.com/optout", "Enter the details exactly as your listing shows them."),
    )
}
