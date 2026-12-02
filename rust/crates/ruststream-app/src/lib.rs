use std::path::PathBuf;
use std::sync::Arc;
use std::time::{SystemTime, UNIX_EPOCH};

use ruststream_core::api::{MainApi, MainPageRequest, ProviderInfo};
use ruststream_core::error::RustStreamError;
use ruststream_core::models::{
    ExtractorLink, HomePageResponse, LoadResponse, SearchResponse, SubtitleFile,
};
use ruststream_core::registry::ApiHolder;
use ruststream_downloads::{DownloadJob, DownloadManager};
use ruststream_extractors::register_builtin_extractors;
use ruststream_http::client::{HttpClient, HttpConfig};
use ruststream_player::{PlaybackState, PlayerBackend, PlayerCommand};
use ruststream_plugins::{
    is_legacy_cs3, Cs3Bridge, Cs3Plugin, PluginEntry, PluginManager, WasmPlugin,
};
use ruststream_storage::{Bookmark, ResumePosition, Storage, WatchStatus};
use serde::{Deserialize, Serialize};
use tokio::sync::RwLock;

/// Immutable MVI UI state snapshot rendered by Desktop and Android clients.
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct AppState {
    pub providers: Vec<ProviderInfo>,
    pub active_provider: Option<String>,
    pub home: Option<HomePageResponse>,
    pub search_results: Vec<SearchResponse>,
    pub detail: Option<LoadResponse>,
    pub links: Vec<ExtractorLink>,
    pub subtitles: Vec<SubtitleFile>,
    pub playback: PlaybackState,
    pub bookmarks: Vec<Bookmark>,
    pub history: Vec<ResumePosition>,
    pub downloads: Vec<DownloadJob>,
    pub repos: Vec<String>,
    pub available_plugins: Vec<PluginEntry>,
    pub installed_plugins: Vec<String>,
    pub error: Option<String>,
}

/// Singular MVI event enum dispatched from the UI or CLI.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "camelCase", rename_all_fields = "camelCase")]
pub enum AppEvent {
    LoadHome { provider: String, page: u32 },
    Search { query: String, page: u32 },
    LoadDetail { provider: String, url: String },
    PlayEpisode { provider: String, data: String },
    PausePlayback,
    ResumePlayback,
    StopPlayback,
    SaveResume {
        media_url: String,
        episode_data: String,
        position_ms: u64,
        duration_ms: u64,
    },
    ToggleBookmark { status: WatchStatus },
    AddRepo { url: String },
    InstallPlugin { internal_name: String, url: String },
    UninstallPlugin { internal_name: String },
    RefreshLibrary,
}

/// Central MVI controller orchestrating providers, extractors, storage, plugins, player, and downloads.
pub struct AppController {
    http: HttpClient,
    holder: ApiHolder,
    storage: Arc<Storage>,
    player: Arc<dyn PlayerBackend>,
    downloads: DownloadManager,
    plugins_dir: PathBuf,
    cs3_bridge: Arc<Cs3Bridge>,
    state: RwLock<AppState>,
}

impl AppController {
    pub async fn new_with_deps(
        storage: Arc<Storage>,
        player: Arc<dyn PlayerBackend>,
    ) -> Result<Self, RustStreamError> {
        let plugins_dir = std::env::temp_dir().join(format!("ruststream_plugins_{}", std::process::id()));
        Self::new_with_plugins_dir(storage, player, plugins_dir).await
    }

    pub async fn new_with_plugins_dir(
        storage: Arc<Storage>,
        player: Arc<dyn PlayerBackend>,
        plugins_dir: impl Into<PathBuf>,
    ) -> Result<Self, RustStreamError> {
        let plugins_dir = plugins_dir.into();
        let http = HttpClient::new(HttpConfig::default())?;
        let holder = ApiHolder::new();
        register_builtin_extractors(&holder, http.clone()).await;
        let downloads = DownloadManager::new()?;

        let cs3_bridge = Arc::new(Cs3Bridge::new());
        let mgr = PluginManager::new(&plugins_dir)?;
        let installed_plugins = mgr.list_installed()?;
        for plugin in mgr.load_all_with_bridge(cs3_bridge.clone())? {
            holder.register_provider(plugin).await;
        }

        let providers: Vec<ProviderInfo> = holder
            .all_providers()
            .await
            .into_iter()
            .map(|p| p.info())
            .collect();
        let active_provider = providers.first().map(|p| p.name.clone());
        let bookmarks = storage.list_bookmarks(None)?;
        let history = storage.list_history(50)?;
        let repos: Vec<String> = storage
            .get_setting("repos")?
            .and_then(|s| serde_json::from_str(&s).ok())
            .unwrap_or_default();

        Ok(Self {
            http,
            holder,
            storage,
            player,
            downloads,
            plugins_dir,
            cs3_bridge,
            state: RwLock::new(AppState {
                providers,
                active_provider,
                bookmarks,
                history,
                repos,
                installed_plugins,
                ..Default::default()
            }),
        })
    }

    pub async fn register_provider(&self, provider: Arc<dyn MainApi>) {
        self.holder.register_provider(provider).await;
        self.refresh_providers().await;
    }

    async fn refresh_providers(&self) {
        let providers: Vec<ProviderInfo> = self
            .holder
            .all_providers()
            .await
            .into_iter()
            .map(|p| p.info())
            .collect();
        let mut st = self.state.write().await;
        if st.active_provider.is_none() {
            st.active_provider = providers.first().map(|p| p.name.clone());
        }
        st.providers = providers;
    }

    pub async fn state(&self) -> AppState {
        self.state.read().await.clone()
    }

    pub async fn dispatch(&self, event: AppEvent) -> Result<AppState, RustStreamError> {
        match event {
            AppEvent::LoadHome { provider, page } => {
                let api = self.get_provider(&provider).await?;
                let home = api.get_main_page(page, &MainPageRequest::default()).await?;
                let mut st = self.state.write().await;
                st.active_provider = Some(provider);
                st.home = Some(home);
                st.error = None;
            }
            AppEvent::Search { query, page } => {
                let providers = self.holder.all_providers().await;
                let mut results = Vec::new();
                for api in providers {
                    if let Ok(mut hits) = api.search(&query, page).await {
                        results.append(&mut hits);
                    }
                }
                let mut st = self.state.write().await;
                st.search_results = results;
                st.error = None;
            }
            AppEvent::LoadDetail { provider, url } => {
                let api = self.get_provider(&provider).await?;
                let detail = api.load(&url).await?;
                let mut st = self.state.write().await;
                st.detail = Some(detail);
                st.error = None;
            }
            AppEvent::PlayEpisode { provider, data } => {
                let api = self.get_provider(&provider).await?;
                let links = api.load_links(&data).await?;
                let first = links
                    .first()
                    .ok_or_else(|| RustStreamError::NotFound("no playable links".into()))?;
                self.player.load(first, &[]).await?;
                let playback = self.player.state().await;
                let mut st = self.state.write().await;
                st.links = links;
                st.playback = playback;
                st.error = None;
            }
            AppEvent::PausePlayback => {
                self.player.send(PlayerCommand::Pause).await?;
                self.state.write().await.playback = self.player.state().await;
            }
            AppEvent::ResumePlayback => {
                self.player.send(PlayerCommand::Play).await?;
                self.state.write().await.playback = self.player.state().await;
            }
            AppEvent::StopPlayback => {
                self.player.send(PlayerCommand::Stop).await?;
                self.state.write().await.playback = self.player.state().await;
            }
            AppEvent::SaveResume {
                media_url,
                episode_data,
                position_ms,
                duration_ms,
            } => {
                self.storage.set_resume(
                    &media_url,
                    &episode_data,
                    position_ms,
                    duration_ms,
                    unix_now(),
                )?;
                self.state.write().await.history = self.storage.list_history(50)?;
            }
            AppEvent::ToggleBookmark { status } => {
                let detail = self
                    .state
                    .read()
                    .await
                    .detail
                    .clone()
                    .ok_or_else(|| RustStreamError::NotFound("no active detail".into()))?;
                let exists = self
                    .storage
                    .list_bookmarks(None)?
                    .iter()
                    .any(|b| b.url == detail.url);
                if exists {
                    self.storage.remove_bookmark(&detail.url)?;
                } else {
                    self.storage.upsert_bookmark(&Bookmark {
                        url: detail.url,
                        api_name: detail.api_name,
                        name: detail.name,
                        tv_type: detail.tv_type,
                        poster_url: detail.poster_url,
                        watch_status: status,
                        updated_at: unix_now(),
                    })?;
                }
                self.state.write().await.bookmarks = self.storage.list_bookmarks(None)?;
            }
            AppEvent::AddRepo { url } => {
                let url = url.trim().to_string();
                if url.is_empty() {
                    return Err(RustStreamError::Parse("repository URL cannot be empty".into()));
                }
                let mgr = PluginManager::new(&self.plugins_dir)?;
                let repo = mgr.fetch_repo_smart(&self.http, &url).await?;
                let mut entries = Vec::new();
                let mut last_err = None;
                for list_url in &repo.plugin_lists {
                    match mgr.fetch_plugin_list(&self.http, list_url).await {
                        Ok(mut list) => entries.append(&mut list),
                        Err(e) => last_err = Some(e),
                    }
                }
                if entries.is_empty() {
                    if let Some(err) = last_err {
                        return Err(err);
                    }
                }
                let mut repos = self.state.read().await.repos.clone();
                if !repos.contains(&url) {
                    repos.push(url);
                }
                let repos_json =
                    serde_json::to_string(&repos).map_err(|e| RustStreamError::Parse(e.to_string()))?;
                self.storage.set_setting("repos", &repos_json)?;
                let mut st = self.state.write().await;
                st.repos = repos;
                st.available_plugins = entries;
            }
            AppEvent::InstallPlugin { internal_name, url } => {
                let bytes = self.http.get_bytes(&url).await?;
                let mgr = PluginManager::new(&self.plugins_dir)?;
                let path = mgr.install_bytes(&internal_name, &bytes)?;
                if is_legacy_cs3(&url, &bytes) {
                    let cs3_bridge = self.cs3_bridge.clone();
                    let plugin = tokio::task::spawn_blocking(move || {
                        Cs3Plugin::load_with_bridge(path, cs3_bridge)
                    })
                    .await
                    .map_err(|e| RustStreamError::ErrorLoading(format!("cs3 load task: {e}")))??;
                    self.register_provider(Arc::new(plugin)).await;
                } else {
                    let plugin = WasmPlugin::from_bytes_with_http(&bytes, self.http.clone())?;
                    self.register_provider(Arc::new(plugin)).await;
                }
                self.state.write().await.installed_plugins = mgr.list_installed()?;
            }
            AppEvent::UninstallPlugin { internal_name } => {
                let mgr = PluginManager::new(&self.plugins_dir)?;
                mgr.uninstall(&internal_name)?;
                self.state.write().await.installed_plugins = mgr.list_installed()?;
            }
            AppEvent::RefreshLibrary => {
                let bookmarks = self.storage.list_bookmarks(None)?;
                let history = self.storage.list_history(50)?;
                let downloads = self.downloads.list().await;
                let mut st = self.state.write().await;
                st.bookmarks = bookmarks;
                st.history = history;
                st.downloads = downloads;
            }
        }
        Ok(self.state().await)
    }

    async fn get_provider(&self, name: &str) -> Result<Arc<dyn MainApi>, RustStreamError> {
        self.holder
            .get_provider(name)
            .await
            .ok_or_else(|| RustStreamError::NotFound(format!("provider `{name}` not found")))
    }
}

fn unix_now() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0)
}

#[cfg(test)]
mod tests {
    use std::sync::Arc;
    use super::*;
    use ruststream_core::api::{MainApi, MainPageRequest, ProviderInfo};
    use ruststream_core::error::RustStreamError;
    use ruststream_core::models::{
        Episode, ExtractorLink, HomePageList, HomePageResponse, LoadResponse, SearchResponse, TvType,
    };
    use ruststream_player::InMemoryPlayer;
    use ruststream_storage::{Storage, WatchStatus};

    struct TestProvider;

    #[async_trait::async_trait]
    impl MainApi for TestProvider {
        fn info(&self) -> ProviderInfo {
            ProviderInfo {
                name: "TestProv".into(),
                main_url: "https://test.prov".into(),
                lang: "en".into(),
                supported_types: vec![TvType::Movie],
                has_main_page: true,
            }
        }
        async fn get_main_page(&self, _page: u32, _req: &MainPageRequest) -> Result<HomePageResponse, RustStreamError> {
            Ok(HomePageResponse {
                items: vec![HomePageList {
                    name: "Trending".into(),
                    list: vec![SearchResponse {
                        name: "Hero Movie".into(),
                        url: "https://test.prov/m/1".into(),
                        api_name: "TestProv".into(),
                        tv_type: TvType::Movie,
                        ..Default::default()
                    }],
                    is_horizontal_images: false,
                }],
                has_next: false,
            })
        }
        async fn search(&self, query: &str, _page: u32) -> Result<Vec<SearchResponse>, RustStreamError> {
            Ok(vec![SearchResponse {
                name: format!("Hit: {query}"),
                url: "https://test.prov/m/1".into(),
                api_name: "TestProv".into(),
                tv_type: TvType::Movie,
                ..Default::default()
            }])
        }
        async fn load(&self, url: &str) -> Result<LoadResponse, RustStreamError> {
            Ok(LoadResponse {
                name: "Hero Movie".into(),
                url: url.into(),
                api_name: "TestProv".into(),
                tv_type: TvType::Movie,
                episodes: vec![Episode {
                    data: "ep-1".into(),
                    name: Some("Full".into()),
                    ..Default::default()
                }],
                ..Default::default()
            })
        }
        async fn load_links(&self, _data: &str) -> Result<Vec<ExtractorLink>, RustStreamError> {
            Ok(vec![ExtractorLink::new("TestCDN", "1080p", "https://cdn.test/1080.m3u8", true)])
        }
    }

    #[tokio::test]
    async fn mvi_controller_drives_home_search_load_play_and_bookmark() {
        let storage = Arc::new(Storage::open_in_memory().unwrap());
        let player = Arc::new(InMemoryPlayer::default());
        let app = AppController::new_with_deps(storage, player).await.unwrap();
        app.register_provider(Arc::new(TestProvider)).await;

        let s1 = app.dispatch(AppEvent::LoadHome { provider: "TestProv".into(), page: 1 }).await.unwrap();
        assert_eq!(s1.home.as_ref().unwrap().items[0].name, "Trending");

        let s2 = app.dispatch(AppEvent::Search { query: "hero".into(), page: 1 }).await.unwrap();
        assert_eq!(s2.search_results[0].name, "Hit: hero");

        let s3 = app.dispatch(AppEvent::LoadDetail {
            provider: "TestProv".into(),
            url: "https://test.prov/m/1".into(),
        }).await.unwrap();
        assert_eq!(s3.detail.as_ref().unwrap().name, "Hero Movie");

        let s4 = app.dispatch(AppEvent::PlayEpisode {
            provider: "TestProv".into(),
            data: "ep-1".into(),
        }).await.unwrap();
        assert!(s4.playback.is_playing);
        assert_eq!(s4.links.len(), 1);

        let s5 = app.dispatch(AppEvent::ToggleBookmark {
            status: WatchStatus::Watching,
        }).await.unwrap();
        assert_eq!(s5.bookmarks.len(), 1);

        let s6 = app.dispatch(AppEvent::SaveResume {
            media_url: "https://test.prov/m/1".into(),
            episode_data: "ep-1".into(),
            position_ms: 42_000,
            duration_ms: 120_000,
        }).await.unwrap();
        assert_eq!(s6.history.len(), 1);
        assert_eq!(s6.history[0].position_ms, 42_000);
    }
}
