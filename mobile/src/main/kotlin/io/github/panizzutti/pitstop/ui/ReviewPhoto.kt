package io.github.panizzutti.pitstop.ui

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.*
import kotlinx.coroutines.CancellationException

/** Load exactly one gallery item on demand. No thumbnail cache or shared intent. */
@Composable
internal fun ReviewPhoto(stop: String, hit: PhotoHit, label: String) {
    val source = hit.source ?: return
    val u = LocalUi.current
    var show by remember(source) { mutableStateOf(false) }
    TextButton({ show = true }) {
        Icon(Icons.Rounded.Photo, null, modifier = Modifier.size(18.dp), tint = Blue)
        Spacer(Modifier.width(6.dp))
        Txt(label, 14, Blue, FontWeight.Bold)
    }
    if (!show) return
    FullDialog(label, { show = false }) {
        ReviewImage(source, hit, label) { u.app.watch.source(stop, hit) }
    }
}

/** Open only the selected visit. Decode a single original at a time, including missed shots. */
@Composable
internal fun DayPhotos(
    visit: DayVisit,
    details: String,
    car: Vehicle,
    choice: DayChoice,
    waiting: Boolean,
    change: (DayChoice) -> Unit,
) {
    val u = LocalUi.current
    val t = u.t
    val photos = remember(visit) { visit.set.photos.sortedBy { it.at } }
    var index by rememberSaveable(visit.batch.id) { mutableIntStateOf(-1) }
    val count = t.count(R.plurals.photos, photos.size)
    Row(
        Modifier.fillMaxWidth()
            .clip(SmallRadius)
            .clickable(enabled = !waiting) { index = 0 }
            .heightIn(min = 44.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(18.dp), tint = Blue)
        Txt(count, 13, Blue, FontWeight.Bold)
        Hint(details, modifier = Modifier.weight(1f))
    }
    val chosen = photos.getOrNull(index) ?: return
    val label = t(R.string.day_photos)
    var editing by rememberSaveable(visit.batch.id, chosen) { mutableStateOf(false) }
    FullDialog(label, { if (editing) editing = false else index = -1 }) {
        if (photos.size > 1 && !editing)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { index-- }, enabled = index > 0) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.day_photo_previous))
                }
                Txt((index + 1).toString() + " / " + photos.size, 15, Mint, FontWeight.Bold)
                IconButton(onClick = { index++ }, enabled = index < photos.lastIndex) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, t(R.string.day_photo_next))
                }
            }
        key(chosen) {
            val original = visit.readings.firstOrNull { it.source == chosen }
            val changed = chosen in choice.edits
            val hit =
                if (changed) choice.edits[chosen]?.let { PhotoHit(it, source = chosen) }
                else original
            ReviewImage(chosen, hit, label, Modifier.weight(1f), !editing, changed) {
                u.app.watch.daySource(visit.batch.id, chosen)
            }
            if (editing) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    DayReading(car, hit?.receipt ?: original?.receipt, { editing = false }) {
                        change(choice.edit(chosen, it))
                        editing = false
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    TextButton(
                        onClick = { change(choice.edit(chosen, null, restore = changed)) },
                        enabled = !waiting,
                        modifier = Modifier.weight(1f),
                    ) {
                        Txt(
                            t(if (changed) R.string.day_undo_shot else R.string.day_ignore_shot),
                            14,
                            Muted,
                            FontWeight.Bold,
                        )
                    }
                    Secondary(
                        t(R.string.day_correct_shot),
                        Icons.Rounded.Edit,
                        Modifier.weight(1.45f),
                        tint = Mint,
                        enabled = !waiting,
                    ) {
                        editing = true
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewImage(
    source: CameraPhoto,
    hit: PhotoHit?,
    label: String,
    modifier: Modifier = Modifier,
    showReading: Boolean = true,
    changed: Boolean = false,
    load: suspend () -> Bitmap?,
) {
    val t = LocalLang.current
    var bitmap by remember(source) { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(source) {
        bitmap =
            try {
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        loading = false
    }
    Column(
        modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val photo = bitmap
        val r = hit?.receipt
        if (showReading) Hint(t.time(source.at))
        if (photo != null) {
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }
            var bounds by remember { mutableStateOf(IntSize.Zero) }
            val state = rememberTransformableState { centroid, zoom, pan, _ ->
                val previous = scale
                scale = (scale * zoom).coerceIn(1f, 6f)
                val x = bounds.width * (scale - 1) / 2
                val y = bounds.height * (scale - 1) / 2
                val centre = Offset(bounds.width / 2f, bounds.height / 2f)
                val pivot = if (centroid.isSpecified) centroid - centre else Offset.Zero
                val next = pivot + (offset - pivot) * (scale / previous) + pan
                offset = Offset(next.x.coerceIn(-x, x), next.y.coerceIn(-y, y))
            }
            Image(
                photo.asImageBitmap(),
                label,
                Modifier.weight(1f)
                    .fillMaxWidth()
                    .clip(Radius)
                    .background(Color.Black)
                    .onSizeChanged { bounds = it }
                    .transformable(state)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                scale = if (scale == 1f) 2.5f else 1f
                                offset = Offset.Zero
                            }
                        )
                    }
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
                contentScale = ContentScale.Fit,
            )
            if (showReading) Hint(t(R.string.ps_pinch_or_double_tap_to_zoom))
        } else if (loading) CircularProgressIndicator(color = Mint)
        else
            Hint(
                t(R.string.ps_the_original_photo_is_unavailable_check_your),
                Coral,
            )
        if (showReading)
            Tile(padding = 14, gap = 6) {
                Caption(
                    t(
                        if (changed && r != null) R.string.day_my_shot
                        else R.string.ps_from_this_picture
                    ),
                    Blue,
                )
                if (r == null)
                    Hint(t(if (changed) R.string.day_ignored_shot else R.string.day_photo_unread))
                else if (r.odometer != null)
                    Txt(
                        t.num(r.odometer, 1) + " " + r.distanceUnit.orEmpty(),
                        22,
                        White,
                        FontWeight.Bold,
                    )
                else {
                    Txt(
                        t.num(r.quantity, 3) +
                            " " +
                            (r.unit ?: r.measure()) +
                            " × " +
                            t.num(r.price, 3, true),
                        16,
                        White,
                        FontWeight.Bold,
                    )
                    Txt(
                        t.money(
                            r.total?.toString()?.toCents(),
                            r.currency ?: LocalCar.current.currency,
                        ),
                        20,
                        Mint,
                        FontWeight.Bold,
                    )
                }
            }
    }
}
