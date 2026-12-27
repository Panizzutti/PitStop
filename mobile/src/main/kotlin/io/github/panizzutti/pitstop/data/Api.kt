package io.github.panizzutti.pitstop.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.*
import java.net.URI
import java.net.URL
import java.security.KeyStore
import java.util.Base64
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection
import kotlinx.serialization.*

fun InputStream.bounded(max: Int = MAX_BYTES): ByteArray = use { input ->
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16384)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        require(out.size() + count <= max) { "limit" }
        out.write(buffer, 0, count)
    }
    out.toByteArray()
}

private const val KEY_ALIAS = "pitstop-server-v1"

class ConnectionPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("connection", Context.MODE_PRIVATE)
    val address
        get() = prefs.getString("url", "").orEmpty()

    val configured
        get() = address.isNotBlank() && prefs.contains("grant")

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let {
            return it
        }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    fun save(url: String, token: String) {
        val base = serverAddress(url)
        val secret = token.trim()
        require(validToken(secret))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(base.toByteArray())
        val encoded =
            Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(secret.toByteArray()))
        check(prefs.edit().putString("url", base).putString("grant", encoded).commit())
    }

    fun client(): Api {
        val base = address
        check(configured)
        val payload = Base64.getDecoder().decode(prefs.getString("grant", null)!!)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, payload, 0, 12))
        cipher.updateAAD(base.toByteArray())
        return Api(base, cipher.doFinal(payload, 12, payload.size - 12).decodeToString())
    }

    fun clear() {
        check(prefs.edit().clear().commit())
    }
}

fun serverAddress(text: String): String {
    val uri = URI(text.trim())
    require(
        uri.scheme.equals("https", true) &&
            !uri.host.isNullOrEmpty() &&
            uri.userInfo == null &&
            uri.query == null &&
            uri.fragment == null &&
            uri.port in -1..65535 &&
            uri.normalize() == uri
    )
    return uri.toASCIIString().trimEnd('/') + "/"
}

fun validToken(s: String) = s.length in 32..256 && s.all { it.code in 33..126 }

class ApiError(val status: Int) : IOException()

data class Remote(val book: Book, val etag: String)

class Api(url: String, private val token: String) {
    private val base = serverAddress(url)
    val origin = digest(base.toByteArray())

    init {
        require(validToken(token))
    }

    private fun exchange(
        path: String,
        method: String,
        bytes: ByteArray? = null,
        type: String = "application/json",
        match: String? = null,
    ): Pair<ByteArray, String> {
        val connection = URL(base + path).openConnection() as HttpsURLConnection
        try {
            connection.requestMethod = method
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 12_000
            connection.readTimeout = 55_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer " + token)
            if (match != null) connection.setRequestProperty("If-Match", match)
            if (bytes != null) {
                require(bytes.size <= MAX_BYTES) { "limit" }
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", type)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            if (connection.responseCode !in 200..299) throw ApiError(connection.responseCode)
            return connection.inputStream.bounded(if (method == "GET") MAX_BYTES else 65536) to
                connection.getHeaderField("ETag").orEmpty()
        } finally {
            connection.disconnect()
        }
    }

    fun fetch(): Remote {
        val (bytes, etag) = exchange("api/v1/book", "GET")
        require(Regex("\"[a-f0-9]{64}\"").matches(etag))
        val text = bytes.decodeToString(throwOnInvalidSequence = true)
        val root = codec.parseToJsonElement(text) as kotlinx.serialization.json.JsonObject
        require(root.keys.containsAll(listOf("schema", "vehicles", "fills", "costs", "drives")))
        return Remote(codec.decodeFromString<Book>(text).checked(), etag)
    }

    fun put(etag: String, book: Book) {
        exchange(
            "api/v1/book",
            "PUT",
            codec.encodeToString(book.checked()).toByteArray(),
            match = etag,
        )
    }

    fun analyze(jpeg: ByteArray, odometer: Boolean): Receipt {
        val path = if (odometer) "odometer" else "receipt"
        val (result, _) = exchange("api/v1/scan/" + path, "POST", jpeg, "image/jpeg")
        return codec.decodeFromString<Receipt>(result.decodeToString()).clean()
    }
}
