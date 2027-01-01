package io.github.panizzutti.pitstop.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.retain.RetainedEffect
import androidx.compose.runtime.retain.retain
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.genai.common.FeatureStatus
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlin.math.*
import kotlinx.coroutines.*

@Composable
fun ScanDialog(
    odometer: Boolean,
    exit: () -> Unit,
    bundle: Boolean = false,
    onSite: ((Station, Long?) -> Unit)? = null,
    apply: (Receipt) -> Unit,
) {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val context = LocalContext.current
    // Keep the photo in RAM during a rotation. Never put a bitmap in the saved-state
    // bundle or restart an already submitted online scan on activity recreation.
    val app = u.app
    DisposableEffect(u) {
        u.capturingPhoto = true
        onDispose { u.capturingPhoto = false }
    }
    var site by retain { mutableStateOf<Station?>(null) }
    val scope = retain { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    RetainedEffect(scope) { onRetire { scope.cancel() } }
    var bitmap by retain { mutableStateOf<Bitmap?>(null) }
    var source by retain { mutableStateOf<android.net.Uri?>(null) }
    var takenAt by retain { mutableStateOf<Long?>(null) }
    var camera by retain { mutableStateOf(false) }
    var online by retain { mutableStateOf(false) }
    var working by retain { mutableStateOf(false) }
    var result by retain { mutableStateOf<Analysis?>(null) }
    var problem by retain { mutableStateOf("") }
    var choice by retain { mutableIntStateOf(0) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            camera = granted
            if (!granted) problem = t(R.string.ps_camera_access_denied_you_can_still_select)
        }
    fun openPhoto(uri: android.net.Uri) {
        scope.launch {
            working = true
            problem = ""
            try {
                site = null
                var time: Long? = null
                bitmap = Scanner.photo(app.contentResolver, uri) { time = it }
                takenAt = time
                source = uri
                result = null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                problem = t(R.string.ps_could_not_open_this_photo_try_a)
            } finally {
                working = false
            }
        }
    }

    val pick =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) openPhoto(uri)
        }
    FullDialog(
        if (odometer) t(R.string.ps_read_odometer) else t(R.string.ps_pump_or_receipt),
        exit,
    ) {
        if (camera)
            CameraPanel(
                onShot = {
                    source = null
                    site = null
                    takenAt = System.currentTimeMillis()
                    bitmap = it
                    camera = false
                    result = null
                },
                cancel = { camera = false },
                onFail = {
                    problem = t(R.string.ps_camera_unavailable_try_selecting_a_photo)
                    camera = false
                },
            )
        else
            Screen {
                val image = bitmap
                val scan = result
                if (image == null) {
                    Tile {
                        Disc(
                            if (odometer) Icons.Rounded.Speed else Icons.Rounded.DocumentScanner,
                            Mint,
                            56,
                        )
                        Txt(
                            if (odometer) t(R.string.ps_photograph_the_total_mileage)
                            else t(R.string.ps_frame_the_three_amounts),
                            20,
                            White,
                            FontWeight.ExtraBold,
                        )
                        Hint(
                            if (odometer) t(R.string.ps_keep_odo_and_the_unit_visible_avoid)
                            else t(R.string.ps_include_the_total_quantity_and_unit_price)
                        )
                    }
                    Primary(
                        t(R.string.ps_take_photo),
                        Icons.Rounded.PhotoCamera,
                        enabled = !working,
                    ) {
                        problem = ""
                        if (
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA,
                            ) == PackageManager.PERMISSION_GRANTED
                        )
                            camera = true
                        else permission.launch(Manifest.permission.CAMERA)
                    }
                    if (bundle && !u.demo) {
                        if (!working) PickStopPhotos(Modifier.fillMaxWidth(), exit, ::openPhoto)
                        Hint(t(R.string.photo_bundle))
                    } else
                        Secondary(
                            t(R.string.ps_choose_a_photo),
                            Icons.Rounded.PhotoLibrary,
                            Modifier.fillMaxWidth(),
                            enabled = !working,
                        ) {
                            launchPicker({ problem = t(R.string.ps_cannot_open_file_manager) }) {
                                pick.launch(arrayOf("image/*"))
                            }
                        }
                    Hint(t(R.string.ps_the_photo_is_used_for_this_scan))
                } else {
                    Image(
                        image.asImageBitmap(),
                        t(R.string.ps_selected_image),
                        Modifier.fillMaxWidth()
                            .height(if (scan == null) 295.dp else 190.dp)
                            .clip(Radius)
                            .background(Deep),
                        contentScale = ContentScale.Fit,
                    )
                    if (scan == null) {
                        if (u.app.connection.configured && !u.demo)
                            Tile(padding = 14) {
                                Setting(
                                    t(R.string.ps_use_openai_for_this_photo),
                                    t(R.string.ps_send_this_image_via_your_server_to),
                                    online,
                                    enabled = !working,
                                ) {
                                    online = it
                                }
                            }
                        if (!online) {
                            val gemma by app.gemma.state.collectAsStateWithLifecycle()
                            val nano by app.nano.state.collectAsStateWithLifecycle()
                            LaunchedEffect(gemma.phase) {
                                if (gemma.phase != ModelPhase.READY) app.nano.refresh()
                            }
                            val reader =
                                when {
                                    gemma.phase == ModelPhase.READY -> "Gemma 4 E2B-it"
                                    nano.checking -> t(R.string.nano_checking)
                                    nano.status == FeatureStatus.AVAILABLE -> "Gemini Nano"
                                    else ->
                                        t(
                                            R.string
                                                .ps_local_scan_digital_display_recognition_ocr_and
                                        )
                                }
                            Hint(t(R.string.ps_on_device) + " · " + reader, Mint)
                        }
                        Primary(
                            if (online) t(R.string.ps_send_and_read)
                            else t(R.string.ps_read_on_device),
                            Icons.Rounded.DocumentScanner,
                            enabled = !working,
                        ) {
                            scope.launch {
                                working = true
                                problem = ""
                                try {
                                    val ref = source
                                    val time = System.currentTimeMillis()
                                    val log = u.book.summary(c.id)
                                    val info =
                                        if (ref != null && onSite != null && !online)
                                            async(Dispatchers.IO) {
                                                try {
                                                    val photos = app.pickedPhotos(listOf(ref), time)
                                                    PhotoMetadata(app)
                                                        .locate(
                                                            photos,
                                                            c.id,
                                                            log,
                                                            app.watch.inbox.value,
                                                            time,
                                                        )
                                                        .singleOrNull()
                                                } catch (e: CancellationException) {
                                                    throw e
                                                } catch (_: Exception) {
                                                    null
                                                }
                                            }
                                        else null
                                    val reading =
                                        Scanner.analyze(
                                            image,
                                            odometer,
                                            online,
                                            app,
                                            PhotoContext.from(
                                                u.book.summary(c.id),
                                                c,
                                                takenAt ?: System.currentTimeMillis(),
                                            ),
                                            source,
                                        )
                                    val meta = info?.await()
                                    site = meta?.stations?.singleOrNull()
                                    if (takenAt == null && meta?.photo?.dated == true)
                                        takenAt = meta.photo.at
                                    result = reading
                                    choice = 0
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    problem = t(R.string.ps_could_not_read_the_image)
                                } finally {
                                    working = false
                                }
                            }
                        }
                    } else {
                        val r = scan.receipt
                        val good = if (odometer) r.odometer != null else r.hasDetails()
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Txt(
                                t(R.string.ps_check_values),
                                18,
                                White,
                                FontWeight.ExtraBold,
                                Modifier.weight(1f),
                            )
                            Tag(
                                scan.engine.label(t),
                                Mint,
                            )
                        }
                        if (scan.failedModel != null) Hint(t(R.string.photo_model_fallback), Coral)
                        if (scan.fallback)
                            Hint(
                                t(R.string.ps_openai_unavailable_these_are_local_results),
                                Coral,
                            )
                        if (good) {
                            if (odometer) {
                                if (scan.choices.size <= 1) {
                                    Metric(
                                        t(R.string.ps_odometer),
                                        t.num(r.odometer, 0),
                                        r.distanceUnit ?: c.units.distance,
                                        tint = Mint,
                                        size = 32,
                                    )
                                } else
                                    scan.choices.forEachIndexed { index, item ->
                                        Tile(padding = 12, click = { choice = index }) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                RadioButton(index == choice, { choice = index })
                                                Txt(
                                                    t.num(item.value, 1) +
                                                        " " +
                                                        (item.unit ?: c.units.distance),
                                                    22,
                                                    White,
                                                    FontWeight.Bold,
                                                )
                                            }
                                        }
                                    }
                                if (!scan.verifiedOdo)
                                    Hint(
                                        t(R.string.ps_check_this_is_the_total_not_a),
                                        Coral,
                                    )
                            } else {
                                val unit =
                                    when (r.unit) {
                                        "UK_GAL" -> "gal UK"
                                        "US_GAL" -> "gal US"
                                        "KG" -> "kg"
                                        "KWH" -> "kWh"
                                        "L" -> "L"
                                        else -> c.units.volume
                                    }
                                val symbol = t.currency(r.currency ?: c.currency)
                                Tile {
                                    Metric(
                                        t(R.string.ps_paid),
                                        t.num(r.total, 2, true) + " " + symbol,
                                        tint = Mint,
                                        size = 29,
                                    )
                                    Row {
                                        Metric(
                                            t(R.string.ps_quantity),
                                            t.num(r.quantity, 3),
                                            unit,
                                            Modifier.weight(1f),
                                            size = 22,
                                        )
                                        Metric(
                                            t(R.string.ps_unit_price),
                                            t.num(r.price, 3, true),
                                            "$symbol/$unit",
                                            Modifier.weight(1f),
                                            size = 22,
                                        )
                                    }
                                    val detail =
                                        listOfNotNull(r.station, r.fuel, r.date?.let { t.date(it) })
                                            .joinToString(" · ")
                                    if (detail.isNotBlank()) Hint(detail)
                                    if (r.mismatch())
                                        Hint(
                                            t(R.string.photo_unsafe),
                                            Coral,
                                        )
                                    if (listOf(r.total, r.quantity, r.price).any { it == null })
                                        Hint(t(R.string.photo_incomplete), Coral)
                                    if (r.fuel == null)
                                        Hint(t(R.string.ps_fuel_not_visible_use_station_prices_or))
                                }
                            }
                            Primary(
                                t(R.string.ps_use_these_values),
                                Icons.Rounded.Check,
                                enabled =
                                    odometer ||
                                        (!r.mismatch() && (r.quantity != null || r.total != null)),
                            ) {
                                val selected = scan.choices.getOrNull(choice)
                                site?.let { onSite?.invoke(it, takenAt) }
                                apply(
                                    if (odometer && selected != null)
                                        Receipt(
                                            odometer = selected.value,
                                            distanceUnit = selected.unit,
                                        )
                                    else r
                                )
                            }
                        } else {
                            Hint(
                                if (scan.implausibleMileage) t(R.string.photo_odo_history)
                                else if (scan.ocrUnavailable)
                                    t(R.string.ps_the_text_reader_is_unavailable_try_again)
                                else t(R.string.ps_no_reliable_values_found_get_closer_reduce),
                                Coral,
                            )
                        }
                        if (!good || r.mismatch() || scan.failedModel != null) {
                            Secondary(
                                t(R.string.photo_try_again),
                                Icons.Rounded.DocumentScanner,
                                Modifier.fillMaxWidth(),
                            ) {
                                result = null
                            }
                        }
                        if (scan.raw.isNotBlank()) {
                            var show by remember { mutableStateOf(false) }
                            TextButton({ show = !show }) {
                                Text(t(R.string.ps_recognized_text))
                            }
                            if (show) Hint(scan.raw.take(1800))
                        }
                    }
                    Secondary(
                        t(R.string.ps_choose_another_photo),
                        Icons.Rounded.Refresh,
                        Modifier.fillMaxWidth(),
                        enabled = !working,
                    ) {
                        result = null
                        source = null
                        bitmap = null
                        online = false
                        problem = ""
                    }
                }
                if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (problem.isNotEmpty()) Hint(problem, Danger)
            }
    }
}

@Composable
private fun CameraPanel(onShot: (Bitmap) -> Unit, cancel: () -> Unit, onFail: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val t = LocalLang.current
    val scope = rememberCoroutineScope()
    val previewView = remember {
        PreviewView(context).also {
            it.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val capture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            android.util.Size(1600, 1200),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                        )
                    )
                    .build()
            )
            .build()
    }
    val executor = remember { ContextCompat.getMainExecutor(context) }
    var ready by remember { mutableStateOf(false) }
    var taking by remember { mutableStateOf(false) }
    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(context)
        val preview = Preview.Builder().build()
        var disposed = false
        var provider: ProcessCameraProvider? = null
        future.addListener(
            {
                if (!disposed)
                    try {
                        val p = future.get()
                        provider = p
                        preview.setSurfaceProvider(previewView.surfaceProvider)
                        val camera =
                            if (p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA))
                                CameraSelector.DEFAULT_BACK_CAMERA
                            else CameraSelector.DEFAULT_FRONT_CAMERA
                        p.bindToLifecycle(owner, camera, preview, capture)
                        ready = true
                    } catch (_: Exception) {
                        onFail()
                    }
            },
            executor,
        )
        onDispose {
            disposed = true
            provider?.unbind(preview, capture)
        }
    }
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AndroidView({ previewView }, Modifier.weight(1f).fillMaxWidth().clip(Radius))
        Primary(t(R.string.ps_capture), Icons.Rounded.Camera, enabled = ready && !taking) {
            taking = true
            capture.targetRotation =
                previewView.display?.rotation ?: android.view.Surface.ROTATION_0
            capture.takePicture(
                executor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        if (!scope.isActive) {
                            image.close()
                            return
                        }
                        scope.launch {
                            try {
                                val output =
                                    withContext(Dispatchers.Default) {
                                        Scanner.prepare(
                                            image.toBitmap(),
                                            image.imageInfo.rotationDegrees,
                                        )
                                    }
                                onShot(output)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                onFail()
                            } finally {
                                image.close()
                            }
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        onFail()
                    }
                },
            )
        }
        Secondary(t(R.string.ps_back), modifier = Modifier.fillMaxWidth(), onClick = cancel)
    }
}
