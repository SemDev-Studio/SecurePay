package com.touchbase.user.data.remote

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.UserManager
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.touchbase.user.data.model.DeviceSecurityPolicy

class DeviceTokenManager private constructor(
    private val prefs: SharedPreferences,
    private val dePrefs: SharedPreferences?,
    private val isEncrypted: Boolean,
    val isDirectBootMode: Boolean
) {

    constructor(context: Context) : this(
        prefs = openPrefs(context),
        dePrefs = openDePrefs(context),
        isEncrypted = prefsEncryptedOk,
        isDirectBootMode = !isUserUnlocked(context)
    )

    private var _accountId: String? = prefs.getString(KEY_ACCOUNT_ID, null)
    val accountId: String? get() = _accountId

    private var _imei: String? = prefs.getString(KEY_IMEI, null)
    val imei: String? get() = _imei

    private var _apiSecret: String? = prefs.getString(KEY_API_SECRET, null)
    val apiSecret: String? get() = _apiSecret?.takeIf { it.length >= 32 }

    fun saveDevice(accountId: String, imei: String, apiSecret: String? = null) {
        val editor = prefs.edit()
            .putString(KEY_ACCOUNT_ID, accountId)
            .putString(KEY_IMEI, imei)
            .putBoolean(KEY_EMERGENCY_RELEASE_APPROVED, false)
        if (!apiSecret.isNullOrBlank()) {
            editor.putString(KEY_API_SECRET, apiSecret)
            _apiSecret = apiSecret
        }
        editor.apply()
        _accountId = accountId
        _imei = imei
        mirrorToDe {
            putBoolean(KEY_DE_REGISTERED, true)
            putBoolean(KEY_EMERGENCY_RELEASE_APPROVED, false)
        }
    }

    fun saveCachedStatus(nextPaymentDue: Long, lockedByDealer: Boolean, releaseApproved: Boolean = false, isStolen: Boolean = false) {
        prefs.edit()
            .putLong(KEY_CACHED_NEXT_DUE, nextPaymentDue)
            .putBoolean(KEY_CACHED_LOCKED_BY_DEALER, lockedByDealer)
            .putBoolean(KEY_CACHED_RELEASE_APPROVED, releaseApproved)
            .putBoolean(KEY_CACHED_IS_STOLEN, isStolen)
            .apply()
        mirrorToDe {
            putBoolean(KEY_DE_REGISTERED, isRegistered)
            putLong(KEY_CACHED_NEXT_DUE, nextPaymentDue)
            putBoolean(KEY_CACHED_LOCKED_BY_DEALER, lockedByDealer)
            putBoolean(KEY_CACHED_RELEASE_APPROVED, releaseApproved)
            putBoolean(KEY_CACHED_IS_STOLEN, isStolen)
        }
    }

    /**
     * Partial flag update for push-driven events (FCM lock/unlock/stolen) where
     * the full server account snapshot isn't available. Nulls leave the flag as-is.
     */
    fun updateCachedFlags(
        lockedByDealer: Boolean? = null,
        isStolen: Boolean? = null,
        releaseApproved: Boolean? = null
    ) {
        val editor = prefs.edit()
        lockedByDealer?.let { editor.putBoolean(KEY_CACHED_LOCKED_BY_DEALER, it) }
        isStolen?.let { editor.putBoolean(KEY_CACHED_IS_STOLEN, it) }
        releaseApproved?.let { editor.putBoolean(KEY_CACHED_RELEASE_APPROVED, it) }
        editor.apply()
        mirrorToDe {
            lockedByDealer?.let { putBoolean(KEY_CACHED_LOCKED_BY_DEALER, it) }
            isStolen?.let { putBoolean(KEY_CACHED_IS_STOLEN, it) }
            releaseApproved?.let { putBoolean(KEY_CACHED_RELEASE_APPROVED, it) }
        }
    }

    fun saveEmergencyReleaseApproved(approved: Boolean) {
        prefs.edit().putBoolean(KEY_EMERGENCY_RELEASE_APPROVED, approved).apply()
        mirrorToDe { putBoolean(KEY_EMERGENCY_RELEASE_APPROVED, approved) }
    }

    fun saveSecurityPolicy(policy: DeviceSecurityPolicy) {
        val joined = policy.frpAccountIds.joinToString(",")
        prefs.edit()
            .putLong(KEY_SECURITY_POLICY_VERSION, policy.version)
            .putBoolean(KEY_FRP_ENABLED, policy.frpEnabled)
            .putString(KEY_FRP_ACCOUNT_IDS, joined)
            .apply()
        mirrorToDe {
            putString(KEY_FRP_ACCOUNT_IDS, joined)
        }
    }

    val cachedSecurityPolicy: DeviceSecurityPolicy
        get() {
            val ids = prefs.getString(KEY_FRP_ACCOUNT_IDS, null)
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.matches(Regex("^[0-9]{6,32}$")) }
                ?.distinct()
                .orEmpty()
            return DeviceSecurityPolicy(
                version = prefs.getLong(KEY_SECURITY_POLICY_VERSION, 0L),
                frpEnabled = prefs.getBoolean(KEY_FRP_ENABLED, false),
                frpAccountIds = ids
            )
        }

    val cachedFrpAccountIds: List<String>
        get() = cachedSecurityPolicy.frpAccountIds

    fun saveServerTimeOffset(offsetMillis: Long) {
        val now = System.currentTimeMillis()
        val trustedNow = now + offsetMillis
        prefs.edit()
            .putLong(KEY_SERVER_TIME_OFFSET, offsetMillis)
            .putLong(KEY_LAST_TRUSTED_TIME, trustedNow)
            .putLong(KEY_LAST_WALL_CLOCK, now)
            .apply()
        mirrorToDe {
            putLong(KEY_SERVER_TIME_OFFSET, offsetMillis)
            putLong(KEY_LAST_TRUSTED_TIME, trustedNow)
            putLong(KEY_LAST_WALL_CLOCK, now)
        }
    }

    val cachedNextPaymentDue: Long get() = prefs.getLong(KEY_CACHED_NEXT_DUE, 0L)
    val cachedLockedByDealer: Boolean get() = prefs.getBoolean(KEY_CACHED_LOCKED_BY_DEALER, false)
    val cachedReleaseApproved: Boolean get() = prefs.getBoolean(KEY_CACHED_RELEASE_APPROVED, false)
    val cachedEmergencyReleaseApproved: Boolean get() = prefs.getBoolean(KEY_EMERGENCY_RELEASE_APPROVED, false)
    val cachedIsStolen: Boolean get() = prefs.getBoolean(KEY_CACHED_IS_STOLEN, false)
    val serverTimeOffset: Long get() = prefs.getLong(KEY_SERVER_TIME_OFFSET, 0L)

    /**
     * Returns a server-trusted monotonic time that survives clock tampering.
     */
    fun getTrustedTimeMillis(): Long {
        val lastTrusted = prefs.getLong(KEY_LAST_TRUSTED_TIME, 0L)
        val lastWall = prefs.getLong(KEY_LAST_WALL_CLOCK, 0L)
        if (lastTrusted <= 0L || lastWall <= 0L) {
            return System.currentTimeMillis() + serverTimeOffset
        }
        val now = System.currentTimeMillis()
        val wallElapsed = maxOf(now - lastWall, 0L)
        return lastTrusted + wallElapsed
    }

    fun clear() {
        prefs.edit().clear().apply()
        runCatching { dePrefs?.edit()?.clear()?.apply() }
        _accountId = null
        _imei = null
        _apiSecret = null
        _fcmToken = null
    }

    val isRegistered: Boolean
        get() = if (isDirectBootMode) {
            prefs.getBoolean(KEY_DE_REGISTERED, false)
        } else {
            !_accountId.isNullOrEmpty()
        }

    private var _fcmToken: String? = prefs.getString(KEY_FCM_TOKEN, null)
    val fcmToken: String? get() = _fcmToken

    fun saveFcmToken(token: String) {
        prefs.edit().putString(KEY_FCM_TOKEN, token).apply()
        _fcmToken = token
    }

    /**
     * Syncs existing CE lock state to Device-Protected (DE) storage once the user
     * is unlocked so devices upgraded from older APKs immediately populate the
     * Direct Boot mirror before their next reboot.
     */
    fun syncDeMirrorIfUnlocked() {
        if (isDirectBootMode) return
        mirrorToDe {
            putBoolean(KEY_DE_REGISTERED, isRegistered)
            putLong(KEY_CACHED_NEXT_DUE, cachedNextPaymentDue)
            putBoolean(KEY_CACHED_LOCKED_BY_DEALER, cachedLockedByDealer)
            putBoolean(KEY_CACHED_RELEASE_APPROVED, cachedReleaseApproved)
            putBoolean(KEY_EMERGENCY_RELEASE_APPROVED, cachedEmergencyReleaseApproved)
            putBoolean(KEY_CACHED_IS_STOLEN, cachedIsStolen)
            putLong(KEY_SERVER_TIME_OFFSET, serverTimeOffset)
            putLong(KEY_LAST_TRUSTED_TIME, prefs.getLong(KEY_LAST_TRUSTED_TIME, 0L))
            putLong(KEY_LAST_WALL_CLOCK, prefs.getLong(KEY_LAST_WALL_CLOCK, 0L))
            putString(KEY_FRP_ACCOUNT_IDS, prefs.getString(KEY_FRP_ACCOUNT_IDS, "") ?: "")
        }
    }

    private inline fun mirrorToDe(block: SharedPreferences.Editor.() -> Unit) {
        if (isDirectBootMode) return
        val target = dePrefs ?: return
        runCatching {
            val editor = target.edit()
            editor.block()
            editor.apply()
        }
    }

    companion object {
        private const val TAG = "DeviceTokenManager"
        private const val PREFS_NAME = "securepay_device_auth"
        private const val DE_PREFS_NAME = "securepay_de_lock_state"
        private const val KEY_DE_REGISTERED = "de_is_registered"
        private const val KEY_ACCOUNT_ID = "device_account_id"
        private const val KEY_IMEI = "device_imei"
        private const val KEY_API_SECRET = "device_api_secret"
        private const val KEY_CACHED_NEXT_DUE = "cached_next_payment_due"
        private const val KEY_CACHED_LOCKED_BY_DEALER = "cached_locked_by_dealer"
        private const val KEY_CACHED_RELEASE_APPROVED = "cached_release_approved"
        private const val KEY_EMERGENCY_RELEASE_APPROVED = "emergency_release_approved"
        private const val KEY_CACHED_IS_STOLEN = "cached_is_stolen"
        private const val KEY_SERVER_TIME_OFFSET = "server_time_offset_millis"
        private const val KEY_LAST_TRUSTED_TIME = "last_trusted_time_millis"
        private const val KEY_LAST_WALL_CLOCK = "last_wall_clock_millis"
        private const val KEY_SECURITY_POLICY_VERSION = "security_policy_version"
        private const val KEY_FRP_ENABLED = "security_frp_enabled"
        private const val KEY_FRP_ACCOUNT_IDS = "security_frp_account_ids"
        private const val KEY_FCM_TOKEN = "fcm_token"

        @Volatile private var prefsEncryptedOk: Boolean = false

        fun isUserUnlocked(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return true
            val um = context.applicationContext.getSystemService(Context.USER_SERVICE) as? UserManager
            return runCatching { um?.isUserUnlocked ?: true }.getOrDefault(true)
        }

        private fun openDePrefs(context: Context): SharedPreferences? {
            return runCatching {
                val appContext = context.applicationContext
                val deContext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    appContext.createDeviceProtectedStorageContext()
                } else {
                    appContext
                }
                deContext.getSharedPreferences(DE_PREFS_NAME, Context.MODE_PRIVATE)
            }.getOrNull()
        }

        private fun openPrefs(context: Context): SharedPreferences {
            val appContext = context.applicationContext
            // During Direct Boot (before PIN/swipe unlock after a force-restart),
            // Credential-Encrypted storage is inaccessible and throws. Use the
            // Device-Protected lock-state mirror instead so boot lock enforcement
            // runs immediately at 0ms.
            if (!isUserUnlocked(appContext)) {
                prefsEncryptedOk = false
                return openDePrefs(appContext)
                    ?: appContext.createDeviceProtectedStorageContext()
                        .getSharedPreferences(DE_PREFS_NAME, Context.MODE_PRIVATE)
            }

            return runCatching {
                val masterKey = MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                val p = EncryptedSharedPreferences.create(
                    appContext,
                    PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
                prefsEncryptedOk = true
                p
            }.getOrElse {
                Log.w(TAG, "EncryptedSharedPreferences unavailable, falling back to plain prefs: ${it.message}")
                prefsEncryptedOk = false
                runCatching {
                    appContext.getSharedPreferences("${PREFS_NAME}_plain", Context.MODE_PRIVATE)
                }.getOrElse {
                    openDePrefs(appContext)
                        ?: appContext.createDeviceProtectedStorageContext()
                            .getSharedPreferences(DE_PREFS_NAME, Context.MODE_PRIVATE)
                }
            }
        }

        /** Public fallback constructor used by SecurePayApplication if construction throws. */
        fun fallback(context: Context): DeviceTokenManager {
            return runCatching { DeviceTokenManager(context) }.getOrElse {
                Log.e(TAG, "DeviceTokenManager fallback to DE/plain prefs", it)
                val appContext = context.applicationContext
                val de = openDePrefs(appContext)
                val unlocked = isUserUnlocked(appContext)
                val prefs = if (unlocked) {
                    runCatching { appContext.getSharedPreferences("${PREFS_NAME}_plain", Context.MODE_PRIVATE) }
                        .getOrElse { de!! }
                } else {
                    de!!
                }
                DeviceTokenManager(prefs, de, isEncrypted = false, isDirectBootMode = !unlocked)
            }
        }
    }
}
