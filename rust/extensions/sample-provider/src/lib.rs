use std::alloc::{alloc as std_alloc, Layout};
use std::slice;

use serde::{Deserialize, Serialize};

// Optional host HTTP helper provided by ruststream-plugins:
// extern "C" { fn host_http_get(ptr: i32, len: i32) -> i64; }

#[no_mangle]
pub extern "C" fn alloc(len: i32) -> i32 {
    if len <= 0 {
        return 0;
    }
    let layout = Layout::from_size_align(len as usize, 1).unwrap();
    unsafe { std_alloc(layout) as i32 }
}

fn pack_str(s: &str) -> i64 {
    let bytes = s.as_bytes();
    let ptr = alloc(bytes.len() as i32);
    if ptr != 0 {
        unsafe {
            std::ptr::copy_nonoverlapping(bytes.as_ptr(), ptr as *mut u8, bytes.len());
        }
    }
    (((ptr as u64) << 32) | (bytes.len() as u64)) as i64
}

fn read_str(ptr: i32, len: i32) -> &'static str {
    if ptr == 0 || len <= 0 {
        return "";
    }
    let bytes = unsafe { slice::from_raw_parts(ptr as *const u8, len as usize) };
    std::str::from_utf8(bytes).unwrap_or("")
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct ProviderInfo {
    name: &'static str,
    main_url: &'static str,
    lang: &'static str,
    supported_types: Vec<&'static str>,
    has_main_page: bool,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct SearchResponse {
    name: &'static str,
    url: &'static str,
    api_name: &'static str,
    #[serde(rename = "type")]
    tv_type: &'static str,
    quality: Option<&'static str>,
    year: Option<i32>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct HomePageList {
    name: &'static str,
    list: Vec<SearchResponse>,
    is_horizontal_images: bool,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct HomePageResponse {
    items: Vec<HomePageList>,
    has_next: bool,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct Episode {
    data: &'static str,
    name: Option<&'static str>,
    season: Option<u32>,
    episode: Option<u32>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct LoadResponse {
    name: &'static str,
    url: &'static str,
    api_name: &'static str,
    #[serde(rename = "type")]
    tv_type: &'static str,
    plot: Option<&'static str>,
    year: Option<i32>,
    episodes: Vec<Episode>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct ExtractorLink<'a> {
    source: &'static str,
    name: &'static str,
    url: &'a str,
    quality: u32,
    is_m3u8: bool,
}

#[derive(Deserialize)]
struct SearchReq {
    query: String,
}

const SAMPLE_URL: &str = "https://sample.ruststream.app/bbb-wasm";
const SAMPLE_MP4: &str =
    "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4";

fn sample_item() -> SearchResponse {
    SearchResponse {
        name: "Big Buck Bunny (WASM)",
        url: SAMPLE_URL,
        api_name: "SampleWasmProvider",
        tv_type: "Movie",
        quality: Some("1080p"),
        year: Some(2008),
    }
}

#[no_mangle]
pub extern "C" fn rs_info() -> i64 {
    let info = ProviderInfo {
        name: "SampleWasmProvider",
        main_url: "https://sample.ruststream.app",
        lang: "en",
        supported_types: vec!["Movie"],
        has_main_page: true,
    };
    pack_str(&serde_json::to_string(&info).unwrap())
}

#[no_mangle]
pub extern "C" fn rs_get_main_page(_ptr: i32, _len: i32) -> i64 {
    let home = HomePageResponse {
        items: vec![HomePageList {
            name: "Featured WASM Movies",
            list: vec![sample_item()],
            is_horizontal_images: false,
        }],
        has_next: false,
    };
    pack_str(&serde_json::to_string(&home).unwrap())
}

#[no_mangle]
pub extern "C" fn rs_search(ptr: i32, len: i32) -> i64 {
    let req: Result<SearchReq, _> = serde_json::from_str(read_str(ptr, len));
    let matches = match req {
        Ok(r) if "big buck bunny".contains(&r.query.to_ascii_lowercase()) => vec![sample_item()],
        _ => vec![],
    };
    pack_str(&serde_json::to_string(&matches).unwrap())
}

#[no_mangle]
pub extern "C" fn rs_load(_ptr: i32, _len: i32) -> i64 {
    let load = LoadResponse {
        name: "Big Buck Bunny (WASM)",
        url: SAMPLE_URL,
        api_name: "SampleWasmProvider",
        tv_type: "Movie",
        plot: Some("Loaded from a native RustStream .wasm extension."),
        year: Some(2008),
        episodes: vec![Episode {
            data: SAMPLE_MP4,
            name: Some("Full Movie (1080p)"),
            season: Some(1),
            episode: Some(1),
        }],
    };
    pack_str(&serde_json::to_string(&load).unwrap())
}

#[no_mangle]
pub extern "C" fn rs_load_links(ptr: i32, len: i32) -> i64 {
    let data: String = serde_json::from_str(read_str(ptr, len)).unwrap_or_default();
    let url = if data.is_empty() { SAMPLE_MP4 } else { &data };
    let links = vec![ExtractorLink {
        source: "SampleWasmProvider",
        name: "1080p MP4",
        url,
        quality: 1080,
        is_m3u8: false,
    }];
    pack_str(&serde_json::to_string(&links).unwrap())
}
