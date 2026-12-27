@file:Suppress("unused", "UNUSED_PARAMETER")

package android.webkit

open class CookieManager {
    open fun getCookie(url: String?): String? = null
    open fun setCookie(url: String?, value: String?) = Unit
    open fun flush() = Unit
    open fun removeAllCookies(callback: Any?) = Unit

    companion object {
        private val instance = CookieManager()
        @JvmStatic fun getInstance(): CookieManager = instance
    }
}

object URLUtil {
    @JvmStatic fun isValidUrl(url: String?): Boolean =
        url != null && (url.startsWith("http://", true) || url.startsWith("https://", true))
    @JvmStatic fun isHttpUrl(url: String?): Boolean = url?.startsWith("http://", true) == true
    @JvmStatic fun isHttpsUrl(url: String?): Boolean = url?.startsWith("https://", true) == true
}
