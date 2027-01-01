@file:Suppress("DEPRECATION")

package io.github.panizzutti.pitstop.obd

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import java.io.*
import java.net.*
import java.util.UUID
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

@kotlinx.serialization.Serializable
data class Endpoint(val type: String, val address: String, val port: Int = 35000)

fun privateAddress(host: String): InetAddress {
    val octets = host.split('.')
    require(
        octets.size == 4 &&
            octets.all { s -> s.length in 1..3 && s.all(Char::isDigit) && s.toInt() in 0..255 }
    )
    val address = InetAddress.getByAddress(octets.map { it.toInt().toByte() }.toByteArray())
    require(address.isSiteLocalAddress || address.isLinkLocalAddress)
    return address
}

@SuppressLint("MissingPermission")
fun transport(context: Context, endpoint: Endpoint): ElmChannel {
    if (endpoint.type == "WIFI") return WifiElm(context, endpoint)
    val adapter =
        context.getSystemService(BluetoothManager::class.java)?.adapter ?: throw IOException()
    val device = adapter.getRemoteDevice(endpoint.address)
    return when (endpoint.type) {
        "BT" -> ClassicElm(device)
        "BLE" -> BleElm(context, device)
        else -> throw IOException()
    }
}

/** Collect fragmented notifications or stream data up to the ELM prompt. */
abstract class FramedElm : ElmChannel {
    private val frames = ArrayBlockingQueue<ByteArray>(256)
    protected val closed = AtomicBoolean(false)

    protected abstract fun send(bytes: ByteArray)

    protected abstract fun release()

    protected fun feed(bytes: ByteArray) {
        if (bytes.isNotEmpty() && !closed.get() && !frames.offer(bytes)) close()
    }

    protected fun readStream(input: InputStream) {
        thread(isDaemon = true, name = "elm-reader") {
            try {
                val buf = ByteArray(1024)
                while (!closed.get()) {
                    val n = input.read(buf)
                    if (n < 0) break
                    feed(buf.copyOf(n))
                }
            } catch (_: IOException) {
                // Transport loss is signaled to the polling coroutine on close.
            } finally {
                close()
            }
        }
    }

    override fun query(command: String, timeoutMs: Long): String {
        if (closed.get()) throw EOFException()
        frames.clear()
        val end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        send((command + "\r").toByteArray(Charsets.US_ASCII))
        val data = StringBuilder()
        while (data.length < 8192) {
            val chunk =
                frames.poll((end - System.nanoTime()).coerceAtLeast(0), TimeUnit.NANOSECONDS)
                    ?: throw SocketTimeoutException()
            if (chunk.isEmpty()) throw EOFException()
            for (b in chunk) {
                if (b.toInt() == 62) return data.toString()
                if (b.toInt() in 1..127) data.append(b.toInt().toChar())
            }
        }
        throw IOException("ELM frame too long")
    }

    final override fun close() {
        if (closed.compareAndSet(false, true)) {
            frames.clear()
            frames.offer(ByteArray(0))
            try {
                release()
            } catch (_: Exception) {
                // Transport may have disconnected before the reader closed.
            }
        }
    }
}

private class WifiElm(val context: Context, val endpoint: Endpoint) : FramedElm() {
    private val socket = Socket()

    override fun connect() {
        val addr = privateAddress(endpoint.address)
        require(endpoint.port in 1..65535)
        val cm = context.getSystemService(ConnectivityManager::class.java)
        // The adapter's Wi-Fi frequently has no Internet, so mobile data may
        // still be the default route. Bind only this socket to the adapter LAN.
        cm.allNetworks
            .firstOrNull { network ->
                cm.getNetworkCapabilities(network)
                    ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                    cm.getLinkProperties(network)?.routes?.any {
                        !it.isDefaultRoute && it.matches(addr)
                    } == true
            }
            ?.bindSocket(socket)
        socket.connect(InetSocketAddress(addr, endpoint.port), 10000)
        socket.tcpNoDelay = true
        readStream(socket.getInputStream())
    }

    override fun send(bytes: ByteArray) {
        socket.getOutputStream().write(bytes)
    }

    override fun release() {
        socket.close()
    }
}

@SuppressLint("MissingPermission")
private class ClassicElm(device: BluetoothDevice) : FramedElm() {
    private val socket =
        device.createRfcommSocketToServiceRecord(
            UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
        )

    override fun connect() {
        socket.connect()
        readStream(socket.inputStream)
    }

    override fun send(bytes: ByteArray) {
        socket.outputStream.write(bytes)
        socket.outputStream.flush()
    }

    override fun release() = socket.close()
}

private fun gattId(id: String) = UUID.fromString("0000$id-0000-1000-8000-00805f9b34fb")

private fun uartId(id: Int) = UUID.fromString("6e40000$id-b5a3-f393-e0a9-e50e24dcca9e")

/** Known serial services mapped to notification and write characteristic UUIDs. */
private val serialProfiles =
    mapOf(
        gattId("ffe0") to (gattId("ffe1") to gattId("ffe1")),
        gattId("fff0") to (gattId("fff1") to gattId("fff2")),
        uartId(1) to (uartId(3) to uartId(2)),
        gattId("18f0") to (gattId("2af0") to gattId("2af1")),
        gattId("ff00") to (gattId("ff01") to gattId("ff02")),
    )

internal fun serialProfile(service: UUID) = serialProfiles[service]

@SuppressLint("MissingPermission")
private class BleElm(private val context: Context, private val device: BluetoothDevice) :
    FramedElm() {
    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var tx: BluetoothGattCharacteristic? = null
    @Volatile private var rx: BluetoothGattCharacteristic? = null
    private val ready = CountDownLatch(1)
    private val sent = ArrayBlockingQueue<Boolean>(2)
    private val cccd = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private val cb =
        object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) {
                if (
                    status != BluetoothGatt.GATT_SUCCESS ||
                        state == BluetoothProfile.STATE_DISCONNECTED
                ) {
                    close()
                } else if (state == BluetoothProfile.STATE_CONNECTED && !g.discoverServices())
                    close()
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    close()
                    return
                }
                runCatching {
                    val notify = BluetoothGattCharacteristic.PROPERTY_NOTIFY
                    val indicate = BluetoothGattCharacteristic.PROPERTY_INDICATE
                    val write =
                        BluetoothGattCharacteristic.PROPERTY_WRITE or
                            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE
                    // Only known serial services. Never try writing to arbitrary GATT
                    // characteristics.
                    for (service in g.services) {
                        val pair = serialProfile(service.uuid) ?: continue
                        val input = service.getCharacteristic(pair.first) ?: continue
                        val output = service.getCharacteristic(pair.second) ?: continue
                        if (
                            input.properties and (notify or indicate) == 0 ||
                                output.properties and write == 0
                        )
                            continue
                        val descriptor = input.getDescriptor(cccd) ?: continue
                        if (!g.setCharacteristicNotification(input, true)) continue
                        rx = input
                        tx = output
                        val value =
                            if (input.properties and notify != 0)
                                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                        val started =
                            if (Build.VERSION.SDK_INT >= 33)
                                g.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
                            else {
                                descriptor.value = value
                                g.writeDescriptor(descriptor)
                            }
                        if (started) return
                    }
                    close()
                }
                    .onFailure { close() }
            }

            override fun onDescriptorWrite(
                g: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                if (status != BluetoothGatt.GATT_SUCCESS) close() else ready.countDown()
            }

            @Deprecated("For Android 12 and earlier")
            override fun onCharacteristicChanged(
                g: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                if (characteristic.uuid == rx?.uuid) characteristic.value?.let { feed(it.copyOf()) }
            }

            override fun onCharacteristicChanged(
                g: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                if (characteristic.uuid == rx?.uuid) feed(value.copyOf())
            }

            override fun onCharacteristicWrite(
                g: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                sent.offer(status == BluetoothGatt.GATT_SUCCESS)
            }
        }

    override fun connect() {
        val link =
            device.connectGatt(context, false, cb, BluetoothDevice.TRANSPORT_LE)
                ?: throw IOException()
        gatt = link
        if (closed.get()) {
            link.close()
            throw IOException()
        }
        if (!ready.await(18, TimeUnit.SECONDS) || closed.get()) throw IOException()
        if (tx == null) throw UnsupportedAdapter()
    }

    override fun send(bytes: ByteArray) {
        val g = gatt ?: throw IOException()
        val out = tx ?: throw IOException()
        val type =
            if (out.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0)
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        sent.clear()
        val started =
            if (Build.VERSION.SDK_INT >= 33)
                g.writeCharacteristic(out, bytes, type) == BluetoothStatusCodes.SUCCESS
            else {
                out.writeType = type
                out.value = bytes
                g.writeCharacteristic(out)
            }
        if (!started || sent.poll(3, TimeUnit.SECONDS) != true) throw IOException()
    }

    override fun release() {
        ready.countDown()
        sent.offer(false)
        gatt?.disconnect()
        gatt?.close()
        gatt = null
    }
}
