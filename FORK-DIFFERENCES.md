# CloudStream — Aapke Fork vs Upstream (Latest)

**Compare kiya gaya:**
- Aapka code: branch `arena/45dac680-cloudcache`, commit `284f4e6` ("Clean up settings and library navigation")
- Upstream latest: `recloudstream/cloudstream` → `master` = `4e4ab08` ("Added auto skip intro/outro"), 9 Dec 2026
- Cross-check: upstream tag `v4.9.1`

**Numbers:** 42 files mein difference (39 modified, 3 new). Kul ~285 lines added, ~730 lines removed.
Aapka tree kisi bhi upstream commit se exactly match nahi karta — matlab changes ekसाथ cherry-pick/cleanup ke through aaye hain, ek plain upstream snapshot nahi hai.

---

## 1. Branding / Identity — kuch nahi badla

| Cheez | Aapka fork | Upstream |
|---|---|---|
| App ka naam | CloudStream (debug: "CloudStream Debug", prerelease: "CloudStream Beta") | Same |
| applicationId | `com.lagradost.cloudstream3` | Same |
| Version | 4.9.1 / code 68 | Same |
| Icon, splash, logo | Same | Same |

⚠️ Iska matlab: aapka APK original CloudStream jaisa hi dikhta hai aur same package id use karta hai — original app ke saath install nahi hoga (override karega), aur public distribute karna trademark/report ka risk hai.

---

## 2. Build & CI

| # | File | Kya badla |
|---|---|---|
| 2.1 | `app/build.gradle.kts` | `ndk { abiFilters += "arm64-v8a" }` — APK sirf arm64 devices ke liye (size kam, purane 32-bit phone pe install nahi hoga) |
| 2.2 | `.github/workflows/build_arm64_apk.yml` **(naya)** | Naya CI workflow jo `:app:assemblePrereleaseDebug` build karta hai, artifact `cloudstream-arm64-prerelease-debug`. Trigger: **sirf `arena/0fe88b86-cloudcache` branch** + manual |

Baaki gradle/versions/Kotlin setup upstream jaisa hi hai.

---

## 3. Features JO HATA DIYE (upstream mein hain, aapke mein nahi)

| # | Feature | Kaunsi files |
|---|---|---|
| 3.1 | **Random button / Random homepage** — "Random" provider, home ka Random FAB, library ka Random FAB, TV ke random buttons, `random_button_key` setting | `APIRepository.kt`, `HomeFragment.kt`, `HomeViewModel.kt`, `LibraryFragment.kt`, `fragment_home.xml`, `fragment_home_tv.xml`, `fragment_library.xml`, `fragment_library_tv.xml`, `settings_ui.xml` |
| 3.2 | **Home pe "Switch account" button** (phone + TV) | `fragment_home.xml`, `fragment_home_tv.xml` |
| 3.3 | **Settings ke top pe account profile card** (avatar + naam + switch) | `SettingsFragmentScreen.kt` |
| 3.4 | **"Show logcat" viewer** (Updates settings mein) | `SettingsUpdatesScreen.kt`, `settings_updates.xml`, `donottranslate-strings.xml` |
| 3.5 | **"Redo setup process"** (Updates settings mein) | `SettingsUpdatesScreen.kt`, `settings_updates.xml`, `donottranslate-strings.xml` |
| 3.6 | ~60 **app languages** (Afrikaans se Korean tak) | `SettingsGeneral.kt` → sirf **English + हिन्दी** bachi hain |

Note: `settings_ui.xml` (legacy) aur `settings_updates.xml` mein bhi logcat/redo ke entries hata di gayi hain — matlab ye purane preference system se bhi gayab hain.

---

## 4. Features JO NAYE JODE (aapke mein hain, upstream mein nahi)

| # | Feature | Detail | Files |
|---|---|---|---|
| 4.1 | **Popup blocker** | Naya setting "Block pop-up windows" (default **ON**). WebView mein `onCreateWindow` block, `javaScriptCanOpenWindowsAutomatically=false`, multi-window off | `WebviewFragment.kt`, `SettingsUpdatesScreen.kt`, `DevicePreferenceStore.kt`, `strings.xml` |
| 4.2 | **Alag Downloads settings screen** | Downloads (path, parallel downloads, connections, battery) General se nikal ke apna screen + nav destination/action | `SettingsDownloads2.kt` **(naya)**, `SettingsDownloadsScreen.kt` **(naya)**, `mobile_navigation.xml`, `SettingsFragmentScreen.kt` |
| 4.3 | **Player "Defaults" group** | Preferred **audio language** + preferred **video quality (WiFi)** + **(Mobile data)** settings, Compose UI mein | `SettingsPlayerScreen.kt`, `strings.xml` |
| 4.4 | **Account-wise audio language** | Pehle ek account ki audio language doosre account mein leak hoti thi — ab account-scoped + language matching (IETF normalize, hi/`hin` jaise variants) | `CS3IPlayer.kt`, `GeneratorPlayer.kt` |
| 4.5 | **Subtitles auto-select by default band** | Default `"en"` → `"None"`. Download kiye subs bhi auto-select nahi honge | `SubtitlesFragment.kt`, `SubtitlesScreen.kt`, `GeneratorPlayer.kt` |
| 4.6 | **Language sirf en/hi** | Baaki sabhi locale `en` pe force. `app_locale` default bhi `"en"` | `CommonActivity.kt`, `SettingsGeneral.kt`, `DevicePreferenceStore.kt` |
| 4.7 | **Default theme = System** | Pehle `AmoledLight`. Android 9 aur neeche bhi "System" option allowed (upstream hide karta hai) | `ColorPreference.kt`, `CommonActivity.kt` (x2), `DevicePreferenceStore.kt`, `SettingsUI.kt` |
| 4.8 | **Setup flow redesign** | (a) Plugins na ho to bhi extensions pe redirect nahi, seedha provider-languages. (b) Phone layout chunne par `SETUP_RETURN_TO_LANGUAGE_KEY` set hoke recreate + wapas language screen | `SetupFragmentLanguage.kt`, `SetupFragmentLayout.kt`, `MainActivity.kt` |
| 4.9 | **Library phone layout** | `library_tab_layout` (TabLayout) add kiya, recycler ka `paddingBottom=40dp` hataya (extra gap gaya) | `fragment_library.xml` |

---

## 5. Behaviour / default-value changes

| # | Kya | Pehle (upstream) | Ab (aapka) |
|---|---|---|---|
| 5.1 | Default media types | NSFW chhod ke **saare** TvType | Sirf **Movie, TvSeries, Live** — (WebSeries, Anime, Cartoon, Documentary, AsianDrama, Torrent, Others default OFF). 6 jagah: `DevicePreferenceStore`, `AppContextUtils`, `SearchFragment`, `SettingsProviders`, `CS3IPlayer`, `SetupFragmentMedia` |
| 5.2 | Video quality pref read | `PreferenceManager` se seedha | Naye `AppSettings.player.videoQualityWifi/Mobile`; value `0` = Auto treat |
| 5.3 | ExoPlayer text renderer | ON | `setTrackTypeDisabled(TRACK_TYPE_TEXT, true)` — built-in subtitle renderer band, sirf custom decoder chalta hai |
| 5.4 | Search bar mic icon | Left side, 25dp | Right side (filter ke baad), 40dp; search box `match_parent` → `0dp weight=1` |
| 5.5 | General settings subtitle list | Downloads, Bypass, Links | Sirf Bypass (downloads alag screen, links hata diya) |

---

## 6. Upstream ne baad mein jo sudhaar kiye (aapke fork mein nahi hain)

Aapka code upstream se ~25 commits peeche hai. Fork ke base ke baad upstream mein aaye important fixes/features:

- **Auto skip intro/outro** (naya feature)
- **CloudflareKiller deadlock fix** (parallel requests — bade bug fix)
- **LiveHelper memory leak fix** + do aur memory leak fixes
- **Subtitle search crash fix** (sync id number na ho to crash)
- **Malformed `cloudstreamplayer` link crash fix**
- **"NSFW setting" wapas add** (galti se hat gaya tha)
- **Tunneled playback** setting
- **Software decoding options** redesign (samajhna aasan)
- Naye players: **Nova**, **Kodi**; **HW+** decoder
- Kuch **strings.xml** / translations update

---

## 7. Sabse bada "mukhya" difference — ek line mein

> Aapka APK = **CloudStream 4.9.1 (arm64-only debug build)** jismein: sirf English+Hindi UI, Random button hataya, account switcher home se hataya, logcat & redo-setup hataye, popup blocker + alag Downloads screen + player defaults (audio language / video quality) jode, subtitles auto-select default OFF, media types default sirf Movie/TV/Live, theme default System, library phone tab layout sudhara — aur upstream ke 25 naye commits/fixes abhi tak nahi liye.

---

## 8. Aage kya kar sakte hain (aap bolo, main karunga)

1. Rebranding: app naam + package id + icon badalna (publish karne layak)
2. Upstream ke latest 25 commits merge karna (auto skip intro/outro, memory leak fixes, Nova/Kodi, tunneled playback)
3. Random button / account switcher / logcat wapas laana
4. Sirf Hindi (ya aur languages) support, default media types badalna
5. Koi bhi setting ka default flip karna (popup block, subtitle auto-select, theme)
