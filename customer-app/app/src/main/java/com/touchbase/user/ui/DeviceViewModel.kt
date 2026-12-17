package com.touchbase.user.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.touchbase.user.admin.SecurityChecker
import com.touchbase.user.data.model.DeviceStatus
import com.touchbase.user.data.repository.DeviceRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import com.touchbase.user.domain.RemainingTime

class DeviceViewModel(
    private val repository: DeviceRepository
) : ViewModel() {

    private val ticker: StateFlow<Long> = flow {
        while (true) {
            emit(repository.trustedTime)
            delay(1_000)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = repository.trustedTime
    )

    private val processingPayment = MutableStateFlow(false)
    private val requestingGrace = MutableStateFlow(false)
    private val transientMessage = MutableStateFlow<String?>(null)
    private val securityReport = MutableStateFlow<SecurityChecker.SecurityReport?>(null)

    val securityWarnings: StateFlow<SecurityChecker.SecurityReport?> = securityReport.asStateFlow()

    private val derived: StateFlow<DeviceUiState> = combine(
        repository.account,
        ticker,
        processingPayment,
        requestingGrace,
        transientMessage
    ) { account, now, paying, grace, message ->
        if (account == null) {
            val cachedDue = repository.cachedNextPaymentDue
            val cachedLock = repository.cachedLockedByDealer
            val cachedReleaseApproved = repository.cachedReleaseApproved
            if (cachedDue > 0L && repository.isRegistered.value) {
                val status = DeviceStatus.evaluate(cachedDue, cachedLock, now)
                DeviceUiState(
                    isLoading = false,
                    status = status,
                    remaining = RemainingTime.until(cachedDue, now),
                    isProcessingPayment = paying,
                    isRequestingGrace = grace,
                    message = message,
                    isOffline = true,
                    releaseApproved = cachedReleaseApproved
                )
            } else {
                DeviceUiState(isLoading = true)
            }
        } else {
            val status = DeviceStatus.evaluate(
                account.nextPaymentDueEpochMillis,
                account.lockedByDealer,
                now
            )
            DeviceUiState(
                isLoading = false,
                account = account,
                status = status,
                remaining = RemainingTime.until(account.nextPaymentDueEpochMillis, now),
                isProcessingPayment = paying,
                isRequestingGrace = grace,
                message = message,
                releaseApproved = account.releaseApproved
            )
        }
    }.combine(repository.emergencyRelease) { state, emergencyRelease ->
        state.copy(emergencyRelease = emergencyRelease)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DeviceUiState(isLoading = true)
    )

    val uiState: StateFlow<DeviceUiState> = derived

    init {
        viewModelScope.launch { repository.refresh() }
    }

    fun runSecurityCheck(context: android.content.Context) {
        viewModelScope.launch {
            val report = SecurityChecker.runAllChecks(context)
            securityReport.value = report
        }
    }

    fun refreshStatus() {
        if (processingPayment.value) return
        viewModelScope.launch {
            processingPayment.value = true
            transientMessage.value = null
            runCatching { repository.heartbeat() }
                .onSuccess { transientMessage.value = "Status refreshed." }
                .onFailure { transientMessage.value = "Refresh failed. Please retry." }
            processingPayment.value = false
        }
    }

    fun requestGraceWindow() {
        if (requestingGrace.value) return
        viewModelScope.launch {
            requestingGrace.value = true
            runCatching { repository.heartbeat() }
                .onSuccess { transientMessage.value = "Syncing with server…" }
                .onFailure { transientMessage.value = "Request failed. Please retry." }
            requestingGrace.value = false
        }
    }

    fun consumeMessage() {
        transientMessage.value = null
    }

    class Factory(
        private val repository: DeviceRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(DeviceViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return DeviceViewModel(repository) as T
        }
    }
}
