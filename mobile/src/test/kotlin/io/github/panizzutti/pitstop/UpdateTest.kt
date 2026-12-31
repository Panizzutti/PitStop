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
    fun translationsAreOptionalAndBoundToTheApk() {
        val info = latest.copy(it = "Italiano", en = "English")
        val notes = ReleaseNotes(digest, "Français", "Deutsch")
        assertEquals(notes, ReleaseNotes.read(Json.encodeToString(notes)))
        for (lang in Language.entries) assertEquals(lang.nativeName, info.summary(lang, notes))
        assertEquals("English", info.summary(Language.FR, null))
        assertEquals("English", info.summary(Language.DE, notes.copy(sha256 = "0".repeat(64))))
        assertNull(ReleaseNotes.read(Json.encodeToString(notes.copy(de = ""))))
        assertNull(ReleaseNotes.read(Json.encodeToString(notes.copy(fr = "x".repeat(481)))))
        assertNull(ReleaseNotes.read(Json.encodeToString(info)))
        assertNull(ReleaseNotes.read("<!doctype html>"))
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
    fun dailyCheckRespectsOptOutAndRetriesAfterAnOfflineStart() {
        val day = 86400_000L
        assertFalse(checkDue(false, 0, day))
        assertTrue(checkDue(true, 0, day))
        assertFalse(checkDue(true, 1, day))
        assertTrue(checkDue(true, 1, day + 1))
        assertTrue(checkDue(true, day, day - 1))
        val hour = day / 24
        assertFalse(checkDue(true, day, day + hour - 1, 0L))
        assertTrue(checkDue(true, day, day + hour, 0L))
        assertFalse(checkDue(false, day, day + hour, 0L))
        assertFalse(checkDue(true, day, day + hour, day + 500))
    }
}
