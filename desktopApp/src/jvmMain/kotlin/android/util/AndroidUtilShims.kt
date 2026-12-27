@file:Suppress("unused", "UNUSED_PARAMETER")

package android.util

import java.io.PrintWriter
import java.io.StringWriter
import java.util.Base64 as JavaBase64

object Log {
    const val VERBOSE = 2
    const val DEBUG = 3
    const val INFO = 4
    const val WARN = 5
    const val ERROR = 6
    const val ASSERT = 7

    @JvmStatic fun v(tag: String?, msg: String?): Int = 0
    @JvmStatic fun v(tag: String?, msg: String?, tr: Throwable?): Int = 0
    @JvmStatic fun d(tag: String?, msg: String?): Int = 0
    @JvmStatic fun d(tag: String?, msg: String?, tr: Throwable?): Int = 0
    @JvmStatic fun i(tag: String?, msg: String?): Int = 0
    @JvmStatic fun i(tag: String?, msg: String?, tr: Throwable?): Int = 0
    @JvmStatic fun w(tag: String?, msg: String?): Int = 0
    @JvmStatic fun w(tag: String?, msg: String?, tr: Throwable?): Int = 0
    @JvmStatic fun w(tag: String?, tr: Throwable?): Int = 0
    @JvmStatic fun e(tag: String?, msg: String?): Int = 0
    @JvmStatic fun e(tag: String?, msg: String?, tr: Throwable?): Int = 0
    @JvmStatic fun wtf(tag: String?, msg: String?): Int = 0
    @JvmStatic fun wtf(tag: String?, msg: String?, tr: Throwable?): Int = 0
    @JvmStatic fun isLoggable(tag: String?, level: Int): Boolean = false

    @JvmStatic
    fun getStackTraceString(tr: Throwable?): String {
        if (tr == null) return ""
        val sw = StringWriter()
        tr.printStackTrace(PrintWriter(sw))
        return sw.toString()
    }
}

object Base64 {
    const val DEFAULT = 0
    const val NO_PADDING = 1
    const val NO_WRAP = 2
    const val CRLF = 4
    const val URL_SAFE = 8
    const val NO_CLOSE = 16

    @JvmStatic
    fun decode(str: String, flags: Int): ByteArray = decode(str.toByteArray(Charsets.UTF_8), flags)

    @JvmStatic
    fun decode(input: ByteArray, flags: Int): ByteArray = decode(input, 0, input.size, flags)

    @JvmStatic
    fun decode(input: ByteArray, offset: Int, len: Int, flags: Int): ByteArray {
        val slice = input.copyOfRange(offset, offset + len)
        val cleaned = String(slice, Charsets.UTF_8).replace(Regex("\\s+"), "")
        val decoder = if ((flags and URL_SAFE) != 0) JavaBase64.getUrlDecoder() else JavaBase64.getDecoder()
        val padded = when (cleaned.length % 4) {
            2 -> "$cleaned=="
            3 -> "$cleaned="
            else -> cleaned
        }
        return decoder.decode(padded)
    }

    @JvmStatic
    fun encodeToString(input: ByteArray, flags: Int): String {
        return String(encode(input, flags), Charsets.US_ASCII)
    }

    @JvmStatic
    fun encodeToString(input: ByteArray, offset: Int, len: Int, flags: Int): String {
        return String(encode(input, offset, len, flags), Charsets.US_ASCII)
    }

    @JvmStatic
    fun encode(input: ByteArray, flags: Int): ByteArray = encode(input, 0, input.size, flags)

    @JvmStatic
    fun encode(input: ByteArray, offset: Int, len: Int, flags: Int): ByteArray {
        val slice = input.copyOfRange(offset, offset + len)
        var encoder = if ((flags and URL_SAFE) != 0) JavaBase64.getUrlEncoder() else JavaBase64.getEncoder()
        if ((flags and NO_PADDING) != 0) {
            encoder = encoder.withoutPadding()
        }
        val encoded = encoder.encodeToString(slice)
        val withWrap = if ((flags and NO_WRAP) != 0) {
            encoded
        } else {
            val sep = if ((flags and CRLF) != 0) "\r\n" else "\n"
            encoded.chunked(76).joinToString(sep)
        }
        return withWrap.toByteArray(Charsets.US_ASCII)
    }
}
