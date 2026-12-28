package io.github.panizzutti.pitstop.ui

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.stops.PhotoHit
import kotlinx.coroutines.CancellationException

/** Load exactly one gallery item on demand. No thumbnail cache or shared intent. */
@Composable
internal fun ReviewPhoto(stop: String, hit: PhotoHit, label: String) {
    val source = hit.source ?: return
    val u = LocalUi.current
    val t = LocalLang.current
    var show by remember(source) { mutableStateOf(false) }
    TextButton({ show = true }) {
        Icon(Icons.Rounded.Photo, null, modifier = Modifier.size(18.dp), tint = Blue)
        Spacer(Modifier.width(6.dp))
        Txt(label, 14, Blue, FontWeight.Bold)
    }
    if (!show) return
    FullDialog(label, { show = false }) {
        var bitmap by remember(source) { mutableStateOf<Bitmap?>(null) }
        var loading by remember { mutableStateOf(true) }
        LaunchedEffect(stop, source) {
            bitmap =
                try {
                    u.app.watch.source(stop, hit)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            loading = false
        }
        Column(
            Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val photo = bitmap
            val r = hit.receipt
            Hint(t.time(source.at))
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
                Hint(
                    t(
                        "Pinch or double tap to zoom.",
                        "Allarga con due dita o tocca due volte per ingrandire.",
                    )
                )
            } else if (loading) CircularProgressIndicator(color = Mint)
            else
                Hint(
                    t(
                        "The original photo is unavailable. Check your gallery and permissions.",
                        "Foto originale non disponibile. Controlla la galleria e i permessi.",
                    ),
                    Coral,
                )
            Tile(padding = 14, gap = 6) {
                Caption(t("From this picture", "Lettura della foto"), Blue)
                if (r.odometer != null)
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
}
