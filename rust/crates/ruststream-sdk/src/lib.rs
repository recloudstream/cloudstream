use std::alloc::{alloc as std_alloc, dealloc as std_dealloc, Layout};
use std::collections::HashMap;
use std::slice;

use serde::{Deserialize, Serialize};

pub const ABI_VERSION: i32 = 1;

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct ProviderInfo {
    pub name: String,
    pub main_url: String,
    pub lang: String,
    pub supported_types: Vec<String>,
    pub has_main_page: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct MainPageRequest {
    pub name: String,
    pub data: String,
    pub horizontal_images: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct SearchResponse {
    pub name: String,
    pub url: String,
    pub api_name: String,
    #[serde(rename = "type")]
    pub tv_type: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub poster_url: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub quality: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub year: Option<i32>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct HomePageList {
    pub name: String,
    pub list: Vec<SearchResponse>,
    pub is_horizontal_images: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct HomePageResponse {
    pub items: Vec<HomePageList>,
    pub has_next: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct Episode {
    pub data: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub season: Option<u32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub episode: Option<u32>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct LoadResponse {
    pub name: String,
    pub url: String,
    pub api_name: String,
    #[serde(rename = "type")]
    pub tv_type: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub plot: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub poster_url: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub year: Option<i32>,
    pub episodes: Vec<Episode>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct ExtractorLink {
    pub source: String,
    pub name: String,
    pub url: String,
    pub referer: String,
    pub quality: u32,
    pub is_m3u8: bool,
    pub headers: HashMap<String, String>,
}

pub trait Provider: Default {
    fn info(&self) -> ProviderInfo;
    fn get_main_page(&self, page: u32, request: MainPageRequest) -> Result<HomePageResponse, String>;
    fn search(&self, query: &str, page: u32) -> Result<Vec<SearchResponse>, String>;
    fn load(&self, url: &str) -> Result<LoadResponse, String>;
    fn load_links(&self, data: &str) -> Result<Vec<ExtractorLink>, String>;
}

#[doc(hidden)]
pub mod abi {
    use super::*;

    #[derive(Deserialize)]
    pub struct PageSearchReq {
        pub query: String,
        pub page: u32,
    }

    #[derive(Deserialize)]
    pub struct MainPageReq {
        pub page: u32,
        pub request: MainPageRequest,
    }

    pub fn alloc_bytes(len: i32) -> i32 {
        if len <= 0 {
            return 0;
        }
        let Ok(layout) = Layout::from_size_align(len as usize, 1) else {
            return 0;
        };
        unsafe { std_alloc(layout) as i32 }
    }

    pub fn dealloc_bytes(ptr: i32, len: i32) {
        if ptr <= 0 || len <= 0 {
            return;
        }
        if let Ok(layout) = Layout::from_size_align(len as usize, 1) {
            unsafe { std_dealloc(ptr as *mut u8, layout) };
        }
    }

    pub fn read_str(ptr: i32, len: i32) -> String {
        if ptr <= 0 || len <= 0 {
            return String::new();
        }
        let bytes = unsafe { slice::from_raw_parts(ptr as *const u8, len as usize) };
        String::from_utf8_lossy(bytes).into_owned()
    }

    pub fn pack_str(s: &str) -> i64 {
        let bytes = s.as_bytes();
        let ptr = alloc_bytes(bytes.len() as i32);
        if ptr != 0 && !bytes.is_empty() {
            unsafe {
                std::ptr::copy_nonoverlapping(bytes.as_ptr(), ptr as *mut u8, bytes.len());
            }
        }
        (((ptr as u64) << 32) | (bytes.len() as u64)) as i64
    }

    pub fn unpack_str(packed: i64) -> String {
        let ptr = ((packed as u64) >> 32) as i32;
        let len = ((packed as u64) & 0xFFFF_FFFF) as i32;
        if ptr == 0 || len == 0 {
            return String::new();
        }
        let s = read_str(ptr, len);
        dealloc_bytes(ptr, len);
        s
    }

    pub fn pack_json<T: Serialize>(val: &T) -> i64 {
        match serde_json::to_string(val) {
            Ok(s) => pack_str(&s),
            Err(_) => 0,
        }
    }

    pub fn from_json_str<T: serde::de::DeserializeOwned>(s: &str) -> Option<T> {
        serde_json::from_str(s).ok()
    }
}

pub mod host {
    use super::*;

    #[cfg(target_arch = "wasm32")]
    #[link(wasm_import_module = "env")]
    extern "C" {
        fn host_http_get(ptr: i32, len: i32) -> i64;
        fn host_http_request(ptr: i32, len: i32) -> i64;
        fn host_html_select(ptr: i32, len: i32) -> i64;
        fn host_json_path(ptr: i32, len: i32) -> i64;
        fn host_base64_encode(ptr: i32, len: i32) -> i64;
        fn host_base64_decode(ptr: i32, len: i32) -> i64;
        fn host_hmac_sha256(ptr: i32, len: i32) -> i64;
        fn host_solve_challenge(ptr: i32, len: i32) -> i64;
        fn host_log(ptr: i32, len: i32);
    }

    #[cfg(not(target_arch = "wasm32"))]
    unsafe extern "C" fn host_http_get(_: i32, _: i32) -> i64 { 0 }
    #[cfg(not(target_arch = "wasm32"))]
    unsafe extern "C" fn host_http_request(_: i32, _: i32) -> i64 { 0 }
    #[cfg(not(target_arch = "wasm32"))]
    unsafe extern "C" fn host_html_select(_: i32, _: i32) -> i64 { 0 }
    #[cfg(not(target_arch = "wasm32"))]
    unsafe extern "C" fn host_json_path(_: i32, _: i32) -> i64 { 0 }
    #[cfg(not(target_arch = "wasm32"))]
    unsafe extern "C" fn host_base64_encode(_: i32, _: i32) -> i64 { 0 }
    #[cfg(not(target_arch = "wasm32"))]
    unsafe extern "C" fn host_base64_decode(_: i32, _: i32) -> i64 { 0 }
    #[cfg(not(target_arch = "wasm32"))]
    unsafe extern "C" fn host_hmac_sha256(_: i32, _: i32) -> i64 { 0 }
    #[cfg(not(target_arch = "wasm32"))]
    unsafe extern "C" fn host_solve_challenge(_: i32, _: i32) -> i64 { 0 }
    #[cfg(not(target_arch = "wasm32"))]
    unsafe extern "C" fn host_log(_: i32, _: i32) {}

    fn call_host(f: unsafe extern "C" fn(i32, i32) -> i64, input: &str) -> Result<String, String> {
        let b = input.as_bytes();
        let packed = unsafe { f(b.as_ptr() as i32, b.len() as i32) };
        if packed == 0 {
            return Err("host call failed".into());
        }
        Ok(abi::unpack_str(packed))
    }

    pub fn http_get(url: &str) -> Result<String, String> {
        call_host(host_http_get, url)
    }

    pub fn http_request(
        method: &str,
        url: &str,
        headers: Option<HashMap<String, String>>,
        body: Option<&str>,
    ) -> Result<String, String> {
        let req = serde_json::json!({
            "method": method,
            "url": url,
            "headers": headers,
            "body": body,
        });
        call_host(host_http_request, &req.to_string())
    }

    pub fn html_select(html: &str, selector: &str, attr: Option<&str>) -> Result<Vec<String>, String> {
        let req = serde_json::json!({
            "html": html,
            "selector": selector,
            "attr": attr,
        });
        let raw = call_host(host_html_select, &req.to_string())?;
        serde_json::from_str(&raw).map_err(|e| e.to_string())
    }

    pub fn json_path(json: &str, path: &str) -> Result<serde_json::Value, String> {
        let req = serde_json::json!({
            "json": json,
            "path": path,
        });
        let raw = call_host(host_json_path, &req.to_string())?;
        serde_json::from_str(&raw).map_err(|e| e.to_string())
    }

    pub fn base64_encode(input: &str) -> Result<String, String> {
        call_host(host_base64_encode, input)
    }

    pub fn base64_decode(input: &str) -> Result<String, String> {
        call_host(host_base64_decode, input)
    }

    pub fn hmac_sha256(key: &str, data: &str) -> Result<String, String> {
        let req = serde_json::json!({ "key": key, "data": data });
        call_host(host_hmac_sha256, &req.to_string())
    }

    pub fn solve_challenge(url: &str) -> Result<serde_json::Value, String> {
        let raw = call_host(host_solve_challenge, url)?;
        serde_json::from_str(&raw).map_err(|e| e.to_string())
    }

    pub fn log(msg: &str) {
        let b = msg.as_bytes();
        unsafe { host_log(b.as_ptr() as i32, b.len() as i32) };
    }
}

#[macro_export]
macro_rules! export_provider {
    ($provider:ty) => {
        #[no_mangle]
        pub extern "C" fn rs_abi_version() -> i32 {
            $crate::ABI_VERSION
        }

        #[no_mangle]
        pub extern "C" fn alloc(len: i32) -> i32 {
            $crate::abi::alloc_bytes(len)
        }

        #[no_mangle]
        pub extern "C" fn dealloc(ptr: i32, len: i32) {
            $crate::abi::dealloc_bytes(ptr, len);
        }

        #[no_mangle]
        pub extern "C" fn rs_info() -> i64 {
            let p = <$provider as Default>::default();
            $crate::abi::pack_json(&<$provider as $crate::Provider>::info(&p))
        }

        #[no_mangle]
        pub extern "C" fn rs_get_main_page(ptr: i32, len: i32) -> i64 {
            let input = $crate::abi::read_str(ptr, len);
            let Some(req) = $crate::abi::from_json_str::<$crate::abi::MainPageReq>(&input) else {
                return 0;
            };
            let p = <$provider as Default>::default();
            match <$provider as $crate::Provider>::get_main_page(&p, req.page, req.request) {
                Ok(res) => $crate::abi::pack_json(&res),
                Err(_) => 0,
            }
        }

        #[no_mangle]
        pub extern "C" fn rs_search(ptr: i32, len: i32) -> i64 {
            let input = $crate::abi::read_str(ptr, len);
            let Some(req) = $crate::abi::from_json_str::<$crate::abi::PageSearchReq>(&input) else {
                return 0;
            };
            let p = <$provider as Default>::default();
            match <$provider as $crate::Provider>::search(&p, &req.query, req.page) {
                Ok(res) => $crate::abi::pack_json(&res),
                Err(_) => 0,
            }
        }

        #[no_mangle]
        pub extern "C" fn rs_load(ptr: i32, len: i32) -> i64 {
            let input = $crate::abi::read_str(ptr, len);
            let Some(url) = $crate::abi::from_json_str::<String>(&input) else {
                return 0;
            };
            let p = <$provider as Default>::default();
            match <$provider as $crate::Provider>::load(&p, &url) {
                Ok(res) => $crate::abi::pack_json(&res),
                Err(_) => 0,
            }
        }

        #[no_mangle]
        pub extern "C" fn rs_load_links(ptr: i32, len: i32) -> i64 {
            let input = $crate::abi::read_str(ptr, len);
            let Some(data) = $crate::abi::from_json_str::<String>(&input) else {
                return 0;
            };
            let p = <$provider as Default>::default();
            match <$provider as $crate::Provider>::load_links(&p, &data) {
                Ok(res) => $crate::abi::pack_json(&res),
                Err(_) => 0,
            }
        }
    };
}

#[cfg(test)]
mod tests {
    use super::*;

    #[derive(Default)]
    struct DummyProvider;

    impl Provider for DummyProvider {
        fn info(&self) -> ProviderInfo {
            ProviderInfo {
                name: "Dummy".into(),
                main_url: "https://dummy.test".into(),
                lang: "en".into(),
                supported_types: vec!["Movie".into()],
                has_main_page: false,
            }
        }
        fn get_main_page(&self, _: u32, _: MainPageRequest) -> Result<HomePageResponse, String> {
            Ok(HomePageResponse::default())
        }
        fn search(&self, query: &str, _: u32) -> Result<Vec<SearchResponse>, String> {
            Ok(vec![SearchResponse {
                name: query.into(),
                url: "https://dummy.test/1".into(),
                api_name: "Dummy".into(),
                tv_type: "Movie".into(),
                ..Default::default()
            }])
        }
        fn load(&self, url: &str) -> Result<LoadResponse, String> {
            Ok(LoadResponse {
                name: "Dummy".into(),
                url: url.into(),
                api_name: "Dummy".into(),
                tv_type: "Movie".into(),
                ..Default::default()
            })
        }
        fn load_links(&self, data: &str) -> Result<Vec<ExtractorLink>, String> {
            Ok(vec![ExtractorLink {
                source: "Dummy".into(),
                name: "Direct".into(),
                url: data.into(),
                quality: 720,
                ..Default::default()
            }])
        }
    }

    export_provider!(DummyProvider);

    #[test]
    fn sdk_macro_exports_abi_v1_and_provider_trait() {
        assert_eq!(rs_abi_version(), ABI_VERSION);
        let p = DummyProvider::default();
        assert_eq!(p.info().name, "Dummy");
        let hits = p.search("test", 1).unwrap();
        assert_eq!(hits[0].name, "test");
        let links = p.load_links("https://dummy.test/v.mp4").unwrap();
        assert_eq!(links[0].quality, 720);
    }
}
