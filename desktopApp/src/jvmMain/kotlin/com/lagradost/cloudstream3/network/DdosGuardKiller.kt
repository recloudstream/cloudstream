@file:Suppress("unused", "UNUSED_PARAMETER")

package com.lagradost.cloudstream3.network

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Desktop JVM compatibility shim for Android's `DdosGuardKiller` OkHttp interceptor.
 */
open class DdosGuardKiller(private val alwaysBypass: Boolean = false) : Interceptor {
    val savedCookiesMap: MutableMap<String, Map<String, String>> = mutableMapOf()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val cookies = savedCookiesMap[request.url.host]
        if (cookies.isNullOrEmpty()) {
            return chain.proceed(request)
        }
        val cookieHeader = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        return chain.proceed(
            request.newBuilder()
                .header("cookie", cookieHeader)
                .build()
        )
    }
}
