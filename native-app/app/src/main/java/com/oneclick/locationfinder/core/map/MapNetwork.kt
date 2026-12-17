package com.oneclick.locationfinder.core.map

import android.content.Context
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestImpl
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

object MapNetwork {
    @Volatile
    private var initialized = false
    private val tileFailures = AtomicInteger(0)
    private val lastTileFailureAt = AtomicLong(0L)
    private val lastTileSuccessAt = AtomicLong(0L)

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        MapLibre.getInstance(context.applicationContext)
        val dispatcher = Dispatcher().apply {
            maxRequestsPerHost = 20
        }
        val client = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .addInterceptor { chain ->
                val request = withUserAgent(chain.request())
                try {
                    val response = chain.proceed(request)
                    if (isMapAssetRequest(request)) {
                        recordTileResult(response.isSuccessful)
                    }
                    response
                } catch (e: IOException) {
                    if (isMapAssetRequest(request)) recordTileResult(false)
                    throw e
                }
            }
            .build()
        HttpRequestImpl.setOkHttpClient(client)
        initialized = true
    }

    fun resetNetworkMonitor() {
        tileFailures.set(0)
        lastTileFailureAt.set(0L)
        lastTileSuccessAt.set(0L)
    }

    fun hasPersistentTileFailure(nowMillis: Long = System.nanoTime() / 1_000_000L): Boolean {
        val failures = tileFailures.get()
        val lastFailure = lastTileFailureAt.get()
        val lastSuccess = lastTileSuccessAt.get()
        return failures >= 3 &&
            lastFailure > lastSuccess &&
            nowMillis - lastFailure >= 3_000L
    }

    private fun isMapAssetRequest(request: Request): Boolean {
        val host = request.url.host.lowercase()
        return host == "tile.openstreetmap.org" ||
            host == "server.arcgisonline.com"
    }

    private fun recordTileResult(success: Boolean) {
        val now = System.nanoTime() / 1_000_000L
        if (success) {
            tileFailures.set(0)
            lastTileSuccessAt.set(now)
        } else {
            tileFailures.incrementAndGet()
            lastTileFailureAt.set(now)
        }
    }
}

internal fun withUserAgent(request: Request): Request = request
    .newBuilder()
    .header("User-Agent", MapProviderConfig.USER_AGENT)
    .build()
