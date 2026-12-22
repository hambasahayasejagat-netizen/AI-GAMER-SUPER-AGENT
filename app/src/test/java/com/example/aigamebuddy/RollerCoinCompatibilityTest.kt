package com.example.aigamebuddy

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RollerCoinCompatibilityTest {
    private val packageManager get() = RuntimeEnvironment.getApplication().packageManager

    @Test
    fun reportsNotInstalledWhenExactPackageIsAbsent() {
        assertEquals(
            RollerCoinCompatibility.InstallStatus.NOT_INSTALLED,
            RollerCoinCompatibility.detectInstallStatus(packageManager)
        )
    }

    @Test
    fun reportsInstalledWhenExactPackageExists() {
        val appInfo = ApplicationInfo().apply { packageName = RollerCoinCompatibility.PACKAGE_NAME }
        val packageInfo = PackageInfo().apply {
            packageName = RollerCoinCompatibility.PACKAGE_NAME
            applicationInfo = appInfo
        }
        shadowOf(packageManager).installPackage(packageInfo)

        assertEquals(
            RollerCoinCompatibility.InstallStatus.INSTALLED,
            RollerCoinCompatibility.detectInstallStatus(packageManager)
        )
    }

    @Test
    fun targetMatchingRequiresExactPackageName() {
        assertTrue(RollerCoinCompatibility.isExactTargetPackage("com.patchnotes.rollercoin"))
        assertFalse(RollerCoinCompatibility.isExactTargetPackage("com.patchnotes.rollercoin.beta"))
        assertFalse(RollerCoinCompatibility.isExactTargetPackage("other.com.patchnotes.rollercoin"))
        assertFalse(RollerCoinCompatibility.isExactTargetPackage(null))
    }
}
