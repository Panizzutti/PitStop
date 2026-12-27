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
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.time.*
import kotlin.math.*
import kotlinx.coroutines.*

@Composable
fun ScanDialog(odometer: Boolean, exit: () -> Unit, apply: (Receipt) -> Unit) {
    val t = LocalLang.current
    val u = LocalUi.current
    val c = LocalCar.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var camera by remember { mutableStateOf(false) }
    var online by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Analysis?>(null) }
    var problem by remember { mutableStateOf("") }
    var choice by remember { mutableIntStateOf(0) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            camera = granted
            if (!granted)
                problem =
                    t(
                        "Camera access denied. You can still select a photo.",
                        "Fotocamera non autorizzata. Puoi scegliere una foto.",
                    )
        }
    val pick =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                scope.launch {
                    working = true
                    problem = ""
                    try {
                        bitmap = Scanner.photo(context.contentResolver, uri)
                        result = null
                    } catch (_: Exception) {
                        problem =
                            t(
                                "Could not open this photo. Try a JPEG or PNG.",
                                "Foto non leggibile. Prova un JPEG o PNG.",
                            )
                    } finally {
                        working = false
                    }
                }
        }

    FullDialog(
        if (odometer) t("Read odometer", "Leggi contachilometri")
        else t("Pump or receipt", "Pompa o scontrino"),
        exit,
    ) {
        if (camera)
            CameraPanel(
                onShot = {
                    bitmap = it
                    camera = false
                    result = null
                },
                cancel = { camera = false },
                onFail = {
                    problem =
                        t(
                            "Camera unavailable. Try selecting a photo.",
                            "Fotocamera non disponibile. Scegli una foto.",
                        )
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
                            if (odometer)
                                t("Photograph the total mileage", "Fotografa i chilometri totali")
                            else t("Frame the three amounts", "Inquadra i tre valori"),
                            20,
                            White,
                            FontWeight.ExtraBold,
                        )
                        Hint(
                            if (odometer)
                                t(
                                    "Keep ODO and the unit visible. Avoid trip, range and speed. Only take photos while parked.",
                                    "Includi ODO e l’unità. Evita parziale, autonomia e velocità. Scatta solo a veicolo fermo.",
                                )
                            else
                                t(
                                    "Include the total, quantity and unit price. Hold the phone parallel to the display and avoid glare.",
                                    "Includi il totale, la quantità e il prezzo unitario. Tieni il telefono parallelo al display ed evita i riflessi.",
                                )
                        )
                    }
                    Primary(
                        t("Take photo", "Scatta foto"),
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
                    Secondary(
                        t("Choose a photo", "Scegli una foto"),
                        Icons.Rounded.PhotoLibrary,
                        Modifier.fillMaxWidth(),
                        enabled = !working,
                    ) {
                        pick.launch(arrayOf("image/*"))
                    }
                    Hint(
                        t(
                            "The photo is used for this scan. It won’t be attached to the log.",
                            "La foto serve per la lettura e non verrà allegata al registro.",
                        )
                    )
                } else {
                    Image(
                        image.asImageBitmap(),
                        t("Selected image", "Foto selezionata"),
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
                                    t("Use OpenAI for this photo", "Usa OpenAI per questa foto"),
                                    t(
                                        "Send this image via your server to OpenAI. API usage may be billed. Local recognition takes over if unavailable.",
                                        "Invia l’immagine tramite il tuo server a OpenAI. L’API può comportare costi. In caso di errore subentra la lettura locale.",
                                    ),
                                    online,
                                    enabled = !working,
                                ) {
                                    online = it
                                }
                            }
                        else
                            Hint(
                                t(
                                    "Local scan · digital display recognition, OCR and Gemini Nano where available.",
                                    "Lettura locale · display digitale, OCR e Gemini Nano sui dispositivi compatibili.",
                                )
                            )
                        Primary(
                            if (online) t("Send and read", "Invia e leggi")
                            else t("Read on device", "Leggi sul dispositivo"),
                            Icons.Rounded.DocumentScanner,
                            enabled = !working,
                        ) {
                            scope.launch {
                                working = true
                                problem = ""
                                try {
                                    result =
                                        Scanner.analyze(image, odometer, online, u.app.connection)
                                    choice = 0
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    problem =
                                        t(
                                            "Could not read the image.",
                                            "Lettura dell’immagine non riuscita.",
                                        )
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
                                t("Check values", "Controlla i valori"),
                                18,
                                White,
                                FontWeight.ExtraBold,
                                Modifier.weight(1f),
                            )
                            Tag(
                                when (scan.engine) {
                                    Engine.OPENAI -> "OpenAI"
                                    Engine.OCR -> "OCR"
                                    Engine.NANO -> "Gemini Nano"
                                    Engine.DISPLAY -> t("Display", "Display")
                                },
                                Mint,
                            )
                        }
                        if (scan.fallback)
                            Hint(
                                t(
                                    "OpenAI unavailable. These are local results.",
                                    "OpenAI non disponibile. Risultati locali.",
                                ),
                                Coral,
                            )
                        if (good) {
                            if (odometer) {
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
                                        t(
                                            "Check this is the total, not a trip counter.",
                                            "Verifica che sia il totale e non il parziale.",
                                        ),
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
                                        t("Paid", "Importo"),
                                        t.num(r.total, 2, true) + " " + symbol,
                                        tint = Mint,
                                        size = 29,
                                    )
                                    Row {
                                        Metric(
                                            t("Quantity", "Quantità"),
                                            t.num(r.quantity, 3),
                                            unit,
                                            Modifier.weight(1f),
                                            size = 22,
                                        )
                                        Metric(
                                            t("Unit price", "Prezzo unitario"),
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
                                            t(
                                                "Values disagree. Check the original.",
                                                "Valori non coerenti. Verifica la foto.",
                                            ),
                                            Coral,
                                        )
                                    if (r.fuel == null)
                                        Hint(
                                            t(
                                                "Fuel not visible. Use station prices or choose the product in the form.",
                                                "Carburante non visibile. Usa i prezzi dell’impianto o scegli il prodotto nel modulo.",
                                            )
                                        )
                                }
                            }
                            Primary(
                                t("Use these values", "Usa questi valori"),
                                Icons.Rounded.Check,
                            ) {
                                val selected = scan.choices.getOrNull(choice)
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
                                if (scan.ocrUnavailable)
                                    t(
                                        "The text reader is unavailable. Try again or enter the values manually.",
                                        "Lettore di testo non disponibile. Riprova o inserisci i dati a mano.",
                                    )
                                else
                                    t(
                                        "No reliable values found. Get closer, reduce glare or type the numbers in the form.",
                                        "Nessun valore leggibile. Avvicinati, riduci i riflessi o inserisci i dati nel modulo.",
                                    ),
                                Coral,
                            )
                        }
                        if (scan.raw.isNotBlank()) {
                            var show by remember { mutableStateOf(false) }
                            TextButton({ show = !show }) {
                                Text(t("Recognized text", "Testo riconosciuto"))
                            }
                            if (show) Hint(scan.raw.take(1800))
                        }
                    }
                    Secondary(
                        t("Choose another photo", "Cambia foto"),
                        Icons.Rounded.Refresh,
                        Modifier.fillMaxWidth(),
                        enabled = !working,
                    ) {
                        result = null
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
        Primary(t("Capture", "Scatta"), Icons.Rounded.Camera, enabled = ready && !taking) {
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
        Secondary(t("Back", "Indietro"), modifier = Modifier.fillMaxWidth(), onClick = cancel)
    }
}
