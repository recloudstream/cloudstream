use std::sync::Arc;

use async_trait::async_trait;
use ruststream_app::{AppController, AppEvent, AppState, InstallConfirmer};
use ruststream_core::api::{MainApi, MainPageRequest, ProviderInfo};
use ruststream_core::error::RustStreamError;
use ruststream_core::models::{
    Episode, ExtractorLink, HomePageList, HomePageResponse, LoadResponse, SearchResponse, TvType,
};
use ruststream_player::{ExternalMpvBackend, InMemoryPlayer, PlayerBackend};
use ruststream_plugins::PluginEntry;
use ruststream_storage::Storage;
use tauri::{Manager, State};

struct NativeInstallConfirmer;

#[async_trait]
impl InstallConfirmer for NativeInstallConfirmer {
    async fn confirm_install(&self, entry: &PluginEntry) -> bool {
        let domains = if entry.permissions.allowed_domains.is_empty() {
            "Any HTTPS domain (unrestricted)".to_string()
        } else {
            entry.permissions.allowed_domains.join(", ")
        };
        let msg = format!(
            "Install RustStream plugin?\n\nName: {} (v{})\nURL: {}\nSHA-256: {}\nAllowed Domains: {}\nCookies: {} | Storage: {}",
            entry.name,
            entry.version,
            entry.url,
            entry.sha256.as_deref().unwrap_or("<missing>"),
            domains,
            entry.permissions.allow_cookies,
            entry.permissions.allow_storage,
        );
        tokio::task::spawn_blocking(move || confirm_native_dialog("RustStream Plugin Install", &msg))
            .await
            .unwrap_or(false)
    }
}

#[cfg(target_os = "windows")]
fn confirm_native_dialog(title: &str, message: &str) -> bool {
    #[link(name = "user32")]
    extern "system" {
        fn MessageBoxW(hwnd: isize, text: *const u16, caption: *const u16, utype: u32) -> i32;
    }
    const MB_YESNO: u32 = 0x0000_0004;
    const MB_ICONQUESTION: u32 = 0x0000_0020;
    const IDYES: i32 = 6;
    let text_w: Vec<u16> = message.encode_utf16().chain(std::iter::once(0)).collect();
    let title_w: Vec<u16> = title.encode_utf16().chain(std::iter::once(0)).collect();
    unsafe { MessageBoxW(0, text_w.as_ptr(), title_w.as_ptr(), MB_YESNO | MB_ICONQUESTION) == IDYES }
}

#[cfg(not(target_os = "windows"))]
fn confirm_native_dialog(_title: &str, _message: &str) -> bool {
    false
}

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
    tauri::Builder::default()
        .setup(|app| {
            let data_dir = app
                .path()
                .app_data_dir()
                .unwrap_or_else(|_| std::path::PathBuf::from("."));
            std::fs::create_dir_all(&data_dir)?;
            let db_path = data_dir.join("ruststream.db");
            let plugins_dir = data_dir.join("plugins");

            let storage = Arc::new(
                Storage::open(&db_path)
                    .map_err(|e| Box::new(e) as Box<dyn std::error::Error>)?,
            );
            let player: Arc<dyn PlayerBackend> =
                if std::env::var("RUSTSTREAM_PLAYER").as_deref() == Ok("mpv") {
                    Arc::new(ExternalMpvBackend::default())
                } else {
                    Arc::new(InMemoryPlayer::default())
                };
            let ctrl = tauri::async_runtime::block_on(async {
                let ctrl = AppController::new_with_plugins_dir(storage, player, plugins_dir)
                    .await?
                    .with_install_confirmer(Arc::new(NativeInstallConfirmer));
                if ctrl.state().await.providers.is_empty() {
                    ctrl.register_provider(Arc::new(SampleCatalog)).await;
                }
                Ok::<_, RustStreamError>(ctrl)
            })
            .map_err(|e| Box::new(e) as Box<dyn std::error::Error>)?;

            app.manage(Arc::new(ctrl));
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![get_state, dispatch])
        .run(tauri::generate_context!())
        .unwrap_or_else(|e| eprintln!("error while running tauri application: {e}"));
}
