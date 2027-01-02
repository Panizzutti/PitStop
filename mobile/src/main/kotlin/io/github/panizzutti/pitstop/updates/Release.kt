package io.github.panizzutti.pitstop.updates

import android.os.Build
import io.github.panizzutti.pitstop.i18n.Language
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val OFFICIAL_PACKAGE = "io.github.panizzutti.pitstop"
private const val RELEASE_ROOT =
    "https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/"

// Pick a fixed directory locally. ARM64 keeps the original phone URL and QR code.
internal fun releaseDirectory(abi: String?): String =
    when (abi) {
        "armeabi-v7a" -> RELEASE_ROOT + "armeabi-v7a/"
        "x86_64" -> RELEASE_ROOT + "x86_64/"
        "x86" -> RELEASE_ROOT + "x86/"
        else -> RELEASE_ROOT
    }

internal val DOWNLOADS = releaseDirectory(Build.SUPPORTED_ABIS?.firstOrNull())
internal val MANUAL_APK = DOWNLOADS + "PitStop.apk"

private const val MINUTE = 60_000L
private const val DAY = 24 * 60 * MINUTE

// A manual check should not reuse the five-minute raw branch cache. Both endpoints
// are fixed by the app. No device ID or garage data is part of the request.
internal fun manifestUrls(manual: Boolean, now: Long, directory: String = DOWNLOADS): List<String> {
    val raw = directory + "update.json"
    if (!manual) return listOf(raw)
    val path = raw.removePrefix(RELEASE_ROOT)
    val api = "https://api.github.com/repos/Panizzutti/PitStop/contents/downloads/"
    return listOf(api + path + "?ref=main&check=" + now / 1000, raw)
}

internal fun fetchManifest(
    manual: Boolean,
    now: Long,
    fetch: (String) -> String,
): Pair<String, Release> {
    val urls = manifestUrls(manual, now)
    for ((i, url) in urls.withIndex()) {
        try {
            val text = fetch(url)
            return text to Release.read(text)
        } catch (e: Exception) {
            if (e is java.util.concurrent.CancellationException || i == urls.lastIndex) throw e
        }
    }
    error("No manifest URL")
}

@Serializable
internal data class Release(
    val applicationId: String,
    val versionCode: Int,
    val versionName: String,
    val minSdk: Int,
    val bytes: Long,
    val sha256: String,
    val it: String = "",
    val en: String = "",
) {
    companion object {
        fun read(raw: String): Release =
            Json.decodeFromString<Release>(raw).also {
                require(it.applicationId == OFFICIAL_PACKAGE && it.versionCode > 0)
                require(it.minSdk >= 26 && it.bytes in 1..128L * 1024 * 1024)
                require(
                    it.versionName.matches(Regex("[0-9]+[.][0-9]+[.][0-9]+")) &&
                        it.versionName.length <= 32
                )
                require(it.sha256.matches(Regex("[0-9a-f]{64}")))
                require(it.it.length <= 480 && it.en.length <= 480)
            }
    }

    /** The URL is controlled by this app. The manifest cannot redirect the download. */
    val apkUrl: String
        get() = MANUAL_APK + "?v=" + versionCode

    fun canInstall(packageName: String, currentCode: Long, sdk: Int): Boolean =
        applicationId == packageName && versionCode > currentCode && minSdk <= sdk

    fun verifyStream(input: InputStream, output: OutputStream?, progress: (Int) -> Unit = {}) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        var percent = -1
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            require(total <= bytes)
            digest.update(buffer, 0, n)
            output?.write(buffer, 0, n)
            val value = (total * 100 / bytes).toInt()
            if (percent != value) {
                progress(value)
                percent = value
            }
        }
        require(total == bytes && digest.digest().joinToString("") { "%02x".format(it) } == sha256)
    }
}

internal fun Release.summary(language: Language): String = language(en, it)

// The adapter Wi-Fi can leave the phone offline. Retry sooner on the next foreground visit.
internal fun checkDue(enabled: Boolean, last: Long, now: Long, checkedAt: Long = last): Boolean {
    if (!enabled) return false
    val wait = if (checkedAt >= last) 10 * MINUTE else MINUTE
    return last <= 0 || last > now || now - last >= wait
}

/** Later applies only to the release on the card. A newer build can be offered immediately. */
internal fun Release.deferred(code: Int, since: Long, now: Long) =
    versionCode == code && since > 0 && now >= since && now - since < DAY
