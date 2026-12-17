package com.touchbase.user.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.touchbase.user.admin.DevicePolicyController
import com.touchbase.user.data.model.DeviceStatus
import com.touchbase.user.data.remote.DeviceTokenManager
import com.touchbase.user.ui.lock.LockTaskActivity
import com.touchbase.user.util.SecureLog

/**
 * Single source of truth for enforcing an overdue/dealer lock.
 *
 * Works both during Direct Boot (via Device-Protected storage mirror) and after
 * user unlock. Applies DPM hardening + persistent lock home pinning (eliminating
 * the force-restart boot window), direct activity launch, and BAL-compliant
 * full-screen intent notification.
 */
object LockEnforcer {

    private const val TAG = "LockEnforcer"
    const val LOCK_CHANNEL_ID = "securepay_lock_alert"
    private const val LOCK_NOTIFICATION_ID = 41001

    /**
     * Evaluates the locally cached financing state and enforces a lock if the
     * deadline has passed or a dealer/stolen lock is cached. Never touches the
     * network. Returns the evaluated status, or null when there is nothing
     * cached to evaluate yet.
     */
    fun evaluateAndEnforce(context: Context, source: String): DeviceStatus? {
        val tokenManager = runCatching { DeviceTokenManager(context) }.getOrNull()
            ?: runCatching { DeviceTokenManager.fallback(context) }.getOrNull()
            ?: return null

        if (!tokenManager.isRegistered) return null

        // Keep DE lock mirror populated whenever CE storage is accessible.
        tokenManager.syncDeMirrorIfUnlocked()

        if (tokenManager.cachedReleaseApproved || tokenManager.cachedEmergencyReleaseApproved) {
            runCatching { DevicePolicyController(context).releaseRestrictions() }
            cancelLockAlert(context)
            return DeviceStatus.ACTIVE
        }

        val due = tokenManager.cachedNextPaymentDue
        val lockedByDealer = tokenManager.cachedLockedByDealer
        val stolen = tokenManager.cachedIsStolen

        if (due <= 0L && !lockedByDealer && !stolen) {
            SecureLog.w(TAG, "[$source] No cached payment deadline yet; skipping evaluation")
            return null
        }

        val trustedNow = tokenManager.getTrustedTimeMillis()
        var status = if (lockedByDealer || stolen) {
            DeviceStatus.LOCKED
        } else {
            DeviceStatus.evaluate(due, false, trustedNow)
        }
        if (stolen) status = DeviceStatus.LOCKED

        if (status == DeviceStatus.LOCKED) {
            enforceNow(
                context = context,
                source = source,
                frpAccountIds = tokenManager.cachedFrpAccountIds,
                stolen = stolen,
                accountId = tokenManager.accountId
            )
        } else {
            // A payment caught up before the deadline: drop stale alert and home pinning.
            runCatching { DevicePolicyController(context).releaseRestrictions() }
            cancelLockAlert(context)
        }
        return status
    }

    /**
     * Applies every available lock primitive immediately. Safe to call from
     * any thread/process state (including Direct Boot); each step is
     * individually failure-tolerant.
     */
    fun enforceNow(
        context: Context,
        source: String,
        frpAccountIds: List<String> = emptyList(),
        stolen: Boolean = false,
        accountId: String? = null
    ) {
        SecureLog.w(TAG, "[$source] Enforcing device lock NOW")

        // 1. DPM hardening + persistent LockHomeActivity pinning + lockNow() —
        //    works from background and Direct Boot, no activity needed.
        runCatching { DevicePolicyController(context).enforceLock(frpAccountIds) }
            .onFailure { SecureLog.e(TAG, "enforceLock failed", it) }

        if (stolen && !accountId.isNullOrBlank() && DeviceTokenManager.isUserUnlocked(context)) {
            runCatching { TrackingService.start(context, accountId) }
        }

        // 2. Direct activity start. Works when the app is foreground/recent or
        //    during boot/home transitions; step 3 covers BAL-blocked cases.
        runCatching {
            val direct = Intent(context, LockTaskActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK or
                        Intent.FLAG_ACTIVITY_NO_USER_ACTION
                )
            }
            context.startActivity(direct)
        }.onFailure {
            SecureLog.w(TAG, "Direct lock activity start blocked (background): ${it.message}")
        }

        // 3. Full-screen intent notification — the Android-10+-compliant way to
        //    launch over the keyguard from a background process.
        showLockFullScreenIntent(context)
    }

    private fun showLockFullScreenIntent(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                LOCK_CHANNEL_ID,
                "Payment lock alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Shown when the device locks because a payment is overdue"
                setBypassDnd(true)
                enableVibration(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }

        val lockIntent = Intent(context, LockTaskActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val fullScreenPi = PendingIntent.getActivity(context, 0, lockIntent, piFlags)

        val notification = NotificationCompat.Builder(context, LOCK_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Device locked")
            .setContentText("A scheduled payment is overdue. Open Touch Base to see how to unlock.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreenPi, true)
            .setContentIntent(fullScreenPi)
            .build()

        runCatching { nm.notify(LOCK_NOTIFICATION_ID, notification) }
            .onFailure { SecureLog.w(TAG, "Lock alert notify failed: ${it.message}") }
    }

    fun cancelLockAlert(context: Context) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(LOCK_NOTIFICATION_ID)
        }
    }
}
