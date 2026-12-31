package io.github.panizzutti.pitstop.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.insights.*
import io.github.panizzutti.pitstop.journal.*
import java.io.File
import kotlin.math.*
import kotlinx.coroutines.*

private fun demoMoments(s: Summary): List<Moment> =
    s.drives.take(2).mapIndexedNotNull { index, drive ->
        val p = drive.samples.getOrNull(if (index == 0) 22 else 30) ?: return@mapIndexedNotNull null
        // A simulated one-second stream, exclusively for the two demo clips.
        val points =
            (-60..60).map { offset ->
                val seconds = offset.toDouble()
                val speed = round(56 + 21 * sin(seconds * .091) + 13 * sin(seconds * .16 + index))
                val rpm =
                    round(
                        790 +
                            speed * 21 +
                            235 * sin(seconds * .29) +
                            900 * exp(-seconds * seconds / 7)
                    )
                p.copy(
                    at = p.at + offset * 1000L,
                    speed = speed,
                    rpm = rpm,
                    rate = .8 + .054 * speed,
                )
            }
        Moment("demo" + index, drive.car, drive.id, p.at, points)
    }

private fun Moment.card() =
    MomentCard(
        id,
        at,
        points.first().at,
        points.last().at,
        points.size,
        note,
        points.mapNotNull { it.rpm }.maxOrNull(),
        points.mapNotNull { it.speed }.maxOrNull(),
    )

private fun Lang.window(at: Long, from: Long, to: Long) =
    this(
        R.string.j_window,
        ((at - from) / 1000.0).roundToInt().coerceAtLeast(0),
        ((to - at) / 1000.0).roundToInt().coerceAtLeast(0),
    )

@Composable
internal fun MomentsGallery() {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val s = LocalSummary.current
    val db = u.app.journal
    val version by db.version.collectAsStateWithLifecycle()
    val result by
        produceState<Result<List<MomentCard>>?>(null, c.id, u.demo, version) {
            try {
                value =
                    Result.success(if (u.demo) demoMoments(s).map { it.card() } else db.cards(c.id))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                value = Result.failure(e)
            }
        }
    val rows = result?.getOrNull()
    if (rows == null) {
        Waiting(result?.isFailure == true)
        return
    }
    val recording = !u.demo && u.link.car == c.id && u.link.active
    LazyColumn(
        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (recording)
            item { Primary(t(R.string.j_mark), Icons.Rounded.BookmarkAdd) { u.markMoment() } }
        if (rows.isNotEmpty()) {
            items(rows, key = { it.id }) { card ->
                Tile(padding = 15, click = { u.go(Page.MOMENT, card.id) }) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Disc(Icons.Rounded.Bookmark, Mint, 39)
                        Column(Modifier.weight(1f)) {
                            Txt(t.time(card.at), 16, White, FontWeight.Bold)
                            Hint(t.window(card.at, card.start, card.end))
                        }
                        Icon(Icons.Rounded.PlayCircle, t(R.string.j_replay), tint = Mint)
                    }
                    if (card.note.isNotBlank()) Txt(card.note, 15, White, lines = 3)
                    HorizontalDivider(color = Line)
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val units = c.units
                        val stats =
                            listOfNotNull(
                                card.peakRpm?.let { t.num(it, 0) + " rpm" },
                                card.peakSpeed?.let {
                                    t.num(it / units.km, 0) + " " + units.distance + "/h"
                                },
                            )
                        if (stats.isNotEmpty())
                            Hint(
                                t(R.string.j_peak) + " · " + stats.joinToString("   "),
                                Blue,
                                Modifier.weight(1f),
                            )
                        else Hint(t(R.string.j_samples, card.count), Blue)
                        Txt(t.time(card.at, false), 13, Muted)
                    }
                }
            }
        }
        item {
            Tile(tone = Deep, padding = 16, modifier = Modifier.border(1.dp, Line, Radius)) {
                if (rows.isEmpty()) {
                    Disc(Icons.Rounded.BookmarkAdd, Mint, 48)
                    Head(t(R.string.j_no_moments))
                } else Caption(t(R.string.j_mark), Mint)
                Hint(t(R.string.j_how), White)
                Hint(t(R.string.j_scope))
                if (!recording && !u.demo)
                    Secondary(t(R.string.ps_connect_obd_ii), Icons.Rounded.BluetoothConnected) {
                        u.go(Page.CONNECT)
                    }
            }
        }
    }
}

/**
 * Share only a freshly generated, numeric CSV. A separate cache subdirectory has no garage data.
 */
internal suspend fun shareMoment(context: Context, m: Moment): Intent {
    val uri =
        withContext(Dispatchers.IO) {
            val folder = File(context.cacheDir, "moments")
            check(folder.isDirectory || folder.mkdirs())
            folder
                .listFiles()
                ?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }
                ?.forEach { it.delete() }
            val csv = File(folder, "PitStop-" + uuid().take(8) + ".csv")
            csv.writeText(m.csv(), Charsets.UTF_8)
            FileProvider.getUriForFile(context, context.packageName + ".updates", csv)
        }
    return Intent(Intent.ACTION_SEND).apply {
        type = "text/csv"
        clipData = ClipData.newRawUri("PitStop", uri)
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

@Composable
internal fun MomentDetail(id: String) {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val s = LocalSummary.current
    val db = u.app.journal
    val version by db.version.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val result by
        produceState<Result<Moment?>?>(null, c.id, u.demo, id, version) {
            try {
                value =
                    Result.success(
                        if (u.demo) demoMoments(s).find { it.id == id } else db.moment(c.id, id)
                    )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                value = Result.failure(e)
            }
        }
    if (result == null || result?.isFailure == true) {
        Waiting(result?.isFailure == true)
        return
    }
    val m = result?.getOrNull()
    if (m == null) {
        Hint(t(R.string.j_missing), modifier = Modifier.padding(20.dp))
        return
    }
    val start = m.points.first().at
    val end = m.points.last().at
    var note by rememberSaveable(id) { mutableStateOf(m.note) }
    var confirm by remember { mutableStateOf(false) }
    Screen(gap = 12) {
        Tile(padding = 14, gap = 6) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Disc(Icons.Rounded.Bookmark, Mint)
                Column(Modifier.weight(1f)) {
                    Txt(t.time(m.at), 17, White, FontWeight.Bold)
                    Hint(t.window(m.at, start, end), Mint)
                }
            }
            Hint(t(R.string.j_samples, m.points.size) + " · " + t.time(m.at, false))
            if (m.at - start < 57_000 || end - m.at < 57_000) Hint(t(R.string.j_partial))
        }
        Player(m.points, m.at, emptyList())
        if (!u.demo) {
            Tile(padding = 14) {
                Input(note, { if (it.length <= 500) note = it }, t(R.string.j_note), lines = 3)
                if (note.trim() != m.note)
                    Primary(t(R.string.j_save_note), Icons.Rounded.Check) {
                        u.task {
                            db.annotate(c.id, id, note)
                            u.message(t(R.string.j_saved))
                        }
                    }
            }
        }
        Primary(t(R.string.j_share), Icons.Rounded.Share) {
            scope.launch {
                try {
                    context.startActivity(
                        Intent.createChooser(shareMoment(context, m), t(R.string.j_share))
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    u.message(t(R.string.j_storage))
                }
            }
        }
        Hint(t(R.string.j_share_info))
        if (!u.demo)
            Secondary(t(R.string.j_delete), Icons.Rounded.DeleteOutline, tint = Danger) {
                confirm = true
            }
    }
    if (confirm)
        Confirm(
            t(R.string.j_delete_moment),
            t(R.string.j_delete_confirm),
            t(R.string.j_delete),
            { confirm = false },
            true,
        ) {
            confirm = false
            u.task {
                db.delete(c.id, id)
                if (u.current == Route(Page.MOMENT, id)) u.back()
            }
        }
}
