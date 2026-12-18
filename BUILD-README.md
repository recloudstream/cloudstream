# CloudCache — build your own APK

Ye source code hai. APK banane ke 2 tarike hain.

## Tarika 1 (aasaan, phone/laptop pe kuch install nahi karna)

1. [github.com](https://github.com) pe naya **empty private repo** banao.
2. Is zip ka saara content us repo mein upload karo (root pe `app/`, `gradle/`, `.github/` dikhna chahiye).
3. Repo → **Actions** tab → "Clean arm64 release APK" → **Run workflow**.
4. ~8 minute baad **Releases** mein `Ankit-start-build-<N>.apk` mil jayega.

Workflow khud ek throwaway signing key banata hai, isliye keystore ki zaroorat nahi.
Signing key apni rakhni ho to repo secrets mein `SIGNING_STORE_FILE`, `SIGNING_STORE_PASSWORD`,
`SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD` daal do.

## Tarika 2 (local, Android Studio)

```bash
# JDK 17 + Android SDK chahiye
./gradlew :app:assembleStableRelease
# output: app/build/outputs/apk/stable/release/*.apk
```

Release build signed nahi hota jab tak keystore na ho; CI workflow reference ke liye dekho:
`.github/workflows/build_clean_release.yml`.

## Kya-kya is build mein hai

- **arm64-v8a only**, clean release (non-debuggable), R8 minify + resource shrink
- **Launcher identity: Netflix** (Netflix "N" splash animation, Netflix icon + name)
  - Settings → Layout → **App Identity** se `CloudCache` pe wapas switch kar sakte ho
- Sirf **Hindi + English** locales (baaki 62 languages hata diye — size ke liye)
- Subtitles **default me off** (Settings → Player → Defaults → "Subtitles on by default")
- Chromecast hai, Chromecast-subtitles setting hataayi
- Downloads Settings → General ke upar; bottom nav se Downloads tab hataaya
- APK installer + periodic backup hataaye
- Account & Security sirf 2 items

## Isme kya nahi hai

AryanMir15/cloudcache ke bade features (Browse/TMDB, Weekly Schedule, Anime4K upscaler,
Cache management) **port nahi kiye** — wo us fork ki 148/228 files ko chhoote hain aur
seedha merge karne se build toot jata. Sirf uska **Netflix identity** system liya gaya hai.
