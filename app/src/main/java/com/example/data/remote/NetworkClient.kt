package com.example.data.remote

import com.example.BuildConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.json.JSONObject
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

object BackendConfig {
    val apiBaseUrl: String
        get() = runCatching {
            val field = BuildConfig::class.java.getField("API_BASE_URL")
            (field.get(null) as? String)?.trim().orEmpty()
        }.getOrDefault("")

    val wsBaseUrl: String
        get() = runCatching {
            val field = BuildConfig::class.java.getField("WS_BASE_URL")
            (field.get(null) as? String)?.trim().orEmpty()
        }.getOrDefault("")

    val isConfigured: Boolean
        get() = isAllowedBackendUrl(apiBaseUrl, allowCleartextLocal = BuildConfig.DEBUG)

    fun isAllowedBackendUrl(rawUrl: String, allowCleartextLocal: Boolean = BuildConfig.DEBUG): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        if (host.isEmpty()) return false
        return when (scheme) {
            "https", "wss" -> true
            "http", "ws" -> allowCleartextLocal && host in LOOPBACK_HOSTS
            else -> false
        }
    }

    fun extractSocketOrigin(rawWsUrl: String, rawApiUrl: String, allowCleartextLocal: Boolean = BuildConfig.DEBUG): String? {
        val candidate = rawWsUrl.trim().ifBlank { rawApiUrl.trim() }
        if (!isAllowedBackendUrl(candidate, allowCleartextLocal)) return null
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val scheme = when (uri.scheme?.lowercase()) {
            "wss" -> "https"
            "ws" -> "http"
            "https" -> "https"
            "http" -> "http"
            else -> return null
        }
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        val portPart = if (uri.port != -1) ":${uri.port}" else ""
        return "$scheme://$host$portPart"
    }

    fun normalizedApiBaseUrl(): String {
        val raw = apiBaseUrl.trim()
        return if (raw.endsWith("/")) raw else "$raw/"
    }

    fun extractApiErrorMessage(err: Throwable, fallback: String? = null): String {
        if (err is HttpException) {
            val rawBody = runCatching { err.response()?.errorBody()?.string() }.getOrNull().orEmpty()
            val parsedMessage = parseErrorJsonMessage(rawBody)
            if (!parsedMessage.isNullOrBlank()) {
                return parsedMessage
            }
            return when (err.code()) {
                401 -> "Please sign in to access this feature."
                403 -> "Access denied by server (HTTP 403)."
                404 -> "Requested resource was not found."
                429 -> "Too many requests. Please wait a moment and try again."
                in 500..599 -> "Server error (HTTP ${err.code()}). Please try again shortly."
                else -> fallback ?: "Request failed (HTTP ${err.code()})."
            }
        }
        if (err is SocketTimeoutException) {
            return "Connection timed out. Please check your internet connection."
        }
        if (err is UnknownHostException) {
            return "Cannot reach server. Please check your internet connection."
        }
        if (err is IOException) {
            return err.localizedMessage?.takeIf { it.isNotBlank() }
                ?: fallback
                ?: "Network error. Please try again."
        }
        return err.localizedMessage?.takeIf { it.isNotBlank() } ?: fallback ?: "Unexpected error."
    }

    internal fun parseErrorJsonMessage(rawBody: String): String? {
        val trimmed = rawBody.trim()
        if (!trimmed.startsWith("{")) return null
        return runCatching {
            val json = JSONObject(trimmed)
            val msg = json.optString("message").trim()
            if (msg.isNotEmpty() && !msg.equals("null", ignoreCase = true)) {
                msg.take(220)
            } else {
                val errors = json.optJSONArray("errors")
                if (errors != null && errors.length() > 0) {
                    errors.optString(0).trim().take(220).takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "10.0.2.2")
}

class BackendAuthTokenInterceptor(
    private val backendAccessTokenProvider: suspend () -> String? = { null }
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        val path = request.url.encodedPath
        val isPublicAuthCall = isPublicAuthPath(path)

        val builder = request.newBuilder()
            .header("Accept-Language", com.example.i18n.LocaleManager.currentLanguage.tag)

        if (!isPublicAuthCall) {
            val token = runCatching {
                runBlocking {
                    withTimeoutOrNull(TOKEN_FETCH_TIMEOUT_MS) {
                        backendAccessTokenProvider()
                    }
                }
            }.getOrNull()
            if (!token.isNullOrBlank()) {
                builder.header("Authorization", "Bearer $token")
            }
        }
        return chain.proceed(builder.build())
    }

    companion object {
        private const val TOKEN_FETCH_TIMEOUT_MS = 8_000L

        internal fun isPublicAuthPath(path: String): Boolean {
            return path.endsWith("/auth/register") ||
                path.endsWith("/auth/login") ||
                path.endsWith("/auth/guest") ||
                path.endsWith("/auth/refresh") ||
                path.endsWith("/auth/password-reset/request") ||
                path.endsWith("/auth/password-reset/confirm")
        }
    }
}

class NetworkClient(
    val backendTokenStore: com.example.data.local.BackendAuthTokenStore =
        com.example.data.local.InMemoryBackendAuthTokenStore()
) {
    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val refreshLock = kotlinx.coroutines.sync.Mutex()

    val hasBackendSessionFlow: kotlinx.coroutines.flow.StateFlow<Boolean>
        get() = backendTokenStore.hasSessionFlow

    fun hasBackendSession(): Boolean = backendTokenStore.hasSession()

    suspend fun ensureBackendSessionLoaded(): Boolean = backendTokenStore.ensureSessionLoaded()

    fun isAnyUserSignedIn(): Boolean = backendTokenStore.hasSession()

    private fun buildLoggingInterceptor(): HttpLoggingInterceptor {
        return HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BASIC
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }
    }

    private val authOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("Accept-Language", com.example.i18n.LocaleManager.currentLanguage.tag)
                    .build()
                chain.proceed(req)
            }
            .addInterceptor(buildLoggingInterceptor())
            .build()
    }

    val authApi: WalkingTogetherApi? by lazy {
        if (!BackendConfig.isConfigured) {
            null
        } else {
            Retrofit.Builder()
                .baseUrl(BackendConfig.normalizedApiBaseUrl())
                .client(authOkHttpClient)
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
                .create(WalkingTogetherApi::class.java)
        }
    }

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .addInterceptor(
                BackendAuthTokenInterceptor(
                    backendAccessTokenProvider = { getValidBackendAccessToken(forceRefresh = false) }
                )
            )
            .authenticator { _, response ->
                if (response.request.header("X-Auth-Retry") != null) return@authenticator null
                val path = response.request.url.encodedPath
                if (BackendAuthTokenInterceptor.isPublicAuthPath(path)) {
                    return@authenticator null
                }
                val refreshed = runCatching {
                    runBlocking { getValidBackendAccessToken(forceRefresh = true) }
                }.getOrNull() ?: return@authenticator null
                response.request.newBuilder()
                    .header("Authorization", "Bearer $refreshed")
                    .header("X-Auth-Retry", "1")
                    .build()
            }
            .addInterceptor(buildLoggingInterceptor())
            .build()
    }

    internal var apiOverrideForTest: WalkingTogetherApi? = null

    private val retrofitApi: WalkingTogetherApi? by lazy {
        if (!BackendConfig.isConfigured) {
            null
        } else {
            Retrofit.Builder()
                .baseUrl(BackendConfig.normalizedApiBaseUrl())
                .client(okHttpClient)
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
                .create(WalkingTogetherApi::class.java)
        }
    }

    val api: WalkingTogetherApi?
        get() = apiOverrideForTest ?: retrofitApi

    suspend fun getValidBackendAccessToken(forceRefresh: Boolean = false): String? {
        val current = backendTokenStore.getTokens() ?: return null
        val expiringSoon = current.accessTokenExpiresAtMs <= System.currentTimeMillis() + 60_000L
        if (!forceRefresh && !expiringSoon) {
            return current.accessToken
        }
        refreshLock.lock()
        return try {
            val latest = backendTokenStore.getTokens() ?: return null
            if (!forceRefresh && latest.accessTokenExpiresAtMs > System.currentTimeMillis() + 60_000L) {
                return latest.accessToken
            }
            val client = authApi ?: return null
            val refreshed = try {
                client.refreshTokens(BackendRefreshRequest(latest.refreshToken)).data
            } catch (e: HttpException) {
                if (e.code() == 401 || e.code() == 403) {
                    backendTokenStore.clear()
                }
                null
            } catch (_: Exception) {
                null
            } ?: return null

            if (refreshed.accessToken.isBlank() || refreshed.refreshToken.isBlank()) {
                backendTokenStore.clear()
                return null
            }
            backendTokenStore.saveTokens(
                accessToken = refreshed.accessToken,
                refreshToken = refreshed.refreshToken,
                backendUserId = refreshed.user.id
            )
            refreshed.accessToken
        } finally {
            refreshLock.unlock()
        }
    }

    suspend fun registerViaBackend(
        displayName: String,
        email: String,
        password: String,
        weightKg: Float,
        dailyGoalKm: Float
    ): Result<BackendAuthResponseDto> {
        val client = authApi
            ?: return Result.failure(IllegalStateException("Backend API is not configured."))
        return try {
            val response = client.register(
                BackendRegisterRequest(
                    email = email.trim(),
                    password = password,
                    displayName = displayName.trim().ifEmpty { "Runner" }.take(80),
                    weightKg = weightKg.coerceIn(30f, 250f),
                    dailyGoalKm = dailyGoalKm.coerceIn(1f, 50f)
                )
            ).data ?: return Result.failure(IllegalStateException("Empty registration response from server."))
            backendTokenStore.saveTokens(
                accessToken = response.accessToken,
                refreshToken = response.refreshToken,
                backendUserId = response.user.id
            )
            Result.success(response)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException(BackendConfig.extractApiErrorMessage(e), e))
        }
    }

    suspend fun loginViaBackend(
        email: String,
        password: String
    ): Result<BackendAuthResponseDto> {
        val client = authApi
            ?: return Result.failure(IllegalStateException("Backend API is not configured."))
        return try {
            val response = client.login(
                BackendLoginRequest(
                    email = email.trim(),
                    password = password
                )
            ).data ?: return Result.failure(IllegalStateException("Empty sign-in response from server."))
            backendTokenStore.saveTokens(
                accessToken = response.accessToken,
                refreshToken = response.refreshToken,
                backendUserId = response.user.id
            )
            Result.success(response)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException(BackendConfig.extractApiErrorMessage(e), e))
        }
    }

    suspend fun requestPasswordResetViaBackend(email: String): Result<Unit> {
        val client = authApi
            ?: return Result.failure(IllegalStateException("Backend API is not configured."))
        return try {
            client.requestPasswordReset(PasswordResetRequest(email = email.trim()))
            Result.success(Unit)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException(BackendConfig.extractApiErrorMessage(e), e))
        }
    }

    suspend fun confirmPasswordResetViaBackend(
        email: String,
        code: String,
        newPassword: String
    ): Result<Unit> {
        val client = authApi
            ?: return Result.failure(IllegalStateException("Backend API is not configured."))
        return try {
            client.confirmPasswordReset(
                PasswordResetConfirmRequest(
                    email = email.trim(),
                    code = code.trim(),
                    newPassword = newPassword
                )
            )
            Result.success(Unit)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException(BackendConfig.extractApiErrorMessage(e), e))
        }
    }

    suspend fun requestEmailVerificationViaBackend(): Result<Unit> {
        val client = api
            ?: return Result.failure(IllegalStateException("Backend API is not configured."))
        return try {
            client.requestEmailVerification()
            Result.success(Unit)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException(BackendConfig.extractApiErrorMessage(e), e))
        }
    }

    suspend fun confirmEmailVerificationViaBackend(code: String): Result<Unit> {
        val client = api
            ?: return Result.failure(IllegalStateException("Backend API is not configured."))
        return try {
            client.confirmEmailVerification(EmailVerificationConfirmRequest(code = code.trim()))
            Result.success(Unit)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException(BackendConfig.extractApiErrorMessage(e), e))
        }
    }

    suspend fun logoutViaBackend() {
        if (!backendTokenStore.hasSession()) {
            backendTokenStore.getTokens() ?: return
        }
        runCatching { api?.logout() }
        backendTokenStore.clear()
    }
}
