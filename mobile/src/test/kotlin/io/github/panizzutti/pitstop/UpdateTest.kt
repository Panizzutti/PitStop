package io.github.panizzutti.pitstop

import android.content.pm.PackageManager
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.updates.*
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class UpdateTest {
    private val data = "example APK body".encodeToByteArray()
    private val digest =
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    private val latest = Release(OFFICIAL_PACKAGE, 12, "1.5.0", 26, data.size.toLong(), digest)

    @Suppress("DEPRECATION")
    @Test
    fun archiveRequestsCertificateCollectionAndCurrentSigners() {
        val collect = PackageManager.GET_SIGNATURES
        val current = PackageManager.GET_SIGNING_CERTIFICATES
        assertEquals(collect, archiveFlags(collect)) // Android 8
        assertEquals(collect or current, archiveFlags(current)) // Android 9 and above
    }

    @Test
    fun onlyOfferNewerCompatibleReleases() {
        assertTrue(latest.canInstall(OFFICIAL_PACKAGE, 11, 26))
        assertFalse(latest.canInstall(OFFICIAL_PACKAGE, 12, 35))
        assertFalse(latest.canInstall(OFFICIAL_PACKAGE, 13, 35))
        assertFalse(latest.canInstall(OFFICIAL_PACKAGE, 10, 25))
        assertFalse(latest.canInstall("$OFFICIAL_PACKAGE.debug", 10, 35))
        assertEquals(
            "https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/PitStop.apk?v=12",
            latest.apkUrl,
        )
    }

    @Test
    fun downloadDirectoryIsBoundToTheDeviceAndNeverComesFromTheNetwork() {
        val root = "https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/"
        for (cpu in arrayOf("arm64-v8a", null, "../../other", "x86/other")) {
            assertEquals(root, releaseDirectory(cpu))
        }
        assertEquals(root + "armeabi-v7a/", releaseDirectory("armeabi-v7a"))
        assertEquals(root + "x86_64/", releaseDirectory("x86_64"))
        assertEquals(root + "x86/", releaseDirectory("x86"))
    }

    @Test
    fun rejectUntrustedMetadataAndExternalDownloadLinks() {
        val raw = Json.encodeToString(latest)
        assertEquals(latest, Release.read(raw))
        for (invalid in
            listOf(
                latest.copy(applicationId = "example.unknown"),
                latest.copy(versionCode = -1),
                latest.copy(versionName = "../file"),
                latest.copy(bytes = 0),
                latest.copy(bytes = 200L * 1024 * 1024),
                latest.copy(sha256 = "0"),
                latest.copy(it = "a".repeat(481)),
            )) assertTrue(runCatching { Release.read(Json.encodeToString(invalid)) }.isFailure)
        assertTrue(
            runCatching { Release.read(raw.dropLast(1) + ""","url":"https://example.org/"}""") }
                .isFailure
        )
    }

    @Test
    fun bothLanguagesArePresentInThePrimaryManifest() {
        val info = latest.copy(it = "Italiano", en = "English")
        for (lang in Language.entries) assertEquals(lang.nativeName, info.summary(lang))
    }

    @Test
    fun downloadsRequireExactLengthAndDigest() {
        val saved = ByteArrayOutputStream()
        val progress = mutableListOf<Int>()
        latest.verifyStream(data.inputStream(), saved) { progress.add(it) }
        assertEquals(100, progress.last())
        assertArrayEquals(data, saved.toByteArray())
        for (body in
            listOf(data.copyOf(data.size - 1), data + byteArrayOf(0), data.reversedArray())) {
            assertTrue(runCatching { latest.verifyStream(body.inputStream(), null) }.isFailure)
        }
    }

    @Test
    fun laterIsPerReleaseAndRespectsClockChanges() {
        val day = 86400_000L
        assertTrue(latest.deferred(12, day, 2 * day - 1))
        assertFalse(latest.deferred(12, day, 2 * day))
        assertFalse(latest.deferred(12, day, day - 1))
        assertFalse(latest.deferred(11, day, day))
        assertFalse(latest.deferred(12, 0, 0))
    }

    @Test
    fun foregroundChecksRespectOptOutAndRecoverAfterAnOfflineStart() {
        val now = 86400_000L
        assertFalse(checkDue(false, 0, now))
        assertTrue(checkDue(true, 0, now))
        assertFalse(checkDue(true, now, now + 599_999))
        assertTrue(checkDue(true, now, now + 600_000))
        assertTrue(checkDue(true, now, now - 1))
        assertFalse(checkDue(true, now, now + 59_999, 0L))
        assertTrue(checkDue(true, now, now + 60_000, now - 1))
        assertFalse(checkDue(false, now, now + 600_000, 0L))
    }

    @Test
    fun manualRefreshUsesGitHubContentsForTheSelectedArchitecture() {
        val api = "https://api.github.com/repos/Panizzutti/PitStop/contents/downloads/"
        for (abi in listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")) {
            val dir = releaseDirectory(abi)
            val sub = if (abi == "arm64-v8a") "" else "$abi/"
            val raw = dir + "update.json"
            assertEquals(listOf(raw), manifestUrls(false, 12000L, dir))
            val manual = manifestUrls(true, 12000L, dir)
            assertEquals(listOf(api + sub + "update.json?ref=main&check=12", raw), manual)
            assertNotEquals(manual.first(), manifestUrls(true, 13000L, dir).first())
        }
    }

    @Test
    fun manualChecksSkipStaleRawCacheAndRecoverFromUnavailableApi() {
        val text = Json.encodeToString(latest)
        val old = Json.encodeToString(latest.copy(versionCode = latest.versionCode - 1))
        val raw = DOWNLOADS + "update.json"
        val calls = mutableListOf<String>()
        val result =
            fetchManifest(true, 12000L) {
                calls.add(it)
                if (it == raw) old else text
            }
        assertEquals(text to latest, result)
        assertEquals(1, calls.size)
        val fallback =
            fetchManifest(true, 12000L) {
                if (it != raw) throw java.io.IOException()
                text
            }
        assertEquals(result, fallback)
        assertEquals(result, fetchManifest(true, 12000L) { if (it == raw) text else "{}" })
        assertTrue(runCatching { fetchManifest(true, 12000L) { "{}" } }.isFailure)
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            fetchManifest(true, 12000L) {
                if (it == raw) text else throw java.util.concurrent.CancellationException()
            }
        }
    }
}
