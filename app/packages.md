# Module App

The `app` module assembles the Android application on top of the provider API from Module Library. It owns the user interface, the media playback pipeline, account and extension management, and the background work that keeps downloads and subscriptions running.

# Package com.lagradost.cloudstream3

Application entry points and process-wide state.

[CloudStreamApp][com.lagradost.cloudstream3.CloudStreamApp] is the `Application` subclass. It initialises image loading, plugin management, and shared preferences, and installs [ExceptionHandler][com.lagradost.cloudstream3.ExceptionHandler] so uncaught exceptions are written to a report before the process exits. [MainActivity][com.lagradost.cloudstream3.MainActivity] hosts the navigation graph used by both the phone and TV layouts, and [CommonActivity][com.lagradost.cloudstream3.CommonActivity] is the activity base shared by secondary screens.

# Package com.lagradost.cloudstream3.actions

Contracts and dispatch for handing playback to an external application or a system viewer.

[VideoClickAction][com.lagradost.cloudstream3.actions.VideoClickAction] and [OpenInAppAction][com.lagradost.cloudstream3.actions.OpenInAppAction] are the two extension points: the former launches a player for a resolved stream, the latter opens any application for a URL whatever its scheme. [VideoClickActionHolder][com.lagradost.cloudstream3.actions.VideoClickActionHolder] collects the registered actions and picks the one that applies, and [AlwaysAskAction][com.lagradost.cloudstream3.actions.AlwaysAskAction] presents the system chooser when the user has not set a preference.

# Package com.lagradost.cloudstream3.actions.temp

External-player integrations registered with `VideoClickActionHolder`. Each `*Package` object describes how to start one application, such as VLC and VLC Nightly, MPV in its several variants, MX Player, Kodi, Just Player, LibreTorrent, Next Player, or Nova Player, by declaring the package name and the intent the player accepts. [PlayInBrowserAction][com.lagradost.cloudstream3.actions.temp.PlayInBrowserAction], [PlayMirrorAction][com.lagradost.cloudstream3.actions.temp.PlayMirrorAction], [CopyClipboardAction][com.lagradost.cloudstream3.actions.temp.CopyClipboardAction], and [ViewM3U8Action][com.lagradost.cloudstream3.actions.temp.ViewM3U8Action] are the built-in fallbacks for browser playback, mirror links, the clipboard, and raw HLS manifests.

# Package com.lagradost.cloudstream3.actions.temp.fcast

Client implementation of the FCast protocol for casting to a remote receiver. [FcastManager][com.lagradost.cloudstream3.actions.temp.fcast.FcastManager] discovers receivers and opens a connection, [FcastSession][com.lagradost.cloudstream3.actions.temp.fcast.FcastSession] holds the active session, and the message classes model the wire protocol and its state updates.

# Package com.lagradost.cloudstream3.mvvm

Extensions that adapt Android lifecycle types to `LiveData`. The `observe` helpers register observers on activities, views, and fragments and run the callback on the main thread.

# Package com.lagradost.cloudstream3.network

HTTP client configuration and anti-bot handling for provider requests.

The `Requests.initClient` and `buildDefaultClient` functions build and install the shared OkHttp client, and the DNS-over-HTTPS extensions (`addCloudFlareDns`, `addQuad9Dns`, and the other `add*Dns` builders) let requests bypass DNS filtering on restrictive networks. [CloudflareKiller][com.lagradost.cloudstream3.network.CloudflareKiller] and [DdosGuardKiller][com.lagradost.cloudstream3.network.DdosGuardKiller] are OkHttp interceptors that solve the respective challenge pages transparently.

# Package com.lagradost.cloudstream3.plugins

Extension discovery, loading, and lifecycle.

[PluginManager][com.lagradost.cloudstream3.plugins.PluginManager] loads installed extensions from storage, records the extension currently being loaded for diagnostics, and unloads them on demand. [RepositoryManager][com.lagradost.cloudstream3.plugins.RepositoryManager] downloads and maintains extension repositories, while [Plugin][com.lagradost.cloudstream3.plugins.Plugin], [PluginData][com.lagradost.cloudstream3.plugins.PluginData], and [Repository][com.lagradost.cloudstream3.plugins.Repository] model their metadata. [VotingApi][com.lagradost.cloudstream3.plugins.VotingApi] tracks the community's votes on an extension.

# Package com.lagradost.cloudstream3.receivers

Broadcast receivers that react to platform events. [PackageInstallerStatusReceiver][com.lagradost.cloudstream3.receivers.PackageInstallerStatusReceiver] follows the Android package-installer session that installs an extension, and [VideoDownloadRestartReceiver][com.lagradost.cloudstream3.receivers.VideoDownloadRestartReceiver] resumes download work after an interruption such as a reboot.

# Package com.lagradost.cloudstream3.services

Long-running and scheduled background work. [VideoDownloadService][com.lagradost.cloudstream3.services.VideoDownloadService] and [DownloadQueueService][com.lagradost.cloudstream3.services.DownloadQueueService] run the foreground download flow, [SubscriptionWorkManager][com.lagradost.cloudstream3.services.SubscriptionWorkManager] and [BackupWorkManager][com.lagradost.cloudstream3.services.BackupWorkManager] are `WorkManager` workers for subscription refresh and backups, and [PackageInstallerService][com.lagradost.cloudstream3.services.PackageInstallerService] installs a downloaded extension package.

# Package com.lagradost.cloudstream3.subtitles

Data model for subtitle providers. [AbstractSubtitleEntities][com.lagradost.cloudstream3.subtitles.AbstractSubtitleEntities] describes the subtitle entity and search models a provider works with, and [SubtitleResource][com.lagradost.cloudstream3.subtitles.SubtitleResource] represents a downloadable subtitle, including zip archives, with helpers that fetch and unpack it.

# Package com.lagradost.cloudstream3.syncproviders

Account, synchronisation, and subtitle-provider abstractions shared by the concrete integrations.

[AccountManager][com.lagradost.cloudstream3.syncproviders.AccountManager] owns the signed-in accounts and exposes them to the UI. [SyncAPI][com.lagradost.cloudstream3.syncproviders.SyncAPI] and [SyncRepo][com.lagradost.cloudstream3.syncproviders.SyncRepo] define and store watch-progress synchronisation, [AuthAPI][com.lagradost.cloudstream3.syncproviders.AuthAPI], [AuthRepo][com.lagradost.cloudstream3.syncproviders.AuthRepo], and [AuthData][com.lagradost.cloudstream3.syncproviders.AuthData] cover the login flow, and [SubtitleAPI][com.lagradost.cloudstream3.syncproviders.SubtitleAPI] and [SubtitleRepo][com.lagradost.cloudstream3.syncproviders.SubtitleRepo] do the same for subtitle sources.

# Package com.lagradost.cloudstream3.syncproviders.providers

Concrete synchronisation and subtitle integrations.

[AniListApi][com.lagradost.cloudstream3.syncproviders.providers.AniListApi], [MALApi][com.lagradost.cloudstream3.syncproviders.providers.MALApi], [KitsuApi][com.lagradost.cloudstream3.syncproviders.providers.KitsuApi], and [SimklApi][com.lagradost.cloudstream3.syncproviders.providers.SimklApi] synchronise watch progress and user lists, [LocalList][com.lagradost.cloudstream3.syncproviders.providers.LocalList] keeps them on the device, and [OpenSubtitlesApi][com.lagradost.cloudstream3.syncproviders.providers.OpenSubtitlesApi], [SubDlApi][com.lagradost.cloudstream3.syncproviders.providers.SubDlApi], [Addic7ed][com.lagradost.cloudstream3.syncproviders.providers.Addic7ed], and [SubSourceApi][com.lagradost.cloudstream3.syncproviders.providers.SubSourceApi] provide subtitle search and download.

# Package com.lagradost.cloudstream3.ui

Shared UI infrastructure for the fragments and activities in the sub-packages.

It provides the base fragment, adapter, and preference classes used throughout the app, [APIRepository][com.lagradost.cloudstream3.ui.APIRepository] for access to the loaded providers, [ControllerActivity][com.lagradost.cloudstream3.ui.ControllerActivity] for media controls and the notification, [WatchType][com.lagradost.cloudstream3.ui.WatchType] for phone versus TV layout selection, and [WebviewFragment][com.lagradost.cloudstream3.ui.WebviewFragment] for web-based logins.

# Package com.lagradost.cloudstream3.ui.account

Account selection and management. [AccountViewModel][com.lagradost.cloudstream3.ui.account.AccountViewModel] holds the account list and its state, [AccountAdapter][com.lagradost.cloudstream3.ui.account.AccountAdapter] renders it, and [AccountSelectActivity][com.lagradost.cloudstream3.ui.account.AccountSelectActivity] hosts the selection flow.

# Package com.lagradost.cloudstream3.ui.download

The download list screen. [DownloadFragment][com.lagradost.cloudstream3.ui.download.DownloadFragment] shows in-progress and completed downloads, [DownloadViewModel][com.lagradost.cloudstream3.ui.download.DownloadViewModel] holds that state, and [DownloadAdapter][com.lagradost.cloudstream3.ui.download.DownloadAdapter] binds individual entries.

# Package com.lagradost.cloudstream3.ui.download.button

Custom buttons that show download progress inline. [DownloadButton][com.lagradost.cloudstream3.ui.download.button.DownloadButton] and [PieFetchButton][com.lagradost.cloudstream3.ui.download.button.PieFetchButton] render the progress indicator, and [BaseFetchButton][com.lagradost.cloudstream3.ui.download.button.BaseFetchButton] provides their shared logic.

# Package com.lagradost.cloudstream3.ui.download.queue

The download queue screen. [DownloadQueueFragment][com.lagradost.cloudstream3.ui.download.queue.DownloadQueueFragment] lists queued items, [DownloadQueueViewModel][com.lagradost.cloudstream3.ui.download.queue.DownloadQueueViewModel] tracks them, and [DownloadQueueAdapter][com.lagradost.cloudstream3.ui.download.queue.DownloadQueueAdapter] binds them to the list.

# Package com.lagradost.cloudstream3.ui.home

The home screen and its carousels. [HomeFragment][com.lagradost.cloudstream3.ui.home.HomeFragment] renders the provider sections returned by `MainAPI.getMainPage`, [HomeViewModel][com.lagradost.cloudstream3.ui.home.HomeViewModel] loads and caches them, and the `*Adapter` and `*Transformer` classes drive the nested scrolling lists and their visual effects.

# Package com.lagradost.cloudstream3.ui.library

The user's library of bookmarked and watched titles. [LibraryFragment][com.lagradost.cloudstream3.ui.library.LibraryFragment] and [LibraryViewModel][com.lagradost.cloudstream3.ui.library.LibraryViewModel] present it, and [PageAdapter][com.lagradost.cloudstream3.ui.library.PageAdapter] with [ViewpagerAdapter][com.lagradost.cloudstream3.ui.library.ViewpagerAdapter] organise it into pages.

# Package com.lagradost.cloudstream3.ui.player

The media playback pipeline.

The `*Generator` classes turn a provider link into a playable stream: [LinkGenerator][com.lagradost.cloudstream3.ui.player.LinkGenerator] resolves extractor links, [ExtractorLinkGenerator][com.lagradost.cloudstream3.ui.player.ExtractorLinkGenerator] runs the extractors, and [RepoLinkGenerator][com.lagradost.cloudstream3.ui.player.RepoLinkGenerator] handles repository links. [AbstractPlayerFragment][com.lagradost.cloudstream3.ui.player.AbstractPlayerFragment], [FullScreenPlayer][com.lagradost.cloudstream3.ui.player.FullScreenPlayer], and [DownloadedPlayerActivity][com.lagradost.cloudstream3.ui.player.DownloadedPlayerActivity] present the player, [PlayerGeneratorViewModel][com.lagradost.cloudstream3.ui.player.PlayerGeneratorViewModel] coordinates link selection, and [PlayerSubtitleHelper][com.lagradost.cloudstream3.ui.player.PlayerSubtitleHelper] with [LibassSubtitleSupport][com.lagradost.cloudstream3.ui.player.LibassSubtitleSupport] handle subtitle rendering. The package also contains the Media3 renderer and extractor overrides, torrent support in [Torrent][com.lagradost.cloudstream3.ui.player.Torrent], and helpers for gestures, picture-in-picture, and offline playback.

# Package com.lagradost.cloudstream3.ui.player.live

Live-stream playback. [LiveManager][com.lagradost.cloudstream3.ui.player.live.LiveManager] keeps the player close to the live edge by tracking chunk arrival times, [LiveHelper][com.lagradost.cloudstream3.ui.player.live.LiveHelper] exposes live state, and [LivePreviewTimeBar][com.lagradost.cloudstream3.ui.player.live.LivePreviewTimeBar] draws the live scrubber.

# Package com.lagradost.cloudstream3.ui.player.source_priority

Selection of which stream to play when a result offers several. [SourcePriorityDialog][com.lagradost.cloudstream3.ui.player.source_priority.SourcePriorityDialog] and [SourceProfileSettingsDialog][com.lagradost.cloudstream3.ui.player.source_priority.SourceProfileSettingsDialog] let the user rank sources and quality, [QualityProfileDialog][com.lagradost.cloudstream3.ui.player.source_priority.QualityProfileDialog] and [QualityDataHelper][com.lagradost.cloudstream3.ui.player.source_priority.QualityDataHelper] manage quality profiles, and the adapter classes render the lists.

# Package com.lagradost.cloudstream3.ui.quicksearch

The quick-search dialog used to jump to a provider or title without leaving the current screen. [QuickSearchFragment][com.lagradost.cloudstream3.ui.quicksearch.QuickSearchFragment] implements it.

# Package com.lagradost.cloudstream3.ui.result

The media details screen.

[ResultFragment][com.lagradost.cloudstream3.ui.result.ResultFragment] and its phone and TV variants present the poster, synopsis, and available streams, [ResultViewModel2][com.lagradost.cloudstream3.ui.result.ResultViewModel2] loads and ranks them, and [EpisodeAdapter][com.lagradost.cloudstream3.ui.result.EpisodeAdapter] and [ActorAdaptor][com.lagradost.cloudstream3.ui.result.ActorAdaptor] render the episode and cast lists. [ResultTrailerPlayer][com.lagradost.cloudstream3.ui.result.ResultTrailerPlayer] plays trailers, and [SyncViewModel][com.lagradost.cloudstream3.ui.result.SyncViewModel] tracks this title's progress against the signed-in accounts.

# Package com.lagradost.cloudstream3.ui.search

Search across the installed providers. [SearchFragment][com.lagradost.cloudstream3.ui.search.SearchFragment] hosts the screen, [SearchViewModel][com.lagradost.cloudstream3.ui.search.SearchViewModel] queries the providers, [SearchSuggestionApi][com.lagradost.cloudstream3.ui.search.SearchSuggestionApi] and its adapter supply autocomplete, and the remaining `Search*` classes build and persist results and history.

# Package com.lagradost.cloudstream3.ui.settings

The settings screens and the preferences backing them.

[SettingsFragment][com.lagradost.cloudstream3.ui.settings.SettingsFragment] is the container, and the `SettingsGeneral`, `SettingsPlayer`, `SettingsUI`, `SettingsProviders`, `SettingsAccount`, and `SettingsUpdates` classes cover the individual categories; the `*2` and `*Screen` variants are the Compose implementations that replace them screen by screen. [Globals][com.lagradost.cloudstream3.ui.settings.Globals] exposes runtime layout flags such as `TV` and `EMULATOR`, and [ApkUpdater][com.lagradost.cloudstream3.ui.settings.ApkUpdater] drives in-app updates.

# Package com.lagradost.cloudstream3.ui.settings.extensions

Extension and repository management. [ExtensionsFragment][com.lagradost.cloudstream3.ui.settings.extensions.ExtensionsFragment], [PluginsFragment][com.lagradost.cloudstream3.ui.settings.extensions.PluginsFragment], and [PluginDetailsFragment][com.lagradost.cloudstream3.ui.settings.extensions.PluginDetailsFragment] present installed and available extensions, [ExtensionsViewModel][com.lagradost.cloudstream3.ui.settings.extensions.ExtensionsViewModel] and [PluginsViewModel][com.lagradost.cloudstream3.ui.settings.extensions.PluginsViewModel] load them, and [AndroidRepositoryManager][com.lagradost.cloudstream3.ui.settings.extensions.AndroidRepositoryManager] performs the Android-specific parts of adding and removing repositories.

# Package com.lagradost.cloudstream3.ui.settings.logcat

The in-app log viewer. [LogcatDialog][com.lagradost.cloudstream3.ui.settings.logcat.LogcatDialog] shows the captured log stream, and [LogcatBinaryParser][com.lagradost.cloudstream3.ui.settings.logcat.LogcatBinaryParser] decodes the binary log format into entries.

# Package com.lagradost.cloudstream3.ui.settings.testing

The provider test runner. [TestFragment][com.lagradost.cloudstream3.ui.settings.testing.TestFragment] starts a test pass over the installed providers, [TestViewModel][com.lagradost.cloudstream3.ui.settings.testing.TestViewModel] runs it and reports progress, and [TestResultAdapter][com.lagradost.cloudstream3.ui.settings.testing.TestResultAdapter] shows per-provider results and their logs.

# Package com.lagradost.cloudstream3.ui.settings.utils

Supporting dialogs for the settings screens. The `Fragment.getChooseFolderLauncher` extension selects a folder using the Storage Access Framework.

# Package com.lagradost.cloudstream3.ui.setup

The first-run setup wizard. The `SetupFragment*` classes walk the user through layout choice, language and provider-language selection, and adding extension repositories.

# Package com.lagradost.cloudstream3.ui.subtitles

Subtitle selection and Chromecast subtitle handling. [SubtitlesFragment][com.lagradost.cloudstream3.ui.subtitles.SubtitlesFragment] lets the user pick a track and adjust its styling, and [ChromecastSubtitlesFragment][com.lagradost.cloudstream3.ui.subtitles.ChromecastSubtitlesFragment] manages the subtitle offset used when casting.

# Package com.lagradost.cloudstream3.utils

Utility types and helpers used across the app.

[DataStore][com.lagradost.cloudstream3.utils.DataStore] and [DataStoreHelper][com.lagradost.cloudstream3.utils.DataStoreHelper] wrap the app's key-value store and the typed accessors built on it. [UIHelper][com.lagradost.cloudstream3.utils.UIHelper], [SnackbarHelper][com.lagradost.cloudstream3.utils.SnackbarHelper], and the `txt` helpers sit alongside the `UiText` and `UiImage` models, which hold strings and images that may only be resolvable through an extension. [ImageLoader][com.lagradost.cloudstream3.utils.ImageLoader] configures Coil, and `getImageFromDrawable` and `drawableToBitmap` convert drawables to bitmaps. App and intent handling lives in [AppContextUtils][com.lagradost.cloudstream3.utils.AppContextUtils], [BackupUtils][com.lagradost.cloudstream3.utils.BackupUtils], and [InAppUpdater][com.lagradost.cloudstream3.utils.InAppUpdater], with `Context.registerBroadcastReceiver` for receiver registration. Playback support comes from [CastHelper][com.lagradost.cloudstream3.utils.CastHelper] and the Chromecast cast options, [SubtitleUtils][com.lagradost.cloudstream3.utils.SubtitleUtils], and [BatteryOptimizationChecker][com.lagradost.cloudstream3.utils.BatteryOptimizationChecker], which asks for exemption from battery restrictions. [SyncUtil][com.lagradost.cloudstream3.utils.SyncUtil] reconciles local progress with the synchronisation providers.

# Package com.lagradost.cloudstream3.utils.downloader

The download engine. [VideoDownloadManager][com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager] is the entry point that starts and tracks downloads, [DownloadQueueManager][com.lagradost.cloudstream3.utils.downloader.DownloadQueueManager] schedules them, [DownloadFileManagement][com.lagradost.cloudstream3.utils.downloader.DownloadFileManagement] resolves the storage layout, and [DownloadObjects][com.lagradost.cloudstream3.utils.downloader.DownloadObjects] with [DownloadUtils][com.lagradost.cloudstream3.utils.downloader.DownloadUtils] hold the download models and the low-level helpers.

# Package com.lagradost.cloudstream3.utils.serializers

Custom `kotlinx.serialization` serializers used by the app's data models. The package currently provides [UriSerializer][com.lagradost.cloudstream3.utils.serializers.UriSerializer] for persisting Android `Uri` values.

# Package com.lagradost.cloudstream3.utils.videoskip

Skipping of intros, outros, and recaps. [SkipAPI][com.lagradost.cloudstream3.utils.videoskip.SkipAPI] is the abstract base that fetches skip intervals, with [AniSkip][com.lagradost.cloudstream3.utils.videoskip.AniSkip], [AnimeSkip][com.lagradost.cloudstream3.utils.videoskip.AnimeSkip], and [IntroDbSkip][com.lagradost.cloudstream3.utils.videoskip.IntroDbSkip] implementing the supported services and [SkipStamp][com.lagradost.cloudstream3.utils.videoskip.SkipStamp] describing a single interval.

# Package com.lagradost.cloudstream3.widget

Custom `View` and layout classes. [FlowLayout][com.lagradost.cloudstream3.widget.FlowLayout] wraps its children onto multiple lines, and [CenterZoomLayoutManager][com.lagradost.cloudstream3.widget.CenterZoomLayoutManager] and [LinearRecycleViewLayoutManager][com.lagradost.cloudstream3.widget.LinearRecycleViewLayoutManager] are `RecyclerView` layout managers used by the carousels.
