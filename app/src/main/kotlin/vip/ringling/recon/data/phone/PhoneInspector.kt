package vip.ringling.recon.data.phone

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vip.ringling.recon.domain.Grant
import vip.ringling.recon.domain.PhoneApp
import vip.ringling.recon.domain.PhoneCheck
import vip.ringling.recon.domain.PhoneFacts
import vip.ringling.recon.domain.Power

/** Reads which apps are installed and what they may do. The answer stays in memory: it is never saved, logged or sent. */
@Singleton
class PhoneInspector @Inject constructor(@ApplicationContext private val context: Context) {
    suspend fun read(): PhoneFacts = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val icons = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.packageName }.toSet()
        val screen = context.getSystemService(AccessibilityManager::class.java)?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).orEmpty().mapNotNull { it.resolveInfo?.serviceInfo?.packageName }.toSet()
        val notifications = NotificationManagerCompat.getEnabledListenerPackages(context)
        val admins = context.getSystemService(DevicePolicyManager::class.java)?.activeAdmins.orEmpty().map { it.packageName }.toSet()
        val keyboard = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
        val apps = installed(pm).mapNotNull { p ->
            val info = p.applicationInfo ?: return@mapNotNull null
            if (p.packageName == context.packageName) return@mapNotNull null
            val system = info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            // What came with the phone is only counted, so its name and permissions aren't read.
            if (system) return@mapNotNull PhoneApp(p.packageName, p.packageName, system = true)
            PhoneApp(
                p.packageName, info.loadLabel(pm).toString().ifBlank { p.packageName }, fromStore = installer(pm, p.packageName) in PhoneCheck.stores, hasIcon = p.packageName in icons, grants = grants(p),
                reads = buildSet {
                    if (p.packageName in screen) add(Power.SCREEN)
                    if (p.packageName in notifications) add(Power.NOTIFICATIONS)
                    if (p.packageName in admins) add(Power.ADMIN)
                    if (p.packageName == keyboard) add(Power.KEYBOARD)
                },
            )
        }
        PhoneFacts(
            screenLock = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true, patch = Build.VERSION.SECURITY_PATCH.orEmpty(),
            usbDebugging = Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1, apps = apps,
        )
    }

    // Needs QUERY_ALL_PACKAGES: an app that hides its icon is exactly the one the narrower queries would miss.
    @SuppressLint("QueryPermissionsNeeded")
    @Suppress("DEPRECATION")
    private fun installed(pm: PackageManager): List<PackageInfo> = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)

    @Suppress("DEPRECATION")
    private fun installer(pm: PackageManager, id: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(id).installingPackageName else pm.getInstallerPackageName(id)
    }.getOrNull()

    private fun grants(p: PackageInfo): Set<Grant> {
        val names = p.requestedPermissions ?: return emptySet(); val flags = p.requestedPermissionsFlags ?: return emptySet()
        val granted = names.filterIndexed { i, _ -> i < flags.size && flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 }.toSet()
        return permissions.filterValues { l -> l.any { it in granted } }.keys
    }

    private val permissions = mapOf(
        Grant.BACKGROUND_LOCATION to listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), Grant.LOCATION to listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
        Grant.MICROPHONE to listOf(Manifest.permission.RECORD_AUDIO), Grant.CAMERA to listOf(Manifest.permission.CAMERA), Grant.SMS to listOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS),
        Grant.CALL_LOG to listOf(Manifest.permission.READ_CALL_LOG), Grant.CONTACTS to listOf(Manifest.permission.READ_CONTACTS),
    )
}
