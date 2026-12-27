@file:Suppress("unused", "UNUSED_PARAMETER")

package android.webkit

import java.net.URLConnection

open class MimeTypeMap {
    open fun getMimeTypeFromExtension(extension: String?): String? {
        if (extension.isNullOrBlank()) return null
        return URLConnection.guessContentTypeFromName("file.$extension")
    }

    open fun getExtensionFromMimeType(mimeType: String?): String? = when (mimeType?.lowercase()) {
        "video/mp4" -> "mp4"
        "video/webm" -> "webm"
        "video/x-matroska" -> "mkv"
        "application/vnd.apple.mpegurl", "application/x-mpegurl" -> "m3u8"
        "application/dash+xml" -> "mpd"
        "text/vtt" -> "vtt"
        "application/x-subrip" -> "srt"
        else -> null
    }

    companion object {
        private val instance = MimeTypeMap()
        @JvmStatic fun getSingleton(): MimeTypeMap = instance
        @JvmStatic fun getFileExtensionFromUrl(url: String?): String {
            if (url.isNullOrBlank()) return ""
            val clean = url.substringBefore('#').substringBefore('?')
            val filename = clean.substringAfterLast('/')
            return if (filename.contains('.')) filename.substringAfterLast('.') else ""
        }
    }
}
