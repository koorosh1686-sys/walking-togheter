package com.example.data.remote

import com.example.BuildConfig
import com.google.firebase.auth.FirebaseAuth
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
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
        get() = apiBaseUrl.startsWith("https://") || apiBaseUrl.startsWith("http://")

    fun normalizedApiBaseUrl(): String {
        val raw = apiBaseUrl.trim()
        return if (raw.endsWith("/")) raw else "$raw/"
    }
}

class FirebaseAuthTokenInterceptor(
    private val firebaseAuthProvider: () -> FirebaseAuth?
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val currentUser = runCatching { firebaseAuthProvider()?.currentUser }.getOrNull()
        val token = if (currentUser != null) {
            runCatching {
                runBlocking { currentUser.getIdToken(false).await().token }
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
