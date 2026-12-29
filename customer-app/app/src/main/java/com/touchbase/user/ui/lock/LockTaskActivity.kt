package com.touchbase.user.ui.lock

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.lifecycleScope
import com.touchbase.user.SecurePayApplication
import com.touchbase.user.admin.DevicePolicyController
import com.touchbase.user.data.model.DeviceStatus
import com.touchbase.user.data.remote.DeviceTokenManager
import com.touchbase.user.domain.RemainingTime
import com.touchbase.user.ui.theme.SecurePayTheme
import com.touchbase.user.util.SecureLog
import com.touchbase.user.worker.AppUpdateWorker
import com.touchbase.user.worker.LockEnforcer
import com.touchbase.user.worker.TrackingService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class LockTaskActivity : ComponentActivity() {

    private lateinit var policyController: DevicePolicyController
    private lateinit var repository: com.touchbase.user.data.repository.DeviceRepository

    private val uiState = MutableStateFlow(LockTaskUiState())
    private var isSyncing = false
    private var isCheckingUpdate = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { enableEdgeToEdge() }

        policyController = DevicePolicyController(this)

        val tokenManager = runCatching { DeviceTokenManager(this) }
            .getOrElse { DeviceTokenManager.fallback(this) }

        // Guard: if management was already released (e.g. by HeartbeatWorker) or
        // the device is no longer actually locked, clear LockHomeActivity pinning
        // and exit cleanly so a paid/released user can never be stranded here.
        if (!policyController.isDeviceOwnerApp && !policyController.isAdminActive) {
            SecureLog.i(TAG, "LockTaskActivity launched after management removal — exiting")
            policyController.clearLockHomePinning()
            LockEnforcer.cancelLockAlert(this)
            finish()
            return
        }
        if (tokenManager.cachedReleaseApproved) {
            SecureLog.i(TAG, "LockTaskActivity launched with releaseApproved=true — releasing")
            releaseAndFinish()
            return
        }
        if (tokenManager.isRegistered && !tokenManager.cachedEmergencyReleaseApproved) {
            val due = tokenManager.cachedNextPaymentDue
            val lockedByDealer = tokenManager.cachedLockedByDealer
            val stolen = tokenManager.cachedIsStolen
            if (!lockedByDealer && !stolen && due > 0L) {
                val status = DeviceStatus.evaluate(due, false, tokenManager.getTrustedTimeMillis())
                if (status != DeviceStatus.LOCKED) {
                    SecureLog.i(TAG, "LockTaskActivity launched while status=$status — exiting")
                    releaseAndFinish()
                    return
                }
            }
        }

        SecureLog.w(TAG, "LockTaskActivity created — entering pinned lock mode")
        uiState.value = uiState.value.copy(emergencyRelease = tokenManager.cachedEmergencyReleaseApproved)
        if (tokenManager.cachedIsStolen && !tokenManager.accountId.isNullOrBlank() && DeviceTokenManager.isUserUnlocked(this)) {
            runCatching { TrackingService.start(this, tokenManager.accountId!!) }
        }
        policyController.startLockTask(this)
        policyController.enforceLock(tokenManager.cachedFrpAccountIds)

        val app = application as SecurePayApplication
        repository = app.deviceRepository

        setContent {
            SecurePayTheme {
                val state by uiState.collectAsState()

                val trustedNow = remember { mutableStateOf(repository.trustedTime) }
                LaunchedEffect(Unit) {
                    while (true) {
                        trustedNow.value = repository.trustedTime
                        updateRemaining(repository, trustedNow.value)
                        if (!policyController.isDeviceOwnerApp && !policyController.isAdminActive) {
                            releaseAndFinish()
                            break
                        }
                        delay(1_000)
                    }
                }

                // Automatically check for payment unlock or admin-authorized emergency
                // release on launch and every 30s while locked so devices recover
                // without requiring manual button taps.
                LaunchedEffect(Unit) {
                    while (true) {
                        if (DeviceTokenManager.isUserUnlocked(this@LockTaskActivity)) {
                            runCatching {
                                val repo = (application as SecurePayApplication).deviceRepository
                                val hb = repo.heartbeat()
                                if (hb.isFailure) {
                                    repo.checkEmergencyRelease()
                                }
                            }
                            if (repository.cachedReleaseApproved) {
                                releaseAndFinish()
                                break
                            }
                        }
                        delay(30_000)
                    }
                }

                LaunchedEffect(repository) {
                    repository.account.collectLatest { account ->
                        if (account != null) {
                            val now = repository.trustedTime
                            val status = DeviceStatus.evaluate(
                                account.nextPaymentDueEpochMillis,
                                account.lockedByDealer,
                                now
                            )
                            uiState.value = uiState.value.copy(
                                account = account,
                                remaining = RemainingTime.until(account.nextPaymentDueEpochMillis, now)
                            )
                            if (account.isStolen) {
                                runCatching { TrackingService.start(this@LockTaskActivity, account.id) }
                            } else {
                                runCatching { TrackingService.stop(this@LockTaskActivity) }
                            }
                            if (status != DeviceStatus.LOCKED || account.releaseApproved) {
                                SecureLog.i(TAG, "Status no longer LOCKED — releasing lock")
                                releaseAndFinish()
                            }
                        }
                    }
                }

                LaunchedEffect(repository) {
                    repository.emergencyRelease.collectLatest { approved ->
                        uiState.value = uiState.value.copy(
                            emergencyRelease = approved,
                            message = if (approved) "Emergency release authorized. Tap Emergency release to remove management." else uiState.value.message
                        )
                    }
                }

                LaunchedEffect(Unit) {
                    com.touchbase.user.worker.AppUpdateInstaller.status.collectLatest { status ->
                        uiState.value = uiState.value.copy(updateStatus = status)
                    }
                }

                LockTaskScreen(
                    state = state,
                    onOpenInternet = {
                        val opened = policyController.openInternetSettings(this@LockTaskActivity)
                        if (!opened) uiState.value = uiState.value.copy(message = "Unable to open network settings on this phone.")
                    },
                    onEmergencyCall = {
                        val opened = policyController.openEmergencyDialer(this@LockTaskActivity)
                        if (!opened) uiState.value = uiState.value.copy(message = "Emergency dialer is unavailable on this phone.")
                    },
                    onSync = {
                        if (!isSyncing) {
                            isSyncing = true
                            uiState.value = uiState.value.copy(isSyncing = true, message = "Syncing with server…")
                            lifecycleScope.launch {
                                val repo = (application as SecurePayApplication).deviceRepository
                                val hbResult = repo.heartbeat()
                                if (hbResult.isSuccess) {
                                    val now = repository.trustedTime
                                    updateRemaining(repository, now)
                                    val emergency = repository.cachedEmergencyReleaseApproved
                                    uiState.value = uiState.value.copy(
                                        isSyncing = false,
                                        emergencyRelease = emergency,
                                        message = if (emergency) {
                                            "Emergency release authorized. Tap Emergency release to remove management."
                                        } else {
                                            "Synced. If you've paid, your device will unlock shortly."
                                        }
                                    )
                                } else {
                                    val emergency = repo.checkEmergencyRelease().getOrDefault(false)
                                    uiState.value = uiState.value.copy(
                                        isSyncing = false,
                                        emergencyRelease = emergency || repository.cachedEmergencyReleaseApproved,
                                        message = if (emergency || repository.cachedEmergencyReleaseApproved) {
                                            "Emergency release authorized. Tap Emergency release to remove management."
                                        } else {
                                            "Sync failed. Please check your connection and retry."
                                        }
                                    )
                                }
                                isSyncing = false
                            }
                        }
                    },
                    onEmergencyRelease = {
                        if (!uiState.value.isEmergencyReleasing) {
                            uiState.value = uiState.value.copy(isEmergencyReleasing = true, message = "Removing device management...")
                            lifecycleScope.launch {
                                val completed = (application as SecurePayApplication).deviceRepository.reportEmergencyReleaseComplete().isSuccess
                                if (completed) {
                                    emergencyReleaseAndFinish()
                                } else {
                                    uiState.value = uiState.value.copy(
                                        isEmergencyReleasing = false,
                                        message = "Emergency release could not be confirmed. Check the connection and retry."
                                    )
                                }
                            }
                        }
                    },
                    onCheckForUpdate = {
                        if (!isCheckingUpdate) {
                            isCheckingUpdate = true
                            uiState.value = uiState.value.copy(isCheckingUpdate = true, message = "Checking for app update...")
                            lifecycleScope.launch {
                                val repo = (application as SecurePayApplication).deviceRepository
                                val result = repo.checkForAppUpdate()
                                val message = result.fold(
                                    onSuccess = { update ->
                                        if (!update.available || update.url.isBlank() || update.sha256Base64.isBlank()) {
                                            uiState.value = uiState.value.copy(pendingUpdate = null)
                                            "App is up to date."
                                        } else {
                                            uiState.value = uiState.value.copy(
                                                pendingUpdate = update.versionName ?: "available"
                                            )
                                            "Update ${update.versionName ?: "available"} found."
                                        }
                                    },
                                    onFailure = {
                                        "Update check failed. Check connection and retry."
                                    }
                                )
                                uiState.value = uiState.value.copy(isCheckingUpdate = false, message = message)
                                isCheckingUpdate = false
                            }
                        }
                    },
                    onInstallUpdate = {
                        uiState.value = uiState.value.copy(pendingUpdate = null)
                        AppUpdateWorker.runNow(this@LockTaskActivity)
                    },
                    onDismissUpdate = {
                        uiState.value = uiState.value.copy(pendingUpdate = null)
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!policyController.isDeviceOwnerApp && !policyController.isAdminActive) {
            releaseAndFinish()
        }
    }

    private fun updateRemaining(
        repository: com.touchbase.user.data.repository.DeviceRepository,
        now: Long
    ) {
        val account = repository.account.value
        val due = account?.nextPaymentDueEpochMillis ?: repository.cachedNextPaymentDue
        if (due > 0L) {
            uiState.value = uiState.value.copy(remaining = RemainingTime.until(due, now))
        }
    }

    private fun emergencyReleaseAndFinish() {
        LockEnforcer.cancelLockAlert(this)
        policyController.releaseRestrictions()
        runCatching { policyController.releaseManagementForPaidLoan() }
        policyController.stopLockTask(this)
        runCatching { startActivity(com.touchbase.user.MainActivity.newLaunchIntent(this)) }
        finish()
    }

    private fun releaseAndFinish() {
        LockEnforcer.cancelLockAlert(this)
        policyController.releaseRestrictions()
        policyController.stopLockTask(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        SecureLog.w(TAG, "LockTaskActivity destroyed")
    }

    companion object {
        private const val TAG = "LockTaskActivity"
    }
}
