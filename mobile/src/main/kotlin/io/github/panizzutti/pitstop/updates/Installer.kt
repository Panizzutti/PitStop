package io.github.panizzutti.pitstop.updates

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File

class UpdateProvider : FileProvider()

@Suppress("DEPRECATION")
private fun PackageInfo.code() =
    if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()

@Suppress("DEPRECATION")
private fun PackageInfo.signers() =
    if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners?.toSet().orEmpty()
    else signatures?.toSet().orEmpty()

// Some Android releases collect APK certificates only if GET_SIGNATURES is present.
// Keep GET_SIGNING_CERTIFICATES too, so signers() checks the current signers on API 28+.
@Suppress("DEPRECATION")
internal fun archiveFlags(installedFlags: Int): Int =
    installedFlags or PackageManager.GET_SIGNATURES

// Require the same installed signing certificates as well as a matching digest.
// Android's own package installer performs the authoritative check at installation.
@Suppress("DEPRECATION")
internal fun Release.verifyApk(context: Context, apk: File) {
    val pm = context.packageManager
    val flags =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES
    val installed = pm.getPackageInfo(context.packageName, flags)
    val update = requireNotNull(pm.getPackageArchiveInfo(apk.absolutePath, archiveFlags(flags)))
    require(canInstall(installed.packageName, installed.code(), Build.VERSION.SDK_INT))
    require(update.packageName == installed.packageName && update.code() == versionCode.toLong())
    require(update.versionName == versionName && update.applicationInfo?.minSdkVersion == minSdk)
    require(installed.signers().isNotEmpty() && installed.signers() == update.signers())
}

internal fun installIntent(context: Context, apk: File): Intent {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", apk)
    return Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
