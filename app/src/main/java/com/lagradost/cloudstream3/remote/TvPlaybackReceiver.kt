package com.lagradost.cloudstream3.remote

import android.app.AlertDialog
import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Base64
import com.lagradost.cloudstream3.CommonActivity
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.syncproviders.SupabaseCloudSync
import com.lagradost.cloudstream3.ui.result.START_ACTION_RESUME_LATEST
import com.lagradost.cloudstream3.utils.AppContextUtils.loadResult
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object TvPlaybackReceiver {
    const val SERVICE_TYPE = "_cloudstream-tv._tcp."
    private const val MAX_HEADER_BYTES = 16 * 1024
    private const val MAX_BODY_BYTES = 32 * 1024
    private const val PAIR_CODE_TTL_MS = 2 * 60 * 1000L
    private const val MAX_PAIR_FAILURES = 5

    private val random = SecureRandom()
    private var appContext: Context? = null
    private var server: ServerSocket? = null
    private var nsdManager: NsdManager? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var clients: ExecutorService? = null
    private var tvKeyPair: KeyPair? = null
    private var watchToken: String? = null
    private var pairingCode: String? = null
    private var pairingExpiresAt = 0L
    private var pairingFailures = 0

    val isRunning: Boolean
        @Synchronized get() = server?.isClosed == false

    @Synchronized
    fun start(context: MainActivity) {
        if (isRunning) return
        appContext = context.applicationContext
        try {
            tvKeyPair = KeyPairGenerator.getInstance("EC").apply {
                initialize(ECGenParameterSpec("secp256r1"))
            }.generateKeyPair()
            watchToken = ByteArray(24).also(random::nextBytes)
                .let { Base64.encodeToString(it, Base64.NO_WRAP or Base64.URL_SAFE) }
            val socket = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(0))
            }
            server = socket
            clients = Executors.newFixedThreadPool(4)
            registerNsd(context.applicationContext, socket.localPort)
            Thread({ acceptLoop(socket) }, "cloudstream-tv-receiver").apply {
                isDaemon = true
                start()
            }
        } catch (t: Throwable) {
            stop()
            logError(t)
        }
    }

    @Synchronized
    fun stop() {
        registration?.let { listener ->
            try {
                nsdManager?.unregisterService(listener)
            } catch (t: Throwable) {
                logError(t)
            }
        }
        registration = null
        nsdManager = null
        try {
            server?.close()
        } catch (t: Throwable) {
            logError(t)
        }
        server = null
        clients?.shutdownNow()
        clients = null
        tvKeyPair = null
        watchToken = null
        synchronized(this) {
            pairingCode = null
            pairingExpiresAt = 0
            pairingFailures = 0
        }
    }

    fun showPairingCode(context: Context) {
        if (!isRunning) {
            (context as? MainActivity)?.let(::start)
        }
        val code = synchronized(this) {
            random.nextInt(1_000_000).toString().padStart(6, '0').also {
                pairingCode = it
                pairingExpiresAt = System.currentTimeMillis() + PAIR_CODE_TTL_MS
                pairingFailures = 0
            }
        }
        AlertDialog.Builder(context)
            .setTitle(R.string.cloud_sync_tv_link_phone)
            .setMessage("${context.getString(R.string.cloud_sync_tv_link_code)}\n\n$code")
            .setPositiveButton(R.string.cancel) { _, _ -> clearPairingCode() }
            .setOnCancelListener { clearPairingCode() }
            .show()
    }

    private fun clearPairingCode() = synchronized(this) {
        pairingCode = null
        pairingExpiresAt = 0
        pairingFailures = 0
    }

    private fun registerNsd(context: Context, port: Int) {
        val manager = context.getSystemService(NsdManager::class.java)
        nsdManager = manager
        val service = NsdServiceInfo().apply {
            serviceName = listOf(Build.MANUFACTURER, Build.MODEL)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" ")
                .ifBlank { "CloudStream TV" }
            serviceType = SERVICE_TYPE
            this.port = port
            setAttribute("token", watchToken.orEmpty())
            setAttribute("version", "1")
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                logError(IllegalStateException("TV discovery registration failed: $errorCode"))
            }
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                logError(IllegalStateException("TV discovery removal failed: $errorCode"))
            }
        }
        registration = listener
        manager.registerService(service, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (_: SocketException) {
                break
            } catch (t: Throwable) {
                logError(t)
                continue
            }
            try {
                clients?.execute { handleClient(client) } ?: client.close()
            } catch (t: Throwable) {
                logError(t)
                client.close()
            }
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 10_000
            val response = try {
                if (!client.inetAddress.isLocalAddress()) {
                    HttpResponse(403, JSONObject().put("error", "Local network only.").toString())
                } else {
                    route(readRequest(client))
                }
            } catch (t: Throwable) {
                logError(t)
                HttpResponse(400, JSONObject().put("error", "Invalid request.").toString())
            }
            try {
                val bytes = response.body.toByteArray(StandardCharsets.UTF_8)
                val header = "HTTP/1.1 ${response.status} ${response.reason}\r\n" +
                        "Content-Type: application/json; charset=utf-8\r\n" +
                        "Content-Length: ${bytes.size}\r\n" +
                        "Connection: close\r\n\r\n"
                client.getOutputStream().apply {
                    write(header.toByteArray(StandardCharsets.US_ASCII))
                    write(bytes)
                    flush()
                }
            } catch (t: Throwable) {
                logError(t)
            }
        }
    }

    private fun route(request: HttpRequest): HttpResponse {
        if (request.method == "GET" && request.path == "/v1/info") {
            val key = tvKeyPair ?: return error(503, "Receiver unavailable.")
            return ok(
                JSONObject()
                    .put("publicKey", Base64.encodeToString(key.public.encoded, Base64.NO_WRAP))
                    .put("deviceName", Build.MODEL ?: "CloudStream TV")
                    .toString()
            )
        }

        if (request.method == "POST" && request.path == "/v1/pair") {
            return pairAccount(request.body)
        }

        if (request.method == "POST" && request.path == "/v1/watch") {
            if (request.headers["authorization"] != "Bearer ${watchToken}") {
                return error(401, "Unauthorized.")
            }
            val data = JSONObject(request.body)
            val url = data.getString("url")
            val apiName = data.getString("apiName")
            val title = data.getString("title")
            if (url.isBlank() || apiName.isBlank() || url.length > 8_192 ||
                apiName.length > 256 || title.length > 512
            ) {
                return error(400, "Invalid playback request.")
            }
            val activity = CommonActivity.activity as? MainActivity
                ?: return error(503, "Open CloudStream on the TV first.")
            activity.runOnUiThread {
                activity.loadResult(url, apiName, title, START_ACTION_RESUME_LATEST)
            }
            return ok(JSONObject().put("ok", true).toString())
        }

        return error(404, "Not found.")
    }

    private fun pairAccount(body: String): HttpResponse {
        val code = synchronized(this) {
            val expected = pairingCode
            if (expected == null || System.currentTimeMillis() > pairingExpiresAt) {
                pairingCode = null
                return error(410, "Pairing code expired.")
            }
            expected
        }
        val data = JSONObject(body)
        val providedCode = data.optString("code")
        if (providedCode != code) {
            synchronized(this) {
                pairingFailures++
                if (pairingFailures >= MAX_PAIR_FAILURES) clearPairingCode()
            }
            return error(401, "Invalid pairing code.")
        }

        val keyPair = tvKeyPair ?: return error(503, "Receiver unavailable.")
        val peerKeyBytes = Base64.decode(data.getString("clientPublicKey"), Base64.NO_WRAP)
        val peerKey = KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(peerKeyBytes))
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(keyPair.private)
        agreement.doPhase(peerKey, true)
        val sharedKey = derivePairingKey(agreement.generateSecret(), code)

        val iv = Base64.decode(data.getString("iv"), Base64.NO_WRAP)
        val encrypted = Base64.decode(data.getString("encryptedSession"), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(sharedKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(code.toByteArray(StandardCharsets.UTF_8))
        val sessionJson = String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)

        val context = appContext ?: return error(503, "Receiver unavailable.")
        try {
            SupabaseCloudSync.signInPairedAccount(context, sessionJson)
        } catch (t: Throwable) {
            clearPairingCode()
            logError(t)
            return error(401, t.message ?: "TV account sign-in failed.")
        }
        clearPairingCode()
        (CommonActivity.activity as? MainActivity)?.let { activity ->
            activity.runOnUiThread { SupabaseCloudSync.open(activity) }
        }
        return ok(JSONObject().put("ok", true).toString())
    }

    private fun derivePairingKey(sharedSecret: ByteArray, code: String): ByteArray {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        digest.update(code.toByteArray(StandardCharsets.UTF_8))
        return digest.digest(sharedSecret)
    }

    private fun readRequest(socket: Socket): HttpRequest {
        val input = BufferedInputStream(socket.getInputStream())
        val headerBytes = ByteArrayOutputStream()
        var endMatch = 0
        while (headerBytes.size() < MAX_HEADER_BYTES) {
            val next = input.read()
            if (next < 0) throw IOException("Unexpected end of request.")
            headerBytes.write(next)
            endMatch = when {
                endMatch == 0 && next == '\r'.code -> 1
                endMatch == 1 && next == '\n'.code -> 2
                endMatch == 2 && next == '\r'.code -> 3
                endMatch == 3 && next == '\n'.code -> 4
                next == '\r'.code -> 1
                else -> 0
            }
            if (endMatch == 4) break
        }
        if (endMatch != 4) throw IOException("Request headers are too large.")

        val lines = headerBytes.toString(StandardCharsets.ISO_8859_1.name())
            .split("\r\n")
        val requestLine = lines.firstOrNull()?.split(" ") ?: throw IOException("Invalid request.")
        if (requestLine.size != 3) throw IOException("Invalid request line.")
        val headers = lines.drop(1).mapNotNull { line ->
            val separator = line.indexOf(':')
            if (separator <= 0) null else
                line.substring(0, separator).trim().lowercase() to line.substring(separator + 1).trim()
        }.toMap()
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        if (length < 0 || length > MAX_BODY_BYTES) throw IOException("Request body is too large.")
        val bodyBytes = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(bodyBytes, offset, length - offset)
            if (read < 0) throw IOException("Incomplete request body.")
            offset += read
        }
        return HttpRequest(
            requestLine[0],
            requestLine[1],
            headers,
            String(bodyBytes, StandardCharsets.UTF_8),
        )
    }

    private fun InetAddress.isLocalAddress(): Boolean =
        isSiteLocalAddress || isLinkLocalAddress || isLoopbackAddress

    private fun ok(body: String) = HttpResponse(200, body)
    private fun error(status: Int, message: String) =
        HttpResponse(status, JSONObject().put("error", message).toString())

    private data class HttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: String,
    )

    private data class HttpResponse(val status: Int, val body: String) {
        val reason: String
            get() = when (status) {
                200 -> "OK"
                400 -> "Bad Request"
                401 -> "Unauthorized"
                403 -> "Forbidden"
                404 -> "Not Found"
                410 -> "Gone"
                else -> "Service Unavailable"
            }
    }
}
