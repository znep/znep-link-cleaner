package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.cleaner.NetworkTraceRecorder
import com.example.cleaner.UrlSecurityValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class BlueskyCredentialState(
    val savedHandle: String = "",
    val hasSavedAppPassword: Boolean = false,
    val isVerifying: Boolean = false,
    val statusMessage: String? = null,
    val isError: Boolean = false
)

data class BlueskyAuthResult(
    val success: Boolean,
    val resolvedHandle: String? = null,
    val accessJwt: String? = null,
    val message: String
)

/**
 * Local-only encrypted credential store for an optional user-provided Bluesky Handle & App Password.
 *
 * Security invariants:
 * - App Password is encrypted at rest using Android Keystore (AES-256-GCM, 12-byte IV, 128-bit tag).
 * - Session JWTs (`accessJwt`) are kept strictly in memory and never persisted or logged.
 * - Neither the App Password nor the JWT is ever recorded in [NetworkTraceRecorder] or diagnostics.
 */
class BlueskyCredentialsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var cachedAccessJwt: String? = null

    @Volatile
    private var cachedJwtExpiresAtMs: Long = 0L

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<BlueskyCredentialState> = _state.asStateFlow()

    private val authClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(UrlSecurityValidator.SafePublicDns)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private fun loadInitialState(): BlueskyCredentialState {
        val handle = prefs.getString(KEY_HANDLE, "").orEmpty().trim()
        val hasCipher = !prefs.getString(KEY_ENC_PASSWORD, null).isNullOrBlank() &&
            !prefs.getString(KEY_ENC_IV, null).isNullOrBlank()
        return BlueskyCredentialState(
            savedHandle = handle,
            hasSavedAppPassword = handle.isNotBlank() && hasCipher
        )
    }

    fun hasCredentials(): Boolean = _state.value.hasSavedAppPassword

    fun getSavedHandle(): String = _state.value.savedHandle

    /**
     * Tests the supplied Bluesky handle + App Password against `com.atproto.server.createSession`,
     * encrypts and saves them locally on success, and caches the short-lived session JWT in memory.
     */
    suspend fun verifyAndSave(rawHandle: String, rawAppPassword: String): BlueskyAuthResult {
        val handle = normalizeHandle(rawHandle)
        val appPassword = rawAppPassword.trim()
        if (handle.isBlank() || appPassword.isBlank()) {
            val msg = "Enter both your Bluesky handle and an App Password."
            _state.value = _state.value.copy(isVerifying = false, statusMessage = msg, isError = true)
            return BlueskyAuthResult(success = false, message = msg)
        }

        _state.value = _state.value.copy(
            isVerifying = true,
            statusMessage = "Verifying App Password with bsky.social...",
            isError = false
        )

        val result = createSession(handle, appPassword)
        if (result.success && !result.accessJwt.isNullOrBlank()) {
            val resolvedHandle = result.resolvedHandle?.ifBlank { handle } ?: handle
            val stored = encryptAndPersist(resolvedHandle, appPassword)
            if (stored) {
                cachedAccessJwt = result.accessJwt
                cachedJwtExpiresAtMs = System.currentTimeMillis() + SESSION_TTL_MS
                val okMsg = "Verified & encrypted on-device for @$resolvedHandle"
                _state.value = BlueskyCredentialState(
                    savedHandle = resolvedHandle,
                    hasSavedAppPassword = true,
                    isVerifying = false,
                    statusMessage = okMsg,
                    isError = false
                )
                return result.copy(message = okMsg)
            } else {
                val errMsg = "Verified with Bluesky, but Android Keystore encryption failed on this device."
                _state.value = _state.value.copy(isVerifying = false, statusMessage = errMsg, isError = true)
                return BlueskyAuthResult(success = false, message = errMsg)
            }
        } else {
            _state.value = _state.value.copy(
                isVerifying = false,
                statusMessage = result.message,
                isError = true
            )
            return result
        }
    }

    /**
     * Deletes encrypted Bluesky credentials and wipes any in-memory session JWT immediately.
     */
    fun clearCredentials() {
        cachedAccessJwt = null
        cachedJwtExpiresAtMs = 0L
        prefs.edit()
            .remove(KEY_HANDLE)
            .remove(KEY_ENC_PASSWORD)
            .remove(KEY_ENC_IV)
            .apply()
        _state.value = BlueskyCredentialState(
            savedHandle = "",
            hasSavedAppPassword = false,
            isVerifying = false,
            statusMessage = "Bluesky credentials cleared.",
            isError = false
        )
    }

    /**
     * Returns an in-memory Bluesky Bearer JWT if credentials are configured (creating/refreshing
     * a session on-demand). Returns null when no credentials are saved or authentication fails.
     */
    suspend fun getValidAccessJwt(forceRefresh: Boolean = false): String? {
        if (!hasCredentials()) return null
        val existing = cachedAccessJwt
        if (!forceRefresh && !existing.isNullOrBlank() && System.currentTimeMillis() < cachedJwtExpiresAtMs) {
            return existing
        }

        val handle = prefs.getString(KEY_HANDLE, "").orEmpty().trim()
        val password = decryptStoredPassword() ?: return null
        if (handle.isBlank() || password.isBlank()) return null

        val auth = createSession(handle, password)
        return if (auth.success && !auth.accessJwt.isNullOrBlank()) {
            cachedAccessJwt = auth.accessJwt
            cachedJwtExpiresAtMs = System.currentTimeMillis() + SESSION_TTL_MS
            auth.accessJwt
        } else {
            cachedAccessJwt = null
            cachedJwtExpiresAtMs = 0L
            null
        }
    }

    private suspend fun createSession(handle: String, appPassword: String): BlueskyAuthResult =
        withContext(Dispatchers.IO) {
            val startMs = System.currentTimeMillis()
            try {
                val payload = JSONObject()
                    .put("identifier", handle)
                    .put("password", appPassword)
                    .toString()

                val request = Request.Builder()
                    .url(CREATE_SESSION_URL)
                    .header("User-Agent", "ZnepLinkCleaner-Android")
                    .header("Accept", "application/json")
                    .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()

                authClient.newCall(request).execute().use { response ->
                    val durationMs = System.currentTimeMillis() - startMs
                    val code = response.code
                    val body = response.body?.string().orEmpty()

                    // Security: Never record request body, password, or response tokens in NetworkTraceRecorder!
                    NetworkTraceRecorder.record(
                        category = "GIFT:BSKY_AUTH",
                        method = "POST",
                        url = CREATE_SESSION_URL,
                        statusCode = code,
                        durationMs = durationMs,
                        note = if (code == 200) "session established (credentials redacted)" else "auth rejected (HTTP $code)"
                    )

                    if (code == 200 && body.isNotBlank()) {
                        val json = JSONObject(body)
                        val jwt = json.optString("accessJwt", "").trim()
                        val resolvedHandle = json.optString("handle", handle).trim()
                        if (jwt.isNotBlank()) {
                            return@withContext BlueskyAuthResult(
                                success = true,
                                resolvedHandle = resolvedHandle,
                                accessJwt = jwt,
                                message = "Authenticated as @$resolvedHandle"
                            )
                        }
                    }

                    val errMsg = when (code) {
                        401 -> "Invalid Bluesky handle or App Password (HTTP 401)."
                        429 -> "Bluesky rate-limited login attempts (HTTP 429). Try again shortly."
                        else -> "Bluesky authentication failed (HTTP $code)."
                    }
                    BlueskyAuthResult(success = false, message = errMsg)
                }
            } catch (e: Exception) {
                NetworkTraceRecorder.record(
                    category = "GIFT:BSKY_AUTH",
                    method = "POST",
                    url = CREATE_SESSION_URL,
                    durationMs = System.currentTimeMillis() - startMs,
                    note = "auth error: ${e.javaClass.simpleName}"
                )
                BlueskyAuthResult(
                    success = false,
                    message = "Network error contacting bsky.social (${e.javaClass.simpleName})."
                )
            }
        }

    private fun encryptAndPersist(handle: String, plaintextPassword: String): Boolean {
        return try {
            val secretKey = getOrCreateKeystoreSecretKey()
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val encryptedBytes = cipher.doFinal(plaintextPassword.toByteArray(StandardCharsets.UTF_8))

            prefs.edit()
                .putString(KEY_HANDLE, handle)
                .putString(KEY_ENC_PASSWORD, Base64.encodeToString(encryptedBytes, Base64.NO_WRAP))
                .putString(KEY_ENC_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                .apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun decryptStoredPassword(): String? {
        return try {
            val encB64 = prefs.getString(KEY_ENC_PASSWORD, null) ?: return null
            val ivB64 = prefs.getString(KEY_ENC_IV, null) ?: return null
            val encryptedBytes = Base64.decode(encB64, Base64.NO_WRAP)
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)

            val secretKey = getExistingKeystoreSecretKey() ?: return null
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(encryptedBytes), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun getExistingKeystoreSecretKey(): SecretKey? {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE)
        ks.load(null)
        return ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
    }

    private fun getOrCreateKeystoreSecretKey(): SecretKey {
        getExistingKeystoreSecretKey()?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun normalizeHandle(raw: String): String {
        val trimmed = raw.trim().removePrefix("@")
        return if (trimmed.isNotBlank() && !trimmed.contains('.') && !trimmed.contains('@')) {
            "$trimmed.bsky.social"
        } else {
            trimmed
        }
    }

    companion object {
        private const val PREFS_NAME = "znep_bsky_secure_prefs"
        private const val KEY_HANDLE = "bsky_handle"
        private const val KEY_ENC_PASSWORD = "bsky_app_pw_enc"
        private const val KEY_ENC_IV = "bsky_app_pw_iv"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "znep_link_cleaner_bsky_aes_key"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val SESSION_TTL_MS = 45 * 60 * 1000L
        private const val CREATE_SESSION_URL = "https://bsky.social/xrpc/com.atproto.server.createSession"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
