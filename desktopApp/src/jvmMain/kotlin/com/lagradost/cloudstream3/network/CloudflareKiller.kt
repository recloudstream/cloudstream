@file:Suppress("unused", "UNUSED_PARAMETER")

package com.lagradost.cloudstream3.network

import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Desktop JVM compatibility shim for Android's `CloudflareKiller` OkHttp interceptor.
 * Since headless WebView Cloudflare solving is unavailable on JVM desktop, requests pass
 * through with any saved cookies attached.
 */
open class CloudflareKiller : Interceptor {
    companion object {
        const val TAG = "CloudflareKiller"

        @JvmStatic
        fun parseCookieMap(cookie: String): Map<String, String> =
            cookie.split(";")
                .mapNotNull { part ->
                    val idx = part.indexOf('=')
                    if (idx <= 0) null
                    else {
                        val key = part.substring(0, idx).trim()
                        val value = part.substring(idx + 1).trim()
                        if (key.isNotEmpty() && value.isNotEmpty()) key to value else null
                    }
                }
                .toMap()
    }

    val savedCookies: MutableMap<String, Map<String, String>> = mutableMapOf()

    fun getCookieHeaders(url: String): Headers {
        val builder = Headers.Builder()
        WebViewResolver.webViewUserAgent?.let { builder.add("user-agent", it) }
        val host = runCatching { java.net.URI(url).host }.getOrNull()
        val cookies = host?.let { savedCookies[it] }.orEmpty()
        if (cookies.isNotEmpty()) {
            builder.add("cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
        }
        return builder.build()
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val cookies = savedCookies[request.url.host]
        if (cookies.isNullOrEmpty()) {
            return chain.proceed(request)
        }
        val cookieHeader = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        val updated = request.newBuilder()
            .header("cookie", cookieHeader)
            .build()
        return chain.proceed(updated)
    }
}
