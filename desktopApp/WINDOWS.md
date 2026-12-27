# CloudStream Desktop for Windows

CloudStream Desktop is built with Kotlin Multiplatform and Compose Multiplatform (`:desktopApp`, `:shared`, and `:library`).

## Features

- **Home & Discovery**: Built-in TMDB Discovery catalog plus any loaded JVM-compatible CloudStream plugin. Features a compact featured item row, Continue Watching strip, and mouse-friendly horizontal carousels.
- **Search**: Multi-provider search (`Ctrl+K` / `Ctrl+F`) with recent search history, provider filters, and media type filters.
- **Details & Episode Tracking**: Full metadata, genres, rating, duration, content rating, seasons and episodes with watched checkboxes, cast row, recommendations, trailer links, and stream/link extraction.
- **Library & History**: Persistent watchlist (`Watching`, `Plan to Watch`, `Completed`, `On Hold`, `Dropped`, `Favorites`), watch history, search, and sorting.
- **Downloads**: Concurrent direct HTTP(S) and HLS (`.m3u8`) downloads with live progress, speed, cancel/retry, and Windows Explorer reveal.
- **Streams & IPTV**: Play any direct stream URL with optional `Referer`, `User-Agent`, and subtitle file, or import and browse M3U/M3U8 playlists.
- **Extensions**: Powered by `:shared`'s `ExtensionsViewModel2`. Supports CloudStream repository URLs (`repo.json`, `cloudstreamrepo://`, `https://cs.repo/?`, shortcodes), jsDelivr proxy, SHA verification, and local `.jar`/`.cs3` import.
  - Note: JVM-compiled plugins (`.jar` / `.cs3` with `.class` bytecode) load directly via `URLClassLoader`. Android-only `.cs3` extensions containing Dalvik `classes.dex` bytecode are detected and labeled clearly.
- **External Player Integration**: Auto-detects `MPV`, `VLC`, `PotPlayer`, `MPC-HC`, and `FFplay` on Windows, Linux, and macOS, passing headers, subtitles, title, and resume position, with copyable `mpv` commands and custom executable/argument templates.
- **Settings & Backup**: Uses CloudStream's Mihon preference widgets with persistent storage in `%APPDATA%\CloudStream\preferences.properties`, all CloudStream themes and accent colors, and full JSON backup export/import.

## Keyboard Shortcuts

| Shortcut | Action |
|---|---|
| `Ctrl+K` or `Ctrl+F` | Focus Search |
| `Ctrl+1` – `Ctrl+6` | Switch between Home, Search, Library, Downloads, Streams, Extensions |
| `Ctrl+R` | Refresh Home feed |
| `Esc` | Go back from Details |

## Building on Windows

Requirements: JDK 21 (Temurin recommended). WiX Toolset is downloaded automatically by Compose Desktop for `.msi` / `.exe` packaging.

```powershell
# Run the desktop app directly
.\gradlew.bat :desktopApp:run

# Run unit tests
.\gradlew.bat :desktopApp:jvmTest

# Build Windows MSI installer
.\gradlew.bat :desktopApp:packageMsi

# Build Windows EXE installer
.\gradlew.bat :desktopApp:packageExe

# Build portable app folder (no installer required)
.\gradlew.bat :desktopApp:createDistributable
```

Outputs are written to `desktopApp\build\compose\binaries\main\`.

## GitHub Actions

Push a `desktop-v*` tag or manually trigger the **Build Windows Desktop App** workflow (`.github/workflows/desktop-windows.yml`) to generate signed/unsigned `.msi`, `.exe`, and portable `.zip` artifacts on `windows-latest`.

## Data Locations on Windows

- **Settings, Library, Repositories, Playlists, Plugins**: `%APPDATA%\CloudStream\`
- **Image Cache**: `%LOCALAPPDATA%\CloudStream\Cache\images\`
- **Default Downloads**: `%USERPROFILE%\Videos\CloudStream\`
