package com.touchbase.user.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.touchbase.user.admin.DevicePolicyController
import com.touchbase.user.data.remote.DeviceTokenManager
import com.touchbase.user.util.SecureLog

/**
 * Enforces lock state at every boot / unlock / package-upgrade / clock-change boundary.
 *
 * Eliminates the ~1-minute force-restart bypass window (Power + Vol Down):
 *  - During Direct Boot (LOCKED_BOOT_COMPLETED, before PIN/swipe unlock), reads
 *    the Device-Protected Storage lock mirror and immediately arms persistent
 *    LockHomeActivity pinning + lockNow() + full-screen intent without touching
 *    CE storage or WorkManager.
 *  - On USER_UNLOCKED (fires immediately on unlock, 45–90s before BOOT_COMPLETED
 *    on Samsung/budget Android), enforces lock immediately and starts workers.
 *  - On MY_PACKAGE_REPLACED (after OTA or manual APK upgrade), triggers an
 *    immediate heartbeat so pending emergency releases take effect within seconds.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in HANDLED_ACTIONS) return

        val appContext = context.applicationContext
        val unlocked = DeviceTokenManager.isUserUnlocked(appContext)
        SecureLog.i(TAG, "System event received: action=$action unlocked=$unlocked")

        // Phase 1: Direct Boot (before PIN/swipe unlock).
        // Never touch WorkManager or CE storage here; use DE lock mirror only.
        if (!unlocked) {
            runCatching {
                LockEnforcer.evaluateAndEnforce(appContext, "direct_boot_$action")
            }.onFailure { SecureLog.e(TAG, "Direct Boot lock enforcement failed", it) }
            return
        }

        // Phase 2: User is unlocked — schedule workers + enforce lock state immediately.
        runCatching { HeartbeatWorker.schedule(appContext) }
        runCatching { AppUpdateWorker.schedule(appContext) }
        runCatching { TrackingWorker.schedule(appContext) }
        runCatching { LockWatchdogWorker.schedule(appContext) }
        runCatching { LockDeadlineScheduler.sync(appContext) }

        val policyController = DevicePolicyController(appContext)
        val tokenManager = runCatching { DeviceTokenManager(appContext) }
            .getOrElse { DeviceTokenManager.fallback(appContext) }
        tokenManager.syncDeMirrorIfUnlocked()

        if (!tokenManager.isRegistered) {
            SecureLog.i(TAG, "Device not registered, skipping lock enforcement")
            return
        }

        if (tokenManager.cachedReleaseApproved || tokenManager.cachedEmergencyReleaseApproved) {
            SecureLog.i(TAG, "Release approved, removing management")
            policyController.releaseManagementForPaidLoan()
            LockEnforcer.cancelLockAlert(appContext)
            return
        }

        policyController.applyBaseLoanSecurity(tokenManager.cachedFrpAccountIds)

        // Immediate BAL-compliant lock evaluation + persistent LockHomeActivity pinning.
        LockEnforcer.evaluateAndEnforce(appContext, "boot_$action")

        // Trigger an immediate best-effort sync after reboot or APK update so any
        // server-side unlock or emergency release is picked up right away.
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_USER_UNLOCKED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            runCatching { HeartbeatWorker.runNow(appContext) }
        }
    }

    companion object {
        private const val TAG = "BootReceiver"
        private val HANDLED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_USER_UNLOCKED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.intent.action.QUICKBOOT_POWERON"
        )
    }
}
