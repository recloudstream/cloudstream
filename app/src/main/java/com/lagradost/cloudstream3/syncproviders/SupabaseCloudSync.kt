package com.lagradost.cloudstream3.syncproviders

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.lagradost.cloudstream3.BuildConfig
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.plugins.PluginManager
import com.lagradost.cloudstream3.plugins.RepositoryManager
import com.lagradost.cloudstream3.plugins.RepositoryManager.PREBUILT_REPOSITORIES
import com.lagradost.cloudstream3.ui.settings.extensions.REPOSITORIES_KEY
import com.lagradost.cloudstream3.ui.settings.extensions.RepositoryData
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.BackupUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.serialization.Serializable

@Serializable
data class CloudSyncPlugin(
    val internalName: String,
    val pluginUrl: String,
    val repositoryUrl: String,
)

@Serializable
data class CloudSyncProfile(
    val schemaVersion: Int = 1,
    val backup: BackupUtils.BackupFile,
    val repositories: List<RepositoryData>,
    val installedPlugins: List<CloudSyncPlugin>,
)

data class SupabaseSession(
    val userId: String,
    val email: String,
    val refreshToken: String,
)

object SupabaseCloudSync {
    private const val SESSION_PREFS = "supabase_cloud_sync"
    private const val SESSION_KEY = "encrypted_session"
    private const val KEY_ALIAS = "cloudstream_supabase_refresh"
    private const val TABLE = "cloud_sync"
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    val isConfigured: Boolean
        get() = BuildConfig.SUPABASE_URL.toHttpUrlOrNull() != null &&
                BuildConfig.SUPABASE_URL.startsWith("https://") &&
                BuildConfig.SUPABASE_ANON_KEY.isNotBlank()

    fun hasSession(context: Context): Boolean = readSession(context) != null

    fun accountEmail(context: Context): String? = readSession(context)?.email

    fun open(activity: FragmentActivity) {
        if (!isConfigured) {
            toast(activity, "Add supabase.url and supabase.anonKey to local.properties.")
            return
        }

        val session = readSession(activity)
        if (session == null) {
            showSignIn(activity)
        } else {
            showSyncChoices(activity, session)
        }
    }

    private fun showSignIn(activity: FragmentActivity) {
        val email = EditText(activity).apply {
            hint = activity.getString(R.string.cloud_sync_email)
            singleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        val password = EditText(activity).apply {
            hint = activity.getString(R.string.cloud_sync_password)
            singleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val fields = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
            addView(email, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ))
            addView(password, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ))
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.cloud_sync_title)
            .setView(fields)
            .setPositiveButton(R.string.cloud_sync_sign_in, null)
            .setNeutralButton(R.string.cloud_sync_create_account, null)
            .setNegativeButton(R.string.cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                authenticate(activity, email.text.toString(), password.text.toString(), false)
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                authenticate(activity, email.text.toString(), password.text.toString(), true)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun authenticate(
        activity: FragmentActivity,
        email: String,
        password: String,
        createAccount: Boolean,
    ) {
        if (email.isBlank() || password.isBlank()) {
            toast(activity, "Email and password are required.")
            return
        }
        activity.lifecycleScope.launch {
            try {
                val session = withContext(Dispatchers.IO) {
                    if (createAccount) signUp(email.trim(), password)
                    else signIn(email.trim(), password)
                }
                if (session == null) {
                    toast(activity, "Account created. Verify your email, then sign in.")
                } else {
                    saveSession(activity, session)
                    showSyncChoices(activity, session)
                }
            } catch (t: Throwable) {
                logError(t)
                toast(activity, t.message ?: "Supabase authentication failed.")
            }
        }
    }

    private fun showSyncChoices(activity: FragmentActivity, session: SupabaseSession) {
        activity.lifecycleScope.launch {
            try {
                val (hasCloudData, latestSession) = withContext(Dispatchers.IO) {
                    val active = refreshSession(activity, session)
                    val current = SupabaseSession(active.userId, active.email, active.refreshToken)
                    (fetchProfile(active) != null) to current
                }
                val builder = AlertDialog.Builder(activity)
                    .setTitle(latestSession.email.ifBlank {
                        activity.getString(R.string.cloud_sync_title)
                    })
                    .setMessage(R.string.cloud_sync_description)
                    .setPositiveButton(R.string.cloud_sync_upload) { _, _ ->
                        runSync(activity, latestSession, upload = true)
                    }
                    .setNeutralButton(R.string.cloud_sync_sign_out) { _, _ ->
                        signOut(activity, latestSession)
                    }

                if (hasCloudData) {
                    builder.setNegativeButton(R.string.cloud_sync_restore) { _, _ ->
                        runSync(activity, latestSession, upload = false)
                    }
                } else {
                    builder.setNegativeButton(R.string.cancel, null)
                }
                builder.show()
            } catch (t: Throwable) {
                logError(t)
                toast(activity, t.message ?: "Could not reach Supabase.")
            }
        }
    }

    private fun runSync(
        activity: FragmentActivity,
        session: SupabaseSession,
        upload: Boolean,
    ) {
        activity.lifecycleScope.launch {
            try {
                val message = withContext(Dispatchers.IO) {
                    val active = refreshSession(activity, session)
                    if (upload) {
                        upsertProfile(active, createProfile(activity))
                        "Device profile uploaded."
                    } else {
                        val profile = fetchProfile(active)
                            ?: throw IOException("No cloud profile exists for this account.")
                        restoreProfile(activity, profile)
                        "Cloud profile restored."
                    }
                }
                toast(activity, message)
                if (!upload) activity.recreate()
            } catch (t: Throwable) {
                logError(t)
                toast(activity, t.message ?: "Cloud sync failed.")
            }
        }
    }

    private fun signOut(activity: FragmentActivity, session: SupabaseSession) {
        activity.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val active = refreshSession(activity, session)
                    request(
                        path = "auth/v1/logout",
                        method = "POST",
                        payload = JSONObject(),
                        accessToken = active.accessToken,
                    )
                }
            } catch (t: Throwable) {
                logError(t)
            } finally {
                clearSession(activity)
                toast(activity, "Signed out.")
            }
        }
    }

    private fun signIn(email: String, password: String): SupabaseSession {
        val response = request(
            path = "auth/v1/token?grant_type=password",
            method = "POST",
            payload = JSONObject().put("email", email).put("password", password),
        )
        return response.toSession()
    }

    private fun signUp(email: String, password: String): SupabaseSession? {
        val response = request(
            path = "auth/v1/signup",
            method = "POST",
            payload = JSONObject().put("email", email).put("password", password),
        )
        return if (response.has("access_token")) response.toSession() else null
    }

    private data class ActiveSession(
        val userId: String,
        val email: String,
        val accessToken: String,
        val refreshToken: String,
    )

    private fun refreshSession(context: Context, session: SupabaseSession): ActiveSession {
        val response = request(
            path = "auth/v1/token?grant_type=refresh_token",
            method = "POST",
            payload = JSONObject().put("refresh_token", session.refreshToken),
        )
        val newSession = response.toSession()
        saveSession(context, newSession)
        return response.toActiveSession()
    }

    private fun JSONObject.toSession(): SupabaseSession =
        SupabaseSession(
            userId = getJSONObject("user").getString("id"),
            email = optJSONObject("user")?.optString("email").orEmpty(),
            refreshToken = getString("refresh_token"),
        )

    private fun JSONObject.toActiveSession(): ActiveSession =
        ActiveSession(
            userId = getJSONObject("user").getString("id"),
            email = optJSONObject("user")?.optString("email").orEmpty(),
            accessToken = getString("access_token"),
            refreshToken = getString("refresh_token"),
        )

    private fun createProfile(context: Context): CloudSyncProfile {
        val repositories = (getKey<Array<RepositoryData>>(REPOSITORIES_KEY) ?: emptyArray())
            .filter { it.url.isSafeSyncUrl() }
        val allRepositories = repositories + PREBUILT_REPOSITORIES
        val installed = PluginManager.getPluginsOnline().mapNotNull { plugin ->
            val repo = allRepositories.firstOrNull {
                PluginManager.getPluginPath(context, plugin.internalName, it.url).absolutePath ==
                        plugin.filePath
            } ?: return@mapNotNull null
            if (!plugin.url.isSafeSyncUrl()) return@mapNotNull null
            CloudSyncPlugin(plugin.internalName, plugin.url, repo.url)
        }

        return CloudSyncProfile(
            backup = BackupUtils.getCloudSyncBackup(context),
            repositories = repositories,
            installedPlugins = installed.distinctBy { "${it.repositoryUrl}|${it.internalName}" },
        )
    }

    private suspend fun restoreProfile(context: Context, profile: CloudSyncProfile) {
        if (profile.schemaVersion != 1) {
            throw IOException("Unsupported cloud profile version: ${profile.schemaVersion}")
        }
        if (profile.repositories.any { !it.url.isSafeSyncUrl() } ||
            profile.installedPlugins.any {
                !it.pluginUrl.isSafeSyncUrl() || !it.repositoryUrl.isSafeSyncUrl()
            }
        ) {
            throw IOException("Cloud profile contains an unsafe repository or plugin URL.")
        }
        BackupUtils.restoreCloudSyncBackup(context, profile.backup)
        setKey(REPOSITORIES_KEY, profile.repositories.toTypedArray())

        val activity = context as? FragmentActivity
            ?: throw IOException("Cloud profile restore requires an active app screen.")
        val repositories = (profile.repositories + PREBUILT_REPOSITORIES).distinctBy { it.url }
        for (savedPlugin in profile.installedPlugins) {
            val repository = repositories.firstOrNull { it.url == savedPlugin.repositoryUrl }
                ?: throw IOException("Missing plugin repository: ${savedPlugin.repositoryUrl}")
            val plugins = RepositoryManager.getRepoPlugins(repository)
                ?: throw IOException("Could not load plugin repository: ${repository.url}")
            val plugin = plugins.firstOrNull {
                it.plugin.internalName == savedPlugin.internalName &&
                        it.plugin.url == savedPlugin.pluginUrl
            } ?: throw IOException("Plugin is no longer available: ${savedPlugin.internalName}")

            val file = PluginManager.getPluginPath(activity, savedPlugin.internalName, repository.url)
            if (!file.exists()) {
                val success = PluginManager.downloadPlugin(
                    activity,
                    plugin.plugin.url,
                    plugin.plugin.fileHash,
                    plugin.plugin.internalName,
                    repository.url,
                    true,
                )
                if (!success) {
                    throw IOException("Could not restore plugin: ${savedPlugin.internalName}")
                }
            }
        }
    }

    private fun upsertProfile(session: ActiveSession, profile: CloudSyncProfile) {
        val json = JSONObject()
            .put("user_id", session.userId)
            .put("payload", profile.toJson())
            .toString()
        request(
            path = "rest/v1/$TABLE?on_conflict=user_id",
            method = "POST",
            payload = JSONObject(json),
            accessToken = session.accessToken,
            prefer = "resolution=merge-duplicates,return=minimal",
        )
    }

    private fun fetchProfile(session: ActiveSession): CloudSyncProfile? {
        val userId = URLEncoder.encode(session.userId, StandardCharsets.UTF_8.name())
        val response = requestText(
            path = "rest/v1/$TABLE?select=payload&user_id=eq.$userId",
            method = "GET",
            accessToken = session.accessToken,
        )
        val rows = JSONArray(response)
        if (rows.length() == 0) return null
        val serialized = rows.getJSONObject(0).getString("payload")
        return parseJson<CloudSyncProfile>(serialized)
    }

    private fun request(
        path: String,
        method: String,
        payload: JSONObject? = null,
        accessToken: String? = null,
        prefer: String? = null,
    ): JSONObject = JSONObject(
        requestText(path, method, payload, accessToken, prefer).ifBlank { "{}" }
    )

    private fun requestText(
        path: String,
        method: String,
        payload: JSONObject? = null,
        accessToken: String? = null,
        prefer: String? = null,
    ): String {
        val root = BuildConfig.SUPABASE_URL.trimEnd('/')
        val builder = Request.Builder()
            .url("$root/$path")
            .header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            .header("Accept", "application/json")

        if (accessToken != null) builder.header("Authorization", "Bearer $accessToken")
        if (prefer != null) builder.header("Prefer", prefer)
        val requestBody = payload?.toString()?.toRequestBody(jsonType)
        builder.method(method, if (method == "GET") null else requestBody ?: "{}".toRequestBody(jsonType))

        client.newCall(builder.build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val reason = try {
                    JSONObject(body).optString("msg")
                        .ifBlank { JSONObject(body).optString("message") }
                } catch (_: Exception) {
                    ""
                }
                throw IOException(
                    reason.ifBlank { "Supabase request failed with HTTP ${response.code}." }
                )
            }
            return body
        }
    }

    fun credentialsForPairing(context: Context, password: String): String {
        val session = readSession(context) ?: throw IOException("Sign in on this device first.")
        if (password.isBlank()) throw IOException("Enter your password to link the TV.")
        JSONObject()
            .put("email", session.email)
            .put("password", password)
            .toString()
    }

    fun signInPairedAccount(context: Context, serializedCredentials: String) {
        if (!isConfigured) throw IOException("Supabase is not configured on this TV.")
        val credentials = JSONObject(serializedCredentials)
        val session = signIn(
            credentials.getString("email"),
            credentials.getString("password"),
        )
        saveSession(context, session)
    }

    private fun readSession(context: Context): SupabaseSession? {
        val encrypted = context.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE)
            .getString(SESSION_KEY, null) ?: return null
        return try {
            val bytes = Base64.decode(encrypted, Base64.NO_WRAP)
            val iv = bytes.copyOfRange(0, 12)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            val json = JSONObject(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), StandardCharsets.UTF_8))
            SupabaseSession(
                json.getString("userId"),
                json.optString("email"),
                json.getString("refreshToken"),
            )
        } catch (t: Exception) {
            logError(t)
            clearSession(context)
            null
        }
    }

    private fun saveSession(context: Context, session: SupabaseSession) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.iv + cipher.doFinal(
            JSONObject()
                .put("userId", session.userId)
                .put("email", session.email)
                .put("refreshToken", session.refreshToken)
                .toString()
                .toByteArray(StandardCharsets.UTF_8)
        )
        context.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(SESSION_KEY, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun clearSession(context: Context) {
        context.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(SESSION_KEY)
            .apply()
    }

    private fun String.isSafeSyncUrl(): Boolean {
        val url = toHttpUrlOrNull() ?: return false
        if (url.scheme != "https" || url.username.isNotEmpty() || url.password.isNotEmpty()) {
            return false
        }
        return url.queryParameterNames.none {
            it.contains("token", true) ||
                    it.contains("key", true) ||
                    it.contains("secret", true) ||
                    it.contains("password", true)
        }
    }

    private fun toast(activity: FragmentActivity, message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }
}
