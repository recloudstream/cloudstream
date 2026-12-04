use std::path::Path;
use std::sync::Arc;

use async_trait::async_trait;
use ruststream_core::api::{MainApi, MainPageRequest, ProviderInfo};
use ruststream_core::error::RustStreamError;
use ruststream_core::models::{
    ExtractorLink, HomePageResponse, LoadResponse, SearchResponse,
};

/// Returns `true` only on Android, where ART / `DexClassLoader` is available natively.
pub const fn cs3_supported_on_platform() -> bool {
    cfg!(target_os = "android")
}

/// Bridge implemented on Android by the Kotlin Tauri mobile plugin (`Cs3LoaderPlugin`) using `DexClassLoader`.
#[async_trait]
pub trait Cs3Bridge: Send + Sync {
    async fn load_cs3(&self, path: &Path) -> Result<ProviderInfo, RustStreamError>;
    async fn get_main_page(
        &self,
        internal_name: &str,
        page: u32,
        request: &MainPageRequest,
    ) -> Result<HomePageResponse, RustStreamError>;
    async fn search(
        &self,
        internal_name: &str,
        query: &str,
        page: u32,
    ) -> Result<Vec<SearchResponse>, RustStreamError>;
    async fn load(&self, internal_name: &str, url: &str) -> Result<LoadResponse, RustStreamError>;
    async fn load_links(
        &self,
        internal_name: &str,
        data: &str,
    ) -> Result<Vec<ExtractorLink>, RustStreamError>;
}

/// `MainApi` adapter backed by an Android `Cs3Bridge`.
pub struct Cs3Plugin {
    internal_name: String,
    info: ProviderInfo,
    bridge: Arc<dyn Cs3Bridge>,
}

impl Cs3Plugin {
    pub async fn from_path(
        internal_name: impl Into<String>,
        path: &Path,
        bridge: Arc<dyn Cs3Bridge>,
    ) -> Result<Self, RustStreamError> {
        let info = bridge.load_cs3(path).await?;
        Ok(Self {
            internal_name: internal_name.into(),
            info,
            bridge,
        })
    }
}

#[async_trait]
impl MainApi for Cs3Plugin {
    fn info(&self) -> ProviderInfo {
        self.info.clone()
    }

    async fn get_main_page(
        &self,
        page: u32,
        request: &MainPageRequest,
    ) -> Result<HomePageResponse, RustStreamError> {
        self.bridge
            .get_main_page(&self.internal_name, page, request)
            .await
    }

    async fn search(&self, query: &str, page: u32) -> Result<Vec<SearchResponse>, RustStreamError> {
        self.bridge.search(&self.internal_name, query, page).await
    }

    async fn load(&self, url: &str) -> Result<LoadResponse, RustStreamError> {
        self.bridge.load(&self.internal_name, url).await
    }

    async fn load_links(&self, data: &str) -> Result<Vec<ExtractorLink>, RustStreamError> {
        self.bridge.load_links(&self.internal_name, data).await
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use ruststream_core::models::{Episode, HomePageList, TvType};

    struct MockCs3Bridge;

    #[async_trait]
    impl Cs3Bridge for MockCs3Bridge {
        async fn load_cs3(&self, _path: &Path) -> Result<ProviderInfo, RustStreamError> {
            Ok(ProviderInfo {
                name: "MockCs3".into(),
                main_url: "https://cs3.test".into(),
                lang: "en".into(),
                supported_types: vec![TvType::Movie],
                has_main_page: true,
            })
        }

        async fn get_main_page(
            &self,
            _internal_name: &str,
            _page: u32,
            _request: &MainPageRequest,
        ) -> Result<HomePageResponse, RustStreamError> {
            Ok(HomePageResponse {
                items: vec![HomePageList {
                    name: "CS3 Home".into(),
                    list: vec![SearchResponse {
                        name: "CS3 Movie".into(),
                        url: "https://cs3.test/1".into(),
                        api_name: "MockCs3".into(),
                        tv_type: TvType::Movie,
                        ..Default::default()
                    }],
                    is_horizontal_images: false,
                }],
                has_next: false,
            })
        }

        async fn search(
            &self,
            _internal_name: &str,
            query: &str,
            _page: u32,
        ) -> Result<Vec<SearchResponse>, RustStreamError> {
            Ok(vec![SearchResponse {
                name: format!("CS3:{query}"),
                url: "https://cs3.test/1".into(),
                api_name: "MockCs3".into(),
                tv_type: TvType::Movie,
                ..Default::default()
            }])
        }

        async fn load(
            &self,
            _internal_name: &str,
            url: &str,
        ) -> Result<LoadResponse, RustStreamError> {
            Ok(LoadResponse {
                name: "CS3 Movie".into(),
                url: url.into(),
                api_name: "MockCs3".into(),
                tv_type: TvType::Movie,
                episodes: vec![Episode {
                    data: "https://cs3.test/stream.mp4".into(),
                    name: Some("Full".into()),
                    ..Default::default()
                }],
                ..Default::default()
            })
        }

        async fn load_links(
            &self,
            _internal_name: &str,
            data: &str,
        ) -> Result<Vec<ExtractorLink>, RustStreamError> {
            Ok(vec![ExtractorLink::new("MockCs3", "720p", data, false)])
        }
    }

    #[test]
    fn cs3_is_disabled_on_non_android_targets() {
        assert_eq!(cs3_supported_on_platform(), cfg!(target_os = "android"));
    }

    #[tokio::test]
    async fn cs3_plugin_delegates_main_api_to_bridge() {
        let plugin = Cs3Plugin::from_path("MockCs3", Path::new("MockCs3.cs3"), Arc::new(MockCs3Bridge))
            .await
            .unwrap();
        assert_eq!(plugin.info().name, "MockCs3");

        let home = plugin
            .get_main_page(1, &MainPageRequest::default())
            .await
            .unwrap();
        assert_eq!(home.items[0].list[0].name, "CS3 Movie");

        let hits = plugin.search("hello", 1).await.unwrap();
        assert_eq!(hits[0].name, "CS3:hello");

        let detail = plugin.load(&hits[0].url).await.unwrap();
        let links = plugin.load_links(&detail.episodes[0].data).await.unwrap();
        assert_eq!(links[0].url, "https://cs3.test/stream.mp4");
    }
}
