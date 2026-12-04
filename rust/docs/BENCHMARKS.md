# RustStream Benchmarks

Measured on Windows x86_64 (`cargo build --manifest-path rust/Cargo.toml -p ruststream-cli --release`).

## Measurements

| Metric | RustStream (CLI Release) | CloudStream (Baseline) | Notes |
|---|---|---|---|
| Binary / Install Size | **15.99 MiB** (16,762,880 B) | *TBD (measure on same device)* | Includes `wasmtime` JIT + `rustls` + `hickory-resolver` |
| Cold Start (`providers`) | **1230 ms** (first run) / **~25 ms** (warm) | *TBD (measure on same device)* | Process launch + `HttpClient` + `ApiHolder` init |
| Home Page (`home`, mock) | **25.4 ms** | *TBD (measure on same device)* | Process start + `MockProvider::get_main_page` |
| Search (`search "test"`, mock) | **25.6 ms** | *TBD (measure on same device)* | Process start + `MockProvider::search` |
| WASM Plugin Load (`SampleWasmProvider.wasm`) | **48.0 ms** (81.3 KiB `.wasm`) | *N/A* | Cranelift compile + `rs_abi_version` + `rs_info` |
| Idle RAM | *TBD (desktop Tauri shell)* | *TBD (measure on same device)* | Pending Tauri desktop build outside sandbox |

## Reproducing

```powershell
cargo build --manifest-path rust/Cargo.toml -p ruststream-cli --release
$bin = "rust/target/release/ruststream-cli.exe"
(Get-Item $bin).Length
Measure-Command { & $bin providers | Out-Null }
Measure-Command { & $bin home | Out-Null }
Measure-Command { & $bin search "test" | Out-Null }
Measure-Command { & $bin plugin test rust/extensions/SampleWasmProvider.wasm | Out-Null }
```

CI enforces a binary size budget (`<= 30 MiB`) and latency regression check in [`.github/workflows/rust-ci.yml`](../../.github/workflows/rust-ci.yml).
