# Module Library

The `library` module is the multiplatform core of CloudStream. It defines the provider API that extensions implement and supplies the shared implementation of extraction, networking, parsing, synchronisation, and utility code used by the Android app, the desktop target, and the web target.

# Package com.lagradost.cloudstream3

Core API and data types for content providers.

[MainAPI][com.lagradost.cloudstream3.MainAPI] is the base class every provider extends; it declares the search, home-page, load, and episode methods plus the provider's name, URL, language, and type. [APIHolder][com.lagradost.cloudstream3.APIHolder] keeps the loaded provider list and the name, URL, and ID mappings used to resolve a provider at runtime. The package also defines the response model (`SearchResponse`, `HomePageResponse`, `LoadResponse`, and the `newSearchResponseList` and `newHomePageResponse` builders) together with the `ITag`, `SelectType`, and `GenreSelector` types used for provider filtering, plus the default `app` and `insecureApp` networking clients that providers make requests with. Parallel collection helpers such as `apmap` and `argamap` are extensions in `ParCollections.kt`.

# Package com.lagradost.cloudstream3.extractors

Video extractors for third-party hosting services. Each class resolves a stream URL from one host's page or embedded player. The module ships more than a hundred of them, covering services such as StreamTape, StreamSB, StreamWish, MixDrop, Mp4Upload, DoodStream, and YouTube alongside many regional hosts. Most extend `ExtractorApi` and declare the URL patterns they support and a single `getUrl` implementation.

# Package com.lagradost.cloudstream3.extractors.helper

Shared decoding logic for extractors that target the same platform or player. [GogoHelper][com.lagradost.cloudstream3.extractors.helper.GogoHelper] and [NineAnimeHelper][com.lagradost.cloudstream3.extractors.helper.NineAnimeHelper] handle their respective anime sites, [WcoHelper][com.lagradost.cloudstream3.extractors.helper.WcoHelper] and [VstreamhubHelper][com.lagradost.cloudstream3.extractors.helper.VstreamhubHelper] cover their CDNs, [AsianEmbedHelper][com.lagradost.cloudstream3.extractors.helper.AsianEmbedHelper] handles drama embeds, and [AesHelper][com.lagradost.cloudstream3.extractors.helper.AesHelper] and [CryptoJS][com.lagradost.cloudstream3.extractors.helper.CryptoJS] implement the JavaScript-style AES and key-derivation routines that many players rely on.

# Package com.lagradost.cloudstream3.metaproviders

Providers that enrich a result with data from external metadata services. [TmdbProvider][com.lagradost.cloudstream3.metaproviders.TmdbProvider] and [CrossTmdbProvider][com.lagradost.cloudstream3.metaproviders.CrossTmdbProvider] supply artwork, descriptions, and episode data from TMDB, [TraktProvider][com.lagradost.cloudstream3.metaproviders.TraktProvider] adds Trakt metadata, and [MyDramaListAPI][com.lagradost.cloudstream3.metaproviders.MyDramaListAPI] covers Asian drama titles.

# Package com.lagradost.cloudstream3.mvvm

Coroutine and error-handling extensions that the rest of the library builds on. [safe][com.lagradost.cloudstream3.mvvm.safe], [safeAsync][com.lagradost.cloudstream3.mvvm.safeAsync], and the related helpers run suspending or blocking work without letting an exception reach the caller, and [logError][com.lagradost.cloudstream3.mvvm.logError] records the failure.

# Package com.lagradost.cloudstream3.network

Networking support shared across platforms. [WebViewResolver][com.lagradost.cloudstream3.network.WebViewResolver] obtains stream URLs that can only be produced by running a site's JavaScript in a `WebView`, and exposes the resulting request to the caller.

# Package com.lagradost.cloudstream3.plugins

The plugin entry-point contract. [BasePlugin][com.lagradost.cloudstream3.plugins.BasePlugin] is the class an extension implements, and [CloudstreamPlugin][com.lagradost.cloudstream3.plugins.CloudstreamPlugin] marks the class the loader should instantiate together with the metadata the app displays.

# Package com.lagradost.cloudstream3.syncproviders

Identifiers for the synchronisation services a provider can support. [SyncIdName][com.lagradost.cloudstream3.syncproviders.SyncIdName] enumerates the available services (AniList, MyAnimeList, Kitsu, Trakt, IMDb, Simkl, and the local list), which a provider reports from `MainAPI.supportedSyncNames` and uses to resolve load URLs.

# Package com.lagradost.cloudstream3.utils

Utility types and algorithms shared by providers, extractors, and the host application.

`ExtractorApi` is the base class for extractors, and `ExtractorLinkType` and `ExtractorLink` model the links they return. [M3u8Helper][com.lagradost.cloudstream3.utils.M3u8Helper] and [HlsPlaylistParser][com.lagradost.cloudstream3.utils.HlsPlaylistParser] resolve HLS playlists, while [SubtitleHelper][com.lagradost.cloudstream3.utils.SubtitleHelper] parses, converts, and shifts subtitle formats. [JsUnpacker][com.lagradost.cloudstream3.utils.JsUnpacker], [JsInterpreter][com.lagradost.cloudstream3.utils.JsInterpreter], and [JsHunter][com.lagradost.cloudstream3.utils.JsHunter] deobfuscate and evaluate the packed player scripts that extractors encounter. [StringUtils][com.lagradost.cloudstream3.utils.StringUtils], [Levenshtein][com.lagradost.cloudstream3.utils.Levenshtein], and [AtomicList][com.lagradost.cloudstream3.utils.AtomicList] provide string, similarity, and concurrency helpers. [Coroutines][com.lagradost.cloudstream3.utils.Coroutines] supplies the dispatchers and result wrappers used across the library, and [AppUtils][com.lagradost.cloudstream3.utils.AppUtils] holds general application helpers.

# Package com.lagradost.cloudstream3.utils.serializers

Custom `kotlinx.serialization` serializers used by the provider response models. They cover numeric coercion ([FloatAsIntSerializer][com.lagradost.cloudstream3.utils.serializers.FloatAsIntSerializer] and [FloatAsLongSerializer][com.lagradost.cloudstream3.utils.serializers.FloatAsLongSerializer]), nullable and empty-string handling, write-only fields, and transformation of JSON during deserialization.

# Package com.lagradost.api

Platform logging and context access. [Log][com.lagradost.api.Log] is the multiplatform logging facade used throughout the library, and the `getContext` and `setContext` functions expose the platform context (the Android application context or the JVM equivalent) to shared code.
