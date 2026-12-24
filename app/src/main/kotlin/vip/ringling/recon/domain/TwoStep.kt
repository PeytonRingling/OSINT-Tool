package vip.ringling.recon.domain

enum class TwoStepGroup(val label: String, val why: String) {
    KEYS("The accounts that reset the others", "Whoever holds your e-mail or phone account can ask for a new password almost everywhere else."),
    CARRIER("Your phone number", "A lock at your carrier stops someone moving your number to their phone and getting your sign-in codes."),
    MONEY("Money and shopping", "These can be spent from."),
    SOCIAL("Messages and social", "A stolen account is used to scam the people who know you."),
    OTHER("Games, files and code", "Purchases, files and projects are lost with the account."),
}

/** [url] is the service's own help page. [hosts] are the sites an account of it shows up on, [mail] the address endings it runs. */
data class TwoStepService(val id: String, val name: String, val group: TwoStepGroup, val url: String, val note: String, val hosts: Set<String> = emptySet(), val mail: Set<String> = emptySet())

/** ON: turned on. UNUSED: the user has no account there. Stored by position, so only add at the end. */
enum class TwoStepChoice { ON, UNUSED }

data class TwoStepItem(val service: TwoStepService, /** Why a scan points at it, strongest first. */ val reasons: List<String>, val choice: TwoStepChoice?) {
    val found: Boolean get() = reasons.isNotEmpty()
}

data class TwoStepPlan(val items: List<TwoStepItem>) {
    val todo: List<TwoStepItem> get() = items.filter { it.choice == null }
    /** Open, and a saved scan shows the user has an account there. */
    val next: List<TwoStepItem> get() = todo.filter { it.found }
    val on: List<TwoStepItem> get() = items.filter { it.choice == TwoStepChoice.ON }
    val unused: List<TwoStepItem> get() = items.filter { it.choice == TwoStepChoice.UNUSED }
}

/**
 * Which accounts to put a second sign-in step on first. It reads saved scans only and contacts nobody. Recon can't see whether a service has it on:
 * the user says so.
 */
object TwoStep {
    /** Official help pages, looked up in December 2026. The ids are stored with the user's marks, so never reuse or rename one. */
    val services = listOf(
        TwoStepService("google", "Google", TwoStepGroup.KEYS, "https://support.google.com/accounts/answer/180744", "Covers Gmail, YouTube and Android backups. A passkey works as the second step.", setOf("google.com", "youtube.com"), setOf("gmail.com", "googlemail.com")),
        TwoStepService("microsoft", "Microsoft", TwoStepGroup.KEYS, "https://support.microsoft.com/en-us/account-billing/turning-two-step-verification-on-or-off-for-your-microsoft-account-b1a56fc2-caf3-a5a1-f7e3-4309e99987ca", "Covers Outlook, OneDrive and Xbox. Add a second way to reach you first, or losing one can lock you out.", setOf("microsoft.com", "live.com", "xbox.com", "outlook.com"), setOf("outlook.com", "hotmail.com", "live.com", "msn.com")),
        TwoStepService("apple", "Apple", TwoStepGroup.KEYS, "https://support.apple.com/en-us/102660", "Already on for most accounts. Check that the trusted phone number is still yours.", setOf("apple.com", "icloud.com"), setOf("icloud.com", "me.com", "mac.com")),
        TwoStepService("yahoo", "Yahoo", TwoStepGroup.KEYS, "https://help.yahoo.com/kb/SLN5013.html", "In Account Security, under \u201cWays of signing in\u201d.", setOf("yahoo.com"), setOf("yahoo.com", "ymail.com", "rocketmail.com")),
        TwoStepService("proton", "Proton", TwoStepGroup.KEYS, "https://proton.me/blog/what-is-two-factor-authentication-2fa", "In All settings, under Account and password.", setOf("proton.me", "protonmail.com"), setOf("proton.me", "protonmail.com", "pm.me")),
        TwoStepService("att", "AT&T", TwoStepGroup.CARRIER, "https://www.att.com/support/article/wireless/000102016/", "Wireless Account Lock, free in the myAT&T app. AT&T never asks you to turn it off.", setOf("att.com")),
        TwoStepService("verizon", "Verizon", TwoStepGroup.CARRIER, "https://www.verizon.com/support/knowledge-base-309293/", "Turn on both Number Lock and SIM Protection. They are off until you do.", setOf("verizon.com")),
        TwoStepService("tmobile", "T-Mobile", TwoStepGroup.CARRIER, "https://www.t-mobile.com/support/plans-features/sim-protection/", "SIM Protection, free on postpaid plans. The account holder turns it on.", setOf("t-mobile.com")),
        TwoStepService("paypal", "PayPal", TwoStepGroup.MONEY, "https://www.paypal.com/us/cshelp/article/HELP167", "In a browser: Settings, then Security.", setOf("paypal.com", "paypal.me")),
        TwoStepService("amazon", "Amazon", TwoStepGroup.MONEY, "https://www.amazon.com/gp/help/customer/display.html?nodeId=TMmdiAyib3Uq4SCdLm", "In Login & security. It also asks for a backup phone number or an authenticator app.", setOf("amazon.com")),
        TwoStepService("facebook", "Facebook", TwoStepGroup.SOCIAL, "https://www.facebook.com/help/566810106808145", "In Accounts Center, under Password and security.", setOf("facebook.com")),
        TwoStepService("instagram", "Instagram", TwoStepGroup.SOCIAL, "https://help.instagram.com/566810106808145", "In Accounts Center, under Password and security.", setOf("instagram.com")),
        TwoStepService("whatsapp", "WhatsApp", TwoStepGroup.SOCIAL, "https://faq.whatsapp.com/1920866721452534", "In Settings, under Account. Without it, a stolen sign-in code is enough to take the account.", setOf("whatsapp.com")),
        TwoStepService("telegram", "Telegram", TwoStepGroup.SOCIAL, "https://telegram.org/faq", "In Settings, under Privacy and Security. Add a recovery e-mail address.", setOf("t.me", "telegram.org", "telegram.me")),
        TwoStepService("x", "X", TwoStepGroup.SOCIAL, "https://help.x.com/en/managing-your-account/two-factor-authentication", "Text-message codes are for Premium only, so use an authenticator app.", setOf("x.com", "twitter.com")),
        TwoStepService("linkedin", "LinkedIn", TwoStepGroup.SOCIAL, "https://www.linkedin.com/help/linkedin/answer/a1381088/turn-two-step-verification-on-and-off", "In Settings, under Sign in & security.", setOf("linkedin.com")),
        TwoStepService("reddit", "Reddit", TwoStepGroup.SOCIAL, "https://support.reddithelp.com/hc/en-us/articles/360043470031-What-is-two-factor-authentication-and-how-do-I-set-it-up", "Has to be set up in a web browser on a computer.", setOf("reddit.com")),
        TwoStepService("discord", "Discord", TwoStepGroup.SOCIAL, "https://support.discord.com/hc/en-us/articles/219576828-Setting-up-Multi-Factor-Authentication", "Save the backup codes: Discord can't remove it for you.", setOf("discord.com", "discordapp.com")),
        TwoStepService("tiktok", "TikTok", TwoStepGroup.SOCIAL, "https://support.tiktok.com/en/safety-hc/account-and-user-safety/account-safety", "In Settings, under Security & permissions.", setOf("tiktok.com")),
        TwoStepService("snapchat", "Snapchat", TwoStepGroup.SOCIAL, "https://help.snapchat.com/hc/en-us/articles/7012345351700-How-do-I-set-up-Two-Factor-Authentication-2FA-on-Snapchat-with-an-authentication-app", "Make a recovery code too, in case you lose the phone.", setOf("snapchat.com")),
        TwoStepService("steam", "Steam", TwoStepGroup.OTHER, "https://help.steampowered.com/en/faqs/view/06B0-26E6-2CF8-254C", "Called Steam Guard. The app is stronger than e-mail codes.", setOf("steamcommunity.com", "steampowered.com")),
        TwoStepService("roblox", "Roblox", TwoStepGroup.OTHER, "https://en.help.roblox.com/hc/en-us/articles/212459863-Add-2-Step-Verification-to-Your-Account", "Needs a verified e-mail address first.", setOf("roblox.com")),
        TwoStepService("epic", "Epic Games", TwoStepGroup.OTHER, "https://www.epicgames.com/help/en-US/c-Category_EpicAccount/c-AccountSecurity/two-factor-authentication-2fa-and-how-to-enable-it-a000084651", "Epic suggests turning on at least two methods.", setOf("epicgames.com", "fortnite.com")),
        TwoStepService("playstation", "PlayStation", TwoStepGroup.OTHER, "https://www.playstation.com/en-us/your-account-for-playstation/two-step-verification/", "In Account Management, under Security. Write down the backup codes.", setOf("playstation.com")),
        TwoStepService("twitch", "Twitch", TwoStepGroup.OTHER, "https://help.twitch.tv/s/article/two-factor-authentication?language=en_US", "Asks for a phone number first, also when you use an app.", setOf("twitch.tv")),
        TwoStepService("dropbox", "Dropbox", TwoStepGroup.OTHER, "https://help.dropbox.com/account-access/enable-2-factor-authentication", "On dropbox.com: Settings, then Security.", setOf("dropbox.com")),
        TwoStepService("github", "GitHub", TwoStepGroup.OTHER, "https://docs.github.com/en/authentication/securing-your-account-with-two-factor-authentication-2fa/configuring-two-factor-authentication", "GitHub recommends an authenticator app over text messages.", setOf("github.com")),
    )

    fun find(id: String): TwoStepService? = services.firstOrNull { it.id == id }

    /** [hidden] targets are not the user's; an account in [closed] is gone. */
    fun plan(records: List<ScanRecord>, hidden: Set<ScanInput> = emptySet(), closed: Set<Pair<ScanInput, String>> = emptySet(), choice: (String) -> TwoStepChoice? = { null }): TwoStepPlan {
        fun key(i: ScanInput) = i.type to i.raw.trim().lowercase()
        val hiddenKeys = hidden.map(::key).toSet(); val closedKeys = closed.map { (i, site) -> key(i) to site }.toSet()
        val latest = records.filter { !it.input.type.countsOnly && key(it.input) !in hiddenKeys }.groupBy { key(it.input) }.values.map { l -> l.maxBy { it.timestampMillis } }

        // Mail reasons first: that account resets the others. Then a leak, then a mere account.
        val mail = mutableMapOf<String, MutableSet<String>>(); val leaked = mutableMapOf<String, MutableSet<String>>(); val account = mutableMapOf<String, MutableSet<String>>()
        fun MutableMap<String, MutableSet<String>>.add(s: TwoStepService, reason: String) { getOrPut(s.id) { linkedSetOf() } += reason }
        latest.forEach { r ->
            if (r.input.type == InputType.EMAIL) mailbox(r.input.raw)?.let { mail.add(it, "Mailbox of ${r.input.raw.trim()}") }
            r.findings.forEach { f ->
                when {
                    f.module == ModuleId.BREACH && f.id.startsWith("BREACH-hibp-") ->
                        f.facts.firstOrNull { it.label == "Website" }?.let { byHost[DomainNames.registrable(it.value)] }?.let { leaked.add(it, "In the ${f.title.substringBeforeLast(" \u00b7 ")} breach") }
                    f.module == ModuleId.IDENTITY && f.scorable && f.severity != Severity.CLEAN && (key(r.input) to f.title) !in closedKeys ->
                        CloseGuides.site(f.url)?.let { byHost[it] }?.let { account.add(it, "Account found: ${r.input.raw.trim()}") }
                }
            }
        }
        fun rank(s: TwoStepService) = when (s.id) { in mail -> 0; in leaked -> 1; in account -> 2; else -> 3 }
        // Nobody has three carriers: once one is locked, the others are off the list.
        val locked = services.filter { it.group == TwoStepGroup.CARRIER && choice(it.id) == TwoStepChoice.ON }
        val shown = if (locked.isEmpty()) services else services.filter { it.group != TwoStepGroup.CARRIER || it in locked }
        return TwoStepPlan(shown.map { s -> TwoStepItem(s, (mail[s.id].orEmpty() + leaked[s.id].orEmpty() + account[s.id].orEmpty()).toList(), choice(s.id)) }.sortedBy { rank(it.service) })
    }

    /** The big providers run the same mailbox under country endings too (yahoo.co.uk, hotmail.fr). */
    private fun mailbox(address: String): TwoStepService? {
        val domain = address.trim().lowercase().substringAfterLast('@')
        return byMail[domain] ?: when (DomainNames.registrable(domain).takeIf { it == domain }?.substringBefore('.')) { "yahoo" -> "yahoo"; "hotmail", "outlook", "live" -> "microsoft"; else -> null }?.let(::find)
    }

    private val byHost = services.flatMap { s -> s.hosts.map { it to s } }.toMap()
    private val byMail = services.flatMap { s -> s.mail.map { it to s } }.toMap()
}
