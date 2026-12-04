use ruststream_sdk::*;

const STREAM_URL: &str =
    "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4";
const ITEM_URL: &str = "https://sample.ruststream.app/bbb";

#[derive(Default)]
pub struct SampleWasmProvider;

impl Provider for SampleWasmProvider {
    fn info(&self) -> ProviderInfo {
        ProviderInfo {
            name: "SampleWasmProvider".into(),
            main_url: "https://sample.ruststream.app".into(),
            lang: "en".into(),
            supported_types: vec!["Movie".into()],
            has_main_page: true,
        }
    }

    fn get_main_page(&self, _page: u32, _req: MainPageRequest) -> Result<HomePageResponse, String> {
        Ok(HomePageResponse {
            items: vec![HomePageList {
                name: "WASM Featured".into(),
                list: vec![SearchResponse {
                    name: "Big Buck Bunny (WASM)".into(),
                    url: ITEM_URL.into(),
                    api_name: "SampleWasmProvider".into(),
                    tv_type: "Movie".into(),
                    poster_url: None,
                    quality: Some("1080p".into()),
                    year: Some(2008),
                }],
                is_horizontal_images: false,
            }],
            has_next: false,
        })
    }

    fn search(&self, _query: &str, _page: u32) -> Result<Vec<SearchResponse>, String> {
        Ok(vec![SearchResponse {
            name: "Big Buck Bunny (WASM)".into(),
            url: ITEM_URL.into(),
            api_name: "SampleWasmProvider".into(),
            tv_type: "Movie".into(),
            poster_url: None,
            quality: Some("1080p".into()),
            year: Some(2008),
        }])
    }

    fn load(&self, url: &str) -> Result<LoadResponse, String> {
        Ok(LoadResponse {
            name: "Big Buck Bunny (WASM)".into(),
            url: url.into(),
            api_name: "SampleWasmProvider".into(),
            tv_type: "Movie".into(),
            plot: Some("Open-source Blender movie served from a sandboxed WASM extension.".into()),
            poster_url: None,
            year: Some(2008),
            episodes: vec![Episode {
                data: STREAM_URL.into(),
                name: Some("Full Movie (1080p)".into()),
                season: Some(1),
                episode: Some(1),
            }],
        })
    }

    fn load_links(&self, data: &str) -> Result<Vec<ExtractorLink>, String> {
        Ok(vec![ExtractorLink {
            source: "SampleWasmProvider".into(),
            name: "1080p MP4".into(),
            url: data.into(),
            referer: String::new(),
            quality: 1080,
            is_m3u8: false,
            headers: Default::default(),
        }])
    }
}

export_provider!(SampleWasmProvider);
