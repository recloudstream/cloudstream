@file:Suppress("unused", "UNUSED_PARAMETER")

package android.text

import org.jsoup.Jsoup

interface Spanned : CharSequence

private class SimpleSpanned(private val value: String) : Spanned, CharSequence by value {
    override fun toString(): String = value
}

object Html {
    const val FROM_HTML_MODE_LEGACY = 0
    const val FROM_HTML_MODE_COMPACT = 63

    @JvmStatic
    fun fromHtml(source: String?): Spanned =
        SimpleSpanned(source?.let { Jsoup.parse(it).text() }.orEmpty())

    @JvmStatic
    fun fromHtml(source: String?, flags: Int): Spanned = fromHtml(source)

    @JvmStatic
    fun escapeHtml(text: CharSequence?): String {
        val raw = text?.toString().orEmpty()
        return raw
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }
}
