use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};

use async_trait::async_trait;
use ruststream_core::api::{MainApi, MainPageRequest, ProviderInfo};
use ruststream_core::error::RustStreamError;
use ruststream_core::models::{
    ExtractorLink, HomePageResponse, LoadResponse, SearchResponse, TvType,
};
use ruststream_http::client::{HttpClient, HttpConfig};
use serde::{Deserialize, Serialize};
use wasmtime::{Caller, Engine, Instance, Linker, Memory, Module, Store, TypedFunc};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct RepoManifest {
    pub name: String,
    pub description: Option<String>,
    pub manifest_version: u32,
    pub plugin_lists: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct PluginEntry {
    pub name: String,
    pub internal_name: String,
    pub version: u32,
    pub url: String,
    pub description: Option<String>,
    pub authors: Vec<String>,
    pub language: Option<String>,
    pub tv_types: Vec<TvType>,
    pub icon_url: Option<String>,
    pub status: i32,
}

/// Normalize a GitHub repo URL (e.g. `https://github.com/owner/repo`) into raw `repo.json` candidate URLs.
pub fn resolve_repo_url_candidates(url: &str) -> Vec<String> {
    let trimmed = url.trim().trim_end_matches('/');
    if let Some(rest) = trimmed.strip_prefix("https://github.com/") {
        let parts: Vec<&str> = rest.split('/').collect();
        if parts.len() == 2 && !parts[0].is_empty() && !parts[1].is_empty() {
            let (owner, repo) = (parts[0], parts[1]);
            return vec![
                format!("https://raw.githubusercontent.com/{owner}/{repo}/builds/repo.json"),
                format!("https://raw.githubusercontent.com/{owner}/{repo}/master/repo.json"),
                format!("https://raw.githubusercontent.com/{owner}/{repo}/main/repo.json"),
            ];
        }
    }
    vec![trimmed.to_string()]
}

/// Manages extension repositories and installed `.wasm` plugins on disk.
pub struct PluginManager {
    dir: PathBuf,
}

impl PluginManager {
    pub fn new(dir: impl AsRef<Path>) -> Result<Self, RustStreamError> {
        let dir = dir.as_ref().to_path_buf();
        std::fs::create_dir_all(&dir)
            .map_err(|e| RustStreamError::ErrorLoading(format!("create plugins dir: {e}")))?;
        Ok(Self { dir })
    }

    pub async fn fetch_repo(
        &self,
        http: &HttpClient,
        url: &str,
    ) -> Result<RepoManifest, RustStreamError> {
        let body = http.get_text(url, None).await?;
        serde_json::from_str(&body).map_err(|e| RustStreamError::Parse(e.to_string()))
    }

    pub async fn fetch_repo_smart(
        &self,
        http: &HttpClient,
        url: &str,
    ) -> Result<RepoManifest, RustStreamError> {
        let mut last_err = RustStreamError::Parse("no repo URL candidates".into());
        for candidate in resolve_repo_url_candidates(url) {
            match self.fetch_repo(http, &candidate).await {
                Ok(repo) => return Ok(repo),
                Err(e) => last_err = e,
            }
        }
        Err(last_err)
    }

    pub async fn fetch_plugin_list(
        &self,
        http: &HttpClient,
        url: &str,
    ) -> Result<Vec<PluginEntry>, RustStreamError> {
        let body = http.get_text(url, None).await?;
        serde_json::from_str(&body).map_err(|e| RustStreamError::Parse(e.to_string()))
    }

    pub fn install_bytes(&self, internal_name: &str, bytes: &[u8]) -> Result<PathBuf, RustStreamError> {
        let path = self.plugin_path_ext(internal_name, "wasm");
        std::fs::write(&path, bytes)
            .map_err(|e| RustStreamError::ErrorLoading(format!("write plugin: {e}")))?;
        Ok(path)
    }

    pub fn uninstall(&self, internal_name: &str) -> Result<(), RustStreamError> {
        let path = self.plugin_path_ext(internal_name, "wasm");
        if path.exists() {
            std::fs::remove_file(&path)
                .map_err(|e| RustStreamError::ErrorLoading(format!("remove plugin: {e}")))?;
        }
        Ok(())
    }

    pub fn list_installed(&self) -> Result<Vec<String>, RustStreamError> {
        let mut names = Vec::new();
        for entry in std::fs::read_dir(&self.dir)
            .map_err(|e| RustStreamError::ErrorLoading(format!("read plugins dir: {e}")))?
        {
            let path = entry
                .map_err(|e| RustStreamError::ErrorLoading(e.to_string()))?
                .path();
            if path.extension().and_then(|s| s.to_str()) == Some("wasm") {
                if let Some(stem) = path.file_stem().and_then(|s| s.to_str()) {
                    names.push(stem.to_string());
                }
            }
        }
        names.sort();
        Ok(names)
    }

    pub fn load_all(&self) -> Result<Vec<Arc<dyn MainApi>>, RustStreamError> {
        let mut out: Vec<Arc<dyn MainApi>> = Vec::new();
        for name in self.list_installed()? {
            let wasm_path = self.plugin_path_ext(&name, "wasm");
            match std::fs::read(&wasm_path)
                .map_err(|e| RustStreamError::ErrorLoading(format!("read plugin `{name}`: {e}")))
                .and_then(|bytes| WasmPlugin::from_bytes(&bytes))
            {
                Ok(plugin) => out.push(Arc::new(plugin)),
                Err(e) => eprintln!("skipping plugin `{name}`: {e}"),
            }
        }
        Ok(out)
    }

    fn plugin_path_ext(&self, internal_name: &str, ext: &str) -> PathBuf {
        let safe: String = internal_name
            .chars()
            .filter(|c| c.is_ascii_alphanumeric() || *c == '_' || *c == '-')
            .collect();
        self.dir.join(format!("{safe}.{ext}"))
    }
}

struct HostData {
    http: HttpClient,
}

struct WasmState {
    store: Store<HostData>,
    instance: Instance,
    memory: Memory,
    alloc: TypedFunc<i32, i32>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct HostHttpRequest {
    #[serde(default = "default_http_method")]
    method: String,
    url: String,
    #[serde(default)]
    headers: Option<HashMap<String, String>>,
    #[serde(default)]
    body: Option<String>,
    #[serde(default)]
    form: Option<HashMap<String, String>>,
}

fn default_http_method() -> String {
    "GET".to_string()
}

fn read_guest_str(caller: &mut Caller<'_, HostData>, ptr: i32, len: i32) -> Option<String> {
    let mem = caller.get_export("memory").and_then(|e| e.into_memory())?;
    let mut buf = vec![0u8; len.max(0) as usize];
    mem.read(&*caller, ptr as usize, &mut buf).ok()?;
    String::from_utf8(buf).ok()
}

fn write_guest_str(caller: &mut Caller<'_, HostData>, text: &str) -> i64 {
    let Some(mem) = caller.get_export("memory").and_then(|e| e.into_memory()) else {
        return 0;
    };
    let Some(alloc) = caller
        .get_export("alloc")
        .and_then(|e| e.into_func())
        .and_then(|f| f.typed::<i32, i32>(&*caller).ok())
    else {
        return 0;
    };
    let out_bytes = text.as_bytes();
    let Ok(out_ptr) = alloc.call(&mut *caller, out_bytes.len() as i32) else {
        return 0;
    };
    if mem.write(&mut *caller, out_ptr as usize, out_bytes).is_err() {
        return 0;
    }
    (((out_ptr as u64) << 32) | (out_bytes.len() as u64)) as i64
}

fn block_on_http<F: std::future::Future<Output = Result<String, RustStreamError>>>(
    fut: F,
) -> Result<String, RustStreamError> {
    if let Ok(handle) = tokio::runtime::Handle::try_current() {
        tokio::task::block_in_place(|| handle.block_on(fut))
    } else {
        tokio::runtime::Runtime::new()
            .map_err(|e| RustStreamError::Network(e.to_string()))?
            .block_on(fut)
    }
}

/// Sandboxed WebAssembly plugin implementing `MainApi` with `env.host_http_get` and `env.host_http_request`.
pub struct WasmPlugin {
    info: ProviderInfo,
    inner: Mutex<WasmState>,
}

impl WasmPlugin {
    pub fn from_bytes(bytes: &[u8]) -> Result<Self, RustStreamError> {
        let http = HttpClient::new(HttpConfig::default())?;
        Self::from_bytes_with_http(bytes, http)
    }

    pub fn from_bytes_with_http(bytes: &[u8], http: HttpClient) -> Result<Self, RustStreamError> {
        let engine = Engine::default();
        let module = Module::new(&engine, bytes)
            .map_err(|e| RustStreamError::ErrorLoading(format!("compile wasm: {e}")))?;
        let mut store = Store::new(&engine, HostData { http });
        let mut linker = Linker::new(&engine);
        linker
            .func_wrap(
                "env",
                "host_http_get",
                |mut caller: Caller<'_, HostData>, ptr: i32, len: i32| -> i64 {
                    let Some(url) = read_guest_str(&mut caller, ptr, len) else {
                        return 0;
                    };
                    let http = caller.data().http.clone();
                    let Ok(body) = block_on_http(http.get_text(&url, None)) else {
                        return 0;
                    };
                    write_guest_str(&mut caller, &body)
                },
            )
            .map_err(|e| RustStreamError::ErrorLoading(format!("linker wrap: {e}")))?;
        linker
            .func_wrap(
                "env",
                "host_http_request",
                |mut caller: Caller<'_, HostData>, ptr: i32, len: i32| -> i64 {
                    let Some(req_json) = read_guest_str(&mut caller, ptr, len) else {
                        return 0;
                    };
                    let Ok(req) = serde_json::from_str::<HostHttpRequest>(&req_json) else {
                        return 0;
                    };
                    let http = caller.data().http.clone();
                    let headers = req.headers.as_ref();
                    let res = if let Some(form) = req.form.as_ref() {
                        block_on_http(http.post_form(&req.url, form, headers))
                    } else {
                        block_on_http(http.request_text(
                            &req.method,
                            &req.url,
                            headers,
                            req.body.as_deref(),
                        ))
                    };
                    let Ok(body) = res else {
                        return 0;
                    };
                    write_guest_str(&mut caller, &body)
                },
            )
            .map_err(|e| RustStreamError::ErrorLoading(format!("linker wrap: {e}")))?;

        let instance = linker
            .instantiate(&mut store, &module)
            .map_err(|e| RustStreamError::ErrorLoading(format!("instantiate wasm: {e}")))?;
        let memory = instance
            .get_memory(&mut store, "memory")
            .ok_or_else(|| RustStreamError::ErrorLoading("wasm missing `memory` export".into()))?;
        let alloc = instance
            .get_typed_func::<i32, i32>(&mut store, "alloc")
            .map_err(|e| RustStreamError::ErrorLoading(format!("wasm missing `alloc`: {e}")))?;

        let mut state = WasmState {
            store,
            instance,
            memory,
            alloc,
        };
        let info_fn = state
            .instance
            .get_typed_func::<(), i64>(&mut state.store, "rs_info")
            .map_err(|e| RustStreamError::ErrorLoading(format!("wasm missing `rs_info`: {e}")))?;
        let packed = info_fn
            .call(&mut state.store, ())
            .map_err(|e| RustStreamError::ErrorLoading(format!("rs_info trap: {e}")))?;
        let info_json = read_packed(&state.memory, &state.store, packed)?;
        let info: ProviderInfo =
            serde_json::from_str(&info_json).map_err(|e| RustStreamError::Parse(e.to_string()))?;

        Ok(Self {
            info,
            inner: Mutex::new(state),
        })
    }

    fn call_json<Req: Serialize, Res: for<'de> Deserialize<'de>>(
        &self,
        export: &str,
        req: &Req,
    ) -> Result<Res, RustStreamError> {
        let payload =
            serde_json::to_vec(req).map_err(|e| RustStreamError::Parse(e.to_string()))?;
        let mut guard = self
            .inner
            .lock()
            .map_err(|_| RustStreamError::ErrorLoading("wasm mutex poisoned".into()))?;
        let WasmState {
            store,
            instance,
            memory,
            alloc,
        } = &mut *guard;

        let func = instance
            .get_typed_func::<(i32, i32), i64>(&mut *store, export)
            .map_err(|e| RustStreamError::Unsupported(format!("wasm export `{export}`: {e}")))?;

        let len = payload.len() as i32;
        let ptr = alloc
            .call(&mut *store, len)
            .map_err(|e| RustStreamError::ErrorLoading(format!("alloc trap: {e}")))?;
        memory
            .write(&mut *store, ptr as usize, &payload)
            .map_err(|e| RustStreamError::ErrorLoading(format!("wasm write: {e}")))?;

        let packed = func
            .call(&mut *store, (ptr, len))
            .map_err(|e| RustStreamError::ErrorLoading(format!("{export} trap: {e}")))?;
        let out = read_packed(memory, store, packed)?;
        serde_json::from_str(&out).map_err(|e| RustStreamError::Parse(e.to_string()))
    }
}

fn read_packed(memory: &Memory, store: &Store<HostData>, packed: i64) -> Result<String, RustStreamError> {
    let ptr = ((packed as u64) >> 32) as usize;
    let len = ((packed as u64) & 0xFFFF_FFFF) as usize;
    let mut buf = vec![0u8; len];
    memory
        .read(store, ptr, &mut buf)
        .map_err(|e| RustStreamError::ErrorLoading(format!("wasm read: {e}")))?;
    String::from_utf8(buf).map_err(|e| RustStreamError::Parse(e.to_string()))
}

#[derive(Serialize)]
struct PageSearchReq<'a> {
    query: &'a str,
    page: u32,
}

#[derive(Serialize)]
struct MainPageReq<'a> {
    page: u32,
    request: &'a MainPageRequest,
}

#[async_trait]
impl MainApi for WasmPlugin {
    fn info(&self) -> ProviderInfo {
        self.info.clone()
    }

    async fn get_main_page(
        &self,
        page: u32,
        request: &MainPageRequest,
    ) -> Result<HomePageResponse, RustStreamError> {
        self.call_json("rs_get_main_page", &MainPageReq { page, request })
    }

    async fn search(&self, query: &str, page: u32) -> Result<Vec<SearchResponse>, RustStreamError> {
        self.call_json("rs_search", &PageSearchReq { query, page })
    }

    async fn load(&self, url: &str) -> Result<LoadResponse, RustStreamError> {
        self.call_json("rs_load", &url)
    }

    async fn load_links(&self, data: &str) -> Result<Vec<ExtractorLink>, RustStreamError> {
        self.call_json("rs_load_links", &data)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use ruststream_core::api::MainApi;
    use ruststream_core::models::TvType;

    #[test]
    fn parses_cloudstream_repo_and_plugin_list_json() {
        let repo_json = r#"{
            "name": "English Providers",
            "description": "Main repo",
            "manifestVersion": 1,
            "pluginLists": ["https://example.com/plugins.json"]
        }"#;
        let repo: RepoManifest = serde_json::from_str(repo_json).unwrap();
        assert_eq!(repo.name, "English Providers");
        assert_eq!(repo.plugin_lists.len(), 1);

        let plugins_json = r#"[{
            "name": "SampleProvider",
            "internalName": "SampleProvider",
            "version": 3,
            "url": "https://example.com/sample.wasm",
            "language": "en",
            "tvTypes": ["Movie", "TvSeries"],
            "status": 1
        }]"#;
        let entries: Vec<PluginEntry> = serde_json::from_str(plugins_json).unwrap();
        assert_eq!(entries[0].internal_name, "SampleProvider");
        assert_eq!(entries[0].tv_types, vec![TvType::Movie, TvType::TvSeries]);
    }

    #[tokio::test]
    async fn wasm_plugin_executes_info_and_search_guest_exports() {
        let info_json = r#"{"name":"WasmMock","mainUrl":"https://wasm.test","lang":"en","supportedTypes":["Movie"],"hasMainPage":false}"#;
        let search_json = r#"[{"name":"Wasm Hit","url":"https://wasm.test/1","apiName":"WasmMock","type":"Movie"}]"#;

        let wat_src = format!(
            r#"(module
                (memory (export "memory") 1)
                (data (i32.const 1024) "{info_escaped}")
                (data (i32.const 2048) "{search_escaped}")
                (global $bump (mut i32) (i32.const 4096))
                (func (export "alloc") (param $len i32) (result i32)
                    (local $ptr i32)
                    (local.set $ptr (global.get $bump))
                    (global.set $bump (i32.add (global.get $bump) (local.get $len)))
                    (local.get $ptr))
                (func (export "rs_info") (result i64)
                    (i64.or
                        (i64.shl (i64.const 1024) (i64.const 32))
                        (i64.const {info_len})))
                (func (export "rs_search") (param i32 i32) (result i64)
                    (i64.or
                        (i64.shl (i64.const 2048) (i64.const 32))
                        (i64.const {search_len})))
            )"#,
            info_escaped = info_json.replace('"', "\\\""),
            info_len = info_json.len(),
            search_escaped = search_json.replace('"', "\\\""),
            search_len = search_json.len(),
        );

        let wasm_bytes = wat::parse_str(&wat_src).unwrap();
        let plugin = WasmPlugin::from_bytes(&wasm_bytes).unwrap();
        assert_eq!(plugin.info().name, "WasmMock");

        let hits = plugin.search("matrix", 1).await.unwrap();
        assert_eq!(hits.len(), 1);
        assert_eq!(hits[0].name, "Wasm Hit");
    }

    #[test]
    fn plugin_manager_installs_lists_and_uninstalls_local_wasm() {
        let dir = std::env::temp_dir().join(format!("ruststream_plug_test_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let mgr = PluginManager::new(&dir).unwrap();

        let wasm = wat::parse_str(r#"(module (memory (export "memory") 1) (data (i32.const 0) "{\"name\":\"Local\",\"mainUrl\":\"https://l.test\",\"lang\":\"en\",\"supportedTypes\":[],\"hasMainPage\":false}") (func (export "alloc") (param i32) (result i32) (i32.const 1024)) (func (export "rs_info") (result i64) (i64.const 95)))"#).unwrap();
        mgr.install_bytes("Local", &wasm).unwrap();
        assert_eq!(mgr.list_installed().unwrap(), vec!["Local".to_string()]);
        assert_eq!(mgr.load_all().unwrap().len(), 1);

        mgr.uninstall("Local").unwrap();
        assert!(mgr.list_installed().unwrap().is_empty());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[tokio::test(flavor = "multi_thread")]
    async fn wasm_plugin_can_call_host_http_get() {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};
        use tokio::net::TcpListener;

        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move {
            if let Ok((mut sock, _)) = listener.accept().await {
                let mut buf = [0u8; 512];
                let _ = sock.read(&mut buf).await;
                let body = r#"[{"name":"FromHTTP","url":"https://h.test/1","apiName":"NetWasm","type":"Movie"}]"#;
                let resp = format!(
                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                );
                let _ = sock.write_all(resp.as_bytes()).await;
            }
        });

        let url = format!("http://{addr}/search.json");
        let info_json = r#"{"name":"NetWasm","mainUrl":"https://h.test","lang":"en","supportedTypes":["Movie"],"hasMainPage":false}"#;
        let wat_src = format!(
            r#"(module
                (import "env" "host_http_get" (func $http_get (param i32 i32) (result i64)))
                (memory (export "memory") 1)
                (data (i32.const 1024) "{info_escaped}")
                (data (i32.const 2048) "{url_escaped}")
                (global $bump (mut i32) (i32.const 4096))
                (func (export "alloc") (param $len i32) (result i32)
                    (local $ptr i32)
                    (local.set $ptr (global.get $bump))
                    (global.set $bump (i32.add (global.get $bump) (local.get $len)))
                    (local.get $ptr))
                (func (export "rs_info") (result i64)
                    (i64.or (i64.shl (i64.const 1024) (i64.const 32)) (i64.const {info_len})))
                (func (export "rs_search") (param i32 i32) (result i64)
                    (call $http_get (i32.const 2048) (i32.const {url_len})))
            )"#,
            info_escaped = info_json.replace('"', "\\\""),
            info_len = info_json.len(),
            url_escaped = url,
            url_len = url.len(),
        );

        let wasm = wat::parse_str(&wat_src).unwrap();
        let plugin = WasmPlugin::from_bytes(&wasm).unwrap();
        let hits = plugin.search("anything", 1).await.unwrap();
        assert_eq!(hits.len(), 1);
        assert_eq!(hits[0].name, "FromHTTP");
    }

    #[tokio::test(flavor = "multi_thread")]
    async fn wasm_plugin_can_call_host_http_request() {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};
        use tokio::net::TcpListener;

        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let captured = std::sync::Arc::new(std::sync::Mutex::new(String::new()));
        let captured_srv = captured.clone();
        tokio::spawn(async move {
            if let Ok((mut sock, _)) = listener.accept().await {
                let mut buf = [0u8; 1024];
                let n = sock.read(&mut buf).await.unwrap_or(0);
                *captured_srv.lock().unwrap() = String::from_utf8_lossy(&buf[..n]).to_string();
                let body = r#"[{"name":"FromPOST","url":"https://h.test/2","apiName":"NetWasm","type":"Movie"}]"#;
                let resp = format!(
                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                );
                let _ = sock.write_all(resp.as_bytes()).await;
            }
        });

        let req_json = format!(
            r#"{{"method":"POST","url":"http://{addr}/api","headers":{{"X-Test":"ok"}},"body":"hello=1"}}"#
        );
        let info_json = r#"{"name":"NetWasm","mainUrl":"https://h.test","lang":"en","supportedTypes":["Movie"],"hasMainPage":false}"#;
        let wat_src = format!(
            r#"(module
                (import "env" "host_http_request" (func $http_req (param i32 i32) (result i64)))
                (memory (export "memory") 1)
                (data (i32.const 1024) "{info_escaped}")
                (data (i32.const 2048) "{req_escaped}")
                (global $bump (mut i32) (i32.const 4096))
                (func (export "alloc") (param $len i32) (result i32)
                    (local $ptr i32)
                    (local.set $ptr (global.get $bump))
                    (global.set $bump (i32.add (global.get $bump) (local.get $len)))
                    (local.get $ptr))
                (func (export "rs_info") (result i64)
                    (i64.or (i64.shl (i64.const 1024) (i64.const 32)) (i64.const {info_len})))
                (func (export "rs_search") (param i32 i32) (result i64)
                    (call $http_req (i32.const 2048) (i32.const {req_len})))
            )"#,
            info_escaped = info_json.replace('"', "\\\""),
            info_len = info_json.len(),
            req_escaped = req_json.replace('"', "\\\""),
            req_len = req_json.len(),
        );

        let wasm = wat::parse_str(&wat_src).unwrap();
        let plugin = WasmPlugin::from_bytes(&wasm).unwrap();
        let hits = plugin.search("anything", 1).await.unwrap();
        assert_eq!(hits.len(), 1);
        assert_eq!(hits[0].name, "FromPOST");
        let raw_req = captured.lock().unwrap().clone();
        assert!(raw_req.starts_with("POST /api "));
        assert!(raw_req.to_ascii_lowercase().contains("x-test: ok"));
        assert!(raw_req.ends_with("hello=1"));
    }

    #[test]
    fn resolves_github_repo_url_to_raw_repo_json_candidates() {
        let urls = resolve_repo_url_candidates("https://github.com/phisher98/cloudstream-extensions-phisher");
        assert!(urls.contains(&"https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/master/repo.json".to_string()));
        assert!(urls.contains(&"https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/builds/repo.json".to_string()));

        let direct = resolve_repo_url_candidates("https://example.com/repo.json");
        assert_eq!(direct, vec!["https://example.com/repo.json".to_string()]);
    }

    #[test]
    fn parses_real_world_cloudstream_tv_types() {
        let plugins_json = r#"[{
            "name": "Anichi",
            "internalName": "Anichi",
            "version": 31,
            "url": "https://example.com/Anichi.cs3",
            "language": "en",
            "tvTypes": ["AnimeMovie", "Anime", "OVA", "NSFW", "Music", "All", "Movie,Anime,Cartoon"],
            "status": 1
        }]"#;
        let entries: Vec<PluginEntry> = serde_json::from_str(plugins_json).unwrap();
        assert_eq!(entries.len(), 1);
        assert_eq!(
            entries[0].tv_types,
            vec![
                TvType::AnimeMovie,
                TvType::Anime,
                TvType::Ova,
                TvType::Nsfw,
                TvType::Audio,
                TvType::Others,
                TvType::Others,
            ]
        );
    }

    #[tokio::test]
    async fn sample_wasm_provider_executes_full_main_api() {
        let wasm = include_bytes!("../../../extensions/SampleWasmProvider.wasm");
        let plugin = WasmPlugin::from_bytes(wasm).unwrap();
        assert_eq!(plugin.info().name, "SampleWasmProvider");

        let home = plugin.get_main_page(1, &MainPageRequest::default()).await.unwrap();
        assert_eq!(home.items[0].list.len(), 1);

        let hits = plugin.search("bunny", 1).await.unwrap();
        assert_eq!(hits.len(), 1);

        let detail = plugin.load(&hits[0].url).await.unwrap();
        assert_eq!(detail.episodes.len(), 1);

        let links = plugin.load_links(&detail.episodes[0].data).await.unwrap();
        assert_eq!(links.len(), 1);
        assert!(links[0].url.ends_with(".mp4"));
    }

    #[tokio::test]
    async fn internet_archive_wasm_provider_info_and_links() {
        let wasm = include_bytes!("../../../extensions/internet-archive/InternetArchive.wasm");
        let plugin = WasmPlugin::from_bytes(wasm).unwrap();
        assert_eq!(plugin.info().name, "InternetArchive");
        assert!(plugin.info().has_main_page);

        let links = plugin
            .load_links("https://archive.org/download/BigBuckBunny_328/BigBuckBunny_512kb.mp4")
            .await
            .unwrap();
        assert_eq!(links.len(), 1);
        assert_eq!(links[0].source, "InternetArchive");
        assert_eq!(links[0].quality, 480);
        assert!(!links[0].is_m3u8);
    }
}
