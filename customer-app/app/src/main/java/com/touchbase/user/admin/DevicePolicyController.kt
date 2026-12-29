package com.touchbase.user.admin

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.app.admin.FactoryResetProtectionPolicy
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.telecom.TelecomManager
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import com.touchbase.user.util.SecureLog

class DevicePolicyController(context: Context) {

    private val appContext = context.applicationContext
    private val dpm = appContext
        .getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private val admin = ComponentName(appContext, SecurePayDeviceAdminReceiver::class.java)

    val isAdminActive: Boolean
        get() = dpm.isAdminActive(admin)

    val isDeviceOwnerApp: Boolean
        get() = dpm.isDeviceOwnerApp(appContext.packageName)

    private val isDeviceOwner: Boolean
        get() = isDeviceOwnerApp

    fun enableAdminIntent() = android.content.Intent(
        DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN
    ).apply {
        putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
        putExtra(
            DevicePolicyManager.EXTRA_ADD_EXPLANATION,
            "Touch Base requires device management to enforce your financing terms."
        )
    }

    /**
     * Always-on production baseline for financed devices.
     *
     * This is intentionally separate from the overdue lock screen. A customer who
     * is current on payments should still not be able to remove management with a
     * Settings factory reset, ADB/developer-options path, unknown-source APK, or
     * app-control/uninstall flow. These restrictions are only cleared by the final
     * server-approved release path.
     */
    fun applyBaseLoanSecurity(frpAccountIds: List<String> = emptyList()) {
        val owner = runCatching { isDeviceOwner }.getOrDefault(false)
        SecureLog.i(TAG, "applyBaseLoanSecurity: isDeviceOwner=$owner, isAdminActive=${isAdminActive}, frpIds=${frpAccountIds.size}")
        if (!owner) {
            SecureLog.w(TAG, "Base loan security REQUIRES Device Owner. Restrictions will NOT apply in admin-only mode.")
            return
        }

        disableUsbDebugging()
        setInstallAndAppControlRestrictions()
        setTimeTrustPolicy()
        setStayOnWhilePluggedIn()
        setPasswordQuality()
        setMaximumTimeToLock(30_000L)
        grantOperationalPermissions()
        applyFactoryResetProtection(frpAccountIds)
        SecureLog.i(TAG, "applyBaseLoanSecurity: all restrictions applied")
    }

    fun enforceLock(frpAccountIds: List<String> = emptyList()) {
        if (!isAdminActive) {
            SecureLog.w(TAG, "enforceLock requested but device admin is not active.")
            return
        }
        applyBaseLoanSecurity(frpAccountIds)
        enableLockHomePinning()
        blockScreenCapture()
        hardenKeyguard()
        setPermittedInputMethods()
        runCatching { dpm.lockNow() }
            .onFailure { SecureLog.w(TAG, "lockNow() denied: ${it.message}") }
    }

    /**
     * Pins LockHomeActivity (directBootAware alias of LockTaskActivity) as the
     * persistent HOME launcher while the device is locked. Eliminates the ~1 min
     * force-restart (Power + Vol Down) window before BOOT_COMPLETED fires.
     */
    fun enableLockHomePinning() {
        if (!isDeviceOwner) return
        runCatching {
            val lockHome = ComponentName(appContext.packageName, LOCK_HOME_ACTIVITY)
            appContext.packageManager.setComponentEnabledSetting(
                lockHome,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            val filter = IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addCategory(Intent.CATEGORY_DEFAULT)
            }
            dpm.addPersistentPreferredActivity(admin, filter, lockHome)
            SecureLog.i(TAG, "Persistent lock home pinning enabled")
        }.onFailure { SecureLog.w(TAG, "enableLockHomePinning failed: ${it.message}") }
    }

    /**
     * Restores the normal OEM launcher when the device is unlocked or released.
     */
    fun clearLockHomePinning() {
        runCatching {
            if (isDeviceOwner) {
                dpm.clearPackagePersistentPreferredActivities(admin, appContext.packageName)
            }
            val lockHome = ComponentName(appContext.packageName, LOCK_HOME_ACTIVITY)
            appContext.packageManager.setComponentEnabledSetting(
                lockHome,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }.onFailure { SecureLog.w(TAG, "clearLockHomePinning failed: ${it.message}") }
    }

    /**
     * Clears only lock-screen/kiosk hardening after a customer comes current.
     * Do NOT clear base loan restrictions here; the phone is still financed until
     * the server sends releaseApproved=true.
     */
    fun releaseRestrictions() {
        clearLockHomePinning()
        if (!isAdminActive) return
        allowScreenCapture()
        clearPermittedInputMethods()
    }

    /**
     * Final loan-settlement path. The DPC is intentionally allowed to remove its
     * own management state after the server approves release, so the customer can
     * uninstall Touch Base without a factory reset.
     */
    fun releaseManagementForPaidLoan(): Boolean {
        if (!isAdminActive) return true
        releaseRestrictions()
        if (isDeviceOwner) {
            clearBaseLoanSecurityForRelease()
            runCatching { dpm.setLockTaskPackages(admin, emptyArray()) }
                .onFailure { SecureLog.w(TAG, "Clearing lock-task packages denied: ${it.message}") }
            @Suppress("DEPRECATION")
            runCatching { dpm.clearDeviceOwnerApp(appContext.packageName) }
                .onFailure { SecureLog.e(TAG, "clearDeviceOwnerApp failed", it) }
        }
        if (runCatching { dpm.isAdminActive(admin) }.getOrDefault(false)) {
            runCatching { dpm.removeActiveAdmin(admin) }
                .onFailure { SecureLog.e(TAG, "removeActiveAdmin failed", it) }
        }
        return !runCatching { dpm.isDeviceOwnerApp(appContext.packageName) || dpm.isAdminActive(admin) }.getOrDefault(true)
    }

    /**
     * Enters a restricted financed-device experience while still allowing the
     * customer to open the system internet panel and the emergency dialer.
     * Only those system packages are added to the lock-task allowlist.
     */
    fun startLockTask(activity: Activity) {
        if (!isDeviceOwner) {
            SecureLog.w(TAG, "startLockTask requires device owner privilege")
            return
        }
        runCatching {
            val packages = baseLockTaskPackages()
            dpm.setLockTaskPackages(admin, packages.toTypedArray())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                var features = DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    // Restore the long-press power menu (Power off / Restart) inside
                    // lock task, which Samsung otherwise swallows during kiosk pinning.
                    features = features or DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS
                }
                dpm.setLockTaskFeatures(admin, features)
            }
            activity.startLockTask()
            SecureLog.i(TAG, "Lock task started with allowlist=$packages")
        }.onFailure { SecureLog.w(TAG, "startLockTask failed: ${it.message}") }
    }

    fun stopLockTask(activity: Activity) {
        if (!isDeviceOwner) {
            activity.finish()
            return
        }
        runCatching { activity.stopLockTask() }
            .onFailure { SecureLog.w(TAG, "stopLockTask failed: ${it.message}") }
        activity.finish()
    }

    private fun baseLockTaskPackages(): LinkedHashSet<String> {
        val packages = linkedSetOf(
            appContext.packageName,
            SETTINGS_PACKAGE,
            "com.samsung.android.dialer",
            "com.samsung.android.emergency",
            "com.samsung.android.incallui",
            "com.google.android.dialer",
            "com.android.dialer",
            "com.android.emergency",
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.samsung.android.packageinstaller"
        )
        defaultDialerPackage()?.let(packages::add)
        return packages
    }

    fun allowLockTaskPackages(vararg extraPackages: String) {
        if (!isDeviceOwner) return
        runCatching {
            val packages = baseLockTaskPackages()
            packages.addAll(extraPackages.filter { it.isNotBlank() })
            dpm.setLockTaskPackages(admin, packages.toTypedArray())
        }.onFailure { SecureLog.w(TAG, "allowLockTaskPackages failed: ${it.message}") }
    }

    /** Opens only Android's connectivity panel/settings while the app is locked. */
    fun openInternetSettings(activity: Activity): Boolean {
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))
            }
            add(Intent(Settings.ACTION_WIRELESS_SETTINGS))
            add(Intent(Settings.ACTION_WIFI_SETTINGS))
        }
        for (intent in intents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent.resolveActivity(appContext.packageManager) != null) {
                val launched = runCatching { activity.startActivity(intent); true }
                    .onFailure { SecureLog.w(TAG, "Opening internet settings failed: ${it.message}") }
                    .getOrDefault(false)
                if (launched) return true
            }
        }
        return false
    }

    /** Opens the platform emergency dialer without granting normal phone access. */
    fun openEmergencyDialer(activity: Activity, number: String = EMERGENCY_NUMBER): Boolean {
        val uri = Uri.parse("tel:$number")
        val candidates = listOf(
            Intent(Intent.ACTION_DIAL, uri),
            Intent(Intent.ACTION_CALL, uri)
        )
        val allowlist = baseLockTaskPackages()

        for (intent in candidates) {
            val matches = runCatching { activity.packageManager.queryIntentActivities(intent, 0) }
                .getOrDefault(emptyList())
            for (resolveInfo in matches) {
                val info = resolveInfo.activityInfo ?: continue
                val pkg = info.packageName ?: continue
                allowlist.add(pkg)
                allowLockTaskPackages(pkg)
                val targeted = Intent(intent).setComponent(ComponentName(pkg, info.name))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val launched = runCatching { activity.startActivity(targeted); true }
                    .onFailure { SecureLog.w(TAG, "Emergency dialer launch $pkg failed: ${it.message}") }
                    .getOrDefault(false)
                if (launched) return true
            }
        }
        allowLockTaskPackages()
        val fallback = Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { activity.startActivity(fallback); true }
            .onFailure { SecureLog.w(TAG, "Emergency dialer failed: ${it.message}") }
            .getOrDefault(false)
    }

    private fun defaultDialerPackage(): String? {
        val telecom = appContext.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        return runCatching { telecom?.defaultDialerPackage }
            .onFailure { SecureLog.w(TAG, "Unable to resolve default dialer: ${it.message}") }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    fun hideApp(packageName: String) {
        if (!isDeviceOwner) {
            SecureLog.i(TAG, "hideApp requires device owner â€” skipping")
            return
        }
        runCatching { dpm.setApplicationHidden(admin, packageName, true) }
            .onFailure { SecureLog.w(TAG, "hideApp($packageName) denied: ${it.message}") }
    }

    fun unhideApp(packageName: String) {
        if (!isDeviceOwner) return
        runCatching { dpm.setApplicationHidden(admin, packageName, false) }
            .onFailure { SecureLog.w(TAG, "unhideApp($packageName) denied: ${it.message}") }
    }

    fun enableSystemApp(packageName: String) {
        if (!isDeviceOwner) return
        runCatching { dpm.enableSystemApp(admin, packageName) }
            .onFailure { SecureLog.w(TAG, "enableSystemApp($packageName) denied: ${it.message}") }
    }

    fun setStayOnWhilePluggedIn() {
        if (!isDeviceOwner) return
        runCatching {
            dpm.setGlobalSetting(
                admin,
                Settings.Global.STAY_ON_WHILE_PLUGGED_IN,
                "3"
            )
        }.onFailure { SecureLog.w(TAG, "setStayOnWhilePluggedIn denied: ${it.message}") }
    }

    fun disableCamera() {
        runCatching { dpm.setCameraDisabled(admin, true) }
            .onFailure { SecureLog.w(TAG, "disableCamera denied: ${it.message}") }
    }

    fun enableCamera() {
        runCatching { dpm.setCameraDisabled(admin, false) }
            .onFailure { SecureLog.w(TAG, "enableCamera denied: ${it.message}") }
    }

    fun setMaximumTimeToLock(timeoutMs: Long) {
        if (!isAdminActive) return
        runCatching { dpm.setMaximumTimeToLock(admin, timeoutMs) }
            .onFailure { SecureLog.w(TAG, "setMaximumTimeToLock denied: ${it.message}") }
    }

    fun setPasswordQuality() {
        if (!isAdminActive) return
        runCatching {
            dpm.setPasswordQuality(admin, DevicePolicyManager.PASSWORD_QUALITY_UNSPECIFIED)
        }.onFailure { SecureLog.w(TAG, "setPasswordQuality denied: ${it.message}") }
    }

    private fun disableUsbDebugging() {
        if (!isDeviceOwner) {
            SecureLog.i(TAG, "Not device owner â€” skipping ADB lockdown (admin-only mode).")
            return
        }
        runCatching {
            dpm.setGlobalSetting(admin, Settings.Global.ADB_ENABLED, "0")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                dpm.addUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES)
                dpm.addUserRestriction(admin, UserManager.DISALLOW_FACTORY_RESET)
                dpm.addUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
                dpm.addUserRestriction(admin, UserManager.DISALLOW_ADD_USER)
                dpm.addUserRestriction(admin, UserManager.DISALLOW_USB_FILE_TRANSFER)
            }
        }.onFailure { SecureLog.w(TAG, "Disabling USB debugging denied: ${it.message}") }
    }

    private fun setInstallAndAppControlRestrictions() {
        if (!isDeviceOwner) return
        runCatching {
            // Do not block APK updates. Dealer technicians update Touch Base using
            // the signed APK over USB/Downloads when Play Protect or QR provisioning
            // is unavailable. Uninstall, factory reset and debugging restrictions
            // below still protect the financed device.
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
            // Allow customers to add Google accounts and uninstall/update apps
            // (WhatsApp, TikTok, etc.) â€” required for the Ghana market per client.
            // DISALLOW_APPS_CONTROL and DISALLOW_MODIFY_ACCOUNTS intentionally
            // NOT set. DISALLOW_CONFIG_CREDENTIALS is set: sign-in to personal
            // Google accounts is handled through the dedicated dealer-assisted
            // flow instead, and blocking credential configuration protects the
            // financed device from tampering.
            dpm.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_CREDENTIALS)
            dpm.addUserRestriction(admin, UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA)
            // Keep the package installer available for signed dealer APK updates.
            // Do not set INSTALL_NON_MARKET_APPS=0; that setting blocks the manual
            // update path on Samsung file manager/package installer.
        }.onFailure { SecureLog.w(TAG, "App/install restrictions denied: ${it.message}") }
    }

    @Suppress("DEPRECATION")
    private fun setTimeTrustPolicy() {
        if (!isDeviceOwner) return
        runCatching { dpm.setAutoTimeRequired(admin, true) }
            .onFailure { SecureLog.w(TAG, "setAutoTimeRequired denied: ${it.message}") }
        runCatching { dpm.setGlobalSetting(admin, Settings.Global.AUTO_TIME, "1") }
        runCatching { dpm.setGlobalSetting(admin, Settings.Global.AUTO_TIME_ZONE, "1") }
    }


    private fun grantOperationalPermissions() {
        if (!isDeviceOwner || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val permissions = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        permissions.forEach { permission ->
            runCatching {
                dpm.setPermissionGrantState(
                    admin,
                    appContext.packageName,
                    permission,
                    DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
                )
            }.onFailure { SecureLog.w(TAG, "Granting $permission denied: ${it.message}") }
        }
    }

    private fun applyFactoryResetProtection(frpAccountIds: List<String>) {
        if (!isDeviceOwner || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val cleanIds = frpAccountIds.map { it.trim() }
            .filter { it.matches(Regex("^[0-9]{6,32}$")) }
            .distinct()
        runCatching {
            val policy = FactoryResetProtectionPolicy.Builder()
                .setFactoryResetProtectionAccounts(cleanIds)
                .setFactoryResetProtectionEnabled(cleanIds.isNotEmpty())
                .build()
            dpm.setFactoryResetProtectionPolicy(admin, policy)
            SecureLog.i(TAG, "EFRP policy applied: ${cleanIds.size} account(s)")
        }.onFailure { SecureLog.w(TAG, "Setting EFRP policy denied: ${it.message}") }
    }

    private fun clearBaseLoanSecurityForRelease() {
        if (!isDeviceOwner) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                dpm.setFactoryResetProtectionPolicy(admin, null)
            }
        }.onFailure { SecureLog.w(TAG, "Clearing EFRP policy denied: ${it.message}") }

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                dpm.clearUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES)
                dpm.clearUserRestriction(admin, UserManager.DISALLOW_FACTORY_RESET)
                dpm.clearUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
                dpm.clearUserRestriction(admin, UserManager.DISALLOW_ADD_USER)
                dpm.clearUserRestriction(admin, UserManager.DISALLOW_USB_FILE_TRANSFER)
            }
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_UNINSTALL_APPS)
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_APPS_CONTROL)
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_MODIFY_ACCOUNTS)
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_CREDENTIALS)
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
            }
        }.onFailure { SecureLog.w(TAG, "Clearing base restrictions denied: ${it.message}") }
    }

    private fun blockScreenCapture() {
        if (!isAdminActive) return
        runCatching { dpm.setScreenCaptureDisabled(admin, true) }
            .onFailure { SecureLog.w(TAG, "blockScreenCapture denied: ${it.message}") }
    }

    private fun allowScreenCapture() {
        if (!isAdminActive) return
        runCatching { dpm.setScreenCaptureDisabled(admin, false) }
            .onFailure { SecureLog.w(TAG, "allowScreenCapture denied: ${it.message}") }
    }

    private fun hardenKeyguard() {
        runCatching {
            dpm.setKeyguardDisabledFeatures(
                admin,
                DevicePolicyManager.KEYGUARD_DISABLE_TRUST_AGENTS or
                    DevicePolicyManager.KEYGUARD_DISABLE_FINGERPRINT
            )
        }.onFailure { SecureLog.w(TAG, "Hardening keyguard denied: ${it.message}") }
    }

    private fun setPermittedInputMethods() {
        if (!isDeviceOwner) return
        runCatching {
            val safeInputMethods = setOf(
                "com.google.android.inputmethod.latin",
                "com.android.inputmethod.latin",
                "com.samsung.android.honeyboard",
                "com.sec.android.inputmethod",
                "com.touchtype.swiftkey",
                "com.ghisler.android.quickkeyboard"
            )
            dpm.setPermittedInputMethods(admin, safeInputMethods.toList())
        }.onFailure { SecureLog.w(TAG, "setPermittedInputMethods denied: ${it.message}") }
    }

    private fun clearPermittedInputMethods() {
        if (!isDeviceOwner) return
        runCatching { dpm.setPermittedInputMethods(admin, null as List<String>?) }
            .onFailure { SecureLog.w(TAG, "clearPermittedInputMethods denied: ${it.message}") }
    }

    companion object {
        private const val TAG = "SecurePayDPC"
        private const val SETTINGS_PACKAGE = "com.android.settings"
        private const val EMERGENCY_NUMBER = "112"
        private const val LOCK_HOME_ACTIVITY = "com.touchbase.user.ui.lock.LockHomeActivity"
    }
}
