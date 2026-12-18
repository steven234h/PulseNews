package com.pulse.news.data.network

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.TimeUnit

/**
 * Centralized OkHttp client factories for news APIs and anti-hotlink image/video streaming.
 */
object NetworkClientFactory {

    const val DESKTOP_CHROME_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    fun createApiOkHttpClient(enableLogging: Boolean = false): OkHttpClient {
        val headerInterceptor = Interceptor { chain ->
            val original = chain.request()
            val builder = original.newBuilder()
            if (original.header("User-Agent") == null) {
                builder.header("User-Agent", DESKTOP_CHROME_USER_AGENT)
            }
            if (original.header("Accept-Language") == null) {
                builder.header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            }
            chain.proceed(builder.build())
        }

        val builder = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectionPool(ConnectionPool(10, 2, TimeUnit.MINUTES))
            .addInterceptor(headerInterceptor)

        if (enableLogging) {
            builder.addInterceptor(
                HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC }
            )
        }
        return builder.build()
    }

    /**
     * Dedicated OkHttpClient for Coil 3 & Media3 ExoPlayer with tuned parallelism,
     * selective anti-hotlink headers, and fast failure for dead CDNs.
     */
    fun createMediaOkHttpClient(): OkHttpClient {
        val headerInterceptor = Interceptor { chain ->
            val original = chain.request()
            val host = original.url.host.lowercase()
            val builder = original.newBuilder()
                .header("User-Agent", DESKTOP_CHROME_USER_AGENT)
                .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            if (original.header("Referer") == null) {
                when {
                    host.contains("sinaimg.cn") -> builder.header("Referer", "https://weibo.com/")
                    host.contains("alicdn.com") -> builder.header("Referer", "https://qwenlm.github.io/")
                }
            }
            chain.proceed(builder.build())
        }

        val dispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 12
        }

        return OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectionPool(ConnectionPool(16, 2, TimeUnit.MINUTES))
            .addInterceptor(headerInterceptor)
            .build()
    }
}
