use std::alloc::{alloc as std_alloc, Layout};
use std::collections::HashMap;
use std::slice;

use serde::{Deserialize, Serialize};
use serde_json::Value;

#[link(wasm_import_module = "env")]
extern "C" {
    fn host_http_request(ptr: i32, len: i32) -> i64;
}

const API_NAME: &str = "InternetArchive";
const MAIN_URL: &str = "https://archive.org";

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

fn unpack_str(packed: i64) -> Option<String> {
    if packed == 0 {
        return None;
    }
    let ptr = ((packed as u64) >> 32) as i32;
    let len = ((packed as u64) & 0xFFFF_FFFF) as i32;
    if ptr == 0 || len <= 0 {
        return None;
    }
    Some(read_str(ptr, len).to_string())
}

#[derive(Serialize)]
struct HostHttpRequest<'a> {
    method: &'a str,
    url: &'a str,
    headers: HashMap<&'a str, &'a str>,
}

fn http_get_json(url: &str) -> Option<String> {
    let mut headers = HashMap::new();
    headers.insert("Accept", "application/json");
    let req = serde_json::to_string(&HostHttpRequest {
        method: "GET",
        url,
        headers,
    })
    .ok()?;
    let bytes = req.as_bytes();
    let packed = unsafe { host_http_request(bytes.as_ptr() as i32, bytes.len() as i32) };
    unpack_str(packed)
}

fn url_encode(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for b in s.bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                out.push(b as char);
            }
            b' ' => out.push('+'),
            _ => out.push_str(&format!("%{:02X}", b)),
        }
    }
    out
}

fn parse_year(v: Option<&Value>) -> Option<i32> {
    match v? {
        Value::Number(n) => n.as_i64().map(|y| y as i32),
        Value::String(s) => s.get(..4).and_then(|y| y.parse().ok()),
        Value::Array(arr) => parse_year(arr.first()),
        _ => None,
    }
}

fn parse_text(v: Option<&Value>) -> Option<String> {
    match v? {
        Value::String(s) => Some(s.clone()),
        Value::Array(arr) => arr.first().and_then(|x| x.as_str()).map(String::from),
        _ => None,
    }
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
    name: String,
    url: String,
    api_name: &'static str,
    #[serde(rename = "type")]
    tv_type: &'static str,
    poster_url: Option<String>,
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
    data: String,
    name: Option<String>,
    season: Option<u32>,
    episode: Option<u32>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct LoadResponse {
    name: String,
    url: String,
    api_name: &'static str,
    #[serde(rename = "type")]
    tv_type: &'static str,
    poster_url: Option<String>,
    plot: Option<String>,
    year: Option<i32>,
    episodes: Vec<Episode>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct ExtractorLink {
    source: &'static str,
    name: String,
    url: String,
    quality: u32,
    is_m3u8: bool,
}

#[derive(Deserialize)]
struct MainPageReq {
    #[serde(default = "default_page")]
    page: u32,
}

#[derive(Deserialize)]
struct SearchReq {
    query: String,
    #[serde(default = "default_page")]
    page: u32,
}

fn default_page() -> u32 {
    1
}

#[derive(Deserialize)]
struct ArchiveSearchRoot {
    response: ArchiveSearchBody,
}

#[derive(Deserialize)]
struct ArchiveSearchBody {
    #[serde(default)]
    num_found: u64,
    #[serde(default)]
    docs: Vec<ArchiveDoc>,
}

#[derive(Deserialize)]
struct ArchiveDoc {
    identifier: String,
    title: Option<Value>,
    year: Option<Value>,
}

#[derive(Deserialize)]
struct ArchiveMetaRoot {
    #[serde(default)]
    metadata: HashMap<String, Value>,
    #[serde(default)]
    files: Vec<ArchiveFile>,
}

#[derive(Deserialize)]
struct ArchiveFile {
    name: String,
    format: Option<String>,
}

fn docs_to_search(docs: Vec<ArchiveDoc>) -> Vec<SearchResponse> {
    docs.into_iter()
        .map(|doc| {
            let name = parse_text(doc.title.as_ref()).unwrap_or_else(|| doc.identifier.clone());
            SearchResponse {
                name,
                url: format!("{MAIN_URL}/details/{}", doc.identifier),
                api_name: API_NAME,
                tv_type: "Movie",
                poster_url: Some(format!("{MAIN_URL}/services/img/{}", doc.identifier)),
                year: parse_year(doc.year.as_ref()),
            }
        })
        .collect()
}

#[no_mangle]
pub extern "C" fn rs_info() -> i64 {
    let info = ProviderInfo {
        name: API_NAME,
        main_url: MAIN_URL,
        lang: "en",
        supported_types: vec!["Movie", "Documentary"],
        has_main_page: true,
    };
    pack_str(&serde_json::to_string(&info).unwrap())
}

#[no_mangle]
pub extern "C" fn rs_get_main_page(ptr: i32, len: i32) -> i64 {
    let page = serde_json::from_str::<MainPageReq>(read_str(ptr, len))
        .map(|r| r.page.max(1))
        .unwrap_or(1);
    let url = format!(
        "{MAIN_URL}/advancedsearch.php?q=collection:feature_films+AND+mediatype:movies&fl[]=identifier&fl[]=title&fl[]=year&sort[]=downloads+desc&rows=20&page={page}&output=json"
    );
    let resp = http_get_json(&url)
        .and_then(|body| serde_json::from_str::<ArchiveSearchRoot>(&body).ok());
    let (list, has_next) = match resp {
        Some(r) => {
            let has_next = (page as u64) * 20 < r.response.num_found;
            (docs_to_search(r.response.docs), has_next)
        }
        None => (Vec::new(), false),
    };
    let home = HomePageResponse {
        items: vec![HomePageList {
            name: "Feature Films (Archive.org)",
            list,
            is_horizontal_images: false,
        }],
        has_next,
    };
    pack_str(&serde_json::to_string(&home).unwrap())
}

#[no_mangle]
pub extern "C" fn rs_search(ptr: i32, len: i32) -> i64 {
    let req: Result<SearchReq, _> = serde_json::from_str(read_str(ptr, len));
    let Ok(req) = req else {
        return pack_str("[]");
    };
    let q = req.query.trim();
    if q.is_empty() {
        return pack_str("[]");
    }
    let page = req.page.max(1);
    let url = format!(
        "{MAIN_URL}/advancedsearch.php?q=({})%20AND%20mediatype:movies&fl[]=identifier&fl[]=title&fl[]=year&rows=20&page={page}&output=json",
        url_encode(q)
    );
    let results = http_get_json(&url)
        .and_then(|body| serde_json::from_str::<ArchiveSearchRoot>(&body).ok())
        .map(|r| docs_to_search(r.response.docs))
        .unwrap_or_default();
    pack_str(&serde_json::to_string(&results).unwrap())
}

#[no_mangle]
pub extern "C" fn rs_load(ptr: i32, len: i32) -> i64 {
    let raw_url: String = serde_json::from_str(read_str(ptr, len)).unwrap_or_default();
    let identifier = raw_url
        .trim_end_matches('/')
        .rsplit('/')
        .next()
        .unwrap_or("")
        .to_string();
    if identifier.is_empty() {
        return pack_str("{}");
    }
    let meta_url = format!("{MAIN_URL}/metadata/{identifier}");
    let meta = http_get_json(&meta_url)
        .and_then(|body| serde_json::from_str::<ArchiveMetaRoot>(&body).ok());

    let (name, plot, year, episodes) = match meta {
        Some(m) => {
            let title = parse_text(m.metadata.get("title")).unwrap_or_else(|| identifier.clone());
            let plot = parse_text(m.metadata.get("description"));
            let year = parse_year(m.metadata.get("year"));
            let episodes: Vec<Episode> = m
                .files
                .into_iter()
                .filter(|f| {
                    let lower = f.name.to_ascii_lowercase();
                    lower.ends_with(".mp4") || lower.ends_with(".mkv") || lower.ends_with(".ogv")
                })
                .enumerate()
                .map(|(i, f)| Episode {
                    data: format!("{MAIN_URL}/download/{identifier}/{}", f.name),
                    name: f.format.or(Some(f.name)),
                    season: Some(1),
                    episode: Some((i + 1) as u32),
                })
                .collect();
            (title, plot, year, episodes)
        }
        None => (identifier.clone(), None, None, Vec::new()),
    };

    let load = LoadResponse {
        name,
        url: format!("{MAIN_URL}/details/{identifier}"),
        api_name: API_NAME,
        tv_type: "Movie",
        poster_url: Some(format!("{MAIN_URL}/services/img/{identifier}")),
        plot,
        year,
        episodes,
    };
    pack_str(&serde_json::to_string(&load).unwrap())
}

#[no_mangle]
pub extern "C" fn rs_load_links(ptr: i32, len: i32) -> i64 {
    let data: String = serde_json::from_str(read_str(ptr, len)).unwrap_or_default();
    if data.is_empty() {
        return pack_str("[]");
    }
    let quality = if data.contains("1080") {
        1080
    } else if data.contains("720") {
        720
    } else if data.contains("512kb") {
        480
    } else {
        720
    };
    let name = data.rsplit('/').next().unwrap_or("Archive.org").to_string();
    let links = vec![ExtractorLink {
        source: API_NAME,
        name,
        url: data,
        quality,
        is_m3u8: false,
    }];
    pack_str(&serde_json::to_string(&links).unwrap())
}
