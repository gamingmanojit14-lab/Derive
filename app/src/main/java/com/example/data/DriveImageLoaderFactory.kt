package com.example.data

import android.content.Context
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.auth.DriveAuthManager
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * Builds an authenticated Coil [ImageLoader] whose OkHttp client inspects the internal
 * `X-Drive-Account` header per request, attaches the corresponding Gmail account's
 * OAuth Bearer token, and automatically refreshes once on HTTP 401.
 */
object DriveImageLoaderFactory {

    const val HEADER_ACCOUNT_EMAIL = "X-Drive-Account"

    fun create(context: Context, authManager: DriveAuthManager): ImageLoader {
        val authInterceptor = Interceptor { chain ->
            val original = chain.request()
            val accountEmail = original.header(HEADER_ACCOUNT_EMAIL)

            val requestBuilder = original.newBuilder().removeHeader(HEADER_ACCOUNT_EMAIL)
            if (!accountEmail.isNullOrBlank()) {
                val token = authManager.getOrRefreshTokenBlocking(accountEmail, forceRefresh = false)
                if (!token.isNullOrBlank()) {
                    requestBuilder.header("Authorization", "Bearer $token")
                }
            }

            val response: Response = chain.proceed(requestBuilder.build())
            if (response.code == 401 && !accountEmail.isNullOrBlank()) {
                val freshToken = authManager.getOrRefreshTokenBlocking(accountEmail, forceRefresh = true)
                if (!freshToken.isNullOrBlank()) {
                    response.close()
                    val retryRequest = original.newBuilder()
                        .removeHeader(HEADER_ACCOUNT_EMAIL)
                        .header("Authorization", "Bearer $freshToken")
                        .build()
                    return@Interceptor chain.proceed(retryRequest)
                }
            }
            response
        }

        val okHttpClient = OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build()

        return ImageLoader.Builder(context)
            .okHttpClient(okHttpClient)
            .memoryCache {
                MemoryCache.Builder(context)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("drive_photo_cache"))
                    .maxSizeBytes(100L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
