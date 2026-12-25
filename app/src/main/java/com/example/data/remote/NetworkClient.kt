package com.example.data.remote

import com.example.BuildConfig
import com.google.firebase.auth.FirebaseAuth
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import org.json.JSONObject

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

class FirebaseAuthTokenInterceptor(
    private val firebaseAuthProvider: () -> FirebaseAuth?
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val currentUser = runCatching { firebaseAuthProvider()?.currentUser }.getOrNull()
        val token = if (currentUser != null) {
            runCatching {
                runBlocking {
                    withTimeoutOrNull(TOKEN_FETCH_TIMEOUT_MS) {
                        currentUser.getIdToken(false).await().token
                    }
                }
            }.getOrNull()
        } else {
            null
        }

        val builder = chain.request().newBuilder()
            .header("Accept-Language", com.example.i18n.LocaleManager.currentLanguage.tag)
        if (!token.isNullOrBlank()) {
            builder.addHeader("Authorization", "Bearer $token")
        }
        return chain.proceed(builder.build())
    }

    companion object {
        private const val TOKEN_FETCH_TIMEOUT_MS = 8_000L
    }
}

class NetworkClient(
    private val firebaseAuthProvider: () -> FirebaseAuth? = {
        runCatching { FirebaseAuth.getInstance() }.getOrNull()
    }
) {
    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val okHttpClient: OkHttpClient by lazy {
        val logging = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BASIC
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .addInterceptor(FirebaseAuthTokenInterceptor(firebaseAuthProvider))
            .addInterceptor(logging)
            .build()
    }

    val api: WalkingTogetherApi? by lazy {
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
}
