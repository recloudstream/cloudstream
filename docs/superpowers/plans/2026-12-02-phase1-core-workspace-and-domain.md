# Phase 1: Core Workspace, Domain Models, HTTP & CLI Smoke Runner Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Bootstrap the Rust multi-crate workspace (`ruststream-core`, `ruststream-http`, `ruststream-cli`) with CloudStream's core provider/extractor traits, media domain models, resilient DoH/cookie HTTP client, and a working CLI smoke test.

**Architecture:** A Cargo workspace under `rust/` (kept alongside the legacy Gradle modules during migration so both remain buildable). `ruststream-core` defines pure domain types, async `MainApi`/`ExtractorApi` traits, and `ApiHolder` registry; `ruststream-http` wraps `reqwest` + `rustls` with DNS-over-HTTPS, cookie persistence, and retry/backoff; `ruststream-cli` exercises the full pipeline end-to-end with a mock provider.

**Tech Stack:** Rust (Edition 2021, MSRV 1.80), `tokio`, `serde`, `serde_json`, `async-trait`, `thiserror`, `reqwest` (rustls-tls, cookies, gzip, brotli), `hickory-resolver` (DoH), `scraper`, `url`, `clap`.

**Spec:** [2026-12-02-ruststream-master-roadmap.md](./2026-12-02-ruststream-master-roadmap.md) (Phase 1 of the CloudStream -> Rust rewrite)

## Global Constraints

- Legacy Kotlin/Gradle directories (`app/`, `library/`, `shared/`, `desktopApp/`) MUST NOT be modified or deleted; all new Rust code lives under `rust/`.
- All public structs/enums/traits in `ruststream-core` MUST derive `Debug, Clone, Serialize, Deserialize` where data-bearing, using `#[serde(rename_all = "camelCase")]` for JSON compatibility with CloudStream's existing schemas.
- Zero `unwrap()` or `expect()` in library crates (`ruststream-core`, `ruststream-http`); return `Result<T, RustStreamError>`.
- Every network call MUST use `rustls` (no OpenSSL system dependency) so cross-compilation to Windows, Linux, macOS, and Android NDK works cleanly.
- Minimum Rust version: `1.80`.

## Review Focus

- **Relative or protocol-less URLs (`//cdn.example.com/a.jpg`, `/watch/123`)**: `fix_url(base, raw)` must resolve both against `main_url` without panicking on malformed input.
- **Unknown/extra JSON fields from third-party sites**: Deserialization must ignore unknown fields and default missing optional fields rather than failing.
- **Invalid or unreachable DoH / proxy endpoints**: `HttpClient` must surface typed `RustStreamError::Network` errors and respect request timeouts instead of hanging indefinitely.
- **Concurrent provider registration and lookup**: `ApiHolder` must handle simultaneous reads and writes across Tokio tasks without deadlocks or panics.
- **Duplicate or empty `ExtractorLink` / `SubtitleFile` lists**: Deduplication and sorting must handle empty inputs and missing quality/referer fields gracefully.

---

### Task 1: Initialize Cargo Workspace & Toolchain Verification

**Files:**
- Create: `rust/Cargo.toml`
- Create: `rust/crates/ruststream-core/Cargo.toml`
- Create: `rust/crates/ruststream-core/src/lib.rs`
- Create: `rust/crates/ruststream-http/Cargo.toml`
- Create: `rust/crates/ruststream-http/src/lib.rs`
- Create: `rust/crates/ruststream-cli/Cargo.toml`
- Create: `rust/crates/ruststream-cli/src/main.rs`

**Interfaces:**
- Produces: Workspace manifest and empty crate skeletons compiling under `cargo test --workspace`.

- [ ] **Step 1: Verify Rust toolchain is installed**

Run: `rustc --version; cargo --version`
Expected: `rustc 1.80.0` (or newer) and `cargo 1.80.0` (or newer). If missing, install via `winget install Rustlang.Rustup` or `rustup-init.exe` before proceeding.

- [ ] **Step 2: Create `rust/Cargo.toml` workspace manifest**

Define workspace members `crates/ruststream-core`, `crates/ruststream-http`, `crates/ruststream-cli`, `resolver = "2"`, and shared `[workspace.dependencies]` (`tokio`, `serde`, `serde_json`, `async-trait`, `thiserror`, `reqwest`, `url`, `scraper`, `clap`).

- [ ] **Step 3: Create the three crate `Cargo.toml` files and minimal `lib.rs` / `main.rs` stubs**

Add a smoke test `it_compiles` in `rust/crates/ruststream-core/src/lib.rs`.

- [ ] **Step 4: Run workspace tests to verify build**

Run: `cargo test --manifest-path rust/Cargo.toml --workspace`
Expected: `test result: ok. 1 passed; 0 failed`

- [ ] **Step 5: Commit**

```bash
git add rust/Cargo.toml rust/crates/
git commit -m "chore: initialize ruststream cargo workspace"
```

---

### Task 2: Core Media & Provider Domain Models (`ruststream-core`)

**Files:**
- Create: `rust/crates/ruststream-core/src/error.rs`
- Create: `rust/crates/ruststream-core/src/models.rs`
- Modify: `rust/crates/ruststream-core/src/lib.rs`

**Interfaces:**
- Produces:
  - `pub enum RustStreamError` (`ErrorLoading(String)`, `Network(String)`, `Parse(String)`, `NotFound(String)`, `Unsupported(String)`)
  - `pub enum TvType` (`Movie`, `TvSeries`, `Anime`, `AnimeMovie`, `Ova`, `Cartoon`, `Documentary`, `Live`, `Nsfw`, `Others`, `Torrent`, `AsianDrama`, `AudioBook`, `CustomMedia`, `Audio`, `Podcast`)
  - `pub enum ShowStatus` (`Completed`, `Ongoing`)
  - `pub enum DubStatus` (`Subbed`, `Dubbed`)
  - `pub struct SearchResponse` (with `name`, `url`, `api_name`, `tv_type`, `poster_url`, `poster_headers`, `quality`, `year`, `episodes`)
  - `pub struct LoadResponse` (`name`, `url`, `api_name`, `tv_type`, `poster_url`, `plot`, `year`, `tags`, `rating`, `duration`, `actors`, `recommendations`, `episodes`, `stream_url`, `sync_ids`)
  - `pub struct Episode` (`data`, `name`, `season`, `episode`, `poster_url`, `description`, `rating`, `run_time`, `air_date`)
  - `pub struct HomePageList` / `pub struct HomePageResponse`
  - `pub struct ExtractorLink` (`source`, `name`, `url`, `referer`, `quality`, `is_m3u8`, `is_dash`, `headers`)
  - `pub struct SubtitleFile` (`lang`, `url`, `headers`)

- [ ] **Step 1: Write failing serialization & deserialization tests in `rust/crates/ruststream-core/src/models.rs`**

```rust
#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn search_response_ignores_unknown_json_fields() {
        let raw = r#"{"name":"Test Movie","url":"/m/1","apiName":"Mock","type":"Movie","extraField":123}"#;
        let parsed: SearchResponse = serde_json::from_str(raw).unwrap();
        assert_eq!(parsed.name, "Test Movie");
        assert_eq!(parsed.tv_type, TvType::Movie);
    }

    #[test]
    fn extractor_link_defaults_optional_fields() {
        let link = ExtractorLink::new("VidSrc", "1080p", "https://example.com/v.m3u8", true);
        assert_eq!(link.quality, 1080);
        assert!(link.is_m3u8);
        assert!(link.headers.is_empty());
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `cargo test --manifest-path rust/Cargo.toml -p ruststream-core`
Expected: FAIL with unresolved imports `SearchResponse`, `ExtractorLink`, `TvType`.

- [ ] **Step 3: Implement `error.rs` and `models.rs` and export from `lib.rs`**

Use `thiserror::Error` for `RustStreamError`. Use `#[serde(rename_all = "camelCase")]` and `#[serde(default)]` on all structs so partial/legacy JSON payloads deserialize cleanly.

- [ ] **Step 4: Run tests to verify they pass**

Run: `cargo test --manifest-path rust/Cargo.toml -p ruststream-core`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add rust/crates/ruststream-core/
git commit -m "feat(core): add media domain models and error types"
```

---

### Task 3: `MainApi`, `ExtractorApi` Traits & `ApiHolder` Registry

**Files:**
- Create: `rust/crates/ruststream-core/src/api.rs`
- Create: `rust/crates/ruststream-core/src/registry.rs`
- Modify: `rust/crates/ruststream-core/src/lib.rs`

**Interfaces:**
- Consumes: `models::*`, `error::RustStreamError`
- Produces:
  - `#[async_trait] pub trait MainApi: Send + Sync`:
    - `fn info(&self) -> ProviderInfo`
    - `async fn get_main_page(&self, page: u32, request: &MainPageRequest) -> Result<HomePageResponse, RustStreamError>`
    - `async fn search(&self, query: &str, page: u32) -> Result<Vec<SearchResponse>, RustStreamError>`
    - `async fn load(&self, url: &str) -> Result<LoadResponse, RustStreamError>`
    - `async fn load_links(&self, data: &str) -> Result<Vec<ExtractorLink>, RustStreamError>`
  - `#[async_trait] pub trait ExtractorApi: Send + Sync`:
    - `fn name(&self) -> &str`
    - `fn main_url(&self) -> &str`
    - `fn requires_referer(&self) -> bool`
    - `async fn get_url(&self, url: &str, referer: Option<&str>) -> Result<(Vec<ExtractorLink>, Vec<SubtitleFile>), RustStreamError>`
  - `pub struct ApiHolder` with `register_provider`, `register_extractor`, `get_provider(&self, name: &str)`, `all_providers(&self)`, `find_extractor_for_url(&self, url: &str)` backed by `Arc<tokio::sync::RwLock<...>>`.

- [ ] **Step 1: Write failing async registry & trait tests in `rust/crates/ruststream-core/src/registry.rs`**

```rust
#[tokio::test]
async fn api_holder_registers_and_queries_providers_concurrently() {
    let holder = ApiHolder::new();
    holder.register_provider(Arc::new(DummyProvider)).await;
    let found = holder.get_provider("Dummy").await;
    assert!(found.is_some());
    assert_eq!(holder.all_providers().await.len(), 1);
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `cargo test --manifest-path rust/Cargo.toml -p ruststream-core`
Expected: FAIL with `ApiHolder` not found.

- [ ] **Step 3: Implement `api.rs` and `registry.rs`**

Define `ProviderInfo`, `MainPageRequest`, `MainApi`, `ExtractorApi`, and `ApiHolder` using `tokio::sync::RwLock` so concurrent reads never block each other.

- [ ] **Step 4: Run tests to verify they pass**

Run: `cargo test --manifest-path rust/Cargo.toml -p ruststream-core`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add rust/crates/ruststream-core/
git commit -m "feat(core): add MainApi, ExtractorApi traits and ApiHolder registry"
```

---

### Task 4: URL, HTML, JSON & Language Utilities (`ruststream-core`)

**Files:**
- Create: `rust/crates/ruststream-core/src/utils.rs`
- Modify: `rust/crates/ruststream-core/src/lib.rs`

**Interfaces:**
- Consumes: `error::RustStreamError`, `models::{ExtractorLink, SubtitleFile}`
- Produces:
  - `pub fn fix_url(base_url: &str, url: &str) -> Result<String, RustStreamError>`
  - `pub fn select_texts(html: &str, css_selector: &str) -> Result<Vec<String>, RustStreamError>`
  - `pub fn select_attr(html: &str, css_selector: &str, attr: &str) -> Result<Vec<String>, RustStreamError>`
  - `pub fn dedupe_and_sort_links(links: Vec<ExtractorLink>) -> Vec<ExtractorLink>`
  - `pub fn to_ietf_lang_tag(input: &str) -> Option<&'static str>`

- [ ] **Step 1: Write failing tests for URL fixing, CSS selection, and link deduplication in `utils.rs`**

Test `fix_url("https://example.com/a/b", "//cdn.test/img.jpg") == "https://cdn.test/img.jpg"`, `fix_url("https://example.com", "/watch/1") == "https://example.com/watch/1"`, `fix_url("https://example.com", "")` returns `Err(RustStreamError::Parse(_))`, and `dedupe_and_sort_links` handles empty and duplicate URLs.

- [ ] **Step 2: Run test to verify it fails**

Run: `cargo test --manifest-path rust/Cargo.toml -p ruststream-core`
Expected: FAIL with `utils` module not found.

- [ ] **Step 3: Implement `utils.rs` using `url::Url` and `scraper::{Html, Selector}`**

- [ ] **Step 4: Run tests to verify they pass**

Run: `cargo test --manifest-path rust/Cargo.toml -p ruststream-core`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add rust/crates/ruststream-core/
git commit -m "feat(core): add URL, HTML scraper, and link utilities"
```

---

### Task 5: Resilient HTTP Client with DoH, Cookie Jar & Retries (`ruststream-http`)

**Files:**
- Create: `rust/crates/ruststream-http/src/doh.rs`
- Create: `rust/crates/ruststream-http/src/client.rs`
- Modify: `rust/crates/ruststream-http/src/lib.rs`

**Interfaces:**
- Consumes: `ruststream_core::error::RustStreamError`
- Produces:
  - `pub enum DohProvider` (`None`, `Cloudflare`, `Google`, `Quad9`, `AdGuard`)
  - `pub struct HttpConfig` (`user_agent`, `timeout_secs`, `max_retries`, `doh_provider`, `proxy_url`)
  - `pub struct HttpClient` with `new(config: HttpConfig) -> Result<Self, RustStreamError>`, `get_text(&self, url: &str, headers: Option<&HashMap<String, String>>) -> Result<String, RustStreamError>`, `post_form(...)`, `post_json(...)`

- [ ] **Step 1: Write failing tests in `rust/crates/ruststream-http/src/client.rs`**

Test `HttpClient::new` with default config, timeout error handling against a closed local port (`127.0.0.1:<unused>`), and `DohProvider` endpoint configuration.

- [ ] **Step 2: Run test to verify it fails**

Run: `cargo test --manifest-path rust/Cargo.toml -p ruststream-http`
Expected: FAIL with `HttpClient` not found.

- [ ] **Step 3: Implement `doh.rs` and `client.rs`**

Use `reqwest::ClientBuilder` with `cookie_store(true)`, `use_rustls_tls()`, configurable timeout, optional `reqwest::dns::Resolve` implementation backed by `hickory-resolver` DoH, and exponential backoff retry on `5xx`/transient transport errors.

- [ ] **Step 4: Run tests to verify they pass**

Run: `cargo test --manifest-path rust/Cargo.toml -p ruststream-http`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add rust/crates/ruststream-http/
git commit -m "feat(http): add reqwest+rustls client with DoH, cookies, and retries"
```

---

### Task 6: Headless Smoke CLI (`ruststream-cli`)

**Files:**
- Create: `rust/crates/ruststream-cli/src/mock_provider.rs`
- Modify: `rust/crates/ruststream-cli/src/main.rs`

**Interfaces:**
- Consumes: `ruststream_core::{ApiHolder, MainApi, ...}`, `ruststream_http::{HttpClient, HttpConfig}`
- Produces: `ruststream` CLI binary supporting `providers`, `search <query>`, `load <url>`, and `links <data>` subcommands against a built-in `MockProvider` (and verifying `ApiHolder` + `HttpClient` wiring).

- [ ] **Step 1: Write integration test in `rust/crates/ruststream-cli/tests/cli_smoke.rs`**

Invoke `run_search` / `run_load` / `run_links` via library entrypoints or `std::process::Command` and assert JSON output contains expected `SearchResponse`, `LoadResponse`, and `ExtractorLink` fields.

- [ ] **Step 2: Run test to verify it fails**

Run: `cargo test --manifest-path rust/Cargo.toml -p ruststream-cli`
Expected: FAIL with missing CLI subcommands/handlers.

- [ ] **Step 3: Implement `mock_provider.rs` and `clap` CLI in `main.rs`**

- [ ] **Step 4: Run full workspace test suite & CLI binary**

Run: `cargo test --manifest-path rust/Cargo.toml --workspace`
Run: `cargo run --manifest-path rust/Cargo.toml -p ruststream-cli -- search "test"`
Expected: All workspace tests PASS and CLI prints valid JSON search results.

- [ ] **Step 5: Commit**

```bash
git add rust/crates/ruststream-cli/
git commit -m "feat(cli): add headless smoke CLI with mock provider"
```
