# RustStream Plugin SDK & ABI v1

## 1. Extension Tiers

- **Tier 1 (Declarative `.provider.json`)**: JSON spec with URL templates and CSS selectors. No WASM compilation required. Validated and executed by `ruststream-plugins::declarative::DeclarativeProvider`.
- **Tier 2 (WASM + `ruststream-sdk`)**: Compiled `wasm32-unknown-unknown` `cdylib` implementing `ruststream_sdk::Provider` and `export_provider!(MyProvider)`.

## 2. Guest ABI v1

Required exports:
- `memory`: linear memory
- `alloc(len: i32) -> i32`
- `dealloc(ptr: i32, len: i32)` (recommended; prevents linear-memory leaks)
- `rs_abi_version() -> i32` (must return `1`)
- `rs_info() -> i64` (packed `(ptr << 32) | len` JSON `ProviderInfo`)
- `rs_get_main_page(ptr: i32, len: i32) -> i64`
- `rs_search(ptr: i32, len: i32) -> i64`
- `rs_load(ptr: i32, len: i32) -> i64`
- `rs_load_links(ptr: i32, len: i32) -> i64`

Host imports (`env` module):
- `host_http_get(ptr: i32, len: i32) -> i64`
- `host_http_request(ptr: i32, len: i32) -> i64`
- `host_html_select(ptr: i32, len: i32) -> i64`
- `host_json_path(ptr: i32, len: i32) -> i64`
- `host_base64_encode(ptr: i32, len: i32) -> i64`
- `host_base64_decode(ptr: i32, len: i32) -> i64`
- `host_log(ptr: i32, len: i32)`

## 3. Security Model

- All `plugins.json` entries require a 64-char `sha256` digest; installs are verified before writing to disk and require native user confirmation.
- WASM guests run with `StoreLimits` (32 MiB memory cap), `epoch_interruption` + per-call deadline, and 8 MiB I/O bounds checks.
- `host_http_*` enforces HTTPS-only by default, blocks loopback/private/link-local/metadata IPs after DNS resolution and across redirects, and enforces `permissions.allowedDomains` when declared.

## 4. Write Your First Provider in 15 Minutes

### Tier 1 (Declarative)
1. Create `my-site.provider.json` (see `rust/extensions/declarative/librivox.provider.json`).
2. Validate it:
   ```sh
   cargo run --manifest-path rust/Cargo.toml -p ruststream-cli -- provider test rust/extensions/declarative/librivox.provider.json
   ```

### Tier 2 (WASM)
1. Scaffold a crate:
   ```sh
   cargo run --manifest-path rust/Cargo.toml -p ruststream-cli -- plugin new MyProvider
   ```
2. Build for `wasm32-unknown-unknown`:
   ```sh
   cargo build --target wasm32-unknown-unknown --release
   ```
3. Test and pack `plugins.json`:
   ```sh
   cargo run --manifest-path rust/Cargo.toml -p ruststream-cli -- plugin test target/wasm32-unknown-unknown/release/my_provider.wasm
   cargo run --manifest-path rust/Cargo.toml -p ruststream-cli -- plugin pack target/wasm32-unknown-unknown/release/my_provider.wasm --name MyProvider --url https://example.com/MyProvider.wasm
   ```
