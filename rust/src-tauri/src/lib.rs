use std::sync::Arc;

use async_trait::async_trait;
use ruststream_app::{AppController, AppEvent, AppState};
use ruststream_core::api::{MainApi, MainPageRequest, ProviderInfo};
use ruststream_core::error::RustStreamError;
use ruststream_core::models::{
    Episode, ExtractorLink, HomePageList, HomePageResponse, LoadResponse, SearchResponse, TvType,
};
use ruststream_player::ExternalMpvBackend;
use ruststream_plugins::PluginManager;
use ruststream_storage::Storage;
use tauri::State;

struct SampleCatalog;

impl SampleCatalog {
    fn catalog() -> Vec<(&'static str, &'static str, &'static str, i32, &'static str)> {
        vec![
            (
                "Big Buck Bunny",
                "https://sample.ruststream.app/bbb",
                "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
                2008,
                "A giant rabbit with a heart bigger than himself deals with three bullying rodents.",
            ),
            (
                "Sintel",
                "https://sample.ruststream.app/sintel",
                "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4",
                2010,
                "A lonely young woman searches for her lost baby dragon across a dangerous world.",
            ),
            (
                "Tears of Steel",
                "https://sample.ruststream.app/tos",
                "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4",
                2012,
                "A group of warriors and scientists gather in Amsterdam to save the world from robots.",
            ),
            (
                "Elephants Dream",
                "https://sample.ruststream.app/ed",
                "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4",
                2006,
                "Two strange characters explore a surreal, infinite mechanical machine.",
            ),
        ]
    }
}

#[async_trait]
impl MainApi for SampleCatalog {
    fn info(&self) -> ProviderInfo {
        ProviderInfo {
            name: "OpenMovies".into(),
            main_url: "https://sample.ruststream.app".into(),
            lang: "en".into(),
            supported_types: vec![TvType::Movie],
            has_main_page: true,
        }
    }

    async fn get_main_page(
        &self,
        _page: u32,
        _req: &MainPageRequest,
    ) -> Result<HomePageResponse, RustStreamError> {
        let items: Vec<SearchResponse> = Self::catalog()
            .into_iter()
            .map(|(name, url, _, year, _)| SearchResponse {
                name: name.into(),
                url: url.into(),
                api_name: "OpenMovies".into(),
                tv_type: TvType::Movie,
                quality: Some("1080p".into()),
                year: Some(year),
                ..Default::default()
            })
            .collect();
        Ok(HomePageResponse {
            items: vec![
                HomePageList {
                    name: "Featured Open Movies".into(),
                    list: items.clone(),
                    is_horizontal_images: false,
                },
                HomePageList {
                    name: "Popular This Week".into(),
                    list: items.into_iter().rev().collect(),
                    is_horizontal_images: false,
                },
            ],
            has_next: false,
        })
    }

    async fn search(&self, query: &str, _page: u32) -> Result<Vec<SearchResponse>, RustStreamError> {
        let q = query.to_ascii_lowercase();
        Ok(Self::catalog()
            .into_iter()
            .filter(|(name, ..)| name.to_ascii_lowercase().contains(&q))
            .map(|(name, url, _, year, _)| SearchResponse {
                name: name.into(),
                url: url.into(),
                api_name: "OpenMovies".into(),
                tv_type: TvType::Movie,
                quality: Some("1080p".into()),
                year: Some(year),
                ..Default::default()
            })
            .collect())
    }

    async fn load(&self, url: &str) -> Result<LoadResponse, RustStreamError> {
        let (name, _, stream, year, plot) = Self::catalog()
            .into_iter()
            .find(|(_, u, ..)| *u == url)
            .ok_or_else(|| RustStreamError::NotFound(url.into()))?;
        Ok(LoadResponse {
            name: name.into(),
            url: url.into(),
            api_name: "OpenMovies".into(),
            tv_type: TvType::Movie,
            plot: Some(plot.into()),
            year: Some(year),
            episodes: vec![Episode {
                data: stream.into(),
                name: Some("Full Movie (1080p)".into()),
                season: Some(1),
                episode: Some(1),
                ..Default::default()
            }],
            ..Default::default()
        })
    }

    async fn load_links(&self, data: &str) -> Result<Vec<ExtractorLink>, RustStreamError> {
        Ok(vec![ExtractorLink::new("OpenMovies", "1080p", data, false)])
    }
}

#[tauri::command]
async fn get_state(ctrl: State<'_, Arc<AppController>>) -> Result<AppState, String> {
    Ok(ctrl.state().await)
}

#[tauri::command]
async fn dispatch(
    ctrl: State<'_, Arc<AppController>>,
    event: AppEvent,
) -> Result<AppState, String> {
    ctrl.dispatch(event).await.map_err(|e| e.to_string())
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    let storage = Arc::new(Storage::open("ruststream.db").expect("open storage"));
    let player = Arc::new(ExternalMpvBackend::default());
    let ctrl = tokio::runtime::Runtime::new()
        .expect("tokio runtime")
        .block_on(async {
            let ctrl = AppController::new_with_deps(storage, player)
                .await
                .expect("init AppController");
            if let Ok(mgr) = PluginManager::new("plugins") {
                if let Ok(plugins) = mgr.load_all() {
                    for p in plugins {
                        ctrl.register_provider(p).await;
                    }
                }
            }
            if ctrl.state().await.providers.is_empty() {
                ctrl.register_provider(Arc::new(SampleCatalog)).await;
            }
            ctrl
        });

    tauri::Builder::default()
        .manage(Arc::new(ctrl))
        .invoke_handler(tauri::generate_handler![get_state, dispatch])
        .run(tauri::generate_context!())
        .expect("error while running tauri application");
}
