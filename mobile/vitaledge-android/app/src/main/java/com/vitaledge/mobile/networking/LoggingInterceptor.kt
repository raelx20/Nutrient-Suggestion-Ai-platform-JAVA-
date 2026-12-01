package com.vitaledge.mobile.networking

import okhttp3.logging.HttpLoggingInterceptor

/** Factory for the HTTP logging interceptor (debug builds only). */
object LoggingInterceptor {
    fun create(): okhttp3.Interceptor =
        HttpLoggingInterceptor().setLevel(HttpLoggingInterceptor.Level.BASIC)
}
