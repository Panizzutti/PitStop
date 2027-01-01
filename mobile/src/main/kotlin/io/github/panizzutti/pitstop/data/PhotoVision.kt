package io.github.panizzutti.pitstop.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.ImagePart
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.content
import com.google.mlkit.genai.prompt.generateContentRequest
import io.github.panizzutti.pitstop.GarageApp
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class VisionInput(
    val bitmap: Bitmap,
    val context: PhotoContext,
    val source: Uri? = null,
)

internal data class VisionOutput(val receipt: Receipt?, val engine: Engine?)

/**
 * Only called during a foreground, local scan. A single image retry never reuses a successful
 * neighbour's values, and all calls are bounded regardless of model output.
 */
internal object PhotoVision {
    private val inference = Mutex()

    private suspend fun <T> attempt(block: suspend () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }

    /**
     * Decode only the display rectangle at native resolution. If the photo was rotated by EXIF or
     * the gallery item disappeared, keep the already oriented in-memory pixels.
     */
    @Suppress("DEPRECATION")
    private fun original(app: GarageApp, uri: Uri, preview: Bitmap, crop: Rect): Bitmap? {
        if (uri.scheme != "content") return null
        val bytes =
            app.contentResolver.openInputStream(uri)?.bounded(24 * 1024 * 1024) ?: return null
        val orientation = ExifInterface(bytes.inputStream())
        if (orientation.rotationDegrees != 0 || orientation.isFlipped) return null
        val src = BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
        try {
            if (src.width !in 1..50000 || src.height !in 1..50000 || src.width <= preview.width)
                return null
            val region =
                Rect(
                    crop.left * src.width / preview.width,
                    crop.top * src.height / preview.height,
                    crop.right * src.width / preview.width,
                    crop.bottom * src.height / preview.height,
                )
            val opts =
                BitmapFactory.Options().apply {
                    inSampleSize = 1
                    while (
                        maxOf(region.width(), region.height()) / inSampleSize > 1600
                    ) inSampleSize *= 2
                }
            return src.decodeRegion(region, opts)
        } finally {
            src.recycle()
        }
    }

    /** Keep some of the housing around the display for context. */
    internal fun focus(app: GarageApp, item: VisionInput): Bitmap {
        val image = item.bitmap
        val w = image.width
        val h = image.height
        val pixels = IntArray(w * h)
        image.getPixels(pixels, 0, w, 0, 0, w, h)
        val box = DisplayWindow.locate(pixels, w, h) ?: return image
        val x = box[0] + box[2] / 2
        val y = box[1] + box[3] / 2
        val half = box[2] * 7 / 8
        val area =
            if (2 * half < minOf(w, h))
                Rect(maxOf(0, x - half), maxOf(0, y - half), minOf(w, x + half), minOf(h, y + half))
            else Rect(box[0], box[1], box[0] + box[2], box[1] + box[3])
        item.source?.let { uri ->
            try {
                original(app, uri, image, area)?.let {
                    return it
                }
            } catch (_: Exception) {
                /* Continue with the preview. */
            }
        }
        return Bitmap.createBitmap(image, area.left, area.top, area.width(), area.height())
    }

    private suspend fun gemma(
        client: GemmaClient,
        input: List<VisionInput>,
        prompt: String,
    ): String? {
        val images = input.map { item ->
            ByteArrayOutputStream().use { out ->
                val codec =
                    if (maxOf(item.bitmap.width, item.bitmap.height) <= 960)
                        Bitmap.CompressFormat.PNG
                    else Bitmap.CompressFormat.JPEG
                check(item.bitmap.compress(codec, 96, out))
                out.toByteArray()
            }
        }
        return client.ask(images, prompt)
    }

    private suspend fun nano(input: List<VisionInput>, prompt: String): String? {
        val model = Generation.getClient()
        return try {
            val user =
                content(com.google.mlkit.genai.prompt.Content.Role.USER) {
                    for (item in input) addPart(ImagePart(item.bitmap))
                    addPart(TextPart(prompt))
                }
            val request =
                generateContentRequest(user) {
                    temperature = .1f
                    maxOutputTokens = 480
                }
            withTimeoutOrNull(24_000) {
                model.generateContent(request).candidates.firstOrNull()?.text
            }
        } finally {
            model.close()
        }
    }

    suspend fun read(
        app: GarageApp,
        input: List<VisionInput>,
        task: PhotoTask,
    ): List<VisionOutput> =
        withContext(Dispatchers.IO) {
            require(input.size in 1..3)
            inference.withLock {
                val results = input.map { VisionOutput(null, null) }.toMutableList()
                val remaining = input.indices.toMutableList()
                for (engine in listOf(Engine.GEMMA, Engine.NANO)) {
                    if (remaining.isEmpty()) break
                    if (engine == Engine.GEMMA && !app.gemma.ready) continue
                    if (
                        engine == Engine.NANO &&
                            (task == PhotoTask.STOP && !app.watch.visible ||
                                Scanner.status() != FeatureStatus.AVAILABLE)
                    )
                        continue
                    val client = if (engine == Engine.GEMMA) GemmaClient(app) else null
                    try {
                        suspend fun request(indices: List<Int>, retry: Boolean): Boolean {
                            ensureActive()
                            val photos = indices.map { i ->
                                val item = input[i]
                                if (retry && task != PhotoTask.MILEAGE)
                                    item.copy(bitmap = focus(app, item))
                                else item
                            }
                            val kind =
                                if (
                                    retry &&
                                        task == PhotoTask.STOP &&
                                        photos.single().bitmap !== input[indices.single()].bitmap
                                )
                                    PhotoTask.FUEL
                                else task
                            val prompt =
                                photoPrompt(kind, indices.size, retry) +
                                    if (kind != PhotoTask.FUEL) {
                                        val context = input[indices.first()].context
                                        context.mileageHint() +
                                            if (
                                                kind == PhotoTask.STOP &&
                                                    context.diesel &&
                                                    indices.size == 3
                                            )
                                                "\nThese images may be two separate fills (diesel and HVO) and a total odometer, in ANY order. Use only visible evidence. Do not assign fuel by order or volume. Keep the two pump readings separate."
                                            else ""
                                    } else ""
                            for (i in indices) results[i] = VisionOutput(null, engine)
                            val answer =
                                try {
                                    attempt {
                                        if (client == null) nano(photos, prompt)
                                        else gemma(client, photos, prompt)
                                    }
                                } finally {
                                    for ((n, i) in indices.withIndex()) if (
                                        photos[n].bitmap !== input[i].bitmap
                                    )
                                        photos[n].bitmap.recycle()
                                } ?: return false
                            val rows = PhotoResult.rows(answer, indices.size) ?: return true
                            val decoded = rows.mapIndexed { pos, row ->
                                row?.let {
                                    PhotoResult.receipt(it, kind, input[indices[pos]].context)
                                }
                            }
                            // rows() has already required the exact array length. A non-object
                            // may signal broken alignment. For aligned objects, retain each valid
                            // reading and only retry the one whose numbers failed validation.
                            if (rows.size > 1 && rows.any { it == null }) return true
                            for ((position, index) in indices.withIndex()) {
                                val item = input[index]
                                val receipt = decoded[position]
                                if (receipt == null) {
                                    // An explicit {} does not need another full-image inference,
                                    // but a small display inside a larger photo deserves a crop.
                                    if (
                                        task == PhotoTask.STOP &&
                                            !retry &&
                                            rows[position]?.isEmpty() == true
                                    ) {
                                        val crop = focus(app, item)
                                        if (crop === item.bitmap) remaining.remove(index)
                                        else crop.recycle()
                                    }
                                    continue
                                }
                                val checkDigits =
                                    indices.size > 1 ||
                                        receipt.odometer != null ||
                                        kotlin.math.abs(
                                            receipt.quantity!! * receipt.price!! - receipt.total!!
                                        ) > .005001
                                val display =
                                    if (checkDigits && task != PhotoTask.MILEAGE)
                                        Scanner.confirmedDisplay(item.bitmap, item.context)
                                    else null
                                val value =
                                    when {
                                        display == null -> VisionOutput(receipt, engine)
                                        PumpValues.morePrecise(receipt, display) ->
                                            VisionOutput(
                                                receipt.copy(quantity = display.quantity),
                                                Engine.DISPLAY,
                                            )
                                        receipt.odometer != null ||
                                            receipt.total != display.total ||
                                            receipt.price != display.price ->
                                            VisionOutput(display, Engine.DISPLAY)
                                        else -> VisionOutput(receipt, engine)
                                    }
                                results[index] = value
                                remaining.remove(index)
                            }
                            return true
                        }
                        val hadAnswer = request(remaining.toList(), false)
                        if (hadAnswer) {
                            for (index in remaining.toList()) if (!request(listOf(index), true))
                                break
                        }
                    } finally {
                        client?.close()
                    }
                }
                results
            }
        }
}
