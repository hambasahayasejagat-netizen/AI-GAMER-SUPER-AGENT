package com.example.aigamebuddy

import android.content.pm.PackageManager

/** Read-only identification of the official RollerCoin Android package. */
internal object RollerCoinCompatibility {
    const val PACKAGE_NAME = "com.patchnotes.rollercoin"

    enum class InstallStatus { INSTALLED, NOT_INSTALLED, UNKNOWN }

    fun detectInstallStatus(packageManager: PackageManager): InstallStatus =
        try {
            packageManager.getApplicationInfo(PACKAGE_NAME, 0)
            InstallStatus.INSTALLED
        } catch (_: PackageManager.NameNotFoundException) {
            InstallStatus.NOT_INSTALLED
        } catch (_: SecurityException) {
            InstallStatus.UNKNOWN
        }

    /** Exact package matching only; null, aliases, and substring matches are rejected. */
    fun isExactTargetPackage(candidate: String?): Boolean =
        candidate == PACKAGE_NAME
}
