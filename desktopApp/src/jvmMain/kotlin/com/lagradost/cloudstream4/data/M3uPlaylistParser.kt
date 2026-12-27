package com.lagradost.cloudstream4.data

import java.security.MessageDigest

/**
 * Parses M3U / M3U8 IPTV playlists into [M3uChannel] entries including group-title,
 * tvg-logo, and optional #EXTVLCOPT HTTP header directives.
 */
object M3uPlaylistParser {
    private val GROUP_REGEX = Regex("""group-title="([^"]*)"""")
    private val LOGO_REGEX = Regex("""tvg-logo="([^"]*)"""")
    private val TVG_NAME_REGEX = Regex("""tvg-name="([^"]*)"""")

    fun parse(content: String): List<M3uChannel> {
        val channels = mutableListOf<M3uChannel>()
        val lines = content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        var pendingName: String? = null
        var pendingGroup = "Uncategorized"
        var pendingLogo: String? = null
        val pendingHeaders = mutableMapOf<String, String>()

        for (line in lines) {
            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> Unit

                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val commaIdx = line.lastIndexOf(',')
                    val meta = if (commaIdx >= 0) line.substring(0, commaIdx) else line
                    val trailingName = if (commaIdx >= 0) line.substring(commaIdx + 1).trim() else ""
                    pendingGroup = GROUP_REGEX.find(meta)?.groupValues?.getOrNull(1)
                        ?.takeIf { it.isNotBlank() } ?: "Uncategorized"
                    pendingLogo = LOGO_REGEX.find(meta)?.groupValues?.getOrNull(1)
                        ?.takeIf { it.isNotBlank() }
                    pendingName = trailingName.takeIf { it.isNotBlank() }
                        ?: TVG_NAME_REGEX.find(meta)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                        ?: "Channel ${channels.size + 1}"
                    pendingHeaders.clear()
                }

                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(':', "").trim()
                    val eqIdx = opt.indexOf('=')
                    if (eqIdx > 0) {
                        val key = opt.substring(0, eqIdx).trim().lowercase()
                        val value = opt.substring(eqIdx + 1).trim()
                        if (value.isNotEmpty()) {
                            when (key) {
                                "http-referrer", "http-referer" -> pendingHeaders["Referer"] = value
                                "http-user-agent" -> pendingHeaders["User-Agent"] = value
                                "http-origin" -> pendingHeaders["Origin"] = value
                            }
                        }
                    }
                }

                line.startsWith("#") -> Unit

                else -> {
                    if (isSupportedStreamUrl(line)) {
                        val name = pendingName ?: "Stream ${channels.size + 1}"
                        val id = stableId("$name|$line")
                        channels += M3uChannel(
                            id = id,
                            name = name,
                            url = line,
                            group = pendingGroup,
                            logoUrl = pendingLogo,
                            headers = pendingHeaders.toMap(),
                        )
                    }
                    pendingName = null
                    pendingGroup = "Uncategorized"
                    pendingLogo = null
                    pendingHeaders.clear()
                }
            }
        }
        return channels
    }

    fun isSupportedStreamUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("rtsp://") ||
            lower.startsWith("rtmp://") ||
            lower.startsWith("udp://") ||
            lower.startsWith("file://")
    }

    private fun stableId(seed: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(seed.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }
}
