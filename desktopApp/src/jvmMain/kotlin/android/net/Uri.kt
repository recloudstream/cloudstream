@file:Suppress("unused", "UNUSED_PARAMETER")

package android.net

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

open class Uri private constructor(private val raw: String) {
    private val parsed: URI? = runCatching { URI(raw) }.getOrNull()

    open fun getScheme(): String? = parsed?.scheme
    open fun getAuthority(): String? = parsed?.rawAuthority
    open fun getHost(): String? = parsed?.host
    open fun getPort(): Int = parsed?.port ?: -1
    open fun getPath(): String? = parsed?.path
    open fun getEncodedPath(): String? = parsed?.rawPath
    open fun getQuery(): String? = parsed?.query
    open fun getEncodedQuery(): String? = parsed?.rawQuery
    open fun getFragment(): String? = parsed?.fragment
    open fun getLastPathSegment(): String? = parsed?.path?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }

    open fun getQueryParameter(key: String): String? {
        val q = parsed?.rawQuery ?: return null
        return q.split("&").firstNotNullOfOrNull { pair ->
            val idx = pair.indexOf('=')
            val k = if (idx >= 0) pair.substring(0, idx) else pair
            if (decode(k) == key) {
                if (idx >= 0) decode(pair.substring(idx + 1)) else ""
            } else null
        }
    }

    open fun getQueryParameterNames(): Set<String> {
        val q = parsed?.rawQuery ?: return emptySet()
        return q.split("&").filter { it.isNotEmpty() }.map { pair ->
            val idx = pair.indexOf('=')
            decode(if (idx >= 0) pair.substring(0, idx) else pair)
        }.toSet()
    }

    open fun buildUpon(): Builder = Builder(this)

    override fun toString(): String = raw

    override fun equals(other: Any?): Boolean = other is Uri && other.raw == raw

    override fun hashCode(): Int = raw.hashCode()

    class Builder(base: Uri? = null) {
        private var scheme: String? = base?.getScheme()
        private var authority: String? = base?.getAuthority()
        private var path: String? = base?.getPath()
        private val params = mutableListOf<Pair<String, String>>()
        private var fragment: String? = base?.getFragment()

        init {
            base?.getEncodedQuery()?.split("&")?.filter { it.isNotEmpty() }?.forEach { pair ->
                val idx = pair.indexOf('=')
                if (idx >= 0) {
                    params += decode(pair.substring(0, idx)) to decode(pair.substring(idx + 1))
                }
            }
        }

        fun scheme(s: String?): Builder = apply { scheme = s }
        fun authority(a: String?): Builder = apply { authority = a }
        fun encodedAuthority(a: String?): Builder = apply { authority = a }
        fun path(p: String?): Builder = apply { path = p }
        fun appendPath(seg: String): Builder = apply {
            val basePath = path.orEmpty().trimEnd('/')
            path = "$basePath/${encode(seg)}"
        }
        fun appendQueryParameter(key: String, value: String): Builder = apply {
            params += key to value
        }
        fun clearQuery(): Builder = apply { params.clear() }
        fun fragment(f: String?): Builder = apply { fragment = f }

        fun build(): Uri {
            val sb = StringBuilder()
            if (!scheme.isNullOrEmpty()) sb.append(scheme).append("://")
            if (!authority.isNullOrEmpty()) sb.append(authority)
            if (!path.isNullOrEmpty()) sb.append(path)
            if (params.isNotEmpty()) {
                sb.append('?').append(params.joinToString("&") { "${encode(it.first)}=${encode(it.second)}" })
            }
            if (!fragment.isNullOrEmpty()) sb.append('#').append(fragment)
            return Uri(sb.toString())
        }
    }

    companion object {
        @JvmField
        val EMPTY: Uri = Uri("")

        @JvmStatic
        fun parse(uriString: String?): Uri = if (uriString == null) EMPTY else Uri(uriString)

        @JvmStatic
        fun encode(s: String?): String = if (s == null) "" else URLEncoder.encode(s, Charsets.UTF_8.name()).replace("+", "%20")

        @JvmStatic
        fun encode(s: String?, allow: String?): String = encode(s)

        @JvmStatic
        fun decode(s: String?): String = if (s == null) "" else runCatching {
            URLDecoder.decode(s, Charsets.UTF_8.name())
        }.getOrDefault(s)
    }
}
