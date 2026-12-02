# RustStream Master Rewrite Roadmap

> **Context:** Full rewrite of CloudStream (`app`, `library`, `shared`, `desktopApp` — ~523 Kotlin/Java files) into Rust, targeting **Desktop (Windows, Linux, macOS)** and **Android (Phone & TV)**.

## Architecture Overview

- **Core & Logic (100% Rust):** Multi-crate Cargo workspace (`crates/*`) using `tokio`, `serde`, `reqwest` + `rustls`, `sqlx`/`rusqlite`, `scraper`, and `wasmtime`/`extism`.
- **UI & Platform Shell (Tauri v2):** Single Rust backend (`src-tauri`) with MVI state management driving both Desktop windows and Android (Phone + TV) via Tauri v2 mobile targets, plus platform-native media playback (`libmpv` on Desktop, ExoPlayer/Media3 plugin on Android).
- **Pre-requisite on host:** Install Rust toolchain (`rustup` + `cargo` >= 1.80) and for Android targets: Android SDK/NDK + `cargo-ndk`.

## Subsystem Plan Breakdown

Each subsystem has its own independent implementation plan producing working, testable software:

| Phase | Plan File | Rust Crates / Targets | CloudStream Parity Scope |
| :--- | :--- | :--- | :--- |
| **1** | [2026-12-02-phase1-core-workspace-and-domain.md](./2026-12-02-phase1-core-workspace-and-domain.md) | `ruststream-core`, `ruststream-http`, `ruststream-cli` | `MainAPI`, `ExtractorApi`, `APIHolder`, `TvType`, `SearchResponse`, `LoadResponse`, `ExtractorLink`, `SubtitleFile`, DoH/Cookies/Retry HTTP, URL/HTML/JSON utils, headless CLI runner |
| **2** | `phase2-storage-and-settings.md` *(next)* | `ruststream-storage` | SQLite persistence for Bookmarks, Watch History, Resume Positions, Downloads metadata, Preferences/Settings, Account credentials, Backup/Restore JSON (`BackupAPI`) |
| **3** | `phase3-plugin-runtime.md` | `ruststream-plugins` | Extension repo manifest fetching, plugin install/update/uninstall, sandboxed WASM/Extism guest ABI for providers & extractors (plus optional `.cs3` JVM bridge evaluation) |
| **4** | `phase4-extractors-and-subtitles.md` | `ruststream-extractors`, `ruststream-subtitles` | Port of 112 built-in `ExtractorApi` implementations; `SubtitleAPI` for OpenSubtitles, SubDL, SubSource, Addic7ed; SRT/VTT/ASS parser & style config |
| **5** | `phase5-sync-and-accounts.md` | `ruststream-sync` | `AuthAPI` / `SyncAPI` OAuth2 PKCE + token refresh + AniList, MAL, Simkl, Kitsu, LocalList, Nginx/WebDAV |
| **6** | `phase6-player-downloads-cast.md` | `ruststream-player`, `ruststream-downloads`, `ruststream-cast` | `libmpv` desktop wrapper, Android Media3/ExoPlayer Tauri plugin, local HTTP stream/subtitle proxy, multi-segment HLS/MP4 download queue, mDNS + CastV2/DLNA |
| **7** | `phase7-tauri-ui-desktop-android.md` | `src-tauri`, `ui/` | MVI state store in Rust, Home, Search, QuickSearch, Result/Episodes, Player OSD, Library, Downloads, Extensions, Settings, Android TV D-Pad & Leanback layout |

## Key Design Decisions

1. **Tauri v2 for Desktop + Android:** Avoids maintaining two separate UI codebases while keeping all business logic, scraping, networking, storage, and state in Rust.
2. **Sandboxed WASM Plugins (`extism` / `wasmtime`):** Replaces Android `DexClassLoader` `.cs3` bytecode so extensions run safely on Windows, Linux, macOS, and Android from a single `.wasm` artifact.
3. **Platform-Native Video Backends behind a Rust `PlayerBackend` trait:** `libmpv` on Desktop (full ASS/SSA, MKV, HLS, hardware decode) and Android `Media3`/`ExoPlayer` via a Tauri mobile plugin.
