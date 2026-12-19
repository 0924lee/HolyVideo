[简体中文](../../../README.md) · [繁體中文](README.md) · [日本語](../ja/README.md) · [한국어](../ko/README.md) · [English](../en/README.md) · [Español](../es/README.md) · [Русский](../ru/README.md) · [العربية](../ar/README.md)

<p align="center">
  <img src="../../../assets/readme/hero.svg" width="100%" alt="HolyVideo — 把 X、Telegram、PikPak、本地檔案和外掛源匯成一條直式影片流的 Android 目錄播放器">
</p>

<p align="center"><strong>一個很個人的 Android 目錄播放器：把自己的目錄和站點源，刷成一條順手的影片流。</strong></p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/UI-Compose%20%2B%20Miuix-3482FF?style=flat-square" alt="Compose + Miuix">
  <img src="https://img.shields.io/badge/inside-LeePark%20%2F%20Flutter-46B4E7?style=flat-square&logo=flutter&logoColor=white" alt="LeePark / Flutter">
  <img src="https://img.shields.io/badge/license-GPL--3.0-2EA44F?style=flat-square" alt="GPL-3.0">
</p>

> **先把話說前頭**：本專案只適合成年人在當地法律允許的範圍內使用。倉庫不託管影片、圖片、漫畫或小說，也不內建 API 金鑰、Cookie 或 mp4；內容來自你自己匯入的目錄和源。HolyVideo 與 X、Telegram、PikPak、TikTok 以及各路內容站點沒有任何隸屬關係。

## 能做什麼

HolyVideo 把三件事塞進一個 Android 應用：

- **刷**：把你匯入的直式影片排成一條流，一屏一條，上下滑；支援倍速、循環、自動下一條、長按 2 倍速、滑到就播和記住進度。橫式影片直拿時按比例完整顯示，不拉伸。
- **收**：資源頁管理多份目錄——更新、改名、移除、批次處理、播放一條龍——來源包括 X、Telegram、PikPak、本地 Markdown / CSV / JSON、訂閱清單、網站源和外掛源。
- **連**：資源頁右上角選單裡的 **「秘密基地」** 開啟內建的 LeePark（Flutter 多源用戶端），漫畫、影片、小說、音聲、小遊戲和站點外掛都歸它管。

## 支援的來源

- **X / Twitter**：填使用者名稱或主頁連結，貼上自己的 Cookie 後只保留 `auth_token` 與 `ct0`，登入狀態加密留在本機。目錄存中繼資料和直鏈，影片不落盤；直鏈過期就重新產生。
- **Telegram**：官方 TDLib，用你自己的 `api_id`、`api_hash` 和帳號登入。目錄只記頻道和訊息編號，播放時再取資料；換裝置需要重新登入。
- **PikPak**：需要自己的帳號登入，目錄只存檔案編號，播放時再取位址；介面非官方，屬於「且用且珍惜」系列。
- **本地檔案**：支援 Markdown、CSV、JSON（UTF-8，含 BOM；不行再試 GB18030）。JSON 認 `best_mp4_url`、`preview_image_url`、`variants` 等欄位；Markdown / CSV 本身不帶 mp4，會按貼文 ID 和匯入的 JSON 對帳。
- **訂閱 / 網站源 / 外掛源**：貼上 JSON、分享碼、HTTPS 清單或外掛源位址，確認後進入資源頁。只裝你信得過的源——腳本能連網，也能讀它所屬站點的登入資訊。

## 第一次開啟

新裝的資料庫是空的，這不是漏打包，是給你留的填空題：

1. 開啟 **資源 → 右上角選單 → 資源匯入**，選一種來源匯入或產生目錄。
2. 回到 **播放** 上下滑；清晰度只列出目錄裡既有的位址。
3. 想逛站點、看漫畫小說或裝外掛，去 **資源 → 右上角選單 → 秘密基地**。

升級時只清理仍是原樣預裝的範例目錄；你自己匯入、產生、改過名或更新過的目錄會保留。

## 秘密基地：APK 裡的另一位房客

資源頁右上角的 **秘密基地** 就是內建的 LeePark。它是 Flutter 寫的外掛式多源用戶端，外面的 HolyVideo 則是 Compose + Miuix 宿主：

<p align="center">
  <img src="../../../assets/readme/secret-base.svg" width="100%" alt="HolyVideo 宿主（Compose + Miuix）透過資源頁的秘密基地入口連接獨立 :leepark 行程中的 LeePark（Flutter）">
</p>

LeePark 跑在獨立的 `:leepark` 行程裡，和主播放器互不搶解碼器。它負責站點首頁、詳情、搜尋、篩選、訂閱、漫畫、影片、小說、音聲和小遊戲；支援什麼全看你裝了哪些站點腳本或外掛。介面會跟隨宿主同步明暗、Monet 取色、模糊與液態玻璃，站點管理裡也提供了外掛更新自選源、一鍵恢復內建等小工具。更多內容見 [LeePark 開發說明](../../../leepark/docs/DEVELOPMENT.md)。

## 外觀

宿主使用 Compose + Miuix：亮 / 暗主題、Android 12+ Monet 取色、Android 13+ 背景模糊與液態玻璃、迷你或固定底欄、自訂背景圖。效能吃緊或系統要求「移除動畫」時會自動收斂效果；介面是簡體中文，內建 LeePark 和這套 README 支援八種語言（簡繁中文、英文、日文、韓文、西班牙文、俄文、阿拉伯文）。

## 建置

目前開發版 **1.7.261**（versionCode `286`），`minSdk 26`，預設只打 `arm64-v8a`。它沒上架應用程式商店，也沒有現成的 Release 包可點；想用就自己編譯，或者找信得過的人要測試包。

準備：Android SDK（`compileSdk 37.2`、`targetSdk 36`）和 JDK 17+；Flutter 3.50.x（Dart 3.14+）與 Python 3；Rust / Cargo、Android NDK 和 `bash`（Windows 用 Git Bash 或 WSL）。

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export FLUTTER_ROOT="$HOME/flutter"   # 改成你的 Flutter 路徑
./gradlew :app:assembleDebug
```

產物在 `app/build/outputs/apk/debug/app-debug.apk`。不偵錯的測試包跑 `./gradlew :app:assembleNodebug`（用官方 debug 簽章，別當商店版）；正式發布建置是 `:app:assembleRelease`，簽章自己處理。`local.properties` 和金鑰不要提交，倉庫裡也沒有 API 金鑰。建置時找不到 Flutter 或 AAR，先確認 `FLUTTER_ROOT`、`ANDROID_HOME`，Windows 下確保從 Git Bash 或 WSL 執行 Gradle。

## 常見問題

**影片一直轉圈 / 顯示暫無直鏈？**
先看網路和代理，再確認目錄裡的直鏈是不是過期了。X 的直鏈本來就短命，重新整理目錄；站點源去「秘密基地」看看外掛有沒有更新。

**為什麼資源頁是空的？**
新裝預設空，去 **資源 → 右上角選單 → 資源匯入** 產生或匯入一份目錄。Telegram、PikPak、X 都需要你自己的帳號或金鑰。

**能下載影片嗎？**
X / Telegram / PikPak 這條路主要是目錄和中繼資料，不預設下載。LeePark 站點裡如果外掛支援下載或離線閱讀，那是另一套能力，能不能下看站點腳本。

**為什麼 APK 裡還有 Flutter？**
因為秘密基地就是 LeePark。宿主負責目錄和播放，Flutter 側屋負責站點和外掛；副作用是包體積不苗條，好處是站點功能更新不用把宿主整鍋重燉。

## 免責聲明與授權

- 僅限成年人在當地法律允許的範圍內使用；請自行判斷內容是否適合你、你是否有權觀看。
- 只匯入或產生你有權存取的內容，並遵守目標平台的服務條款；別拿它當繞過付費牆或法律限制的萬能鑰匙。
- 內容來自第三方站點或你匯入的目錄與腳本；倉庫不託管媒體檔案或金鑰，也不對第三方內容、可用性、安全性負責。
- 與 X、Telegram、PikPak、TikTok 及任何內容站點無隸屬或合作關係，相關商標與內容歸各自主人。
- 本專案按 [GPLv3](../../../LICENSE) 授權提供，並附有 OpenSSL 與 Google Play 服務函式庫的連結例外（細節見 LICENSE）。不保證你能刷到想刷的內容，也不保證任何站點明天不抽風。發現 bug 歡迎帶著版本號和重現步驟來 [提 issue](https://github.com/0924lee/HolyVideo/issues)，修好了更歡迎直接甩 [PR](https://github.com/0924lee/HolyVideo/pulls)。

## 致謝

感謝https://github.com/twobirdsfly/Hentai-Park項目和https://github.com/zxsos/HGhubX項目的付出（感覺像個縫合怪，不過也有自己的優化和創新）

<p align="center">
  <img src="../../../assets/readme/thanks.svg" width="100%" alt="致謝圖：HolyVideo 感謝 Hentai-Park 與 HGhubX 兩個專案的付出、啟發與參考">
</p>

更新記錄：[docs/CHANGELOG.md](../../../docs/CHANGELOG.md)

Copyright (c) 2026 [0924lee](https://github.com/0924lee)
