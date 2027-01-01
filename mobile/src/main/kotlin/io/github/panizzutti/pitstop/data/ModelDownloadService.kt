package io.github.panizzutti.pitstop.data

import android.app.*
import android.content.Intent
import android.os.IBinder
import io.github.panizzutti.pitstop.*
import io.github.panizzutti.pitstop.i18n.appText
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** Continues a user-requested transfer when the display locks, on mobile data or Wi-Fi. */
open class ModelDownloadService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val voice
        get() = this is VoiceDownloadService

    private val model: ModelTransfer
        get() = (application as GarageApp).let { if (voice) it.voices else it.gemma }

    private val noticeId
        get() = if (voice) 99 else 98

    private val channel
        get() = if (voice) "voice-pack" else "model"

    private val notices
        get() = getSystemService(NotificationManager::class.java)

    private var observing: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(percent: Int): Notification {
        val content =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val pause =
            PendingIntent.getService(
                this,
                0,
                Intent(this, javaClass).setAction("PAUSE"),
                PendingIntent.FLAG_IMMUTABLE,
            )
        return Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(
                appText(
                    when {
                        voice && percent >= 100 -> R.string.natural_check
                        voice -> R.string.natural_progress
                        percent >= 100 -> R.string.gemma_check
                        else -> R.string.gemma_progress
                    }
                )
            )
            .setContentText(
                if (percent >= 100) null
                else
                    percent.toString() +
                        "% · " +
                        (model.state.value.bytes / 1_000_000).toString() +
                        " / " +
                        ((model.total + 999_999) / 1_000_000) +
                        " MB"
            )
            .setContentIntent(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent, percent >= 100)
            .addAction(
                Notification.Action.Builder(null, appText(R.string.gemma_pause), pause).build()
            )
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "PAUSE") {
            model.pause()
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            notices.createNotificationChannel(
                NotificationChannel(
                    channel,
                    appText(if (voice) R.string.natural_title else R.string.gemma_channel),
                    NotificationManager.IMPORTANCE_LOW,
                )
            )
            val progress = model.state.value.percent(model.total)
            startForeground(noticeId, notification(progress))
        } catch (_: RuntimeException) {
            model.failedStart()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        // A very quick pause can precede Android dispatching the original start command.
        if (model.state.value.phase !in setOf(ModelPhase.GETTING, ModelPhase.CHECKING)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val transfer = model.transfer()
        observing?.cancel()
        observing = serviceScope.launch {
            if (transfer != null) {
                val updates = launch {
                    model.state
                        .map { it.percent(model.total) }
                        .distinctUntilChanged()
                        .collect { percent ->
                            try {
                                notices.notify(noticeId, notification(percent))
                            } catch (_: SecurityException) {}
                        }
                }
                transfer.join()
                updates.cancel()
            }
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        model.pause()
        stopSelf()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}

class VoiceDownloadService : ModelDownloadService()
