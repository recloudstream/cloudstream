use std::io::{BufRead, BufReader, Write};
use std::path::{Path, PathBuf};
use std::process::{Child, ChildStdin, ChildStdout, Command, Stdio};
use std::sync::atomic::{AtomicU64, Ordering};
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

/// Detect legacy CloudStream `.cs3` (ZIP/Android DEX) plugins by URL or magic bytes.
pub fn is_legacy_cs3(url: &str, bytes: &[u8]) -> bool {
    let lower = url.trim().to_ascii_lowercase();
    lower.ends_with(".cs3") || bytes.starts_with(b"PK\x03\x04")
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
        let ext = if is_legacy_cs3("", bytes) { "cs3" } else { "wasm" };
        let path = self.plugin_path_ext(internal_name, ext);
        std::fs::write(&path, bytes)
            .map_err(|e| RustStreamError::ErrorLoading(format!("write plugin: {e}")))?;
        Ok(path)
    }

    pub fn uninstall(&self, internal_name: &str) -> Result<(), RustStreamError> {
        for ext in ["wasm", "cs3", "jar"] {
            let path = self.plugin_path_ext(internal_name, ext);
            if path.exists() {
                std::fs::remove_file(&path)
                    .map_err(|e| RustStreamError::ErrorLoading(format!("remove plugin: {e}")))?;
            }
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
            let ext = path.extension().and_then(|s| s.to_str());
            if matches!(ext, Some("wasm") | Some("cs3")) {
                if let Some(stem) = path.file_stem().and_then(|s| s.to_str()) {
                    if !names.iter().any(|n| n == stem) {
                        names.push(stem.to_string());
                    }
                }
            }
        }
        names.sort();
        Ok(names)
    }

    pub fn load_all(&self) -> Result<Vec<Arc<dyn MainApi>>, RustStreamError> {
        self.load_all_with_bridge(Arc::new(Cs3Bridge::new()))
    }

    pub fn load_all_with_bridge(
        &self,
        bridge: Arc<Cs3Bridge>,
    ) -> Result<Vec<Arc<dyn MainApi>>, RustStreamError> {
        let mut out: Vec<Arc<dyn MainApi>> = Vec::new();
        for name in self.list_installed()? {
            let wasm_path = self.plugin_path_ext(&name, "wasm");
            if wasm_path.exists() {
                match std::fs::read(&wasm_path)
                    .map_err(|e| RustStreamError::ErrorLoading(format!("read plugin `{name}`: {e}")))
                    .and_then(|bytes| WasmPlugin::from_bytes(&bytes))
                {
                    Ok(plugin) => out.push(Arc::new(plugin)),
                    Err(e) => eprintln!("skipping plugin `{name}`: {e}"),
                }
                continue;
            }
            let cs3_path = self.plugin_path_ext(&name, "cs3");
            if cs3_path.exists() {
                match Cs3Plugin::load_with_bridge(cs3_path, bridge.clone()) {
                    Ok(plugin) => out.push(Arc::new(plugin)),
                    Err(e) => eprintln!("skipping .cs3 plugin `{name}`: {e}"),
                }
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

struct BridgeProc {
    _child: Child,
    stdin: ChildStdin,
    stdout: BufReader<ChildStdout>,
}

/// Shared lazy-started JVM sidecar for running legacy `.cs3` plugins via `cs3-bridge`.
pub struct Cs3Bridge {
    proc: Mutex<Option<BridgeProc>>,
    next_id: AtomicU64,
}

impl Default for Cs3Bridge {
    fn default() -> Self {
        Self::new()
    }
}

impl Cs3Bridge {
    pub fn new() -> Self {
        Self {
            proc: Mutex::new(None),
            next_id: AtomicU64::new(1),
        }
    }

    fn find_java() -> String {
        if let Ok(j) = std::env::var("RUSTSTREAM_JAVA") {
            if !j.trim().is_empty() {
                return j;
            }
        }
        let exe_name = if cfg!(windows) { "java.exe" } else { "java" };
        if let Ok(home) = std::env::var("JAVA_HOME") {
            let candidate = PathBuf::from(home).join("bin").join(exe_name);
            if candidate.exists() {
                return candidate.to_string_lossy().into_owned();
            }
        }
        if cfg!(windows) {
            if let Ok(entries) = std::fs::read_dir(r"C:\Program Files\Eclipse Adoptium") {
                for entry in entries.flatten() {
                    let candidate = entry.path().join("bin").join("java.exe");
                    if candidate.exists() {
                        return candidate.to_string_lossy().into_owned();
                    }
                }
            }
        }
        "java".to_string()
    }

    fn find_bridge_lib_dir() -> Result<PathBuf, RustStreamError> {
        if let Ok(dir) = std::env::var("RUSTSTREAM_CS3_BRIDGE_DIR") {
            let p = PathBuf::from(dir);
            if p.is_dir() {
                return Ok(p);
            }
        }
        let mut candidates = Vec::new();
        if let Ok(exe) = std::env::current_exe() {
            for dir in exe.ancestors().skip(1) {
                candidates.push(dir.join("cs3-bridge").join("lib"));
                candidates.push(dir.join("lib"));
                candidates.push(
                    dir.join("cs3-bridge")
                        .join("build")
                        .join("install")
                        .join("cs3-bridge")
                        .join("lib"),
                );
            }
        }
        if let Ok(cwd) = std::env::current_dir() {
            for dir in cwd.ancestors() {
                candidates.push(
                    dir.join("cs3-bridge")
                        .join("build")
                        .join("install")
                        .join("cs3-bridge")
                        .join("lib"),
                );
            }
        }
        candidates
            .into_iter()
            .find(|p| p.is_dir())
            .ok_or_else(|| {
                RustStreamError::ErrorLoading(
                    "cs3-bridge lib directory not found (run `./gradlew :cs3-bridge:installDist`)".into(),
                )
            })
    }

    fn call<Res: for<'de> Deserialize<'de>>(
        &self,
        req: serde_json::Value,
    ) -> Result<Res, RustStreamError> {
        let mut guard = self
            .proc
            .lock()
            .map_err(|_| RustStreamError::ErrorLoading("cs3 bridge mutex poisoned".into()))?;

        if guard.is_none() {
            let java = Self::find_java();
            let lib_dir = Self::find_bridge_lib_dir()?;
            let cp = format!("{}/*", lib_dir.to_string_lossy());
            let mut cmd = Command::new(&java);
            cmd.arg("-Xmx256m")
                .arg("-cp")
                .arg(&cp)
                .arg("com.ruststream.cs3.BridgeMainKt")
                .stdin(Stdio::piped())
                .stdout(Stdio::piped())
                .stderr(Stdio::inherit());
            #[cfg(windows)]
            {
                use std::os::windows::process::CommandExt;
                cmd.creation_flags(0x0800_0000);
            }
            let mut child = cmd
                .spawn()
                .map_err(|e| RustStreamError::ErrorLoading(format!("spawn java `{java}`: {e}")))?;

            let stdin = child
                .stdin
                .take()
                .ok_or_else(|| RustStreamError::ErrorLoading("cs3 bridge missing stdin".into()))?;
            let stdout = child
                .stdout
                .take()
                .ok_or_else(|| RustStreamError::ErrorLoading("cs3 bridge missing stdout".into()))?;
            *guard = Some(BridgeProc {
                _child: child,
                stdin,
                stdout: BufReader::new(stdout),
            });
        }

        let proc = guard.as_mut().expect("bridge initialized");
        let mut line = serde_json::to_string(&req).map_err(|e| RustStreamError::Parse(e.to_string()))?;
        line.push('\n');
        if let Err(e) = proc.stdin.write_all(line.as_bytes()).and_then(|_| proc.stdin.flush()) {
            *guard = None;
            return Err(RustStreamError::ErrorLoading(format!("cs3 bridge write failed: {e}")));
        }

        let mut resp_line = String::new();
        if let Err(e) = proc.stdout.read_line(&mut resp_line) {
            *guard = None;
            return Err(RustStreamError::ErrorLoading(format!("cs3 bridge read failed: {e}")));
        }
        if resp_line.trim().is_empty() {
            *guard = None;
            return Err(RustStreamError::ErrorLoading("cs3 bridge exited unexpectedly".into()));
        }

        #[derive(Deserialize)]
        struct BridgeResp<T> {
            ok: bool,
            result: Option<T>,
            error: Option<String>,
        }

        let resp: BridgeResp<Res> =
            serde_json::from_str(&resp_line).map_err(|e| RustStreamError::Parse(e.to_string()))?;
        if resp.ok {
            resp.result
                .ok_or_else(|| RustStreamError::Parse("cs3 bridge returned null result".into()))
        } else {
            Err(RustStreamError::ErrorLoading(
                resp.error.unwrap_or_else(|| "unknown cs3 bridge error".into()),
            ))
        }
    }

    fn next_req_id(&self) -> u64 {
        self.next_id.fetch_add(1, Ordering::Relaxed)
    }
}

/// Legacy `.cs3` plugin executed through the lightweight `Cs3Bridge` JVM sidecar.
pub struct Cs3Plugin {
    info: ProviderInfo,
    path: PathBuf,
    bridge: Arc<Cs3Bridge>,
}

impl Cs3Plugin {
    pub fn load_with_bridge(
        path: impl Into<PathBuf>,
        bridge: Arc<Cs3Bridge>,
    ) -> Result<Self, RustStreamError> {
        let path = path.into();
        let info: ProviderInfo = bridge.call(serde_json::json!({
            "id": bridge.next_req_id(),
            "op": "load_plugin",
            "path": path.to_string_lossy(),
        }))?;
        Ok(Self { info, path, bridge })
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
        let bridge = self.bridge.clone();
        let req = serde_json::json!({
            "id": bridge.next_req_id(),
            "op": "get_main_page",
            "path": self.path.to_string_lossy(),
            "page": page,
            "requestName": request.name,
            "requestData": request.data,
            "horizontalImages": request.horizontal_images,
        });
        tokio::task::spawn_blocking(move || bridge.call(req))
            .await
            .map_err(|e| RustStreamError::ErrorLoading(format!("cs3 bridge task: {e}")))?
    }

    async fn search(&self, query: &str, page: u32) -> Result<Vec<SearchResponse>, RustStreamError> {
        let bridge = self.bridge.clone();
        let req = serde_json::json!({
            "id": bridge.next_req_id(),
            "op": "search",
            "path": self.path.to_string_lossy(),
            "query": query,
            "page": page,
        });
        tokio::task::spawn_blocking(move || bridge.call(req))
            .await
            .map_err(|e| RustStreamError::ErrorLoading(format!("cs3 bridge task: {e}")))?
    }

    async fn load(&self, url: &str) -> Result<LoadResponse, RustStreamError> {
        let bridge = self.bridge.clone();
        let req = serde_json::json!({
            "id": bridge.next_req_id(),
            "op": "load",
            "path": self.path.to_string_lossy(),
            "url": url,
        });
        tokio::task::spawn_blocking(move || bridge.call(req))
            .await
            .map_err(|e| RustStreamError::ErrorLoading(format!("cs3 bridge task: {e}")))?
    }

    async fn load_links(&self, data: &str) -> Result<Vec<ExtractorLink>, RustStreamError> {
        let bridge = self.bridge.clone();
        let req = serde_json::json!({
            "id": bridge.next_req_id(),
            "op": "load_links",
            "path": self.path.to_string_lossy(),
            "data": data,
        });
        tokio::task::spawn_blocking(move || bridge.call(req))
            .await
            .map_err(|e| RustStreamError::ErrorLoading(format!("cs3 bridge task: {e}")))?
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

/// Sandboxed WebAssembly plugin implementing `MainApi` with `env.host_http_get`.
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
                    let Some(mem) = caller.get_export("memory").and_then(|e| e.into_memory()) else {
                        return 0;
                    };
                    let mut url_buf = vec![0u8; len.max(0) as usize];
                    if mem.read(&caller, ptr as usize, &mut url_buf).is_err() {
                        return 0;
                    }
                    let Ok(url) = String::from_utf8(url_buf) else {
                        return 0;
                    };
                    let http = caller.data().http.clone();
                    let body = if let Ok(handle) = tokio::runtime::Handle::try_current() {
                        tokio::task::block_in_place(|| handle.block_on(http.get_text(&url, None)))
                    } else {
                        tokio::runtime::Runtime::new()
                            .map_err(|e| RustStreamError::Network(e.to_string()))
                            .and_then(|rt| rt.block_on(http.get_text(&url, None)))
                    };
                    let Ok(body) = body else {
                        return 0;
                    };
                    let Some(alloc) = caller
                        .get_export("alloc")
                        .and_then(|e| e.into_func())
                        .and_then(|f| f.typed::<i32, i32>(&caller).ok())
                    else {
                        return 0;
                    };
                    let out_bytes = body.as_bytes();
                    let Ok(out_ptr) = alloc.call(&mut caller, out_bytes.len() as i32) else {
                        return 0;
                    };
                    if mem.write(&mut caller, out_ptr as usize, out_bytes).is_err() {
                        return 0;
                    }
                    (((out_ptr as u64) << 32) | (out_bytes.len() as u64)) as i64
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

    #[test]
    fn resolves_github_repo_url_to_raw_repo_json_candidates() {
        let urls = resolve_repo_url_candidates("https://github.com/phisher98/cloudstream-extensions-phisher");
        assert!(urls.contains(&"https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/master/repo.json".to_string()));
        assert!(urls.contains(&"https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/builds/repo.json".to_string()));

        let direct = resolve_repo_url_candidates("https://example.com/repo.json");
        assert_eq!(direct, vec!["https://example.com/repo.json".to_string()]);
    }

    #[test]
    fn detects_legacy_cs3_plugin_urls_and_zip_bytes() {
        assert!(is_legacy_cs3("https://example.com/Phisher.cs3", b""));
        assert!(is_legacy_cs3("https://example.com/plugin", b"PK\x03\x04dummy"));
        assert!(!is_legacy_cs3("https://example.com/plugin.wasm", b"\0asm\x01\0\0\0"));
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
}
