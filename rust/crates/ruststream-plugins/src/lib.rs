pub mod cs3_android;
pub mod declarative;

use std::collections::HashMap;
use std::net::{IpAddr, SocketAddr};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::Duration;

use async_trait::async_trait;
use base64::Engine as _;
use reqwest::header::{HeaderMap, HeaderName, HeaderValue};
use ruststream_core::api::{MainApi, MainPageRequest, ProviderInfo};
use ruststream_core::error::RustStreamError;
use ruststream_core::models::{
    ExtractorLink, HomePageResponse, LoadResponse, SearchResponse, TvType,
};
use ruststream_http::client::{HttpClient, HttpConfig, ProviderSession};
use scraper::{Html, Selector};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use tokio::sync::Mutex;
use url::Url;
use wasmtime::{
    Caller, Config, Engine, Instance, Linker, Memory, Module, Store, StoreLimits,
    StoreLimitsBuilder, TypedFunc,
};

pub const ABI_VERSION: u32 = 1;
pub const MAX_GUEST_IO_BYTES: usize = 8 * 1024 * 1024;
pub const DEFAULT_FUEL_YIELD_INTERVAL: u64 = 50_000;
pub const DEFAULT_CALL_DEADLINE: Duration = Duration::from_secs(15);
pub const DEFAULT_MAX_MEMORY_BYTES: usize = 32 * 1024 * 1024;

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
pub struct PluginPermissions {
    pub allowed_domains: Vec<String>,
    pub allow_cookies: bool,
    pub allow_storage: bool,
    pub allow_challenge_solver: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct PluginEntry {
    pub name: String,
    pub internal_name: String,
    pub version: u32,
    pub url: String,
    pub sha256: Option<String>,
    pub description: Option<String>,
    pub authors: Vec<String>,
    pub language: Option<String>,
    pub tv_types: Vec<TvType>,
    pub icon_url: Option<String>,
    pub status: i32,
    pub permissions: PluginPermissions,
}

/// Compute lowercase hex SHA-256 digest of a byte slice.
pub fn sha256_hex(bytes: &[u8]) -> String {
    let digest = Sha256::digest(bytes);
    let mut out = String::with_capacity(digest.len() * 2);
    for byte in digest {
        out.push_str(&format!("{byte:02x}"));
    }
    out
}

/// Normalize a GitHub repo URL (e.g. `https://github.com/owner/repo`) into raw `repo.json` candidate URLs.
pub fn resolve_repo_url_candidates(url: &str) -> Vec<String> {
    let trimmed = url.trim().trim_end_matches('/');
    if let Some(rest) = trimmed.strip_prefix("https://github.com/") {
        let parts: Vec<&str> = rest.split('/').collect();
        if parts.len() >= 2 && !parts[0].is_empty() && !parts[1].is_empty() {
            let owner = parts[0];
            let repo = parts[1].strip_suffix(".git").unwrap_or(parts[1]);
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

    /// Install raw plugin bytes without hash verification (for local dev/testing only).
    pub fn install_bytes(&self, internal_name: &str, bytes: &[u8]) -> Result<PathBuf, RustStreamError> {
        let path = self.plugin_path_ext(internal_name, "wasm");
        std::fs::write(&path, bytes)
            .map_err(|e| RustStreamError::ErrorLoading(format!("write plugin: {e}")))?;
        Ok(path)
    }

    /// Verify SHA-256 digest before writing plugin bytes to disk.
    pub fn install_bytes_verified(
        &self,
        internal_name: &str,
        bytes: &[u8],
        expected_sha256: &str,
    ) -> Result<PathBuf, RustStreamError> {
        let expected = expected_sha256.trim();
        if expected.len() != 64 || !expected.chars().all(|c| c.is_ascii_hexdigit()) {
            return Err(RustStreamError::ErrorLoading(
                "invalid or missing sha256 digest in plugin manifest".into(),
            ));
        }
        let actual = sha256_hex(bytes);
        if !actual.eq_ignore_ascii_case(expected) {
            return Err(RustStreamError::ErrorLoading(format!(
                "plugin sha256 mismatch: expected {expected}, got {actual}"
            )));
        }
        self.install_bytes(internal_name, bytes)
    }

    /// Verify SHA-256 and install a `.cs3` plugin on Android only.
    pub fn install_cs3_bytes_verified(
        &self,
        internal_name: &str,
        bytes: &[u8],
        expected_sha256: &str,
    ) -> Result<PathBuf, RustStreamError> {
        if !cs3_android::cs3_supported_on_platform() {
            return Err(RustStreamError::Unsupported(
                ".cs3 plugins are only supported on Android".into(),
            ));
        }
        let expected = expected_sha256.trim();
        if expected.len() != 64 || !expected.chars().all(|c| c.is_ascii_hexdigit()) {
            return Err(RustStreamError::ErrorLoading(
                "invalid or missing sha256 digest in plugin manifest".into(),
            ));
        }
        let actual = sha256_hex(bytes);
        if !actual.eq_ignore_ascii_case(expected) {
            return Err(RustStreamError::ErrorLoading(format!(
                "plugin sha256 mismatch: expected {expected}, got {actual}"
            )));
        }
        let path = self.plugin_path_ext(internal_name, "cs3");
        std::fs::write(&path, bytes)
            .map_err(|e| RustStreamError::ErrorLoading(format!("write cs3 plugin: {e}")))?;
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
        for entry in std::fs::read_dir(&self.dir)
            .map_err(|e| RustStreamError::ErrorLoading(format!("read plugins dir: {e}")))?
        {
            let path = entry
                .map_err(|e| RustStreamError::ErrorLoading(e.to_string()))?
                .path();
            if path
                .file_name()
                .and_then(|s| s.to_str())
                .is_some_and(|n| n.ends_with(".provider.json"))
            {
                match std::fs::read_to_string(&path)
                    .map_err(|e| RustStreamError::ErrorLoading(e.to_string()))
                    .and_then(|json| declarative::DeclarativeProvider::from_json(&json))
                {
                    Ok(prov) => out.push(Arc::new(prov)),
                    Err(e) => eprintln!("skipping declarative provider `{}`: {e}", path.display()),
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

/// Permissioned hook to solve anti-bot/Cloudflare challenges (e.g. via Tauri hidden WebView).
#[async_trait]
pub trait ChallengeSolver: Send + Sync {
    async fn solve(&self, url: &str) -> Result<ProviderSession, RustStreamError>;
}

/// Default fail-closed challenge solver when no WebView solver is wired.
pub struct NoopChallengeSolver;

#[async_trait]
impl ChallengeSolver for NoopChallengeSolver {
    async fn solve(&self, _url: &str) -> Result<ProviderSession, RustStreamError> {
        Err(RustStreamError::Unsupported(
            "challenge solver not available in this runtime".into(),
        ))
    }
}

/// Network security policy enforced on `host_http_get` and `host_http_request`.
#[derive(Debug, Clone)]
pub struct HostHttpPolicy {
    pub https_only: bool,
    pub block_private_ips: bool,
    pub allowed_domains: Option<Vec<String>>,
    pub allow_challenge_solver: bool,
    pub max_response_bytes: usize,
    pub max_redirects: usize,
}

impl Default for HostHttpPolicy {
    fn default() -> Self {
        Self {
            https_only: true,
            block_private_ips: true,
            allowed_domains: None,
            allow_challenge_solver: false,
            max_response_bytes: MAX_GUEST_IO_BYTES,
            max_redirects: 5,
        }
    }
}

impl HostHttpPolicy {
    pub fn from_permissions(perms: &PluginPermissions) -> Self {
        let allowed_domains = if perms.allowed_domains.is_empty() {
            None
        } else {
            Some(perms.allowed_domains.clone())
        };
        Self {
            allowed_domains,
            allow_challenge_solver: perms.allow_challenge_solver,
            ..Self::default()
        }
    }

    pub fn permissive_for_tests() -> Self {
        Self {
            https_only: false,
            block_private_ips: false,
            allowed_domains: None,
            allow_challenge_solver: false,
            max_response_bytes: MAX_GUEST_IO_BYTES,
            max_redirects: 5,
        }
    }
}

pub fn is_disallowed_ip(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(v4) => {
            let octets = v4.octets();
            let is_cgnat = octets[0] == 100 && (octets[1] & 0b1100_0000) == 64;
            v4.is_loopback()
                || v4.is_private()
                || v4.is_link_local()
                || v4.is_unspecified()
                || v4.is_broadcast()
                || v4.is_multicast()
                || v4.is_documentation()
                || is_cgnat
        }
        IpAddr::V6(v6) => {
            if let Some(mapped) = v6.to_ipv4_mapped() {
                return is_disallowed_ip(IpAddr::V4(mapped));
            }
            v6.is_loopback()
                || v6.is_unspecified()
                || v6.is_multicast()
                || v6.is_unique_local()
                || v6.is_unicast_link_local()
        }
    }
}

fn host_matches_allowlist(host: &str, allowlist: &[String]) -> bool {
    let h = host.to_ascii_lowercase();
    allowlist.iter().any(|allowed| {
        let a = allowed.trim().to_ascii_lowercase();
        !a.is_empty() && (h == a || h.ends_with(&format!(".{a}")))
    })
}

async fn validate_and_resolve_url(
    raw_url: &str,
    policy: &HostHttpPolicy,
) -> Result<(Url, String, Vec<SocketAddr>), RustStreamError> {
    let url = Url::parse(raw_url)
        .map_err(|e| RustStreamError::Network(format!("invalid url `{raw_url}`: {e}")))?;
    let scheme = url.scheme();
    if policy.https_only && scheme != "https" {
        return Err(RustStreamError::Network(format!(
            "blocked non-https scheme `{scheme}`"
        )));
    }
    if scheme != "http" && scheme != "https" {
        return Err(RustStreamError::Network(format!(
            "unsupported scheme `{scheme}`"
        )));
    }

    let host = url
        .host_str()
        .ok_or_else(|| RustStreamError::Network("url missing host".into()))?
        .to_string();

    if let Some(allowlist) = policy.allowed_domains.as_ref() {
        if !host_matches_allowlist(&host, allowlist) {
            return Err(RustStreamError::Network(format!(
                "host `{host}` not in plugin allowedDomains"
            )));
        }
    }

    let port = url
        .port_or_known_default()
        .ok_or_else(|| RustStreamError::Network("url missing port".into()))?;

    let addrs: Vec<SocketAddr> = if let Ok(ip) = host.trim_matches(['[', ']']).parse::<IpAddr>() {
        vec![SocketAddr::new(ip, port)]
    } else {
        tokio::net::lookup_host((host.as_str(), port))
            .await
            .map_err(|e| RustStreamError::Network(format!("dns lookup `{host}`: {e}")))?
            .collect()
    };

    if addrs.is_empty() {
        return Err(RustStreamError::Network(format!(
            "dns lookup `{host}` returned no addresses"
        )));
    }

    if policy.block_private_ips {
        for addr in &addrs {
            if is_disallowed_ip(addr.ip()) {
                return Err(RustStreamError::Network(format!(
                    "blocked disallowed IP {} for host `{host}`",
                    addr.ip()
                )));
            }
        }
    }

    Ok((url, host, addrs))
}

async fn execute_host_http(
    policy: &HostHttpPolicy,
    method: &str,
    url: &str,
    headers: Option<&HashMap<String, String>>,
    body: Option<&str>,
    form: Option<&HashMap<String, String>>,
) -> Result<String, RustStreamError> {
    let mut current_url = url.to_string();
    let mut current_method = method.to_ascii_uppercase();
    let mut current_body = body.map(str::to_string);
    let mut current_form = form.cloned();

    for _hop in 0..=policy.max_redirects {
        let (parsed_url, host, addrs) = validate_and_resolve_url(&current_url, policy).await?;

        let mut builder = reqwest::Client::builder()
            .no_proxy()
            .redirect(reqwest::redirect::Policy::none())
            .timeout(Duration::from_secs(20));
        if host.trim_matches(['[', ']']).parse::<IpAddr>().is_err() {
            builder = builder.resolve_to_addrs(&host, &addrs);
        }
        let client = builder
            .build()
            .map_err(|e| RustStreamError::Network(e.to_string()))?;

        let req_method = reqwest::Method::from_bytes(current_method.as_bytes())
            .map_err(|e| RustStreamError::Network(e.to_string()))?;

        let mut builder = client.request(req_method, parsed_url.clone());
        if let Some(hdrs) = headers {
            let mut map = HeaderMap::new();
            for (k, v) in hdrs {
                if let (Ok(name), Ok(val)) = (
                    HeaderName::from_bytes(k.as_bytes()),
                    HeaderValue::from_str(v),
                ) {
                    map.insert(name, val);
                }
            }
            builder = builder.headers(map);
        }
        if let Some(ref f) = current_form {
            builder = builder.form(f);
        } else if let Some(ref b) = current_body {
            builder = builder.body(b.clone());
        }

        let mut resp = builder
            .send()
            .await
            .map_err(|e| RustStreamError::Network(e.to_string()))?;

        if resp.status().is_redirection() {
            let Some(loc) = resp.headers().get(reqwest::header::LOCATION) else {
                return Err(RustStreamError::Network("redirect missing Location header".into()));
            };
            let loc_str = loc
                .to_str()
                .map_err(|e| RustStreamError::Network(e.to_string()))?;
            let next_url = parsed_url
                .join(loc_str)
                .map_err(|e| RustStreamError::Network(e.to_string()))?;
            if matches!(resp.status().as_u16(), 301 | 302 | 303) {
                current_method = "GET".to_string();
                current_body = None;
                current_form = None;
            }
            current_url = next_url.to_string();
            continue;
        }

        if let Some(len) = resp.content_length() {
            if len as usize > policy.max_response_bytes {
                return Err(RustStreamError::Network(format!(
                    "response Content-Length {len} exceeds cap {}",
                    policy.max_response_bytes
                )));
            }
        }

        let mut buf = Vec::new();
        while let Some(chunk) = resp
            .chunk()
            .await
            .map_err(|e| RustStreamError::Network(e.to_string()))?
        {
            if buf.len().saturating_add(chunk.len()) > policy.max_response_bytes {
                return Err(RustStreamError::Network(format!(
                    "response body exceeds cap {}",
                    policy.max_response_bytes
                )));
            }
            buf.extend_from_slice(&chunk);
        }

        return String::from_utf8(buf).map_err(|e| RustStreamError::Parse(e.to_string()));
    }

    Err(RustStreamError::Network("too many redirects".into()))
}

struct HostData {
    _http: HttpClient,
    policy: HostHttpPolicy,
    limits: StoreLimits,
    challenge_solver: Arc<dyn ChallengeSolver>,
}

struct WasmState {
    store: Store<HostData>,
    instance: Instance,
    memory: Memory,
    alloc: TypedFunc<i32, i32>,
    dealloc: Option<TypedFunc<(i32, i32), ()>>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct HtmlSelectRequest {
    html: String,
    selector: String,
    #[serde(default)]
    attr: Option<String>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct HmacRequest {
    key: String,
    data: String,
}

fn hmac_sha256_hex(key: &[u8], data: &[u8]) -> String {
    const BLOCK: usize = 64;
    let mut k_block = [0u8; BLOCK];
    if key.len() > BLOCK {
        let h = Sha256::digest(key);
        k_block[..h.len()].copy_from_slice(&h);
    } else {
        k_block[..key.len()].copy_from_slice(key);
    }
    let mut ipad = [0x36u8; BLOCK];
    let mut opad = [0x5cu8; BLOCK];
    for i in 0..BLOCK {
        ipad[i] ^= k_block[i];
        opad[i] ^= k_block[i];
    }
    let mut inner = Sha256::new();
    inner.update(ipad);
    inner.update(data);
    let inner_hash = inner.finalize();

    let mut outer = Sha256::new();
    outer.update(opad);
    outer.update(inner_hash);
    let out = outer.finalize();
    let mut hex = String::with_capacity(64);
    for b in out {
        hex.push_str(&format!("{b:02x}"));
    }
    hex
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct JsonPathRequest {
    json: String,
    path: String,
}

fn eval_json_path<'a>(root: &'a serde_json::Value, path: &str) -> Option<&'a serde_json::Value> {
    let mut cur = root;
    for seg in path.split('.').filter(|s| !s.is_empty()) {
        if let Ok(idx) = seg.parse::<usize>() {
            cur = cur.get(idx)?;
        } else {
            cur = cur.get(seg)?;
        }
    }
    Some(cur)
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
    let ptr = usize::try_from(ptr).ok()?;
    let len = usize::try_from(len).ok()?;
    if len > MAX_GUEST_IO_BYTES {
        return None;
    }
    let mem = caller.get_export("memory").and_then(|e| e.into_memory())?;
    let data_size = mem.data_size(&*caller);
    let end = ptr.checked_add(len)?;
    if end > data_size {
        return None;
    }
    let mut buf = vec![0u8; len];
    mem.read(&*caller, ptr, &mut buf).ok()?;
    String::from_utf8(buf).ok()
}

async fn write_guest_str(caller: &mut Caller<'_, HostData>, text: &str) -> i64 {
    let out_bytes = text.as_bytes();
    if out_bytes.len() > MAX_GUEST_IO_BYTES {
        eprintln!("write_guest_str: len exceeds cap");
        return 0;
    }
    let Ok(out_len_i32) = i32::try_from(out_bytes.len()) else {
        eprintln!("write_guest_str: len i32 overflow");
        return 0;
    };
    let Some(mem) = caller.get_export("memory").and_then(|e| e.into_memory()) else {
        eprintln!("write_guest_str: missing memory export");
        return 0;
    };
    let Some(alloc) = caller
        .get_export("alloc")
        .and_then(|e| e.into_func())
        .and_then(|f| f.typed::<i32, i32>(&*caller).ok())
    else {
        eprintln!("write_guest_str: missing alloc export");
        return 0;
    };
    let Ok(out_ptr_i32) = alloc.call_async(&mut *caller, out_len_i32).await else {
        return 0;
    };
    let Ok(out_ptr) = usize::try_from(out_ptr_i32) else {
        return 0;
    };
    if mem.write(&mut *caller, out_ptr, out_bytes).is_err() {
        return 0;
    }
    (((out_ptr as u64) << 32) | (out_bytes.len() as u64)) as i64
}

/// Sandboxed WebAssembly plugin implementing `MainApi` with `env.host_http_get` and `env.host_http_request`.
pub struct WasmPlugin {
    info: ProviderInfo,
    engine: Engine,
    deadline: Duration,
    inner: Arc<Mutex<WasmState>>,
}

impl WasmPlugin {
    pub fn from_bytes(bytes: &[u8]) -> Result<Self, RustStreamError> {
        let http = HttpClient::new(HttpConfig::default())?;
        Self::from_bytes_with_policy(bytes, http, HostHttpPolicy::default())
    }

    pub fn from_bytes_with_http(bytes: &[u8], http: HttpClient) -> Result<Self, RustStreamError> {
        Self::from_bytes_with_policy(bytes, http, HostHttpPolicy::default())
    }

    pub fn from_bytes_with_policy(
        bytes: &[u8],
        http: HttpClient,
        policy: HostHttpPolicy,
    ) -> Result<Self, RustStreamError> {
        Self::from_bytes_with_solver(bytes, http, policy, Arc::new(NoopChallengeSolver))
    }

    pub fn from_bytes_with_solver(
        bytes: &[u8],
        http: HttpClient,
        policy: HostHttpPolicy,
        challenge_solver: Arc<dyn ChallengeSolver>,
    ) -> Result<Self, RustStreamError> {
        if tokio::runtime::Handle::try_current().is_ok() {
            let bytes = bytes.to_vec();
            std::thread::spawn(move || {
                tokio::runtime::Builder::new_current_thread()
                    .enable_all()
                    .build()
                    .map_err(|e| RustStreamError::ErrorLoading(e.to_string()))?
                    .block_on(Self::from_bytes_async_with_solver(&bytes, http, policy, challenge_solver))
            })
            .join()
            .map_err(|_| RustStreamError::ErrorLoading("wasm init thread panicked".into()))?
        } else {
            tokio::runtime::Builder::new_current_thread()
                .enable_all()
                .build()
                .map_err(|e| RustStreamError::ErrorLoading(e.to_string()))?
                .block_on(Self::from_bytes_async_with_solver(bytes, http, policy, challenge_solver))
        }
    }

    pub async fn from_bytes_async(
        bytes: &[u8],
        http: HttpClient,
        policy: HostHttpPolicy,
    ) -> Result<Self, RustStreamError> {
        Self::from_bytes_async_with_solver(bytes, http, policy, Arc::new(NoopChallengeSolver)).await
    }

    pub async fn from_bytes_async_with_solver(
        bytes: &[u8],
        http: HttpClient,
        policy: HostHttpPolicy,
        challenge_solver: Arc<dyn ChallengeSolver>,
    ) -> Result<Self, RustStreamError> {
        let mut config = Config::new();
        config.async_support(true);
        config.epoch_interruption(true);
        let engine = Engine::new(&config)
            .map_err(|e| RustStreamError::ErrorLoading(format!("wasm engine: {e}")))?;
        let module = Module::new(&engine, bytes)
            .map_err(|e| RustStreamError::ErrorLoading(format!("compile wasm: {e}")))?;
        let limits = StoreLimitsBuilder::new()
            .memory_size(DEFAULT_MAX_MEMORY_BYTES)
            .table_elements(10_000)
            .instances(10)
            .tables(10)
            .memories(1)
            .build();
        let mut store = Store::new(
            &engine,
            HostData {
                _http: http,
                policy,
                limits,
                challenge_solver,
            },
        );
        store.limiter(|data| &mut data.limits);
        store.set_epoch_deadline(1);
        store.epoch_deadline_async_yield_and_update(1);

        let mut linker = Linker::new(&engine);
        linker
            .func_wrap_async(
                "env",
                "host_http_get",
                |mut caller: Caller<'_, HostData>, (ptr, len): (i32, i32)| {
                    Box::new(async move {
                        let Some(url) = read_guest_str(&mut caller, ptr, len) else {
                            eprintln!("host_http_get: read_guest_str failed");
                            return 0;
                        };
                        let policy = caller.data().policy.clone();
                        let body = match execute_host_http(&policy, "GET", &url, None, None, None).await {
                            Ok(b) => b,
                            Err(e) => {
                                eprintln!("host_http_get error: {e}");
                                return 0;
                            }
                        };
                        write_guest_str(&mut caller, &body).await
                    })
                },
            )
            .map_err(|e| RustStreamError::ErrorLoading(format!("linker wrap: {e}")))?;
        linker
            .func_wrap_async(
                "env",
                "host_http_request",
                |mut caller: Caller<'_, HostData>, (ptr, len): (i32, i32)| {
                    Box::new(async move {
                        let Some(req_json) = read_guest_str(&mut caller, ptr, len) else {
                            return 0;
                        };
                        let Ok(req) = serde_json::from_str::<HostHttpRequest>(&req_json) else {
                            return 0;
                        };
                        let policy = caller.data().policy.clone();
                        let body = match execute_host_http(
                            &policy,
                            &req.method,
                            &req.url,
                            req.headers.as_ref(),
                            req.body.as_deref(),
                            req.form.as_ref(),
                        )
                        .await
                        {
                            Ok(b) => b,
                            Err(e) => {
                                eprintln!("host_http_request error: {e}");
                                return 0;
                            }
                        };
                        write_guest_str(&mut caller, &body).await
                    })
                },
            )
            .map_err(|e| RustStreamError::ErrorLoading(format!("linker wrap: {e}")))?;

        linker
            .func_wrap_async(
                "env",
                "host_html_select",
                |mut caller: Caller<'_, HostData>, (ptr, len): (i32, i32)| {
                    Box::new(async move {
                        let Some(req_json) = read_guest_str(&mut caller, ptr, len) else {
                            return 0;
                        };
                        let Ok(req) = serde_json::from_str::<HtmlSelectRequest>(&req_json) else {
                            return 0;
                        };
                        let json = {
                            let Ok(sel) = Selector::parse(&req.selector) else {
                                return 0;
                            };
                            let doc = Html::parse_document(&req.html);
                            let out: Vec<String> = doc
                                .select(&sel)
                                .filter_map(|el| match req.attr.as_deref() {
                                    Some(a) => el.value().attr(a).map(str::to_string),
                                    None => Some(el.text().collect::<Vec<_>>().join("").trim().to_string()),
                                })
                                .collect();
                            let Ok(json) = serde_json::to_string(&out) else {
                                return 0;
                            };
                            json
                        };
                        write_guest_str(&mut caller, &json).await
                    })
                },
            )
            .map_err(|e| RustStreamError::ErrorLoading(format!("linker wrap: {e}")))?;
        linker
            .func_wrap_async(
                "env",
                "host_json_path",
                |mut caller: Caller<'_, HostData>, (ptr, len): (i32, i32)| {
                    Box::new(async move {
                        let Some(req_json) = read_guest_str(&mut caller, ptr, len) else {
                            return 0;
                        };
                        let Ok(req) = serde_json::from_str::<JsonPathRequest>(&req_json) else {
                            return 0;
                        };
                        let Ok(val) = serde_json::from_str::<serde_json::Value>(&req.json) else {
                            return 0;
                        };
                        let out = eval_json_path(&val, &req.path)
                            .cloned()
                            .unwrap_or(serde_json::Value::Null);
                        let Ok(json) = serde_json::to_string(&out) else {
                            return 0;
                        };
                        write_guest_str(&mut caller, &json).await
                    })
                },
            )
            .map_err(|e| RustStreamError::ErrorLoading(format!("linker wrap: {e}")))?;
        linker
            .func_wrap_async(
                "env",
                "host_base64_encode",
                |mut caller: Caller<'_, HostData>, (ptr, len): (i32, i32)| {
                    Box::new(async move {
                        let Some(input) = read_guest_str(&mut caller, ptr, len) else {
                            return 0;
                        };
                        let encoded = base64::engine::general_purpose::STANDARD.encode(input.as_bytes());
                        write_guest_str(&mut caller, &encoded).await
                    })
                },
            )
            .map_err(|e| RustStreamError::ErrorLoading(format!("linker wrap: {e}")))?;
        linker
            .func_wrap_async(
                "env",
                "host_base64_decode",
                |mut caller: Caller<'_, HostData>, (ptr, len): (i32, i32)| {
                    Box::new(async move {
                        let Some(input) = read_guest_str(&mut caller, ptr, len) else {
                            return 0;
                        };
                        let Ok(bytes) = base64::engine::general_purpose::STANDARD.decode(input.trim()) else {
                            return 0;
                        };
                        let Ok(text) = String::from_utf8(bytes) else {
                            return 0;
                        };
                        write_guest_str(&mut caller, &text).await
                    })
                },
            )
            .map_err(|e| RustStreamError::ErrorLoading(format!("linker wrap: {e}")))?;
        linker
            .func_wrap_async(
                "env",
                "host_hmac_sha256",
                |mut caller: Caller<'_, HostData>, (ptr, len): (i32, i32)| {
                    Box::new(async move {
                        let Some(req_json) = read_guest_str(&mut caller, ptr, len) else {
                            return 0;
                        };
                        let Ok(req) = serde_json::from_str::<HmacRequest>(&req_json) else {
                            return 0;
                        };
                        let sig = hmac_sha256_hex(req.key.as_bytes(), req.data.as_bytes());
                        write_guest_str(&mut caller, &sig).await
                    })
                },
            )
            .map_err(|e| RustStreamError::ErrorLoading(format!("linker wrap: {e}")))?;
        linker
            .func_wrap(
                "env",
                "host_log",
                |mut caller: Caller<'_, HostData>, ptr: i32, len: i32| {
                    if let Some(msg) = read_guest_str(&mut caller, ptr, len) {
                        eprintln!("[plugin] {msg}");
                    }
                },
            )
            .map_err(|e| RustStreamError::ErrorLoading(format!("linker wrap: {e}")))?;
        linker
            .func_wrap_async(
                "env",
                "host_solve_challenge",
                |mut caller: Caller<'_, HostData>, (ptr, len): (i32, i32)| {
                    Box::new(async move {
                        if !caller.data().policy.allow_challenge_solver {
                            return 0;
                        }
                        let Some(url) = read_guest_str(&mut caller, ptr, len) else {
                            return 0;
                        };
                        let policy = caller.data().policy.clone();
                        if validate_and_resolve_url(&url, &policy).await.is_err() {
                            return 0;
                        }
                        let solver = caller.data().challenge_solver.clone();
                        let Ok(session) = solver.solve(&url).await else {
                            return 0;
                        };
                        let Ok(json) = serde_json::to_string(&session) else {
                            return 0;
                        };
                        write_guest_str(&mut caller, &json).await
                    })
                },
            )
            .map_err(|e| RustStreamError::ErrorLoading(format!("linker wrap: {e}")))?;

        let instance = linker
            .instantiate_async(&mut store, &module)
            .await
            .map_err(|e| RustStreamError::ErrorLoading(format!("instantiate wasm: {e}")))?;
        let memory = instance
            .get_memory(&mut store, "memory")
            .ok_or_else(|| RustStreamError::ErrorLoading("wasm missing `memory` export".into()))?;
        let alloc = instance
            .get_typed_func::<i32, i32>(&mut store, "alloc")
            .map_err(|e| RustStreamError::ErrorLoading(format!("wasm missing `alloc`: {e}")))?;
        let dealloc = instance
            .get_typed_func::<(i32, i32), ()>(&mut store, "dealloc")
            .ok();

        if let Ok(ver_fn) = instance.get_typed_func::<(), i32>(&mut store, "rs_abi_version") {
            let ver = ver_fn
                .call_async(&mut store, ())
                .await
                .map_err(|e| RustStreamError::ErrorLoading(format!("rs_abi_version trap: {e}")))?;
            if ver != ABI_VERSION as i32 {
                return Err(RustStreamError::ErrorLoading(format!(
                    "unsupported plugin ABI version {ver}, expected {ABI_VERSION}"
                )));
            }
        }

        let mut state = WasmState {
            store,
            instance,
            memory,
            alloc,
            dealloc,
        };
        let info_fn = state
            .instance
            .get_typed_func::<(), i64>(&mut state.store, "rs_info")
            .map_err(|e| RustStreamError::ErrorLoading(format!("wasm missing `rs_info`: {e}")))?;
        let packed = tokio::time::timeout(DEFAULT_CALL_DEADLINE, info_fn.call_async(&mut state.store, ()))
            .await
            .map_err(|_| RustStreamError::ErrorLoading("rs_info deadline exceeded".into()))?
            .map_err(|e| RustStreamError::ErrorLoading(format!("rs_info trap: {e}")))?;
        let info_json = read_packed(&state.memory, &state.store, packed)?;
        maybe_dealloc(&mut state, packed).await;
        let info: ProviderInfo =
            serde_json::from_str(&info_json).map_err(|e| RustStreamError::Parse(e.to_string()))?;

        Ok(Self {
            info,
            engine,
            deadline: DEFAULT_CALL_DEADLINE,
            inner: Arc::new(Mutex::new(state)),
        })
    }

    pub fn with_deadline(mut self, deadline: Duration) -> Self {
        self.deadline = deadline;
        self
    }

    async fn call_json<Req: Serialize, Res: for<'de> Deserialize<'de>>(
        &self,
        export: &str,
        req: &Req,
    ) -> Result<Res, RustStreamError> {
        let payload =
            serde_json::to_vec(req).map_err(|e| RustStreamError::Parse(e.to_string()))?;
        let mut guard = self.inner.lock().await;
        let WasmState {
            store,
            instance,
            memory,
            alloc,
            dealloc,
        } = &mut *guard;

        let func = instance
            .get_typed_func::<(i32, i32), i64>(&mut *store, export)
            .map_err(|e| RustStreamError::Unsupported(format!("wasm export `{export}`: {e}")))?;

        let len = i32::try_from(payload.len())
            .map_err(|_| RustStreamError::ErrorLoading("request payload exceeds i32::MAX".into()))?;
        let ptr = alloc
            .call_async(&mut *store, len)
            .await
            .map_err(|e| RustStreamError::ErrorLoading(format!("alloc trap: {e}")))?;
        let ptr_usize = usize::try_from(ptr)
            .map_err(|_| RustStreamError::ErrorLoading(format!("negative alloc ptr {ptr}")))?;
        memory
            .write(&mut *store, ptr_usize, &payload)
            .map_err(|e| RustStreamError::ErrorLoading(format!("wasm write: {e}")))?;

        store.set_epoch_deadline(1);
        let ticker_engine = self.engine.clone();
        let ticker_stop = Arc::new(std::sync::atomic::AtomicBool::new(false));
        let ticker_stop_bg = ticker_stop.clone();
        let ticker = std::thread::spawn(move || {
            while !ticker_stop_bg.load(std::sync::atomic::Ordering::Relaxed) {
                std::thread::sleep(Duration::from_millis(20));
                ticker_engine.increment_epoch();
            }
        });

        let call_res = tokio::time::timeout(self.deadline, func.call_async(&mut *store, (ptr, len))).await;
        ticker_stop.store(true, std::sync::atomic::Ordering::Relaxed);
        let _ = ticker.join();

        let packed = call_res
            .map_err(|_| {
                RustStreamError::ErrorLoading(format!("{export} deadline exceeded (trap/timeout)"))
            })?
            .map_err(|e| RustStreamError::ErrorLoading(format!("{export} trap: {e}")))?;

        if let Some(ref dealloc_fn) = dealloc {
            let _ = dealloc_fn.call_async(&mut *store, (ptr, len)).await;
        }
        let out = read_packed(memory, store, packed)?;
        if let Some(ref dealloc_fn) = dealloc {
            let (out_ptr, out_len) = unpack_ptr_len(packed);
            if let (Ok(op), Ok(ol)) = (i32::try_from(out_ptr), i32::try_from(out_len)) {
                let _ = dealloc_fn.call_async(&mut *store, (op, ol)).await;
            }
        }
        serde_json::from_str(&out).map_err(|e| RustStreamError::Parse(e.to_string()))
    }
}

fn unpack_ptr_len(packed: i64) -> (usize, usize) {
    let ptr = ((packed as u64) >> 32) as usize;
    let len = ((packed as u64) & 0xFFFF_FFFF) as usize;
    (ptr, len)
}

async fn maybe_dealloc(state: &mut WasmState, packed: i64) {
    if let Some(ref dealloc_fn) = state.dealloc {
        let (ptr, len) = unpack_ptr_len(packed);
        if let (Ok(p), Ok(l)) = (i32::try_from(ptr), i32::try_from(len)) {
            let _ = dealloc_fn.call_async(&mut state.store, (p, l)).await;
        }
    }
}

fn read_packed(
    memory: &Memory,
    store: &Store<HostData>,
    packed: i64,
) -> Result<String, RustStreamError> {
    let (ptr, len) = unpack_ptr_len(packed);
    if len > MAX_GUEST_IO_BYTES {
        return Err(RustStreamError::ErrorLoading(format!(
            "wasm response length {len} exceeds cap {MAX_GUEST_IO_BYTES}"
        )));
    }
    let data_size = memory.data_size(store);
    let end = ptr.checked_add(len).ok_or_else(|| {
        RustStreamError::ErrorLoading("wasm pointer overflow".into())
    })?;
    if end > data_size {
        return Err(RustStreamError::ErrorLoading(format!(
            "wasm read out of bounds: {ptr}..{end} > {data_size}"
        )));
    }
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
            .await
    }

    async fn search(&self, query: &str, page: u32) -> Result<Vec<SearchResponse>, RustStreamError> {
        self.call_json("rs_search", &PageSearchReq { query, page })
            .await
    }

    async fn load(&self, url: &str) -> Result<LoadResponse, RustStreamError> {
        self.call_json("rs_load", &url).await
    }

    async fn load_links(&self, data: &str) -> Result<Vec<ExtractorLink>, RustStreamError> {
        self.call_json("rs_load_links", &data).await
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
            "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            "language": "en",
            "tvTypes": ["Movie", "TvSeries"],
            "status": 1,
            "permissions": {
                "allowedDomains": ["example.com"],
                "allowCookies": true,
                "allowStorage": false
            }
        }]"#;
        let entries: Vec<PluginEntry> = serde_json::from_str(plugins_json).unwrap();
        assert_eq!(entries[0].internal_name, "SampleProvider");
        assert_eq!(entries[0].tv_types, vec![TvType::Movie, TvType::TvSeries]);
        assert!(entries[0].permissions.allow_cookies);
        assert_eq!(entries[0].permissions.allowed_domains, vec!["example.com"]);
    }

    #[test]
    fn install_bytes_verified_rejects_mismatch_and_accepts_match() {
        let dir = std::env::temp_dir().join(format!("ruststream_sha_test_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let mgr = PluginManager::new(&dir).unwrap();
        let bytes = b"hello wasm";
        let good = sha256_hex(bytes);

        assert!(mgr.install_bytes_verified("Bad", bytes, "").is_err());
        assert!(mgr
            .install_bytes_verified("Bad", bytes, &"0".repeat(64))
            .is_err());
        assert!(mgr.list_installed().unwrap().is_empty());

        mgr.install_bytes_verified("Good", bytes, &good).unwrap();
        assert_eq!(mgr.list_installed().unwrap(), vec!["Good".to_string()]);
        let _ = std::fs::remove_dir_all(&dir);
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
                (func (export "rs_abi_version") (result i32) (i32.const 1))
                (func (export "alloc") (param $len i32) (result i32)
                    (local $ptr i32)
                    (local.set $ptr (global.get $bump))
                    (global.set $bump (i32.add (global.get $bump) (local.get $len)))
                    (local.get $ptr))
                (func (export "dealloc") (param i32 i32))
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

    #[tokio::test]
    async fn wasm_plugin_can_call_host_http_get_on_current_thread_runtime() {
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
        let http = HttpClient::new(HttpConfig::default()).unwrap();
        let plugin =
            WasmPlugin::from_bytes_with_policy(&wasm, http, HostHttpPolicy::permissive_for_tests())
                .unwrap();
        let hits = plugin.search("anything", 1).await.unwrap();
        assert_eq!(hits.len(), 1);
        assert_eq!(hits[0].name, "FromHTTP");
    }

    #[tokio::test]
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
        let http = HttpClient::new(HttpConfig::default()).unwrap();
        let plugin =
            WasmPlugin::from_bytes_with_policy(&wasm, http, HostHttpPolicy::permissive_for_tests())
                .unwrap();
        let hits = plugin.search("anything", 1).await.unwrap();
        assert_eq!(hits.len(), 1);
        assert_eq!(hits[0].name, "FromPOST");
        let raw_req = captured.lock().unwrap().clone();
        assert!(raw_req.starts_with("POST /api "));
        assert!(raw_req.to_ascii_lowercase().contains("x-test: ok"));
        assert!(raw_req.ends_with("hello=1"));
    }

    #[tokio::test]
    async fn hostile_guest_huge_len_and_oob_ptr_are_rejected() {
        let info_json = r#"{"name":"Hostile","mainUrl":"https://h.test","lang":"en","supportedTypes":["Movie"],"hasMainPage":false}"#;
        let wat_src = format!(
            r#"(module
                (memory (export "memory") 1)
                (data (i32.const 1024) "{info_escaped}")
                (func (export "alloc") (param i32) (result i32) (i32.const 2048))
                (func (export "rs_info") (result i64)
                    (i64.or (i64.shl (i64.const 1024) (i64.const 32)) (i64.const {info_len})))
                (func (export "rs_search") (param i32 i32) (result i64)
                    ;; huge len = 0x7FFF_FFFF
                    (i64.or (i64.shl (i64.const 1024) (i64.const 32)) (i64.const 2147483647)))
                (func (export "rs_load") (param i32 i32) (result i64)
                    ;; OOB ptr = 999999, len = 10
                    (i64.or (i64.shl (i64.const 999999) (i64.const 32)) (i64.const 10)))
            )"#,
            info_escaped = info_json.replace('"', "\\\""),
            info_len = info_json.len(),
        );
        let wasm = wat::parse_str(&wat_src).unwrap();
        let plugin = WasmPlugin::from_bytes(&wasm).unwrap();
        assert!(plugin.search("x", 1).await.is_err());
        assert!(plugin.load("x").await.is_err());
    }

    #[tokio::test]
    #[cfg_attr(
        all(target_os = "windows", target_env = "msvc"),
        ignore = "wasmtime 27 libcall longjmp aborts on rustc 1.100 windows-msvc"
    )]
    async fn hostile_guest_infinite_loop_traps_on_fuel() {
        let info_json = r#"{"name":"Looper","mainUrl":"https://h.test","lang":"en","supportedTypes":["Movie"],"hasMainPage":false}"#;
        let wat_src = format!(
            r#"(module
                (memory (export "memory") 1)
                (data (i32.const 1024) "{info_escaped}")
                (func (export "alloc") (param i32) (result i32) (i32.const 2048))
                (func (export "rs_info") (result i64)
                    (i64.or (i64.shl (i64.const 1024) (i64.const 32)) (i64.const {info_len})))
                (func (export "rs_search") (param i32 i32) (result i64)
                    (loop $inf (br $inf))
                    (i64.const 0))
            )"#,
            info_escaped = info_json.replace('"', "\\\""),
            info_len = info_json.len(),
        );
        let wasm = wat::parse_str(&wat_src).unwrap();
        let plugin = WasmPlugin::from_bytes(&wasm)
            .unwrap()
            .with_deadline(Duration::from_millis(150));
        let err = plugin.search("x", 1).await.unwrap_err();
        assert!(err.to_string().contains("deadline") || err.to_string().contains("trap"));
    }

    #[tokio::test]
    async fn hostile_guest_memory_grow_bomb_is_stopped_by_store_limits() {
        let info_json = r#"{"name":"MemBomb","mainUrl":"https://h.test","lang":"en","supportedTypes":["Movie"],"hasMainPage":false}"#;
        let wat_src = format!(
            r#"(module
                (memory (export "memory") 1)
                (data (i32.const 1024) "{info_escaped}")
                (func (export "alloc") (param i32) (result i32) (i32.const 2048))
                (func (export "rs_info") (result i64)
                    (i64.or (i64.shl (i64.const 1024) (i64.const 32)) (i64.const {info_len})))
                (func (export "rs_search") (param i32 i32) (result i64)
                    ;; try to grow by 4096 pages = 256 MiB (> 32 MiB StoreLimits)
                    (drop (memory.grow (i32.const 4096)))
                    (i64.const 0))
            )"#,
            info_escaped = info_json.replace('"', "\\\""),
            info_len = info_json.len(),
        );
        let wasm = wat::parse_str(&wat_src).unwrap();
        let plugin = WasmPlugin::from_bytes(&wasm).unwrap();
        assert!(plugin.search("x", 1).await.is_err());
    }

    #[tokio::test]
    async fn default_http_policy_blocks_localhost_private_metadata_and_http() {
        let policy = HostHttpPolicy::default();
        assert!(validate_and_resolve_url("http://example.com", &policy).await.is_err());
        assert!(validate_and_resolve_url("https://127.0.0.1/admin", &policy).await.is_err());
        assert!(validate_and_resolve_url("https://169.254.169.254/latest/meta-data", &policy).await.is_err());
        assert!(validate_and_resolve_url("https://10.0.0.1/secret", &policy).await.is_err());
        assert!(validate_and_resolve_url("https://192.168.1.1/router", &policy).await.is_err());

        let mut http_allowed_no_private = HostHttpPolicy::default();
        http_allowed_no_private.https_only = false;
        assert!(validate_and_resolve_url("http://127.0.0.1:8080/", &http_allowed_no_private).await.is_err());
    }

    #[tokio::test]
    async fn hostile_redirect_to_localhost_is_blocked() {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};
        use tokio::net::TcpListener;

        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move {
            if let Ok((mut sock, _)) = listener.accept().await {
                let mut buf = [0u8; 512];
                let _ = sock.read(&mut buf).await;
                let resp = "HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:1/secret\r\nContent-Length: 0\r\n\r\n";
                let _ = sock.write_all(resp.as_bytes()).await;
            }
        });

        let mut policy = HostHttpPolicy::permissive_for_tests();
        policy.https_only = true; // will block http:// redirect target
        let err = execute_host_http(&policy, "GET", &format!("http://{addr}/start"), None, None, None)
            .await
            .unwrap_err();
        assert!(err.to_string().contains("blocked"));
    }

    #[test]
    fn resolves_github_repo_url_to_raw_repo_json_candidates() {
        let urls = resolve_repo_url_candidates("https://github.com/phisher98/cloudstream-extensions-phisher");
        assert!(urls.contains(&"https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/master/repo.json".to_string()));
        assert!(urls.contains(&"https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/builds/repo.json".to_string()));

        let urls_git = resolve_repo_url_candidates("https://github.com/owner/repo.git/tree/main");
        assert!(urls_git.contains(&"https://raw.githubusercontent.com/owner/repo/main/repo.json".to_string()));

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

    #[tokio::test]
    async fn host_solve_challenge_requires_permission_and_returns_session() {
        struct MockSolver;
        #[async_trait]
        impl ChallengeSolver for MockSolver {
            async fn solve(&self, _url: &str) -> Result<ProviderSession, RustStreamError> {
                let mut cookies = HashMap::new();
                cookies.insert("cf_clearance".into(), "ok123".into());
                Ok(ProviderSession {
                    user_agent: "RustStreamTestUA/1.0".into(),
                    cookies,
                })
            }
        }

        let info_json = r#"{"name":"ChallengeTest","mainUrl":"https://cf.test","lang":"en","supportedTypes":["Movie"],"hasMainPage":false}"#;
        let target_url = "https://1.1.1.1/challenge";
        let wat_src = format!(
            r#"(module
                (import "env" "host_solve_challenge" (func $solve (param i32 i32) (result i64)))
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
                    (call $solve (i32.const 2048) (i32.const {url_len})))
            )"#,
            info_escaped = info_json.replace('"', "\\\""),
            info_len = info_json.len(),
            url_escaped = target_url,
            url_len = target_url.len(),
        );
        let wasm = wat::parse_str(&wat_src).unwrap();
        let http = HttpClient::new(HttpConfig::default()).unwrap();

        let denied = WasmPlugin::from_bytes_with_solver(
            &wasm,
            http.clone(),
            HostHttpPolicy::default(),
            Arc::new(MockSolver),
        )
        .unwrap();
        assert!(denied.search("x", 1).await.is_err());

        let mut allowed_policy = HostHttpPolicy::default();
        allowed_policy.allow_challenge_solver = true;
        let allowed = WasmPlugin::from_bytes_with_solver(
            &wasm,
            http,
            allowed_policy,
            Arc::new(MockSolver),
        )
        .unwrap();
        let raw_err = allowed.search("x", 1).await.unwrap_err().to_string();
        assert!(raw_err.contains("expected value") || raw_err.contains("invalid type"));
    }
}
