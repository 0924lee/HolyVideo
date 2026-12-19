[简体中文](../../../README.md) · [繁體中文](../zh-Hant/README.md) · [日本語](../ja/README.md) · [한국어](../ko/README.md) · [English](README.md) · [Español](../es/README.md) · [Русский](../ru/README.md) · [العربية](../ar/README.md)

<p align="center">
  <img src="../../../assets/readme/hero.svg" width="100%" alt="HolyVideo — an Android catalog player that turns X, Telegram, PikPak, local files and plugin sources into one vertical feed">
</p>

<p align="center"><strong>A thoroughly personal Android catalog player: turn your own catalogs and site sources into one smooth vertical feed.</strong></p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/UI-Compose%20%2B%20Miuix-3482FF?style=flat-square" alt="Compose + Miuix">
  <img src="https://img.shields.io/badge/inside-LeePark%20%2F%20Flutter-46B4E7?style=flat-square&logo=flutter&logoColor=white" alt="LeePark / Flutter">
  <img src="https://img.shields.io/badge/license-GPL--3.0-2EA44F?style=flat-square" alt="GPL-3.0">
</p>

> **The boring but necessary bit first**: this project is for adults only, and only where local law allows it. The repo hosts no videos, images, comics, or novels, and ships no API keys, cookies, or mp4s; everything comes from catalogs and sources you import yourself. HolyVideo is not affiliated with X, Telegram, PikPak, TikTok, or any content site.

## What it does

HolyVideo fits three jobs into one Android app:

- **Play**: turn imported vertical videos into a one-item-per-screen feed and swipe up and down. Speed controls, loop, auto-next, hold for 2× speed, play-on-scroll, and resume position are all there. Landscape videos fit neatly with black bars when held upright, with nobody stretched into a pancake.
- **Collect**: the Resources tab manages multiple catalogs — update, rename, remove, batch-process, play — from X, Telegram, PikPak, local Markdown / CSV / JSON, subscription lists, website sources, and plugin sources.
- **Connect**: **Secret Base** in the top-right menu on Resources opens the bundled LeePark, a Flutter multi-source client for manga, video, novels, audio, little browser games, and site plugins.

## Supported sources

- **X / Twitter**: enter a username or profile link and paste your own cookies. Only `auth_token` and `ct0` are kept, and the login state stays encrypted on-device. Catalogs store metadata and direct links, not videos; regenerate the catalog when those short-lived links expire.
- **Telegram**: official TDLib with your own `api_id`, `api_hash`, and account. Catalogs only store channel and message IDs and fetch data at playback time; a new device needs a fresh login.
- **PikPak**: needs your own account login and stores only file IDs, fetching addresses when you press play. The API is unofficial — enjoy it while it behaves.
- **Local files**: Markdown, CSV, and JSON (UTF-8 with BOM first, GB18030 as fallback). JSON understands `best_mp4_url`, `preview_image_url`, `variants`, and friends. Markdown / CSV carry no mp4s themselves, so post IDs are matched against imported JSON files.
- **Subscriptions / website sources / plugins**: paste JSON, a share code, an HTTPS manifest, or a plugin source URL, confirm, and it lands on Resources. Install only sources you trust — scripts can reach the network and read login info for their own site.

## First launch

A fresh library is empty. That's not a missing piece of packaging; it's a fill-in-the-blank exercise:

1. Open **Resources → top-right menu → Resource import** and import or generate a catalog from a source.
2. Head back to **Play** and swipe; quality options only list addresses already in the catalog.
3. For site browsing, manga, novels, or plugins, open **Resources → top-right menu → Secret Base**.

Upgrades only clear the sample catalog if it is still untouched; anything you imported, generated, renamed, or updated stays put.

## Secret Base: the other tenant in the APK

**Secret Base** on Resources is the bundled LeePark. It is a plugin-driven multi-source client written in Flutter, living inside the Compose + Miuix shell of HolyVideo:

<p align="center">
  <img src="../../../assets/readme/secret-base.svg" width="100%" alt="The HolyVideo host (Compose + Miuix) opens LeePark (Flutter) in its separate :leepark process through the Secret Base menu entry on Resources">
</p>

LeePark runs in its own `:leepark` process so it never fights the main player for decoders. It handles site homepages, details, search, filters, subscriptions, manga, video, novels, audio, and little games — what actually works depends on the site scripts or plugins you install. Its interface follows the host's light/dark mode, Monet colors, blur, and liquid glass, and site management includes handy bits like choosing which plugins to update and restoring built-in sites. More in the [LeePark development notes](../../../leepark/docs/DEVELOPMENT.md).

## Looks

The host is Compose + Miuix: light/dark themes, Android 12+ Monet colors, Android 13+ background blur and liquid glass, a mini or fixed bottom bar, and custom background images. When frames get tight or the system asks to remove animations, it dials effects back instead of cooking the phone. The host UI is Simplified Chinese; bundled LeePark and this README set speak eight languages (Simplified/Traditional Chinese, English, Japanese, Korean, Spanish, Russian, Arabic).

## Build

Current development build: **1.7.261** (versionCode `286`), `minSdk 26`, and only `arm64-v8a` by default. It is not on any app store and there is no one-tap Release download; build it yourself or get a test build from someone you trust.

Prerequisites: Android SDK (`compileSdk 37.2`, `targetSdk 36`) and JDK 17+; Flutter 3.50.x (Dart 3.14+) and Python 3; Rust / Cargo, Android NDK, and `bash` (use Git Bash or WSL on Windows).

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export FLUTTER_ROOT="$HOME/flutter"   # point this at your Flutter SDK
./gradlew :app:assembleDebug
```

The APK lands at `app/build/outputs/apk/debug/app-debug.apk`. For a non-debuggable test build, run `./gradlew :app:assembleNodebug` (signed with the official debug key — don't ship it to a store). For a real release, use `:app:assembleRelease` and sort out signing yourself. Keep `local.properties` and keys out of git; the repo has no API keys either. If the build can't find Flutter or the AAR, check `FLUTTER_ROOT` and `ANDROID_HOME`, and on Windows run Gradle from Git Bash or WSL.

## FAQ

**Videos spin forever / say "no direct link"?**
Check your network and proxy first, then whether the catalog's direct link has expired. X links are short-lived — refresh the catalog. For site sources, open Secret Base and see if the plugin has an update.

**Why is Resources empty?**
Fresh installs start empty. Go to **Resources → top-right menu → Resource import** to generate or import a catalog. Telegram, PikPak, and X all need your own account or keys.

**Can it download videos?**
The X / Telegram / PikPak route is about catalogs and metadata and doesn't download by default. If a LeePark plugin supports downloads or offline reading, that's a separate ability; whether it works depends on the site script.

**Why is there a Flutter app inside my APK?**
Because Secret Base is LeePark. The host handles catalogs and playback; the Flutter annex handles sites and plugins. The downside is a chunkier APK, the upside is updating site features without recooking the whole host.

## Disclaimer and license

- Adults only, and only where local law allows. You decide whether the content is right for you and whether you're allowed to watch it.
- Only import or generate content you have the right to access, and follow the target platform's terms. Don't treat this as a magic key to bypass paywalls or the law.
- Content comes from third-party sites or catalogs and scripts you import. The repo hosts no media files or keys and takes no responsibility for third-party content, availability, or safety.
- No affiliation or partnership with X, Telegram, PikPak, TikTok, or any content site; trademarks and content belong to their respective owners.
- Provided under [GPLv3](../../../LICENSE), with linking exceptions for OpenSSL and the Google Play services libraries (see LICENSE for details). No guarantee you'll find what you're in the mood for, and no guarantee any site will still behave tomorrow. Found a bug? Open an [issue](https://github.com/0924lee/HolyVideo/issues) with the version and reproduction steps; fixed it yourself? Send a [PR](https://github.com/0924lee/HolyVideo/pulls).

## Acknowledgements

Thanks to the https://github.com/twobirdsfly/Hentai-Park project and the https://github.com/zxsos/HGhubX project for their efforts (it feels like a stitched-together monster, but it also has its own optimizations and innovations).

<p align="center">
  <img src="../../../assets/readme/thanks.svg" width="100%" alt="Acknowledgements diagram: HolyVideo thanks the Hentai-Park and HGhubX projects for their work and inspiration">
</p>

Changelog: [docs/CHANGELOG.md](../../../docs/CHANGELOG.md)

Copyright (c) 2026 [0924lee](https://github.com/0924lee)
