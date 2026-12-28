@file:Suppress("unused")

package com.lagradost.cloudstream3.extractors

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink

/**
 * Compatibility shims for legacy extractor classes removed upstream but still referenced
 * by older fork builds (such as `JoeTinnySpace/Anichi.jar`).
 */
open class Vidguardto2 : ExtractorApi() {
    override val name: String = "Vidguardto2"
    override val mainUrl: String = "https://vidguard.to"
    override val requiresReferer: Boolean = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ) {
        // Legacy extractor removed upstream; no-op shim keeps plugins referencing it loadable.
    }
}

open class Vidguardto : Vidguardto2() {
    override val name: String = "Vidguardto"
}

open class Okrulink : OkRuSSL() {
    override var name: String = "Okrulink"
    override var mainUrl: String = "https://ok.ru"
}
