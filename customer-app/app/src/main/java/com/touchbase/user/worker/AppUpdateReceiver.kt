package com.touchbase.user.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.touchbase.user.admin.DevicePolicyController
import com.touchbase.user.util.SecureLog

class AppUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        when (status) {
            PackageInstaller.STATUS_SUCCESS -> {
                SecureLog.i(TAG, "App update installed")
                AppUpdateInstaller.setStatus("Update installed. Restarting app...")
            }
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm != null) {
                    val packages = mutableListOf(
                        "com.android.packageinstaller",
                        "com.google.android.packageinstaller",
                        "com.samsung.android.packageinstaller"
                    )
                    confirm.component?.packageName?.let(packages::add)
                    confirm.resolveActivity(context.packageManager)?.packageName?.let(packages::add)
                    DevicePolicyController(context).allowLockTaskPackages(*packages.toTypedArray())
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val launched = runCatching { context.startActivity(confirm); true }
                        .onFailure { SecureLog.w(TAG, "Update confirmation failed: ${it.message}") }
                        .getOrDefault(false)
                    AppUpdateInstaller.setStatus(
                        if (launched) "Confirm the update installation to continue."
                        else "Update ready but confirmation could not open. Try again after unlocking."
                    )
                } else {
                    AppUpdateInstaller.setStatus("Update ready but confirmation was missing.")
                }
            }
            else -> {
                SecureLog.w(TAG, "App update install failed: $status $message")
                AppUpdateInstaller.setStatus("Update install failed: $message")
            }
        }
    }

    companion object {
        private const val TAG = "AppUpdateReceiver"
    }
}
