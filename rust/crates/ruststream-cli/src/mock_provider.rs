use async_trait::async_trait;
use ruststream_core::api::{MainApi, MainPageRequest, ProviderInfo};
use ruststream_core::error::RustStreamError;
use ruststream_core::models::{
    Episode, ExtractorLink, HomePageList, HomePageResponse, LoadResponse, SearchResponse, TvType,
};
use ruststream_core::utils::{dedupe_and_sort_links, fix_url};
use ruststream_http::client::HttpClient;

pub struct MockProvider {
    _http: HttpClient,
}

impl MockProvider {
    pub fn new(http: HttpClient) -> Self {
        Self { _http: http }
    }
}

#[async_trait]
impl MainApi for MockProvider {
    fn info(&self) -> ProviderInfo {
        ProviderInfo {
            name: "MockProvider".into(),
            main_url: "https://mock.ruststream.test".into(),
            lang: "en".into(),
            supported_types: vec![TvType::Movie, TvType::TvSeries],
            has_main_page: true,
        }
    }

    async fn get_main_page(
        &self,
        _page: u32,
        request: &MainPageRequest,
    ) -> Result<HomePageResponse, RustStreamError> {
        let url = fix_url("https://mock.ruststream.test", "/movie/1")?;
        Ok(HomePageResponse {
            items: vec![HomePageList {
                name: if request.name.is_empty() {
                    "Featured".into()
                } else {
                    request.name.clone()
                },
                list: vec![SearchResponse {
                    name: "Sample Movie".into(),
                    url,
                    api_name: "MockProvider".into(),
                    tv_type: TvType::Movie,
                    ..Default::default()
                }],
                is_horizontal_images: false,
            }],
            has_next: false,
        })
    }

    async fn search(&self, query: &str, _page: u32) -> Result<Vec<SearchResponse>, RustStreamError> {
        if query.trim().is_empty() {
            return Ok(vec![]);
        }
        let url = fix_url("https://mock.ruststream.test", "/movie/1")?;
        Ok(vec![SearchResponse {
            name: format!("Mock Result: {query}"),
            url,
            api_name: "MockProvider".into(),
            tv_type: TvType::Movie,
            year: Some(2026),
            ..Default::default()
        }])
    }

    async fn load(&self, url: &str) -> Result<LoadResponse, RustStreamError> {
        let resolved = fix_url("https://mock.ruststream.test", url)?;
        Ok(LoadResponse {
            name: "Sample Movie".into(),
            url: resolved,
            api_name: "MockProvider".into(),
            tv_type: TvType::Movie,
            plot: Some("Mock movie loaded via RustStream Core.".into()),
            episodes: vec![Episode {
                data: "ep-1".into(),
                name: Some("Full Movie".into()),
                season: Some(1),
                episode: Some(1),
                ..Default::default()
            }],
            ..Default::default()
        })
    }

    async fn load_links(&self, data: &str) -> Result<Vec<ExtractorLink>, RustStreamError> {
        let links = vec![
            ExtractorLink::new(
                "MockCDN",
                "720p",
                format!("https://cdn.ruststream.test/{data}/720p.m3u8"),
                true,
            ),
            ExtractorLink::new(
                "MockCDN",
                "1080p",
                format!("https://cdn.ruststream.test/{data}/1080p.m3u8"),
                true,
            ),
        ];
        Ok(dedupe_and_sort_links(links))
    }
}
