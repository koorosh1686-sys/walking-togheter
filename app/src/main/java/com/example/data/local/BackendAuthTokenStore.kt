package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.backendAuthDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "walking_together_backend_auth"
)

data class BackendAuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val backendUserId: String,
    val accessTokenExpiresAtMs: Long
)

interface BackendAuthTokenStore {
    val hasSessionFlow: StateFlow<Boolean>
    fun hasSession(): Boolean
    suspend fun ensureSessionLoaded(): Boolean = getTokens() != null
    suspend fun getTokens(): BackendAuthTokens?
    suspend fun saveTokens(accessToken: String, refreshToken: String, backendUserId: String)
    suspend fun clear()
}

class InMemoryBackendAuthTokenStore : BackendAuthTokenStore {
    private val _hasSessionFlow = MutableStateFlow(false)
    override val hasSessionFlow: StateFlow<Boolean> = _hasSessionFlow.asStateFlow()

    @Volatile
    private var tokens: BackendAuthTokens? = null

    override fun hasSession(): Boolean = tokens != null

    override suspend fun getTokens(): BackendAuthTokens? = tokens

    override suspend fun saveTokens(accessToken: String, refreshToken: String, backendUserId: String) {
        if (accessToken.isBlank() || refreshToken.isBlank() || backendUserId.isBlank()) {
            clear()
            return
        }
        tokens = BackendAuthTokens(
            accessToken = accessToken,
            refreshToken = refreshToken,
            backendUserId = backendUserId,
            accessTokenExpiresAtMs = JwtExpiryParser.parseExpiresAtMs(accessToken)
        )
        _hasSessionFlow.value = true
    }

    override suspend fun clear() {
        tokens = null
        _hasSessionFlow.value = false
    }
}

/**
 * Stores backend JWT access & refresh tokens encrypted via Android Keystore (AES-256-GCM).
 * Never stores user passwords or plaintext tokens on disk.
 */
class EncryptedBackendAuthTokenStore(private val context: Context) : BackendAuthTokenStore {
    private object Keys {
        val ACCESS_TOKEN_ENC = stringPreferencesKey("access_token_enc")
        val REFRESH_TOKEN_ENC = stringPreferencesKey("refresh_token_enc")
        val BACKEND_USER_ID = stringPreferencesKey("backend_user_id")
        val EXPIRES_AT_MS = longPreferencesKey("access_expires_at_ms")
    }

    private val _hasSessionFlow = MutableStateFlow(false)
    override val hasSessionFlow: StateFlow<Boolean> = _hasSessionFlow.asStateFlow()

    @Volatile
    private var cachedTokens: BackendAuthTokens? = null
    @Volatile
    private var loaded: Boolean = false

    override fun hasSession(): Boolean = cachedTokens != null || _hasSessionFlow.value

    override suspend fun ensureSessionLoaded(): Boolean {
        return if (loaded) cachedTokens != null else getTokens() != null
    }

    override suspend fun getTokens(): BackendAuthTokens? {
        if (loaded) return cachedTokens
        val prefs = context.backendAuthDataStore.data.first()
        val encAccess = prefs[Keys.ACCESS_TOKEN_ENC]
        val encRefresh = prefs[Keys.REFRESH_TOKEN_ENC]
        val userId = prefs[Keys.BACKEND_USER_ID]
        val expiresAt = prefs[Keys.EXPIRES_AT_MS] ?: 0L
        loaded = true
        if (encAccess.isNullOrBlank() || encRefresh.isNullOrBlank() || userId.isNullOrBlank()) {
            cachedTokens = null
            _hasSessionFlow.value = false
            return null
        }
        val access = decrypt(encAccess)
        val refresh = decrypt(encRefresh)
        if (access.isNullOrBlank() || refresh.isNullOrBlank()) {
            clear()
            return null
        }
        val restored = BackendAuthTokens(
            accessToken = access,
            refreshToken = refresh,
            backendUserId = userId,
            accessTokenExpiresAtMs = if (expiresAt > 0L) expiresAt else JwtExpiryParser.parseExpiresAtMs(access)
        )
        cachedTokens = restored
        _hasSessionFlow.value = true
        return restored
    }

    override suspend fun saveTokens(accessToken: String, refreshToken: String, backendUserId: String) {
        if (accessToken.isBlank() || refreshToken.isBlank() || backendUserId.isBlank()) {
            clear()
            return
        }
        val encAccess = encrypt(accessToken)
        val encRefresh = encrypt(refreshToken)
        if (encAccess == null || encRefresh == null) {
            // Keep strictly in-memory if Keystore encryption is temporarily unavailable
            val inMem = BackendAuthTokens(
                accessToken = accessToken,
                refreshToken = refreshToken,
                backendUserId = backendUserId,
                accessTokenExpiresAtMs = JwtExpiryParser.parseExpiresAtMs(accessToken)
            )
            cachedTokens = inMem
            loaded = true
            _hasSessionFlow.value = true
            return
        }
        val expiresAt = JwtExpiryParser.parseExpiresAtMs(accessToken)
        context.backendAuthDataStore.edit { prefs ->
            prefs[Keys.ACCESS_TOKEN_ENC] = encAccess
            prefs[Keys.REFRESH_TOKEN_ENC] = encRefresh
            prefs[Keys.BACKEND_USER_ID] = backendUserId
            prefs[Keys.EXPIRES_AT_MS] = expiresAt
        }
        cachedTokens = BackendAuthTokens(accessToken, refreshToken, backendUserId, expiresAt)
        loaded = true
        _hasSessionFlow.value = true
    }

    override suspend fun clear() {
        cachedTokens = null
        loaded = true
        _hasSessionFlow.value = false
        runCatching {
            context.backendAuthDataStore.edit { prefs -> prefs.clear() }
        }
    }

    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return@runCatching existing
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(spec)
            generateKey()
        }
    }.getOrNull()

    private fun encrypt(plaintext: String): String? = runCatching {
        val key = getOrCreateKey() ?: return@runCatching null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        "$ivB64:$ctB64"
    }.getOrNull()

    private fun decrypt(encoded: String): String? = runCatching {
        val parts = encoded.split(":", limit = 2)
        if (parts.size != 2) return@runCatching null
        val key = getOrCreateKey() ?: return@runCatching null
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }.getOrNull()

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "wt_backend_jwt_key_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
    }
}

internal object JwtExpiryParser {
    private const val DEFAULT_TTL_MS = 14L * 60L * 1000L

    fun parseExpiresAtMs(jwt: String, nowMs: Long = System.currentTimeMillis()): Long {
        val parts = jwt.split(".")
        if (parts.size < 2) return nowMs + DEFAULT_TTL_MS
        return runCatching {
            val decodedBytes = Base64.decode(
                parts[1],
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
            val expSec = JSONObject(String(decodedBytes, Charsets.UTF_8)).optLong("exp", 0L)
            if (expSec > 0L) expSec * 1000L else nowMs + DEFAULT_TTL_MS
        }.getOrDefault(nowMs + DEFAULT_TTL_MS)
    }
}
