package io.github.panizzutti.pitstop.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import io.github.panizzutti.pitstop.GarageApp
import java.io.ByteArrayOutputStream
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await

@kotlinx.serialization.Serializable
enum class Engine {
    OCR,
    NANO,
    GEMMA,
    OPENAI,
    DISPLAY,
}

data class Analysis(
    val receipt: Receipt,
    val engine: Engine,
    val choices: List<OdoChoice>,
    val raw: String,
    val fallback: Boolean,
    val verifiedOdo: Boolean = false,
    val ocrUnavailable: Boolean = false,
    val failedModel: Engine? = null,
    val implausibleMileage: Boolean = false,
)

object Scanner {
    internal fun captureTime(
        date: String?,
        offset: String?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? = runCatching {
        val taken =
            LocalDateTime.parse(
                date ?: return null,
                DateTimeFormatter.ofPattern("uuuu:MM:dd HH:mm:ss", Locale.ROOT)
                    .withResolverStyle(java.time.format.ResolverStyle.STRICT),
            )
        val localZone = offset?.let { runCatching { ZoneOffset.of(it) }.getOrNull() } ?: zone
        taken.atZone(localZone).toInstant().toEpochMilli().takeIf {
            it in 1..System.currentTimeMillis() + 60_000
        }
    }
        .getOrNull()

    suspend fun photo(
        resolver: ContentResolver,
        uri: Uri,
        onTime: ((Long?) -> Unit)? = null,
    ): Bitmap =
        withContext(Dispatchers.IO) {
            require(uri.scheme == ContentResolver.SCHEME_CONTENT)
            val bytes = requireNotNull(resolver.openInputStream(uri)).bounded(24 * 1024 * 1024)
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            require(opts.outHeight in 1..50000 && opts.outWidth in 1..50000)
            opts.inJustDecodeBounds = false
            while (
                maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > 3200
            ) opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
            val exif = runCatching { ExifInterface(bytes.inputStream()) }.getOrNull()
            onTime?.invoke(
                captureTime(
                    exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
                    exif?.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
                )
            )
            val src = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts))
            prepare(src, exif?.rotationDegrees ?: 0, exif?.isFlipped == true)
        }

    fun prepare(src: Bitmap, rotation: Int = 0, flip: Boolean = false): Bitmap {
        val scale = (2000f / maxOf(src.width, src.height)).coerceAtMost(1f)
        val matrix =
            Matrix().apply {
                postScale(if (flip) -scale else scale, scale)
                postRotate(rotation.toFloat())
            }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    // A failed check is not evidence that the device lacks AICore.
    suspend fun status(): Int? =
        withContext(Dispatchers.IO) {
            try {
                val model = Generation.getClient()
                try {
                    withTimeoutOrNull(6000) { model.checkStatus() }
                } finally {
                    model.close()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

    suspend fun download(progress: (Long, Long) -> Unit) =
        withContext(Dispatchers.IO) {
            val model = Generation.getClient()
            try {
                var total = 0L
                model.download().collect { state ->
                    when (state) {
                        is DownloadStatus.DownloadStarted -> {
                            total = state.bytesToDownload
                            progress(0, total)
                        }
                        is DownloadStatus.DownloadProgress ->
                            progress(state.totalBytesDownloaded, total)
                        is DownloadStatus.DownloadFailed -> throw state.e
                        else -> Unit
                    }
                }
            } finally {
                model.close()
            }
        }

    private fun segments(bitmap: Bitmap, inverse: Boolean = false): List<Segments.NumberRow> {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return Segments.detect(pixels, w, h, inverse)
    }

    /**
     * A local visual cross-check catches a model rounding a visible hundredth of a litre away. No
     * digit is derived from the amount divided by the unit price.
     */
    internal fun confirmedDisplay(bitmap: Bitmap, context: PhotoContext): Receipt? {
        val pump =
            Segments.pump(segments(bitmap)) ?: Segments.pump(segments(bitmap, true)) ?: return null
        return context
            .pump(Receipt(total = pump[0], quantity = pump[1], price = pump[2]))
            .takeIf(PumpValues::complete)
    }

    private suspend fun recognize(bitmap: Bitmap): String? {
        return try {
            val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                withTimeoutOrNull(90_000) {
                    reader.process(InputImage.fromBitmap(bitmap, 0)).await().text
                }
            } finally {
                reader.close()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun withDigits(
        choices: List<OdoChoice>,
        bright: List<Segments.NumberRow>,
        dark: () -> List<Segments.NumberRow>,
    ): List<OdoChoice> {
        val display =
            (bright + if (choices.isEmpty()) dark() else emptyList())
                .filter { it.decimals < 0 && it.digits.length in 5..8 }
                .map { OdoChoice(it.digits.toDouble(), null, 5) }
        return (choices + display).distinctBy { it.value }.take(8)
    }

    // One local pass per image. No server, network capability or language model
    // is passed into this path. Odometer confidence uses original OCR evidence.
    suspend fun inspectStop(bitmap: Bitmap, context: PhotoContext = PhotoContext()): Analysis? =
        withContext(Dispatchers.IO) {
            val bright = segments(bitmap)
            val dark by lazy { segments(bitmap, true) }
            val pump = Segments.pump(bright) ?: Segments.pump(dark)
            if (pump != null)
                return@withContext Analysis(
                    context
                        .pump(Receipt(total = pump[0], quantity = pump[1], price = pump[2]))
                        .takeIf(PumpValues::complete) ?: return@withContext null,
                    Engine.DISPLAY,
                    emptyList(),
                    "",
                    false,
                )
            val raw = recognize(bitmap) ?: throw java.io.IOException("OCR unavailable")
            ensureActive()
            val r =
                context.pump(ReceiptParser.parse(raw)).copy(odometer = null, distanceUnit = null)
            val fields = listOfNotNull(r.total, r.quantity, r.price).size
            if (
                fields >= 2 ||
                    fields == 1 && r.fuel != null && (r.currency != null || r.unit != null)
            )
                return@withContext Analysis(r, Engine.OCR, emptyList(), raw, false)
            if (fields != 0 || r.currency != null) return@withContext null
            val list = context.choose(withDigits(Odometer.candidates(raw), bright) { dark })
            val top = list.firstOrNull() ?: return@withContext null
            val verified = Odometer.reliable(list)
            if (!verified && !Odometer.possible(raw, list)) return@withContext null
            Analysis(
                Receipt(odometer = top.value, distanceUnit = top.unit),
                Engine.OCR,
                list,
                raw,
                false,
                verified,
            )
        }

    suspend fun analyze(
        bitmap: Bitmap,
        odo: Boolean,
        online: Boolean,
        app: GarageApp,
        context: PhotoContext,
        source: Uri? = null,
    ): Analysis =
        withContext(Dispatchers.IO) {
            val task = if (odo) PhotoTask.MILEAGE else PhotoTask.FUEL
            if (online) {
                val remote =
                    try {
                        val jpeg =
                            ByteArrayOutputStream().use { out ->
                                require(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out))
                                out.toByteArray()
                            }
                        app.connection.client().analyze(jpeg, odo)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                if (remote != null) {
                    val result =
                        if (odo)
                            Receipt(odometer = remote.odometer, distanceUnit = remote.distanceUnit)
                        else context.pump(remote).copy(odometer = null, distanceUnit = null)
                    if (
                        (!odo && PumpValues.complete(result)) ||
                            (odo &&
                                result.odometer != null &&
                                context
                                    .choose(
                                        listOf(OdoChoice(result.odometer, result.distanceUnit, 10))
                                    )
                                    .isNotEmpty())
                    ) {
                        return@withContext Analysis(
                            result,
                            Engine.OPENAI,
                            emptyList(),
                            "",
                            false,
                            verifiedOdo = odo,
                        )
                    }
                }
            }
            val model =
                PhotoVision.read(app, listOf(VisionInput(bitmap, context, source)), task).single()
            val r = model.receipt
            if (model.engine != null && r != null) {
                return@withContext Analysis(
                    r,
                    model.engine,
                    emptyList(),
                    "",
                    online,
                    verifiedOdo = odo,
                )
            }
            ensureActive()
            val bright = segments(bitmap)
            val dark by lazy { segments(bitmap, true) }
            if (!odo) {
                val display = Segments.pump(bright) ?: Segments.pump(dark)
                if (display != null) {
                    val amount =
                        context.pump(
                            Receipt(total = display[0], quantity = display[1], price = display[2])
                        )
                    if (PumpValues.complete(amount))
                        return@withContext Analysis(
                            amount,
                            Engine.DISPLAY,
                            emptyList(),
                            "",
                            online,
                            failedModel = model.engine,
                        )
                }
            }
            val text = recognize(bitmap)
            ensureActive()
            val raw = text.orEmpty()
            val possible =
                if (odo) withDigits(Odometer.candidates(raw), bright) { dark } else emptyList()
            val choices = context.choose(possible)
            val local =
                if (odo)
                    Receipt(
                        odometer = choices.firstOrNull()?.value,
                        distanceUnit = choices.firstOrNull()?.unit,
                    )
                else
                    context
                        .pump(ReceiptParser.parse(raw))
                        .copy(odometer = null, distanceUnit = null)
            Analysis(
                local,
                Engine.OCR,
                choices,
                raw,
                online,
                verifiedOdo = Odometer.reliable(choices),
                ocrUnavailable = text == null,
                failedModel = model.engine,
                implausibleMileage = possible.isNotEmpty() && choices.isEmpty(),
            )
        }
}
