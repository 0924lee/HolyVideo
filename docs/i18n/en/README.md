[简体中文](../../../README.md) · [繁體中文](../zh-Hant/README.md) · [日本語](../ja/README.md) · [한국어](../ko/README.md) · [English](README.md) · [Español](../es/README.md) · [Русский](../ru/README.md) · [العربية](../ar/README.md)

<h1 align="center">HolyVideo</h1>

<p align="center">
  <img src="../../../design/icon/foreground-master.png" width="96" alt="HolyVideo icon">
</p>

<p align="center"><strong>A thoroughly personal Android catalog player: Compose on the outside, a Flutter tenant living on the inside.</strong></p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/UI-Compose%20%2B%20Miuix-3482FF?style=flat-square" alt="Compose + Miuix">
  <img src="https://img.shields.io/badge/inside-LeePark%20%2F%20Flutter-46B4E7?style=flat-square&logo=flutter&logoColor=white" alt="LeePark / Flutter inside">
  <img src="https://img.shields.io/badge/license-MIT-green?style=flat-square" alt="MIT">
</p>

> **The boring but necessary bit first**: this project is for adults only, and only where local law says it's fine. Whatever you import or generate, you're responsible for having the right to view it, for not upsetting the site's terms, and for not upsetting your local authorities either. The repo hosts no videos, images, comics or novels, and ships no API keys, cookies or mp4s. HolyVideo is not affiliated with X, Telegram, PikPak, TikTok or any of the content sites it happens to visit—unless you count the occasional mutual resentment caused by captchas and dead links.

## What is this thing?

Plain version: HolyVideo is a self-hosted-in-spirit Android client with exactly three tabs: **Play**, **Resources**, and **Settings**.

- **Play**: scroll through your imported vertical videos, one per screen, swipe up and down. Landscape videos shrink to fit with black bars when you're holding the phone upright, so nobody gets stretched into a pancake.
- **Resources**: the catalog warehouse. X, Telegram, PikPak, local Markdown/CSV/JSON files, subscription feeds, website sources and plugin sources all check in here. Update, rename, remove, play, and batch-process things when you're feeling ambitious.
- **Settings**: speed, loop, auto-next, hold for 2× speed, autoplay when scrolled into view, resume position, cache limit, themes, and a pile of toggles to keep your twitchy thumbs busy.

There's also a **"Secret Base"** tucked into the top-right menu on the Resources page. It opens the bundled LeePark—a Flutter-based multi-source client. How much manga, video, novels, audio and little browser games you get depends entirely on which source scripts or plugins you install. Site management, search, subscriptions, translation and content filtering live there too. So the APK is basically a Compose landlord renting out a room to a Flutter tenant; so far they haven't killed each other.

> Current development build is **1.7.256** (versionCode `281`), `minSdk 26`, and it only builds `arm64-v8a` by default. It's not on any app store, and there's no official Release binary waiting for a single tap. Build it yourself or get a test build from someone you trust. For the full wall of version notes, see [docs/CHANGELOG.md](../../../docs/CHANGELOG.md)—it grumbles even more than this file.

## What can it actually do?

| Thing | What that means in human |
| --- | --- |
| X catalogs | Enter usernames or profile links, paste your own cookies, and it only keeps `auth_token` and `ct0`; the login state stays encrypted on-device. Catalogs hold metadata and direct links, not videos. When those links expire, regenerate them—don't hold a grudge match with X's CDN. |
| Telegram catalogs | Official TDLib with your own `api_id`, `api_hash` and account. The catalog only stores channel and message IDs and fetches data at playback time. New device, fresh login; TDLib doesn't do face recognition. |
| PikPak catalogs | Unofficial API. The catalog stores file IDs and fetches addresses when you press play; login state is encrypted locally too. If the API throws a tantrum, check for dependency updates. Treat it as a borrow-it-while-it-works arrangement. |
| Local file import | Markdown, CSV and JSON are welcome. It tries UTF-8 (BOM included), then falls back to GB18030. JSON understands `best_mp4_url`, `preview_image_url`, `variants` and friends. Markdown/CSV don't carry mp4s, so it matches post IDs against JSON you imported earlier or in the same batch; if nothing matches, it honestly says "no direct link yet." |
| Subscriptions / site sources | Paste JSON, a share code, an HTTPS manifest or a plugin source URL, confirm, and it lands on the Resources page. If the source isn't spelled out clearly, think twice; mystery scripts are not a food group. |
| Playback | Vertical swipe feed, one item per screen; landscape videos letterboxed properly; loop current, auto-next, hold for 2× speed, play-on-scroll, resume position, prefetch next, X player warm-up. Under the hood it's [GSYVideoPlayer](https://github.com/CarGuo/GSYVideoPlayer) 14.1.0 (Media3 / ExoPlayer). |
| Secret Base (LeePark) | A plugin-driven multi-source client: site home, details, search, filters, subscriptions, manga, video, novels, audio and games—what works depends on the site scripts. Docs live in [LeePark's development notes](../../../leepark/docs/DEVELOPMENT.md). Its UI follows the host's light/dark mode, Monet colors, blur and liquid glass, and it runs in its own `:leepark` process so it doesn't wrestle the main player for decoders. |
| Looks | Host UI is Compose + Miuix 0.9.5-rc06: light/dark themes, Android 12+ Monet colors, Android 13+ background blur and liquid glass, mini or fixed bottom bar, custom background image. When frames get tight or the system says "remove animations," it dials things back instead of cooking your phone for beauty. |
| Languages | The host UI is Simplified Chinese. The bundled LeePark speaks eight languages (Simplified/Traditional Chinese, English, Japanese, Korean, Spanish, Russian, Arabic), and this README set covers the same eight. |

## Where it gets stuff (and each source's personality)

- **X / Twitter**: good for short videos and pictures. Direct links expire; regenerate or refresh the catalog to get new ones. It only stores catalog info, not video files.
- **Telegram**: needs your own API credentials and login. Catalogs store channel and message IDs and fetch data on playback. New device means logging in again—don't expect it to remember your phone number.
- **PikPak**: needs your own account login and only stores file IDs. Unofficial API; enjoy it while it behaves.
- **Local files**: good for catalogs exported elsewhere. JSON carries direct links; Markdown/CSV lean on an imported JSON to match against.
- **Website sources / subscriptions / plugins**: all come from sources you import yourself. Scripts don't grow on trees—don't install every link you see. If something doesn't work, check whether the source author has updated it.

The library is empty on first launch. That's not a bug; it's a fill-in-the-blank exercise. Head to **Resources → top-right menu → Import** and generate or import a catalog. Upgrades only clear the sample catalog if it's still untouched; anything you imported, generated, renamed or updated sticks around.

## Building this contraption

Gather the usual suspects:

- Android Studio / Android SDK (`compileSdk 37.2`, `targetSdk 36`), JDK 17 or newer
- Flutter 3.50.x (Dart ≥ 3.14.0) for the LeePark module, findable via `FLUTTER_ROOT` or `PATH`
- Python 3 (the Flutter module script uses it to slap a small WebView patch on things)
- Rust / Cargo, Android NDK, and `bash`: `cms-tls` and QuickJS are built locally during the build. On Windows, use Git Bash or WSL; don't fistfight `cmd`
- A working network and enough patience for the first build. Gradle will also build the LeePark AAR, `cms-tls` and QuickJS on the first run; a cup of instant noodles probably won't be enough

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export FLUTTER_ROOT="$HOME/flutter"   # point this at your Flutter SDK
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

The APK lands at `app/build/outputs/apk/debug/app-debug.apk`. For a non-debuggable test build, run `./gradlew :app:assembleNodebug` (signed with the official debug key—don't ship it to a store). For an actual release build, use `:app:assembleRelease` and sort out signing yourself. `local.properties` stays out of git; don't stuff keys in it either—the repo truly has no API keys, so you can put the magnifying glass away.

Opening the repo root in Android Studio works too. Gradle treats the `:leepark` AARs as part of a local Maven repo; if it complains about missing artifacts, check `FLUTTER_ROOT` and `ANDROID_HOME`, or run the command line once to let it fill its cache.

## When things go sideways

**Videos spin forever / say "no direct link"?**
Check your network and proxy first, then check whether that direct link has expired. X links are short-lived; refresh the catalog. For site sources, open **Secret Base** and see if the site itself has an update, or wait for the source author to fix it. Site redesigns and script changes break things; HolyVideo isn't secretly on strike.

**Why is the Resources page empty?**
Fresh installs start empty. Go to **Resources → top-right menu → Import** to generate or import a catalog. Telegram, PikPak and X all need your own account or keys; there's no shared account in the repo. The bundled sample catalog gets cleared on upgrade if you never touched it—don't panic.

**Why is there a Flutter app inside my APK?**
Because Secret Base *is* LeePark. It runs in a separate `:leepark` process: the host handles catalogs and playback, LeePark handles sites and plugins. Downside: the APK is not as svelte as a pure Compose demo. Upside: site features can be updated without re-cooking the entire host.

**Can it download videos?**
The X / Telegram / PikPak route is mainly about catalogs and metadata; it doesn't hoard videos in the repo and doesn't download by default. If a LeePark plugin supports downloads or offline reading, that's a separate ability—what you can download and whether it finishes depends on the site script and your free storage.

**A site script wants my login?**
Log in on the actual site as usual; cookies/sessions stay on-device. Don't paste logs, backups or screenshots with account cookies into an issue. And the app won't post comments or danmaku behind your back—if an action needs your confirmation, the UI asks first.

**Build fails finding Flutter or `buildLeeParkAar`?**
Check `flutter --version` shows 3.50.x, `FLUTTER_ROOT` points at the SDK root, and `ANDROID_HOME` points at the Android SDK. On Windows, run Gradle from Git Bash or WSL. If it still sulks, delete `.gradle` and `leepark/.android` and try again; sooner or later either the programmer or the cache has to blink.

## Disclaimer

- Adults only, and only where local law allows. You decide whether the content is right for you and whether you're allowed to watch it.
- Only import or generate content you have the right to access, and follow the target platform's terms. Don't treat this as a magic key to bypass paywalls or the law.
- All content comes from third-party sites or catalogs/scripts you import yourself. The repo hosts no media files or keys and takes no responsibility for third-party content, availability or safety.
- No affiliation or partnership with X, Telegram, PikPak, TikTok or any content site; trademarks and content belong to their respective owners.
- Provided "as is" under MIT. No guarantee you'll find what you're in the mood for, and no guarantee any site will still behave tomorrow. If something breaks, open an issue with the version and reproduction steps—please don't mail us a knife.

## Changelog and license

Changelog: [docs/CHANGELOG.md](../../../docs/CHANGELOG.md)—it rambles even more than version numbers.

License: [MIT](../../../LICENSE). Copyright (c) 2026 [0924lee](https://github.com/0924lee).

## Off-topic

It started as a personal catalog player. Then the catalogs multiplied, the sites got fancier, HolyVideo claimed the Compose shell, and LeePark moved into the Flutter annex. Along the way various AI helpers lent a hand—brilliant right up until they set the compiler on fire, and occasionally able to reduce a build to stunned silence. If it runs today, thank the stars; if it breaks tomorrow, we fix it. Found a bug? Bring logs to [issues](https://github.com/0924lee/HolyVideo/issues). Fixed it yourself? Even better—send a [PR](https://github.com/0924lee/HolyVideo/pulls). If you'd rather not write code, go grab a glass of water; maybe a new build will have fixed it by the time you're back.
