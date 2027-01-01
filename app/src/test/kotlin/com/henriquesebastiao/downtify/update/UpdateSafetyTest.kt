package com.henriquesebastiao.downtify.update

import android.app.Application
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpdateSafetyTest {
    @Test
    fun onlyNewerSamePackageAndSignerIsAccepted() {
        val installed = apk("app.music", 7, "1234")
        assertTrue(isTrustedUpgrade(apk("app.music", 8, "1234"), installed))
        assertFalse(isTrustedUpgrade(apk("other.app", 8, "1234"), installed))
        assertFalse(isTrustedUpgrade(apk("app.music", 7, "1234"), installed))
        assertFalse(isTrustedUpgrade(apk("app.music", 6, "1234"), installed))
        assertFalse(isTrustedUpgrade(apk("app.music", 8, "5678"), installed))
        assertFalse(isTrustedUpgrade(apk("app.music", 8), installed))
        assertFalse(isTrustedUpgrade(apk("app.music", 8), apk("app.music", 7)))
    }

    @Test
    fun allSignersMustMatchWithoutDependingOnTheirOrder() {
        val installed = apk("app.music", 7, "1234", "5678")
        assertTrue(isTrustedUpgrade(apk("app.music", 8, "5678", "1234"), installed))
        assertFalse(isTrustedUpgrade(apk("app.music", 8, "1234"), installed))
    }

    @Test
    fun updateUrlsRequireHttpsAndExpectedHostsAndPaths() {
        val asset = "https://github.com/Kory111111111111111111/downtify-android-ackvyn/releases/download/v1/app.apk"
        assertTrue(AppUpdateManager.isReleaseAssetUrl(asset.toHttpUrl()))
        assertTrue(AppUpdateManager.isAllowedUpdateUrl(AppUpdateManager.LATEST_RELEASE_URL.toHttpUrl()))
        val cdn = "https://release-assets.githubusercontent.com"
        assertTrue(
            AppUpdateManager.isAllowedUpdateUrl(
                "$cdn/github-production-release-asset/1/file?token=value".toHttpUrl(),
            ),
        )
        listOf(
            asset.replace("https://", "http://"),
            asset.replace("github.com", "github.com.evil.test"),
            asset.replace("github.com", "github.com:8443"),
            asset.replace("github.com", "user:pass@github.com"),
            asset.replace("downtify-android-ackvyn", "another-repo"),
            "https://api.github.com/repos/other/repo/releases/latest",
            "https://release-assets.githubusercontent.com/unrelated/file",
        ).forEach { assertFalse(it, AppUpdateManager.isAllowedUpdateUrl(it.toHttpUrl())) }
        assertFalse(AppUpdateManager.isReleaseAssetUrl(null))
    }

    private fun apk(name: String, version: Long, vararg signers: String) = PackageInfo().apply {
        packageName = name
        setLongVersionCode(version)
        signingInfo = mockk<SigningInfo> {
            every { apkContentsSigners } returns signers.map(::Signature).toTypedArray()
        }
    }
}
