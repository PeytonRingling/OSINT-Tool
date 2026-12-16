package vip.ringling.recon.data

import vip.ringling.recon.data.db.DbStatus
import vip.ringling.recon.data.settings.AppSettings

/**
 * The privacy check in System, and the storage warning on Radar. Pure: built from the database status and the settings, nothing else.
 * A check is "ok" only when it is known to be safe, so an unknown database status is not ok.
 */
object PrivacyCheck {
    enum class Kind { STORAGE, OPSEC, SCREEN }

    data class Item(val kind: Kind, val ok: Boolean, val title: String, val detail: String)

    /** Shown on Radar for as long as history isn't encrypted. */
    data class StorageWarning(val title: String, val detail: String, val sessionOnly: Boolean)

    /** Null while history is encrypted, and before the database has been opened (nothing is known yet, so nothing is claimed). */
    fun storageWarning(db: DbStatus?): StorageWarning? = when {
        db == null || db.encrypted -> null
        db.sessionOnly -> StorageWarning(
            "This session isn't being saved",
            "Recon couldn't read its database key. Your saved scans are untouched, but anything you do now is lost when Recon closes. Restart Recon to try again.",
            sessionOnly = true,
        )
        else -> StorageWarning(
            "Scan history isn't encrypted",
            "Scans, cases and notes are saved on this phone without encryption. Nothing was lost. " + db.reason.ifBlank { "No reason was recorded." },
            sessionOnly = false,
        )
    }

    fun evaluate(db: DbStatus?, s: AppSettings): List<Item> = listOf(
        Item(
            Kind.STORAGE, db?.encrypted == true,
            when { db == null -> "Storage not checked yet"; db.encrypted -> "Scan history is encrypted"; else -> storageWarning(db)!!.title },
            when { db == null -> "Recon checks this as it opens its database, right after launch."; db.encrypted -> "The key stays in the Android Keystore."; else -> storageWarning(db)!!.detail },
        ),
        Item(
            Kind.OPSEC, s.opsec,
            if (s.opsec) "OPSEC mode is on" else "OPSEC mode is off",
            if (s.opsec) "A target's own servers aren't contacted from your address." else "Opening a target's photo or link can contact their server from your real address.",
        ),
        Item(
            Kind.SCREEN, s.secureWindow,
            if (s.secureWindow) "Screenshots are blocked" else "Screenshots are allowed",
            if (s.secureWindow) "Recon's screen is hidden from screenshots, recordings and the recents preview." else "Other apps, screen recordings and the recents preview can capture what Recon shows.",
        ),
    )
}
