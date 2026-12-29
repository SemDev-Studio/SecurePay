package com.touchbase.user.data.repository

import com.touchbase.user.util.SecureLog
import com.touchbase.user.data.model.AccountResponse
import com.touchbase.user.data.model.ActivateResponse
import com.touchbase.user.data.model.DeviceCheckResponse
import com.touchbase.user.data.model.CustomerLoginRequest
import com.touchbase.user.data.model.InitializePaystackRequest
import com.touchbase.user.data.model.InitializePaystackResponse
import com.touchbase.user.data.model.LoanAccount
import com.touchbase.user.data.model.PaymentEntry
import com.touchbase.user.data.model.SubmitOtpRequest
import com.touchbase.user.data.model.SubmitOtpResponse
import com.touchbase.user.data.model.VerifyPaystackResponse
import com.touchbase.user.data.remote.DeviceTokenManager
import com.touchbase.user.data.remote.SecurePayApi
import com.touchbase.user.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import retrofit2.HttpException

class DeviceRepository(
    private var api: SecurePayApi,
    private val tokenManager: DeviceTokenManager
) {

    private val _account = MutableStateFlow<LoanAccount?>(null)
    val account: StateFlow<LoanAccount?> = _account.asStateFlow()

    private val _isRegistered = MutableStateFlow(tokenManager.isRegistered)
    val isRegistered: StateFlow<Boolean> = _isRegistered.asStateFlow()

    private val _emergencyRelease = MutableStateFlow(tokenManager.cachedEmergencyReleaseApproved)
    val emergencyRelease: StateFlow<Boolean> = _emergencyRelease.asStateFlow()

    private val _payments = MutableStateFlow<List<PaymentEntry>>(emptyList())
    val payments: StateFlow<List<PaymentEntry>> = _payments.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    val cachedNextPaymentDue: Long get() = tokenManager.cachedNextPaymentDue
    val cachedLockedByDealer: Boolean get() = tokenManager.cachedLockedByDealer
    val cachedReleaseApproved: Boolean get() = tokenManager.cachedReleaseApproved
    val cachedEmergencyReleaseApproved: Boolean get() = tokenManager.cachedEmergencyReleaseApproved

    val trustedTime: Long
        get() = tokenManager.getTrustedTimeMillis()

    private fun Throwable.userMessage(): String {
        if (this is HttpException) {
            val body = runCatching { response()?.errorBody()?.string() }.getOrNull().orEmpty()
            val message = Regex("\"(?:error|message)\"\\s*:\\s*\"([^\"]+)\"")
                .find(body)?.groupValues?.getOrNull(1)
            if (!message.isNullOrBlank()) return message
            return "Request failed (${code()})"
        }
        return message ?: "Unable to contact the server"
    }

    suspend fun checkAndRegister(imei: String): Result<DeviceCheckResponse> = withContext(Dispatchers.IO) {
        try {
            val requestTime = System.currentTimeMillis()
            val response = api.deviceCheck(imei, tokenManager.accountId)
            updateServerTimeOffset(requestTime, response.serverTime)
            tokenManager.saveSecurityPolicy(response.securityPolicy)
            if (response.enrolled && response.account != null) {
                val recoveredSecret = response.apiSecret.ifBlank { tokenManager.apiSecret.orEmpty() }.ifBlank { null }
                tokenManager.saveDevice(response.account.id, imei, recoveredSecret)
                tokenManager.saveSecurityPolicy(response.securityPolicy)
                if (!recoveredSecret.isNullOrBlank()) {
                    api = com.touchbase.user.data.remote.ApiModule.provideApi(recoveredSecret, response.account.id)
                }
                tokenManager.saveCachedStatus(
                    nextPaymentDue = response.account.nextPaymentDue,
                    lockedByDealer = response.account.status.equals("LOCKED", ignoreCase = true) || response.account.status.equals("STOLEN", ignoreCase = true),
                    releaseApproved = response.account.releaseApproved,
                    isStolen = response.account.isStolen
                )
                _isRegistered.value = true
                if (!recoveredSecret.isNullOrBlank()) {
                    refresh()
                }
            }
            Result.success(response)
        } catch (e: Exception) {
            SecureLog.e(TAG, "deviceCheck failed", e)
            Result.failure(e)
        }
    }

    suspend fun activate(
        activationCode: String,
        provisioningToken: String,
        expectedImei: String
    ): Result<ActivateResponse> = withContext(Dispatchers.IO) {
        try {
            val requestTime = System.currentTimeMillis()
            val response = api.activate(
                mapOf(
                    "activationCode" to activationCode,
                    "provisioningToken" to provisioningToken,
                    "imei" to expectedImei
                )
            )
            updateServerTimeOffset(requestTime, response.serverTime)
            if (response.activated && response.account != null) {
                val imei = response.imei.ifBlank { response.device?.imei.orEmpty() }
                tokenManager.saveDevice(response.account.id, imei, response.apiSecret.ifBlank { null })
                tokenManager.saveSecurityPolicy(response.securityPolicy)
                if (response.apiSecret.isNotBlank()) {
                    api = com.touchbase.user.data.remote.ApiModule.provideApi(response.apiSecret, response.account.id)
                }
                _isRegistered.value = true
                refresh()
            }
            Result.success(response)
        } catch (e: Exception) {
            SecureLog.e(TAG, "activate failed", e)
            Result.failure(e)
        }
    }


    suspend fun customerLogin(
        accountNumber: String,
        pin: String,
        expectedImei: String
    ): Result<ActivateResponse> = withContext(Dispatchers.IO) {
        try {
            val requestTime = System.currentTimeMillis()
            val response = api.customerLogin(
                CustomerLoginRequest(
                    accountNumber = accountNumber.filter(Char::isDigit),
                    pin = pin.filter(Char::isDigit),
                    imei = expectedImei.filter(Char::isDigit)
                )
            )
            updateServerTimeOffset(requestTime, response.serverTime)
            if (response.activated && response.account != null) {
                val imei = response.imei.ifBlank { response.device?.imei.orEmpty() }
                tokenManager.saveDevice(response.account.id, imei, response.apiSecret.ifBlank { null })
                tokenManager.saveSecurityPolicy(response.securityPolicy)
                if (response.apiSecret.isNotBlank()) {
                    api = com.touchbase.user.data.remote.ApiModule.provideApi(response.apiSecret, response.account.id)
                }
                _isRegistered.value = true
                refresh()
            }
            Result.success(response)
        } catch (e: Exception) {
            SecureLog.w(TAG, "customer login failed: ${e.message}")
            Result.failure(IllegalStateException(e.userMessage()))
        }
    }

    suspend fun reportProvisioned(token: String, imei: String?): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val body = linkedMapOf("token" to token)
            if (!imei.isNullOrBlank()) body["imei"] = imei
            val response = api.reportProvisioned(body)
            if (!response.isSuccessful) {
                throw IllegalStateException("Provisioning report failed with HTTP ${response.code()}")
            }
            Result.success(Unit)
        } catch (e: Exception) {
            SecureLog.e(TAG, "reportProvisioned failed", e)
            Result.failure(e)
        }
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val accountId = tokenManager.accountId ?: return@withContext
        val imei = tokenManager.imei ?: return@withContext
        _isLoading.value = true
        try {
            ensurePerDeviceApi(accountId, imei)
            val requestTime = System.currentTimeMillis()
            val response = api.getAccount(accountId, imei)
            updateServerTimeOffset(requestTime, response.serverTime)
            val account = response.toLoanAccount()
            _account.value = account
            tokenManager.saveSecurityPolicy(response.securityPolicy)
            tokenManager.saveCachedStatus(
                account.nextPaymentDueEpochMillis,
                account.lockedByDealer,
                account.releaseApproved,
                account.isStolen
            )
            _error.value = null
        } catch (e: Exception) {
            SecureLog.e(TAG, "refresh failed", e)
            runCatching { checkEmergencyRelease() }
            _error.value = e.message ?: "Failed to refresh account"
        } finally {
            _isLoading.value = false
        }
    }

    suspend fun refreshPayments() = withContext(Dispatchers.IO) {
        val accountId = tokenManager.accountId ?: return@withContext
        val imei = tokenManager.imei ?: return@withContext
        try {
            ensurePerDeviceApi(accountId, imei)
            val requestTime = System.currentTimeMillis()
            val response = api.getPayments(accountId, imei)
            _payments.value = response.payments
            updateServerTimeOffset(requestTime, response.serverTime)
        } catch (e: Exception) {
            SecureLog.e(TAG, "refreshPayments failed", e)
        }
    }

    suspend fun heartbeat(): Result<LoanAccount?> = withContext(Dispatchers.IO) {
        val accountId = tokenManager.accountId ?: return@withContext Result.failure(IllegalStateException("Not registered"))
        val imei = tokenManager.imei ?: return@withContext Result.failure(IllegalStateException("No IMEI"))
        try {
            ensurePerDeviceApi(accountId, imei)
            val requestTime = System.currentTimeMillis()
            val response = api.deviceHeartbeat(mapOf("imei" to imei, "accountId" to accountId))
            updateServerTimeOffset(requestTime, response.serverTime)
            tokenManager.saveSecurityPolicy(response.securityPolicy)
            if (response.enrolled && response.account != null) {
                refresh()
            }
            Result.success(_account.value)
        } catch (e: Exception) {
            SecureLog.e(TAG, "heartbeat failed", e)
            if (e is HttpException && e.code() == 401 && BuildConfig.HMAC_SECRET.isNotBlank()) {
                val globalResult = runCatching {
                    val globalApi = com.touchbase.user.data.remote.ApiModule.provideApi(BuildConfig.HMAC_SECRET, imei)
                    val retryTime = System.currentTimeMillis()
                    val response = globalApi.deviceHeartbeat(mapOf("imei" to imei, "accountId" to accountId))
                    updateServerTimeOffset(retryTime, response.serverTime)
                    tokenManager.saveSecurityPolicy(response.securityPolicy)
                    if (response.emergencyRelease) {
                        tokenManager.saveEmergencyReleaseApproved(true)
                        _emergencyRelease.value = true
                    }
                    if (response.enrolled && response.account != null) {
                        val recoveredSecret = response.apiSecret.ifBlank { tokenManager.apiSecret.orEmpty() }.ifBlank { null }
                        if (!recoveredSecret.isNullOrBlank()) {
                            tokenManager.saveDevice(response.account.id, imei, recoveredSecret)
                            api = com.touchbase.user.data.remote.ApiModule.provideApi(recoveredSecret, response.account.id)
                        }
                        runCatching { refresh() }
                    }
                    response
                }
                if (globalResult.isSuccess) return@withContext Result.success(_account.value)
            }
            val emergency = checkEmergencyRelease().getOrDefault(false)
            if (emergency) Result.success(_account.value) else Result.failure(e)
        }
    }

    suspend fun checkEmergencyRelease(): Result<Boolean> = withContext(Dispatchers.IO) {
        val accountId = tokenManager.accountId ?: return@withContext Result.failure(IllegalStateException("Not registered"))
        val imei = tokenManager.imei ?: return@withContext Result.failure(IllegalStateException("No IMEI"))
        try {
            val globalApi = com.touchbase.user.data.remote.ApiModule.provideApi(BuildConfig.HMAC_SECRET, imei)
            val requestTime = System.currentTimeMillis()
            val response = globalApi.deviceCheck(imei, accountId)
            updateServerTimeOffset(requestTime, response.serverTime)
            val approved = !response.enrolled && response.emergencyRelease
            if (approved) {
                tokenManager.saveEmergencyReleaseApproved(true)
                _emergencyRelease.value = true
            }
            Result.success(approved)
        } catch (e: Exception) {
            SecureLog.e(TAG, "emergency release check failed", e)
            Result.failure(e)
        }
    }

    suspend fun reportEmergencyReleaseComplete(): Result<Unit> = withContext(Dispatchers.IO) {
        val accountId = tokenManager.accountId ?: return@withContext Result.failure(IllegalStateException("Not registered"))
        val imei = tokenManager.imei ?: return@withContext Result.failure(IllegalStateException("No IMEI"))
        try {
            val globalApi = com.touchbase.user.data.remote.ApiModule.provideApi(BuildConfig.HMAC_SECRET, imei)
            val requestTime = System.currentTimeMillis()
            val response = globalApi.emergencyRelease(mapOf("accountId" to accountId, "imei" to imei))
            updateServerTimeOffset(requestTime, response.serverTime)
            // Keep cachedEmergencyReleaseApproved=true until the app is uninstalled
            // so MainActivity opens EmergencyReleaseScreen with the Uninstall button
            // instead of NotProvisionedScreen after Device Owner is cleared.
            tokenManager.saveEmergencyReleaseApproved(true)
            _emergencyRelease.value = true
            Result.success(Unit)
        } catch (e: Exception) {
            SecureLog.e(TAG, "emergency release completion failed", e)
            Result.failure(e)
        }
    }

    suspend fun reportReleaseComplete(): Result<Unit> = withContext(Dispatchers.IO) {
        val accountId = tokenManager.accountId ?: return@withContext Result.failure(IllegalStateException("Not registered"))
        val imei = tokenManager.imei ?: return@withContext Result.failure(IllegalStateException("No IMEI"))
        try {
            ensurePerDeviceApi(accountId, imei)
            val requestTime = System.currentTimeMillis()
            val response = api.releaseComplete(mapOf("accountId" to accountId, "imei" to imei))
            updateServerTimeOffset(requestTime, response.serverTime)
            Result.success(Unit)
        } catch (e: Exception) {
            SecureLog.e(TAG, "releaseComplete failed", e)
            Result.failure(e)
        }
    }

    suspend fun checkForAppUpdate(): Result<com.touchbase.user.data.model.AppUpdateResponse> = withContext(Dispatchers.IO) {
        val accountId = tokenManager.accountId.orEmpty()
        val imei = tokenManager.imei.orEmpty()
        try {
            ensurePerDeviceApi(accountId, imei)
            val requestTime = System.currentTimeMillis()
            val response = api.appUpdate(
                BuildConfig.VERSION_CODE,
                accountId,
                imei
            )
            updateServerTimeOffset(requestTime, response.serverTime)
            Result.success(response)
        } catch (e: Exception) {
            // If per-device HMAC was rejected (e.g. account deleted on server),
            // retry with bootstrap HMAC so deleted-account phones can still pull OTA fixes.
            if (e is HttpException && e.code() == 401 && BuildConfig.HMAC_SECRET.isNotBlank()) {
                return@withContext runCatching {
                    val globalApi = com.touchbase.user.data.remote.ApiModule.provideApi(BuildConfig.HMAC_SECRET, imei)
                    val requestTime = System.currentTimeMillis()
                    val response = globalApi.appUpdate(BuildConfig.VERSION_CODE, "", imei)
                    updateServerTimeOffset(requestTime, response.serverTime)
                    response
                }
            }
            SecureLog.e(TAG, "appUpdate check failed", e)
            Result.failure(e)
        }
    }

    private suspend fun ensurePerDeviceApi(accountId: String, imei: String): Boolean {
        val existingSecret = tokenManager.apiSecret
        if (!existingSecret.isNullOrBlank()) {
            api = com.touchbase.user.data.remote.ApiModule.provideApi(existingSecret, accountId)
            return true
        }
        SecureLog.w(TAG, "Per-device credential is missing for $imei; use activation recovery or reprovision the phone")
        return false
    }

    private fun updateServerTimeOffset(requestSentAt: Long, serverTime: Long) {
        if (serverTime <= 0L) return
        val receivedAt = System.currentTimeMillis()
        val halfRoundTrip = ((receivedAt - requestSentAt).coerceAtLeast(0L)) / 2L
        val estimatedServerAtReceipt = serverTime + halfRoundTrip
        tokenManager.saveServerTimeOffset(estimatedServerAtReceipt - receivedAt)
    }

    // ---- Paystack mobile money --------------------------------------------------

    suspend fun paystackInitialize(
        amountGhs: Double,
        phone: String,
        provider: String,
        idempotencyKey: String? = null
    ): Result<InitializePaystackResponse> = withContext(Dispatchers.IO) {
        val accountId = tokenManager.accountId ?: return@withContext Result.failure(IllegalStateException("Not registered"))
        val imei = tokenManager.imei ?: return@withContext Result.failure(IllegalStateException("No IMEI"))
        try {
            ensurePerDeviceApi(accountId, imei)
            val response = api.paystackInitialize(
                InitializePaystackRequest(
                    accountId = accountId,
                    imei = imei,
                    amount = amountGhs,
                    phone = phone,
                    provider = provider,
                    idempotencyKey = idempotencyKey
                ),
                idempotencyKey
            )
            Result.success(response)
        } catch (e: Exception) {
            SecureLog.e(TAG, "paystackInitialize failed", e)
            Result.failure(IllegalStateException(e.userMessage()))
        }
    }

    suspend fun paystackSubmitOtp(
        reference: String,
        otp: String
    ): Result<SubmitOtpResponse> = withContext(Dispatchers.IO) {
        val accountId = tokenManager.accountId ?: return@withContext Result.failure(IllegalStateException("Not registered"))
        val imei = tokenManager.imei ?: return@withContext Result.failure(IllegalStateException("No IMEI"))
        try {
            ensurePerDeviceApi(accountId, imei)
            val response = api.paystackSubmitOtp(
                SubmitOtpRequest(reference = reference, otp = otp, accountId = accountId, imei = imei)
            )
            Result.success(response)
        } catch (e: Exception) {
            SecureLog.e(TAG, "paystackSubmitOtp failed", e)
            Result.failure(IllegalStateException(e.userMessage()))
        }
    }

    suspend fun paystackVerify(reference: String): Result<VerifyPaystackResponse> = withContext(Dispatchers.IO) {
        val accountId = tokenManager.accountId ?: return@withContext Result.failure(IllegalStateException("Not registered"))
        val imei = tokenManager.imei ?: return@withContext Result.failure(IllegalStateException("No IMEI"))
        try {
            ensurePerDeviceApi(accountId, imei)
            val response = api.paystackVerify(reference = reference, accountId = accountId, imei = imei)
            if (response.applied) {
                // Server returned updated state; patch local account + refresh payments.
                refresh()
                refreshPayments()
            }
            Result.success(response)
        } catch (e: Exception) {
            SecureLog.e(TAG, "paystackVerify failed", e)
            Result.failure(IllegalStateException(e.userMessage()))
        }
    }

    fun clearRegistration() {
        tokenManager.clear()
        _account.value = null
        _isRegistered.value = false
        _emergencyRelease.value = false
        _payments.value = emptyList()
    }

    companion object {
        private const val TAG = "DeviceRepository"
    }
}

fun AccountResponse.toLoanAccount(): LoanAccount = LoanAccount(
    id = id,
    customerName = customerName,
    phoneNumber = phoneNumber,
    imei = imei,
    deviceModel = deviceModel,
    planName = planName,
    totalLoanAmountCents = totalLoanAmount,
    amountPaidCents = amountPaid,
    dailyRateCents = dailyRate,
    termDays = termDays,
    nextPaymentDueEpochMillis = nextPaymentDueEpochMillis,
    lockedByDealer = lockedByDealer == 1 || isStolen,
    currencyCode = currencyCode.ifEmpty { "GHS" },
    releaseApproved = releaseApproved,
    isStolen = isStolen,
    releaseApprovedAt = releaseApprovedAt,
    releasedAt = releasedAt,
    createdAtEpochMillis = createdAt,
    agreementText = agreementText,
    consentAt = consentAt,
    securityPolicy = securityPolicy
)
