package io.github.panizzutti.pitstop.data

import android.app.Service
import android.content.*
import android.os.*
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.*
import java.util.concurrent.Executors
import kotlinx.coroutines.*

/**
 * A private process contains low-memory and native driver failures. Images cross a pipe instead of
 * the Binder transaction buffer. The service never receives an image path or URI.
 */
class GemmaService : Service() {
    // A rapid unbind/rebind must never load two copies of the model at the same time.
    private companion object {
        val worker = Executors.newSingleThreadExecutor()
    }

    @Volatile private var closed = false
    private var reader: GemmaReader? = null
    private val incoming =
        Messenger(
            Handler(Looper.getMainLooper()) { message ->
                val reply = message.replyTo
                val pipe = message.obj as? ParcelFileDescriptor
                if (pipe != null && reply != null) {
                    worker.execute {
                        val answer = runCatching {
                            DataInputStream(
                                    ParcelFileDescriptor.AutoCloseInputStream(pipe).buffered()
                                )
                                .use { input ->
                                    val prompt = input.readUTF()
                                    val count = input.readInt()
                                    require(count in 1..3)
                                    val images =
                                        List(count) {
                                            val size = input.readInt()
                                            require(size in 1..6_000_000)
                                            ByteArray(size).also { input.readFully(it) }
                                        }
                                    check(!closed && gemmaFile.length() == GEMMA_BYTES)
                                    val model =
                                        reader
                                            ?: GemmaReader(
                                                    gemmaFile.path,
                                                    gemmaCache.apply { mkdirs() }.path,
                                                )
                                                .also { reader = it }
                                    check(!closed)
                                    model.read(images, prompt)
                                }
                        }
                            .getOrNull()
                        try {
                            reply.send(
                                Message.obtain().apply {
                                    data =
                                        Bundle().apply { putString("answer", answer?.take(8000)) }
                                }
                            )
                        } catch (_: RemoteException) {
                            /* The user left the scanner. */
                        }
                    }
                } else pipe?.close()
                true
            }
        )

    override fun onBind(intent: Intent): IBinder = incoming.binder

    override fun onDestroy() {
        closed = true
        worker.execute { reader?.close() }
        super.onDestroy()
    }
}

/** One binding per foreground scan. Unbind on back, timeout, model failure and success. */
internal class GemmaClient(private val app: Context) : ServiceConnection, AutoCloseable {
    private val connected = CompletableDeferred<Messenger?>()
    private var bound = false
    @Volatile private var reply: CompletableDeferred<String?>? = null

    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        connected.complete(Messenger(binder))
    }

    override fun onServiceDisconnected(name: ComponentName) {
        connected.complete(null)
        reply?.complete(null)
    }

    override fun onNullBinding(name: ComponentName) = onServiceDisconnected(name)

    override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)

    /**
     * Bound the transfer itself as well as inference. A native engine still completing an earlier
     * request may not have opened the read end when this client is cancelled.
     */
    private suspend fun writeRequest(
        pipe: ParcelFileDescriptor,
        images: List<ByteArray>,
        prompt: String,
    ): Boolean =
        withTimeoutOrNull(15_000L) {
            val fd = pipe.fileDescriptor
            // Android 9 and 10 expose poll but not fcntlInt. With a single writer
            // POLLOUT guarantees a write up to PIPE_BUF won't wait for the model.
            val olderPipe =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Os.fcntlInt(
                        fd,
                        OsConstants.F_SETFL,
                        Os.fcntlInt(fd, OsConstants.F_GETFL, 0) or OsConstants.O_NONBLOCK,
                    )
                    null
                } else
                    arrayOf(
                        StructPollfd().apply {
                            this.fd = pipe.fileDescriptor
                            events = OsConstants.POLLOUT.toShort()
                        }
                    )
            suspend fun write(bytes: ByteArray) {
                var sent = 0
                while (sent < bytes.size) {
                    currentCoroutineContext().ensureActive()
                    try {
                        val remaining = bytes.size - sent
                        val size =
                            if (olderPipe == null) remaining
                            else {
                                if (Os.poll(olderPipe, 100) == 0) continue
                                if (
                                    (olderPipe.first().revents.toInt() and OsConstants.POLLOUT) == 0
                                )
                                    throw IOException("Vision pipe closed")
                                minOf(remaining, 4096)
                            }
                        val n = Os.write(fd, bytes, sent, size)
                        if (n <= 0) throw IOException("Vision pipe closed")
                        sent += n
                    } catch (e: ErrnoException) {
                        if (e.errno != OsConstants.EAGAIN && e.errno != OsConstants.EINTR) throw e
                        delay(5)
                    }
                }
            }
            fun header(block: DataOutputStream.() -> Unit): ByteArray =
                ByteArrayOutputStream()
                    .apply { DataOutputStream(this).use { it.block() } }
                    .toByteArray()
            write(
                header {
                    writeUTF(prompt)
                    writeInt(images.size)
                }
            )
            for (image in images) {
                require(image.size in 1..6_000_000)
                write(header { writeInt(image.size) })
                write(image)
            }
            true
        } ?: false

    suspend fun ask(images: List<ByteArray>, prompt: String): String? =
        withContext(Dispatchers.IO) {
            if (!bound) {
                bound =
                    app.bindService(
                        Intent(app, GemmaService::class.java),
                        this@GemmaClient,
                        Context.BIND_AUTO_CREATE,
                    )
                if (!bound) return@withContext null
            }
            val server = withTimeoutOrNull(12_000) { connected.await() } ?: return@withContext null
            val answer = CompletableDeferred<String?>()
            reply = answer
            val messenger =
                Messenger(
                    Handler(Looper.getMainLooper()) {
                        answer.complete(it.data.getString("answer"))
                        true
                    }
                )
            val (read, write) = ParcelFileDescriptor.createPipe()
            try {
                read.use {
                    server.send(
                        Message.obtain().apply {
                            obj = it
                            replyTo = messenger
                        }
                    )
                }
                if (!write.use { writeRequest(it, images, prompt) }) return@withContext null
                withTimeoutOrNull(75_000L + (images.size - 1) * 35_000L) { answer.await() }
            } finally {
                reply = null
                write.close()
            }
        }

    override fun close() {
        if (bound) {
            app.unbindService(this)
            bound = false
        }
    }
}
