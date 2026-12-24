package vip.ringling.recon.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Something sensitive an app has been allowed to use. */
enum class Grant(val label: String) {
    BACKGROUND_LOCATION("Location all the time"), LOCATION("Location while in use"), MICROPHONE("Microphone"), CAMERA("Camera"),
    SMS("Text messages"), CALL_LOG("Call history"), CONTACTS("Contacts"),
}

/** A power that lets an app watch or control the phone beyond an ordinary permission. */
enum class Power(val text: String) {
    SCREEN("Can read the screen and tap for you"),
    NOTIFICATIONS("Can read every notification, sign-in codes included"),
    ADMIN("Is a device admin: it can lock the phone and resist removal"),
    KEYBOARD("Is your keyboard: it sees what you type"),
    HIDDEN("Has no icon in the app list"),
    OUTSIDE("Didn\u2019t come from an app store Recon knows"),
}

/** One installed app, as Android describes it. [fromStore] is false when it was installed from a file or by something that isn't a known store. */
data class PhoneApp(
    val id: String, val label: String, val system: Boolean = false, val fromStore: Boolean = true, val hasIcon: Boolean = true,
    val grants: Set<Grant> = emptySet(), val reads: Set<Power> = emptySet(),
)

/** [patch] is Android's security patch date, "2026-11-05". */
data class PhoneFacts(val screenLock: Boolean, val patch: String, val usbDebugging: Boolean, val apps: List<PhoneApp>)

enum class PhoneSetting { LOCK, UPDATE, DEBUGGING }

data class SettingCheck(val setting: PhoneSetting, val ok: Boolean, val risky: Boolean, val title: String, val text: String)

/** An app worth a look. [key] changes when the app gains or loses a power, so "I know this app" only covers what was agreed to. */
data class FlaggedApp(val app: PhoneApp, val powers: List<Power>, val risky: Boolean, val isNew: Boolean, val known: Boolean, val key: String)

data class GrantRow(val grant: Grant, val apps: List<PhoneApp>)

data class PhoneReport(val settings: List<SettingCheck>, val apps: List<FlaggedApp>, val grants: List<GrantRow>) {
    val toReview: List<FlaggedApp> get() = apps.filter { !it.known }
    val known: List<FlaggedApp> get() = apps.filter { it.known }
    /** What is still open: settings to fix and apps nobody has vouched for. */
    val open: Int get() = settings.count { !it.ok } + toReview.size
}

/** Services in the public breach list that an installed app belongs to. */
data class BreachedApp(val app: PhoneApp, val service: String, val breaches: List<PublicBreach>)

/** Turns what Android says about this phone into what is worth a look. Pure; nothing about the phone leaves it. */
object PhoneCheck {
    /** Install sources that are app stores. Anything else, a browser or file manager included, is "outside". */
    val stores = setOf(
        "com.android.vending", "com.google.android.feedback", "com.sec.android.app.samsungapps", "com.amazon.venezia", "org.fdroid.fdroid", "org.fdroid.basic", "com.aurora.store", "com.looker.droidify",
        "com.huawei.appmarket", "com.xiaomi.mipicks", "com.xiaomi.market", "com.heytap.market", "com.oppo.market", "com.vivo.appstore", "com.epicgames.portal", "app.accrescent.client",
    )

    /** [known] and [seen] hold [key]s; a null [seen] means there was no earlier check to compare with. */
    fun report(facts: PhoneFacts, known: Set<String>, seen: Set<String>?, today: LocalDate, key: (String, List<Power>) -> String): PhoneReport {
        val apps = facts.apps.filter { !it.system }
        val flagged = apps.mapNotNull { a ->
            val sensitive = a.grants.isNotEmpty() || a.reads.isNotEmpty()
            val powers = Power.entries.filter { it in a.reads || (sensitive && ((it == Power.HIDDEN && !a.hasIcon) || (it == Power.OUTSIDE && !a.fromStore))) }
            if (powers.isEmpty()) return@mapNotNull null
            val watches = powers.any { it == Power.SCREEN || it == Power.NOTIFICATIONS || it == Power.ADMIN }
            val k = key(a.id, powers)
            FlaggedApp(a, powers, risky = (Power.HIDDEN in powers) || (Power.OUTSIDE in powers && watches), isNew = seen != null && k !in seen, known = k in known, key = k)
        }.sortedWith(compareByDescending<FlaggedApp> { it.risky }.thenByDescending { it.isNew }.thenByDescending { it.powers.size }.thenBy { it.app.label.lowercase() })
        val grants = Grant.entries.mapNotNull { g ->
            // An app that always gets the location is listed there, not twice.
            val l = apps.filter { g in it.grants && !(g == Grant.LOCATION && Grant.BACKGROUND_LOCATION in it.grants) }.sortedBy { it.label.lowercase() }
            if (l.isEmpty()) null else GrantRow(g, l)
        }
        return PhoneReport(settings(facts, today), flagged, grants)
    }

    private fun settings(f: PhoneFacts, today: LocalDate): List<SettingCheck> {
        val lock = if (f.screenLock) SettingCheck(PhoneSetting.LOCK, true, false, "Screen lock is on", "A lost phone stays closed.")
        else SettingCheck(PhoneSetting.LOCK, false, true, "No screen lock", "Anyone who picks up this phone can read everything on it.")
        val patched = runCatching { LocalDate.parse(f.patch) }.getOrNull()
        val days = patched?.let { ChronoUnit.DAYS.between(it, today) }
        val update = when {
            patched == null || days == null -> SettingCheck(PhoneSetting.UPDATE, false, false, "Security update unknown", "This phone doesn\u2019t say how recent it is.")
            days <= FRESH -> SettingCheck(PhoneSetting.UPDATE, true, false, "Security update from ${month(patched)}", "Up to date.")
            days <= OLD -> SettingCheck(PhoneSetting.UPDATE, false, false, "Security update from ${month(patched)}", "Check for a newer one.")
            else -> SettingCheck(PhoneSetting.UPDATE, false, true, "Security update from ${month(patched)}", "Known holes since then are open. If no update is offered, the maker may have stopped supporting this phone.")
        }
        val usb = if (f.usbDebugging) SettingCheck(PhoneSetting.DEBUGGING, false, true, "USB debugging is on", "A computer you approve can copy data and install apps. Turn it off when you don\u2019t need it.")
        else SettingCheck(PhoneSetting.DEBUGGING, true, false, "USB debugging is off", "A computer can\u2019t control this phone over a cable.")
        return listOf(lock, update, usb).sortedWith(compareBy({ it.ok }, { !it.risky }))
    }

    private fun month(d: LocalDate) = YearMonth.from(d).let { "${it.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)} ${it.year}" }

    /** Apps are named after their maker's address in reverse ("com.adobe.reader" is adobe.com's), which is how the breach list names services. */
    fun breached(apps: List<PhoneApp>, list: List<PublicBreach>): List<BreachedApp> {
        val byDomain = list.filter { it.domain.isNotBlank() }.groupBy { DomainNames.registrable(it.domain) }
        return apps.filter { !it.system }.mapNotNull { a ->
            val service = DomainNames.registrable(a.id.lowercase().split('.').reversed().joinToString("."))
            // Many unrelated developers use these as their address.
            if (service in shared && a.id !in owned) return@mapNotNull null
            byDomain[service]?.let { l -> BreachedApp(a, service, l.sortedByDescending { it.addedMillis }) }
        }.distinctBy { it.app.id }.sortedByDescending { it.breaches.first().addedMillis }
    }

    private val shared = setOf("github.com", "github.io", "gitlab.com", "gitlab.io", "bitbucket.org", "sourceforge.net", "appspot.com", "blogspot.com", "wordpress.com", "weebly.com", "wixsite.com", "000webhostapp.com")
    private val owned = setOf("com.github.android", "com.weebly.android")
    private const val FRESH = 100L
    private const val OLD = 200L
}
