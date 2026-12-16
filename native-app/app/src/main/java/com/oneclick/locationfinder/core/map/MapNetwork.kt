package com.oneclick.locationfinder.core.map

import android.content.Context
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestImpl

object MapNetwork {
    @Volatile
    private var initialized = false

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
                chain.proceed(withUserAgent(chain.request()))
            }
            .build()
        HttpRequestImpl.setOkHttpClient(client)
        initialized = true
    }
}

internal fun withUserAgent(request: Request): Request = request
    .newBuilder()
    .header("User-Agent", MapProviderConfig.USER_AGENT)
    .build()
