package com.lagradost.cloudstream3.extractors

import com.lagradost.cloudstream3.Prerelease
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.AppUtils
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.serialization.Serializable

@Prerelease
class SeenSt: ExtractorApi() {
    override val name: String = "Seen"
    override val mainUrl: String = "https://seen.st"
    override val requiresReferer: Boolean = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val dataString = app.get(url).document.select("script#pl-cfg").first()!!.data()

        val data = AppUtils.parseJson<PlCfg>(dataString)
        callback.invoke(newExtractorLink(
            source = name,
            name = name,
            url = data.src
        ))
    }

    @Serializable
    private data class PlCfg(
        val id: String,
        val src: String,
    )
}