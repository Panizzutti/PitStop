package io.github.panizzutti.pitstop.stops

import android.app.*
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.os.PowerManager
import io.github.panizzutti.pitstop.GarageApp
import io.github.panizzutti.pitstop.MainActivity
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.Vehicle
import io.github.panizzutti.pitstop.data.uuid
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.i18n.appText
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class PhotoStatus(
    val id: String,
    val car: String,
    val mode: PhotoMode,
    val progress: ScanProgress,
)

internal data class PhotoNotice(val car: String, val mode: PhotoMode, val result: ScanReport?)

/**
 * The application owns the work. Leaving a screen, launching the camera and locking the phone
 * detach observers only. A durable work list handles process death, even for picker-only grants.
 */
internal class PhotoScans(
    private val app: GarageApp,
    private val scanner: RecentPhotos = RecentPhotos(app),
) {
    private val current = MutableStateFlow<PhotoStatus?>(null)
    val status = current.asStateFlow()
    val notice = MutableStateFlow<PhotoNotice?>(null)
    private var worker: Job? = null
    private var discard = false
    private var starting: CompletableDeferred<Unit>? = null

    /** A late intent from a cancelled scan cannot release the next scan. */
    internal fun serviceStarted(id: String) {
        if (current.value?.id == id) starting?.complete(Unit)
    }

    /** Main thread. Only explicit cancellation discards partial results. */
    fun stop(id: String, forget: Boolean = true) {
        if (current.value?.id != id) return
        discard = discard || forget
        worker?.cancel()
    }

    fun start(
        car: Vehicle,
        mode: PhotoMode,
        selected: List<Uri> = emptyList(),
        request: DayRequest? = null,
    ): Boolean {
        if (current.value != null || app.store.state.value.car?.id != car.id) return false
        if (mode != PhotoMode.PICKED && !app.watch.canReadPhotos()) return false
        val old =
            app.watch.inbox.value.scan?.takeIf {
                it.car == car.id &&
                    it.mode == mode &&
                    request == null &&
                    selected.isEmpty() &&
                    it.valid(System.currentTimeMillis())
            }
        if (mode == PhotoMode.PICKED && old == null && selected.isEmpty()) return false
        if (mode == PhotoMode.DAY && old == null && request == null) return false
        val ticket = PhotoStatus(uuid(), car.id, mode, old?.progress() ?: ScanProgress(0, 0))
        current.value = ticket
        notice.value = null
        discard = false
        val requested = AtomicBoolean()
        val ready = CompletableDeferred<Unit>()
        starting = ready
        fun keepRunning() {
            if (current.value?.id != ticket.id || !requested.compareAndSet(false, true)) return
            try {
                // These scans originate in the visible activity. Start the service there
                // and promote it immediately in onStartCommand. A slow Compose frame must
                // never put the process on Android's startForegroundService crash timer.
                val intent = Intent(app, PhotoScanService::class.java).putExtra("job", ticket.id)
                if (app.startService(intent) == null) ready.complete(Unit)
            } catch (_: RuntimeException) {
                // The user may have left the activity during an automatic metadata query.
                // Keep scanning in process and rely on the checkpoint if Android stops us.
                ready.complete(Unit)
            }
        }
        // Avoid a service notification on every app launch just to query MediaStore.
        if (mode != PhotoMode.AUTO || old != null) keepRunning()
        worker =
            app.scope.launch {
                val guard = launch {
                    combine(app.store.state, app.watch.inbox, app.watch.onOpen) {
                            state,
                            inbox,
                            enabled ->
                            state.car?.id != car.id ||
                                state.failed ||
                                (inbox.active != null &&
                                    mode != PhotoMode.PICKED &&
                                    mode != PhotoMode.DAY) ||
                                (!enabled && mode == PhotoMode.AUTO)
                        }
                        .first { it }
                    stop(ticket.id)
                }
                try {
                    val result =
                        withTimeout(20 * 60_000L) {
                            // Let Android post the notification before model loading, with
                            // bounded fallback if service delivery is delayed or denied.
                            if (requested.get()) withTimeoutOrNull(2_000L) { ready.await() }
                            scanner.find(car, mode, selected, request) { progress ->
                                current.update {
                                    if (it?.id == ticket.id) it.copy(progress = progress) else it
                                }
                                if (progress.total > 0 && !requested.get())
                                    app.scope.launch { keepRunning() }
                            }
                        }
                    ensureActive()
                    notice.value = PhotoNotice(car.id, mode, result)
                } catch (_: TimeoutCancellationException) {
                    notice.value = PhotoNotice(car.id, mode, null)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    notice.value = PhotoNotice(car.id, mode, null)
                } finally {
                    guard.cancel()
                    try {
                        if (discard)
                            withContext(NonCancellable) {
                                val scan = app.watch.inbox.value.scan
                                if (scan?.car == car.id) app.watch.dropRun(scan.id)
                            }
                    } finally {
                        if (current.value?.id == ticket.id) {
                            starting = null
                            current.value = null
                        }
                    }
                }
            }
        return true
    }
}

/** A quiet, cancellable notification protects local file processing after the screen is locked. */
class PhotoScanService : Service() {
    private val scans
        get() = (application as GarageApp).scans

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observer: Job? = null
    private var wake: PowerManager.WakeLock? = null
    private var active = ""
    private val channel = "photo-processing"
    private val notices
        get() = getSystemService(NotificationManager::class.java)

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(id: String, s: ScanProgress): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open =
            PendingIntent.getActivity(
                this,
                84,
                Intent(this, MainActivity::class.java).setAction("WATCH"),
                flags,
            )
        val stop =
            PendingIntent.getService(
                this,
                id.hashCode(),
                Intent(this, PhotoScanService::class.java).setAction("STOP").putExtra("job", id),
                flags,
            )
        return Notification.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_obd)
            .setContentIntent(open)
            .setContentTitle(appText(R.string.photo_processing))
            .setContentText(
                when {
                    s.total <= 0 -> appText(R.string.photo_searching)
                    s.current >= s.total -> appText(R.string.photo_done)
                    else ->
                        Language.current(this)
                            .resourcesIn(this)
                            .getString(R.string.photo_in_progress, s.current + 1, s.total)
                }
            )
            .setProgress(s.total, s.current, s.total == 0)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, appText(R.string.stop), stop).build())
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("job").orEmpty()
        if (intent?.action == "STOP") {
            scans.stop(id)
            if (observer?.isActive != true) stopSelf(startId)
            return START_NOT_STICKY
        }
        val ticket = scans.status.value
        if (ticket?.id != id) {
            if (observer?.isActive != true) stopSelf(startId)
            return START_NOT_STICKY
        }
        try {
            notices.createNotificationChannel(
                NotificationChannel(
                    channel,
                    appText(R.string.photo_processing),
                    NotificationManager.IMPORTANCE_LOW,
                )
            )
            startForeground(84, notification(id, ticket.progress))
        } catch (_: RuntimeException) {
            stopSelf(startId)
            scans.serviceStarted(id)
            return START_NOT_STICKY
        }
        active = id
        observer?.cancel()
        release()
        wake =
            getSystemService(PowerManager::class.java)
                .newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "PitStop:photos",
                )
                .apply { acquire(20 * 60_000L) }
        observer = scope.launch {
            scans.status
                .takeWhile { it?.id == id }
                .filterNotNull()
                .map { it.progress.current to it.progress.total }
                .distinctUntilChanged()
                .drop(1) // The first progress value is already in startForeground.
                .collect {
                    scans.status.value
                        ?.takeIf { it.id == id }
                        ?.let { state ->
                            try {
                                notices.notify(84, notification(id, state.progress))
                            } catch (_: RuntimeException) {
                                /* Stop is also available in the app. */
                            }
                        }
                }
            release()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        scans.serviceStarted(id)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        scans.stop(active, forget = false)
        stopSelf()
    }

    private fun release() {
        wake?.let { if (it.isHeld) it.release() }
        wake = null
    }

    override fun onDestroy() {
        scope.cancel()
        release()
        super.onDestroy()
    }
}
