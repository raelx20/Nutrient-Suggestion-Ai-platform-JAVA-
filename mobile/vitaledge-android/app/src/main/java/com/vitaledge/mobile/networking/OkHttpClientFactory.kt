package com.vitaledge.mobile.networking

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Factory for the OkHttp client used by the API client. */
object OkHttpClientFactory {
    fun create(interceptor: okhttp3.Interceptor): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
}
