package com.henriquesebastiao.downtify.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.IOException

/** Preflight only: Android's package installer still verifies APK integrity before installation. */
@Suppress("DEPRECATION")
internal fun validateUpdateApk(context: Context, apk: File) {
    val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        PackageManager.GET_SIGNING_CERTIFICATES
    } else {
        PackageManager.GET_SIGNATURES
    }
    val manager = context.packageManager
    val archive = manager.getPackageArchiveInfo(apk.absolutePath, flags)
        ?: throw IOException("Invalid update APK")
    val installed = manager.getPackageInfo(context.packageName, flags)
    if (!isTrustedUpgrade(archive, installed)) throw IOException("Update package, version or signing identity mismatch")
}

internal fun isTrustedUpgrade(archive: PackageInfo, installed: PackageInfo): Boolean {
    val installedSigners = packageSigners(installed)
    return archive.packageName == installed.packageName &&
        PackageInfoCompat.getLongVersionCode(archive) > PackageInfoCompat.getLongVersionCode(installed) &&
        installedSigners.isNotEmpty() && packageSigners(archive) == installedSigners
}

@Suppress("DEPRECATION")
private fun packageSigners(info: PackageInfo): Set<String> =
    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.signingInfo?.apkContentsSigners else info.signatures)
        ?.map { it.toCharsString() }?.toSet().orEmpty()
