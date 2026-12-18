[简体中文](../../../README.md) · [繁體中文](README.md) · [日本語](../ja/README.md) · [한국어](../ko/README.md) · [English](../en/README.md) · [Español](../es/README.md) · [Русский](../ru/README.md) · [العربية](../ar/README.md)

<h1 align="center">HolyVideo</h1>

<p align="center">
  <img src="../../../design/icon/foreground-master.png" width="96" alt="HolyVideo 圖示">
</p>

<p align="center"><strong>一個相當個人的 Android 目錄播放器：外面是 Compose，裡面還住著一個 Flutter。</strong></p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/UI-Compose%20%2B%20Miuix-3482FF?style=flat-square" alt="Compose + Miuix">
  <img src="https://img.shields.io/badge/inside-LeePark%20%2F%20Flutter-46B4E7?style=flat-square&logo=flutter&logoColor=white" alt="LeePark / Flutter inside">
  <img src="https://img.shields.io/badge/license-MIT-green?style=flat-square" alt="MIT">
</p>

> **先醜話說在前頭**：本專案只適合成年人在當地法律允許的範圍內使用。你匯入或產生什麼，就得自己確認有權限看、站點條款沒意見、當地法律也點頭。倉庫本身不託管任何影片、圖片、漫畫或小說，也不內建 API 金鑰、Cookie 或 mp4。HolyVideo 跟 X、Telegram、PikPak、TikTok 以及各路內容站點沒有任何隸屬關係——真要說關係，大概就是偶爾被他們的驗證碼和過期連結氣到而已。

## 這玩意兒是什麼

講白話：HolyVideo 是一個自用向的 Android 用戶端，底部只有三個分頁——**播放、資源、設定**：

- **播放**：刷你匯入的直式影片，一屏一條，上下滑。橫向影片直著拿時會乖乖縮進畫面中間留黑邊，不會把演員拉成一張餅。
- **資源**：目錄大倉庫。X、Telegram、PikPak、本機 Markdown/CSV/JSON、訂閱來源，以及網站源和外掛源都從這裡進門；更新、改名、移除、播放一條龍，忙的時候還能排隊批次處理。
- **設定**：倍速、循環、自動下一條、長按兩倍速、滑到就播、記住進度、快取上限，還有主題和一堆開關，專治各種手癢。

資源頁右上角選單裡還藏著一個 **「秘密基地」**：點進去是內建的 LeePark——用 Flutter 寫的多源用戶端。漫畫、影片、小說、音聲、網頁小遊戲能玩到多少，全看你裝了哪些站點腳本或外掛；站點管理、搜尋、訂閱、翻譯、內容過濾這些雜活也歸它管。等於這個 APK 裡同時住著 Compose 房東和 Flutter 房客，目前兩人相處還算和睦。

> 目前開發版 **1.7.256**（versionCode `281`），`minSdk 26`，預設只打 `arm64-v8a`。它沒上架任何應用商店，也沒有官方 Release 包讓你點一下下載；想用就自己編譯，或者找信得過的人要測試包。更碎的版本紀錄在 [docs/CHANGELOG.md](../../../docs/CHANGELOG.md)。

## 它到底能幹嘛

| 功能 | 白話版說明 |
| --- | --- |
| X 目錄 | 填使用者名稱或首頁連結，貼上自己的 Cookie 後只取 `auth_token` 和 `ct0`，登入狀態加密留在本機。目錄存中繼資料和直連連結，影片不落地；直連過期就重新產生，別跟 X 的 CDN 賭氣。 |
| Telegram 目錄 | 官方 TDLib，用你自己的 `api_id`、`api_hash` 和帳號登入。目錄只記頻道與訊息編號，播放時再去拿資料；換裝置得重新登入，TDLib 不認臉。 |
| PikPak 目錄 | 走非官方介面，目錄記檔案編號，播放時再取位址；登入狀態同樣加密存在本機。介面哪天鬧脾氣就看看相依套件更新，屬於「且用且珍惜」系列。 |
| 本機檔案匯入 | Markdown、CSV、JSON 都收。UTF-8（帶 BOM 也認）搞不定就換 GB18030 再試。JSON 認 `best_mp4_url`、`preview_image_url`、`variants` 等欄位；Markdown/CSV 本身塞不下 mp4，會按貼文 ID 去找之前或這次匯入的 JSON 對帳，對不上就老實寫「暫無直連」。 |
| 訂閱 / 網站源 | 貼上 JSON、分享碼、HTTPS 清單或外掛源網址，確認後進資源頁。來源寫得清楚才收，來路不明的腳本請自己多長個心眼。 |
| 播放體驗 | 直式上下滑，一屏一條；橫向按比例完整顯示；循環目前項目、自動下一條、長按兩倍速、滑到就播、記住進度、預取下一條、X 播放器預熱。核心是 [GSYVideoPlayer](https://github.com/CarGuo/GSYVideoPlayer) 14.1.0（Media3 / ExoPlayer）。 |
| 秘密基地（LeePark） | 外掛式多源用戶端：站點首頁、詳情、搜尋、篩選、訂閱、漫畫、影片、小說、音聲和遊戲，實際支援什麼看站點腳本和 [LeePark 文件](../../../leepark/docs/DEVELOPMENT.md)。介面跟著宿主同步明暗、Monet、模糊和液態玻璃，跑在獨立的 `:leepark` 行程裡，跟主播放器互不搶解碼器。 |
| 外觀 | 宿主是 Compose + Miuix 0.9.5-rc06：亮/暗主題、Android 12+ Monet 取色、Android 13+ 背景模糊與液態玻璃、迷你或固定底欄、自訂背景圖。效能吃緊或系統要求「移除動畫」時會自動收斂，不至於為了好看把手機烤熟。 |
| 語言 | 宿主介面是簡體中文；內建 LeePark 有八種語言介面（簡繁中文、英文、日文、韓文、西班牙文、俄文、阿拉伯文），這份 README 也湊齊了八種。 |

## 支援哪些來源（以及各自的脾氣）

- **X / Twitter**：適合刷短影片和看圖；直連連結會過期，重新產生或更新目錄時再取。只存目錄資訊，不下載影片。
- **Telegram**：需要自己的 API 憑證和登入；目錄存頻道與訊息編號，播放時才去拿；換裝置重新登入，別指望它記得你的手機號碼。
- **PikPak**：需要自己的帳號登入；只存檔案編號；非官方介面，能用時就多用用。
- **本機檔案**：適合從別處匯出的目錄；JSON 直接帶直連，Markdown/CSV 則靠匯入的 JSON 配對。
- **網站源 / 訂閱 / 外掛**：都來自你自己匯入的源。腳本不是路邊大白菜，別看到連結就裝；裝完不好用先看源作者有沒有更新。

第一次打開資料庫是空的，這不是 bug，是留給你的填空題。去「資源」右上角選單裡匯入或產生一份目錄吧。升級時只會清掉仍是原樣預裝的範例目錄；你自己匯入、產生、改過名或更新過的目錄都會留著。

## 建置這頭怪物

先把傢伙備齊：

- Android Studio / Android SDK（`compileSdk 37.2`、`targetSdk 36`），JDK 17 或更高
- Flutter 3.50.x（Dart ≥ 3.14.0）——LeePark 模組要用，而且 `FLUTTER_ROOT` 或 `PATH` 得讓 Gradle 找得到
- Python 3（Flutter 模組腳本會拿它幫 WebView 打個小補丁）
- Rust / Cargo、Android NDK 和 `bash`：`cms-tls` 與 QuickJS 這兩個本機函式庫要在建置時現做。Windows 使用者請從 Git Bash 或 WSL 跑，別在 `cmd` 裡硬碰硬
- 能連網拉相依套件的網路，以及等第一次編譯的耐心。第一次跑 Gradle 會順便把 LeePark AAR、`cms-tls`、QuickJS 都折騰出來，泡碗麵的功夫大概不太夠

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export FLUTTER_ROOT="$HOME/flutter"   # 改成你自己的 Flutter 路徑
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

產物在 `app/build/outputs/apk/debug/app-debug.apk`。想要不帶除錯的測試包就跑 `./gradlew :app:assembleNodebug`（用的是那套官方 debug 簽章，別拿它當商店發布版）；正式發布建置是 `:app:assembleRelease`，簽章的鍋自己背。`local.properties` 不進倉庫，金鑰也別往裡塞——倉庫裡確實沒有 API 金鑰，不用拿著放大鏡找。

在 Android Studio 裡直接開根目錄也能跑。Gradle 會把 `:leepark` 的 AAR 當成本機 Maven 倉庫的一部分；它要是嚷著找不到，先看看 `FLUTTER_ROOT` 和 `ANDROID_HOME` 有沒有設好，或者先在命令列跑一次讓它把快取餵飽。

## 常見翻車現場

**影片一直轉圈 / 顯示暫無直連？**
先查網路和代理，再看目錄裡那條是不是過期直連。X 的直連本來就短命，更新一下目錄；網站源的話去「秘密基地」看看站點自己有沒有更新，或者等源作者修。腳本源和原站改版都會讓連結失效，不是 HolyVideo 在偷偷罷工。

**為什麼資源頁空空如也？**
新裝預設就是空，得自己去「資源 → 右上角選單 → 資源匯入」產生或匯入目錄。Telegram、PikPak、X 都要自己的帳號或金鑰，倉庫不內建公共帳號。原樣預裝的範例目錄會在升級時清掉，別大驚小怪。

**為什麼 APK 裡還住了個 Flutter？**
因為「秘密基地」就是 LeePark。它住在獨立的 `:leepark` 行程裡：主應用管目錄和播放，它管站點和外掛。副作用是包體積沒有純 Compose 小 demo 那麼苗條；好處是站點功能更新時不用把宿主整鍋重燉。

**能下載影片嗎？**
X / Telegram / PikPak 這條路主要是目錄和中繼資料，不往倉庫裡囤影片，也不預設下載。LeePark 站點裡如果外掛支援下載或離線閱讀，那是另一套能力；能不能下、下得完不完整，看站點腳本和你的儲存空間。

**站點腳本要登入資訊怎麼辦？**
在對應站點裡正常登入，Cookie / 工作階段只存在本機。別把帶帳號 Cookie 的日誌、備份或截圖貼到 issue 裡。專案也不會替你擅自留言或發彈幕（需要你確認的操作，畫面會先問一聲）。

**建置報錯找不到 Flutter，或 `buildLeeParkAar` 失敗？**
先確認 `flutter --version` 能看到 3.50.x、`FLUTTER_ROOT` 指向 SDK 根目錄、`ANDROID_HOME` 指向 Android SDK；Windows 上確保從 Git Bash 或 WSL 呼叫 Gradle。還不行就把 `.gradle` 和 `leepark/.android` 刪了重來，工程師和快取總得有一個先低頭。

## 免責聲明

- 僅限成年人在當地法律允許的範圍內使用；請自行判斷內容是否適合你、你是否有權觀看。
- 只匯入或產生你有權存取的內容，並遵守目標平台的服務條款；別拿它當繞過付費牆或法律限制的萬能鑰匙。
- 所有內容來自第三方站點或你自己匯入的目錄與腳本。倉庫不託管任何媒體檔案或金鑰，也不對第三方站點的內容、可用性、安全性負責。
- 與 X、Telegram、PikPak、TikTok 及任何內容站點沒有隸屬或合作關係；相關商標與內容歸各自主人。
- 本專案依 MIT 協議「原樣」提供，不保證你能刷到想刷的內容，也不保證任何站點明天不鬧脾氣。出問題請帶著版本號和重現步驟提 issue，別寄刀片。

## 更新紀錄與授權

更新紀錄：[docs/CHANGELOG.md](../../../docs/CHANGELOG.md)（比版本號還能碎念）。

授權：[MIT](../../../LICENSE)。Copyright (c) 2026 [0924lee](https://github.com/0924lee)。

## 題外話

起初只是個自己用的目錄播放器，後來目錄越來越多、站點越來越花，HolyVideo 認領了 Compose 外殼，LeePark 也搬進了 Flutter 側屋，事情就慢慢長成現在這樣。中間少不了各路 AI 搭把手——它們寫程式時靈光得像開了外掛，翻車時也能把編譯器氣到沉默；今天能跑就謝天謝地，明天壞了就修。發現 bug 歡迎帶著日誌來 [提 issue](https://github.com/0924lee/HolyVideo/issues)，順手修好了更歡迎直接丟 [PR](https://github.com/0924lee/HolyVideo/pulls)。實在不想寫程式，也可以去喝口水，回來也許新版本已經修好了。
