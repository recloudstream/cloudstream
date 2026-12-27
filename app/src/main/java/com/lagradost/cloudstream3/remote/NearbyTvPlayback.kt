package com.lagradost.cloudstream3.remote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.syncproviders.SupabaseCloudSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.security.KeyFactory
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object NearbyTvPlayback {
    private const val DISCOVERY_TIMEOUT_MS = 7_000L

    fun watchOnTv(activity: FragmentActivity, url: String, apiName: String, title: String) {
        chooseTv(activity) { device ->
            activity.lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        postJson(
                            device,
                            "/v1/watch",
                            JSONObject()
                                .put("url", url)
                                .put("apiName", apiName)
                                .put("title", title),
                            "Bearer ${device.token}",
                        )
                    }
                    toast(activity, "Opening on ${device.name}.")
                } catch (t: Throwable) {
                    logError(t)
                    toast(activity, t.message ?: "Could not connect to the TV.")
                }
            }
        }
    }

    fun linkAccountToTv(activity: FragmentActivity) {
        if (!SupabaseCloudSync.isConfigured) {
            SupabaseCloudSync.open(activity)
            return
        }
        if (!SupabaseCloudSync.hasSession(activity)) {
            toast(activity, "Sign in to cloud sync before linking a TV.")
            SupabaseCloudSync.open(activity)
            return
        }
        chooseTv(activity) { device -> showPairCodePrompt(activity, device) }
    }

    private fun showPairCodePrompt(activity: FragmentActivity, device: TvDevice) {
        val code = EditText(activity).apply {
            hint = activity.getString(R.string.cloud_sync_tv_enter_code)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
        }
        val password = EditText(activity).apply {
            hint = activity.getString(R.string.cloud_sync_password)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val fields = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
            addView(code)
            addView(password)
        }
        AlertDialog.Builder(activity)
            .setTitle(device.name)
            .setMessage(SupabaseCloudSync.accountEmail(activity).orEmpty())
            .setView(fields)
            .setPositiveButton(R.string.cloud_sync_tv_link_phone) { _, _ ->
                val pairingCode = code.text.toString().trim()
                if (pairingCode.length != 6 || pairingCode.any { !it.isDigit() }) {
                    toast(activity, "Enter the 6-digit code shown on the TV.")
                    return@setPositiveButton
                }
                val enteredPassword = password.text.toString()
                password.text.clear()
                linkAccount(activity, device, pairingCode, enteredPassword)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun linkAccount(
        activity: FragmentActivity,
        device: TvDevice,
        code: String,
        password: String,
    ) {
        activity.lifecycleScope.launch {
            try {
                val credentialsJson = withContext(Dispatchers.IO) {
                    SupabaseCloudSync.credentialsForPairing(activity, password)
                }
                withContext(Dispatchers.IO) {
                    val info = getJson(device, "/v1/info")
                    val publicKeyBytes = Base64.decode(
                        info.getString("publicKey"),
                        Base64.NO_WRAP,
                    )
                    val generator = KeyPairGenerator.getInstance("EC").apply {
                        initialize(ECGenParameterSpec("secp256r1"))
                    }
                    val clientKeyPair = generator.generateKeyPair()
                    val publicKey = KeyFactory.getInstance("EC")
                        .generatePublic(X509EncodedKeySpec(publicKeyBytes))
                    val agreement = KeyAgreement.getInstance("ECDH")
                    agreement.init(clientKeyPair.private)
                    agreement.doPhase(publicKey, true)
                    val digest = MessageDigest.getInstance("SHA-256")
                    digest.update(code.toByteArray(StandardCharsets.UTF_8))
                    val secret = SecretKeySpec(digest.digest(agreement.generateSecret()), "AES")
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.ENCRYPT_MODE, secret)
                    cipher.updateAAD(code.toByteArray(StandardCharsets.UTF_8))
                    val encrypted = cipher.doFinal(credentialsJson.toByteArray(StandardCharsets.UTF_8))

                    postJson(
                        device,
                        "/v1/pair",
                        JSONObject()
                            .put("code", code)
                            .put(
                                "clientPublicKey",
                                Base64.encodeToString(clientKeyPair.public.encoded, Base64.NO_WRAP),
                            )
                            .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                            .put("encryptedSession", Base64.encodeToString(encrypted, Base64.NO_WRAP)),
                    )
                }
                toast(activity, "Account linked to ${device.name}.")
            } catch (t: Throwable) {
                logError(t)
                toast(activity, t.message ?: "Could not link the TV account.")
            }
        }
    }

    private fun chooseTv(activity: FragmentActivity, onSelected: (TvDevice) -> Unit) {
        val manager = activity.getSystemService(NsdManager::class.java)
        val devices = linkedMapOf<String, TvDevice>()
        val handler = Handler(Looper.getMainLooper())
        var finished = false
        var started = false

        lateinit var listener: NsdManager.DiscoveryListener
        fun finish() {
            if (finished) return
            finished = true
            handler.removeCallbacksAndMessages(null)
            if (started) {
                try {
                    manager.stopServiceDiscovery(listener)
                } catch (t: Throwable) {
                    logError(t)
                }
            }
            val found = devices.values.toList()
            if (found.isEmpty()) {
                toast(activity, activity.getString(R.string.cloud_sync_tv_no_devices))
            } else {
                AlertDialog.Builder(activity)
                    .setTitle(R.string.cloud_sync_watch_on_tv)
                    .setItems(found.map { it.name }.toTypedArray()) { _, index ->
                        onSelected(found[index])
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
        }

        listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                started = true
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.trimEnd('.').equals(
                        TvPlaybackReceiver.SERVICE_TYPE.trimEnd('.'),
                        ignoreCase = true,
                    )
                ) return

                manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        logError(IllegalStateException("Could not resolve TV: $errorCode"))
                    }

                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        if (finished) return
                        val token = resolved.attributes["token"]?.let {
                            String(it, StandardCharsets.UTF_8)
                        } ?: return
                        val host = resolved.host ?: return
                        devices[resolved.serviceName] = TvDevice(
                            name = resolved.serviceName,
                            host = host.hostAddress ?: return,
                            port = resolved.port,
                            token = token,
                        )
                    }
                })
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                devices.remove(serviceInfo.serviceName)
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                try {
                    manager.stopServiceDiscovery(this)
                } catch (t: Throwable) {
                    logError(t)
                }
                toast(activity, "TV discovery failed ($errorCode).")
                finished = true
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                logError(IllegalStateException("Could not stop TV discovery: $errorCode"))
            }
        }

        try {
            manager.discoverServices(
                TvPlaybackReceiver.SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                listener,
            )
            handler.postDelayed({ finish() }, DISCOVERY_TIMEOUT_MS)
        } catch (t: Throwable) {
            logError(t)
            toast(activity, t.message ?: "TV discovery could not start.")
        }
    }

    private fun getJson(device: TvDevice, path: String): JSONObject =
        JSONObject(request(device, path, "GET", null, null))

    private fun postJson(
        device: TvDevice,
        path: String,
        body: JSONObject,
        authorization: String? = null,
    ) {
        request(device, path, "POST", body.toString(), authorization)
    }

    private fun request(
        device: TvDevice,
        path: String,
        method: String,
        body: String?,
        authorization: String?,
    ): String {
        val address = if (device.host.contains(':')) "[${device.host}]" else device.host
        val connection = (URL("http://$address:${device.port}$path").openConnection()
                as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 10_000
            requestMethod = method
            setRequestProperty("Accept", "application/json")
            authorization?.let { setRequestProperty("Authorization", it) }
        }
        try {
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use {
                    it.write(body.toByteArray(StandardCharsets.UTF_8))
                }
            }
            val status = connection.responseCode
            val response = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(StandardCharsets.UTF_8)
                ?.use { it.readText() }
                .orEmpty()
            if (status !in 200..299) {
                throw IllegalStateException(
                    try {
                        JSONObject(response).optString("error").ifBlank {
                            "TV request failed with HTTP $status."
                        }
                    } catch (_: Exception) {
                        "TV request failed with HTTP $status."
                    }
                )
            }
            return response
        } finally {
            connection.disconnect()
        }
    }

    private fun toast(context: Context, message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    private data class TvDevice(
        val name: String,
        val host: String,
        val port: Int,
        val token: String,
    )
}
