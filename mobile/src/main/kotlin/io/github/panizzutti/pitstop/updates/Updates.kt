package io.github.panizzutti.pitstop.updates

import android.content.Intent
import android.os.Build
import androidx.compose.runtime.*
import androidx.core.content.edit
import io.github.panizzutti.pitstop.BuildConfig
import io.github.panizzutti.pitstop.GarageApp
import io.github.panizzutti.pitstop.data.bounded
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request

private const val AUTO = "updates.auto"
private const val CHECKED = "updates.checked"
private const val MANIFEST = "updates.release"
private const val ATTEMPT = "updates.lastAttempt"
private const val LATER_CODE = "updates.laterCode"
private const val LATER_AT = "updates.laterAt"

internal enum class UpdatePhase {
    IDLE,
    CHECKING,
    CURRENT,
    AVAILABLE,
    DOWNLOADING,
    READY,
    OFFLINE,
    INVALID,
}

/** Downloads never start from an automatic check. No garage, server URL or token is used here. */
@Stable
internal class Updates(private val app: GarageApp, val installedPackage: String = app.packageName) {
    private val saved = app.settings
    var automatic by mutableStateOf(saved.getBoolean(AUTO, installedPackage == OFFICIAL_PACKAGE))
        private set

    var checkedAt by mutableLongStateOf(saved.getLong(CHECKED, 0))
        private set

    var release by
        mutableStateOf(
            saved
                .getString(MANIFEST, null)
                ?.let { runCatching { Release.read(it) }.getOrNull() }
                ?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
        )
        private set

    var phase by mutableStateOf(if (release != null) UpdatePhase.AVAILABLE else UpdatePhase.IDLE)
        private set

    var percent by mutableIntStateOf(0)
        private set

    val working
        get() = phase == UpdatePhase.DOWNLOADING || phase == UpdatePhase.CHECKING

    private var laterCode by mutableIntStateOf(saved.getInt(LATER_CODE, 0))
    private var laterAt by mutableLongStateOf(saved.getLong(LATER_AT, 0))
    private var foregroundAt by mutableLongStateOf(System.currentTimeMillis())

    val offer: Release?
        get() = release?.takeIf {
            automatic &&
                phase != UpdatePhase.CHECKING &&
                phase != UpdatePhase.INVALID &&
                it.canInstall(
                    installedPackage,
                    BuildConfig.VERSION_CODE.toLong(),
                    Build.VERSION.SDK_INT,
                ) &&
                !it.deferred(laterCode, laterAt, foregroundAt)
        }

    fun later(info: Release) {
        if (info != release) return
        foregroundAt = System.currentTimeMillis()
        laterCode = info.versionCode
        laterAt = foregroundAt
        saved.edit {
            putInt(LATER_CODE, laterCode)
            putLong(LATER_AT, laterAt)
        }
    }

    private val folder
        get() = File(app.cacheDir, "updates")

    private val apk
        get() = File(folder, "PitStop.apk")

    private val http by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.MINUTES)
            .build()
    }

    init {
        if (release == null)
            app.scope.launch(Dispatchers.IO) {
                apk.delete()
                File(folder, "download.part").delete()
            }
    }

    fun enable(value: Boolean) {
        automatic = value
        saved.edit { putBoolean(AUTO, value) }
        if (value) onOpen()
    }

    fun onOpen() {
        foregroundAt = System.currentTimeMillis()
        if (
            phase != UpdatePhase.READY &&
                checkDue(automatic, saved.getLong(ATTEMPT, 0), foregroundAt, checkedAt)
        )
            check(manual = false)
    }

    private fun <T> read(url: String, consume: (InputStream) -> T): T {
        val request =
            Request.Builder()
                .url(url)
                .header("Cache-Control", "no-cache")
                .apply {
                    if (url.startsWith("https://api.github.com/"))
                        header("Accept", "application/vnd.github.raw+json")
                }
                .build()
        val call = http.newCall(request)
        if (!url.startsWith(MANUAL_APK)) call.timeout().timeout(15, TimeUnit.SECONDS)
        return call.execute().use { response ->
            if (response.code != 200) throw IOException("Update not available")
            response.body.byteStream().use(consume)
        }
    }

    fun check(manual: Boolean = true) {
        if (working) return
        phase = UpdatePhase.CHECKING
        saved.edit { putLong(ATTEMPT, System.currentTimeMillis()) }
        app.scope.launch {
            try {
                val (text, info) =
                    withContext(Dispatchers.IO) {
                        fetchManifest(manual, System.currentTimeMillis()) { url ->
                            read(url) {
                                it.bounded(8192).decodeToString(throwOnInvalidSequence = true)
                            }
                        }
                    }
                // A stale edge response must not erase a newer offer from a manual check.
                if (info.versionCode < (release?.versionCode ?: 0)) {
                    phase = UpdatePhase.AVAILABLE
                    return@launch
                }
                checkedAt = System.currentTimeMillis()
                saved.edit {
                    putLong(CHECKED, checkedAt)
                    putString(MANIFEST, text)
                    remove("updates.notes")
                }
                release = info.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
                phase = if (release == null) UpdatePhase.CURRENT else UpdatePhase.AVAILABLE
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                phase = UpdatePhase.OFFLINE
            } catch (_: Exception) {
                phase = UpdatePhase.INVALID
            }
        }
    }

    fun download() {
        val info = release ?: return
        if (
            working ||
                !info.canInstall(
                    app.packageName,
                    BuildConfig.VERSION_CODE.toLong(),
                    Build.VERSION.SDK_INT,
                )
        )
            return
        percent = 0
        phase = UpdatePhase.DOWNLOADING
        app.scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (
                        apk.isFile &&
                            apk.length() == info.bytes &&
                            runCatching {
                                apk.inputStream().use { info.verifyStream(it, null) }
                                info.verifyApk(app, apk)
                            }
                                .isSuccess
                    )
                        return@withContext
                    folder.mkdirs()
                    val temp = File(folder, "download.part")
                    try {
                        read(info.apkUrl) { input ->
                            temp.outputStream().use { out ->
                                info.verifyStream(input, out) { percent = it }
                            }
                        }
                        if (!temp.renameTo(apk)) throw IOException("Cannot save update")
                        info.verifyApk(app, apk)
                    } catch (e: Exception) {
                        apk.delete()
                        throw e
                    } finally {
                        temp.delete()
                    }
                }
                phase = UpdatePhase.READY
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                phase = UpdatePhase.OFFLINE
            } catch (_: Exception) {
                phase = UpdatePhase.INVALID
            }
        }
    }

    // Re-check the private file after returning from Android's installation permission screen.
    suspend fun installation(): Intent? {
        val info = release ?: return null
        if (phase != UpdatePhase.READY || !app.packageManager.canRequestPackageInstalls())
            return null
        return try {
            val intent =
                withContext(Dispatchers.IO) {
                    apk.inputStream().use { info.verifyStream(it, null) }
                    info.verifyApk(app, apk)
                    installIntent(app, apk)
                }
            intent.takeIf { info == release && phase == UpdatePhase.READY }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            phase = UpdatePhase.INVALID
            null
        }
    }
}
