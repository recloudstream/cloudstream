package com.lagradost.cloudstream3.extractors

import com.lagradost.cloudstream3.Prerelease
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.fixUrl
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.serialization.Serializable

@Prerelease
class Vidlago : ExtractorApi() {
    override val name: String = "Vidlago"
    override val mainUrl: String = "https://vidlago.com"
    override val requiresReferer: Boolean = false

    private val VIDEO_ID_REGEX = Regex("""videoId\\":\\"(.*?)\\"""")

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val webpage = app.get(url).text
        val videoId = VIDEO_ID_REGEX.find(webpage)?.groupValues?.getOrNull(1)
            ?: throw RuntimeException("failed to find videoId")
        val sessionResponse =
            app.post("$mainUrl/api/playback/sessions", json = mapOf("videoId" to videoId))
                .parsed<SessionResponse>()

        val redirectedStreamUrl = app.head(fixUrl(sessionResponse.streamUrl)).url
        callback.invoke(newExtractorLink(name, name, redirectedStreamUrl) {
            this.referer = mainUrl
        })
    }

    @Serializable
    private data class SessionResponse(
        val sessionId: String,
        val token: String,
        val playbackMode: String,
        val streamUrl: String,
    )
}