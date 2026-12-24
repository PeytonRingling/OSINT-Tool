package vip.ringling.recon.data.settings

enum class PinMode(val label: String) { SMART("Smart spread"), CLASSIC("Classic"), GROUPED("Grouped") }

enum class ThemeMode(val label: String) { DARK("Dark"), LIGHT("Light"), SYSTEM("System") }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val dynamicColor: Boolean = false,
    val haptics: Boolean = true,
    val pinMode: PinMode = PinMode.SMART,
    val streetLight: Int = 0,
    val satelliteLight: Int = 0,
    val mapSatellite: Boolean = false,
    val proxyMode: vip.ringling.recon.data.net.ProxyMode = vip.ringling.recon.data.net.ProxyMode.OFF,
    val proxyHost: String = "",
    val proxyPort: Int = 1080,
    /** Require device biometrics / PIN to open the app, and hide it from the recents screen. */
    val appLock: Boolean = false,
    /** Delete scans older than this many days (0 = keep everything). Cases are never auto-deleted. */
    val retentionDays: Int = 0,
    /** Re-scan every case target once a day in the background and notify only when something changed. */
    val autoRescan: Boolean = false,
    val onboarded: Boolean = false,
    /** OPSEC mode (see [vip.ringling.recon.data.net.Opsec]): photos load only on tap, links open only in Tor Browser, no direct contact without a proxy. */
    val opsec: Boolean = false,
    /** Block screenshots, screen recording and the recents preview (FLAG_SECURE). On unless the user turns it off. */
    val secureScreen: Boolean = true,
    /** False until DataStore has delivered its first value, so first-run UI doesn't flash for existing users. */
    val loaded: Boolean = false,
    val lockSeconds: Int = 0,
    val allowLockedWidget: Boolean = false,
    val backupReminders: Boolean = false,
    /** Tell the user when a deletion request or opt-out is worth another look. */
    val cleanupReminders: Boolean = false,
    /** Tell the user about a new breach at a service where a saved scan found an account. */
    val feedAlerts: Boolean = false,
    /** Breaches published up to this time have been dealt with by the feed alert. */
    val feedSeen: Long = 0L,
    val lastBackup: Long = 0L,
    val lastPartialBackup: Long = 0L,
    val redactReports: Boolean = true,
) {
    /** App lock always hides the screen too, so turning off [secureScreen] alone never exposes a locked app. */
    val secureWindow: Boolean get() = secureScreen || appLock
    fun backupDue(now: Long) = backupReminders && (lastBackup == 0L || now - lastBackup >= 30L * 86_400_000L)
}
