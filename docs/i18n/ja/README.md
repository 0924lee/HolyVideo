[简体中文](../../../README.md) · [繁體中文](../zh-Hant/README.md) · [日本語](README.md) · [한국어](../ko/README.md) · [English](../en/README.md) · [Español](../es/README.md) · [Русский](../ru/README.md) · [العربية](../ar/README.md)

<p align="center">
  <img src="../../../assets/readme/hero.svg" width="100%" alt="HolyVideo — X、Telegram、PikPak、ローカルファイル、プラグインソースを縦動画のフィードにまとめる Android カタログプレイヤー">
</p>

<p align="center"><strong>かなり個人的な Android カタログプレイヤー。自分のカタログとサイトソースを、気持ちいい縦動画フィードに変えます。</strong></p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/UI-Compose%20%2B%20Miuix-3482FF?style=flat-square" alt="Compose + Miuix">
  <img src="https://img.shields.io/badge/inside-LeePark%20%2F%20Flutter-46B4E7?style=flat-square&logo=flutter&logoColor=white" alt="LeePark / Flutter">
  <img src="https://img.shields.io/badge/license-GPL--3.0-2EA44F?style=flat-square" alt="GPL-3.0">
</p>

> **先に念押し**：このプロジェクトは成人が現地の法律で認められる範囲内で使うものです。リポジトリは動画・画像・漫画・小説をホストせず、API キー、Cookie、mp4 も同梱しません。中身は自分でインポートしたカタログとソース次第です。HolyVideo は X、Telegram、PikPak、TikTok、その他のコンテンツサイトと一切関係ありません。

## できること

HolyVideo は 1 つの Android アプリに 3 つの仕事を詰め込んでいます。

- **再生**：インポートした縦動画を 1 画面 1 本のフィードにして上下スワイプ。倍速、ループ、自動で次へ、長押し 2 倍速、スクロールで再生、再生位置の記憶に対応。横動画を縦持ちしても比率どおりに収まり、誰もピザ生地みたいに伸びません。
- **収集**：リソースタブで複数のカタログを管理——更新、改名、削除、一括処理、再生——できるソースは X、Telegram、PikPak、ローカルの Markdown / CSV / JSON、購読リスト、ウェブサイトソース、プラグインソース。
- **接続**：リソース右上メニューの **「秘密基地」** から同梱の LeePark（Flutter 製マルチソースクライアント）を開けます。漫画、動画、小説、音声、ブラウザゲーム、サイトプラグインはこちら担当。

## 対応ソース

- **X / Twitter**：ユーザー名かプロフィールリンクを入れて自分の Cookie を貼ると、`auth_token` と `ct0` だけを保持。ログイン状態は端末内で暗号化されます。カタログに保存するのはメタデータと直リンクで、動画は保存しません。短命なリンクが切れたらカタログを再生成。
- **Telegram**：公式 TDLib と自分の `api_id`、`api_hash`、アカウントでログイン。カタログにはチャンネルとメッセージ ID だけを記録し、再生時にデータを取得します。機種変更時は再ログイン。
- **PikPak**：自分のアカウントでログインし、カタログにはファイル ID だけを保存して再生時にアドレスを取得。非公式 API なので、動くうちにありがたく使いましょう。
- **ローカルファイル**：Markdown、CSV、JSON に対応（まず UTF-8＋BOM、だめなら GB18030）。JSON は `best_mp4_url`、`preview_image_url`、`variants` などを認識。Markdown / CSV には mp4 が入らないため、投稿 ID をインポート済み JSON と照合します。
- **購読 / ウェブサイトソース / プラグイン**：JSON、共有コード、HTTPS マニフェスト、プラグインソース URL を貼って確認するとリソースに入ります。信頼できるソースだけ入れてください——スクリプトはネットに繋がり、自分のサイトのログイン情報も読めます。

## 初回起動

新規インストールのライブラリは空です。梱包漏れではなく、穴埋め問題だと思ってください。

1. **リソース → 右上メニュー → インポート** を開き、ソースからカタログをインポートまたは生成します。
2. **再生** に戻って上下スワイプ。画質はカタログにあるアドレスだけを表示します。
3. サイト巡り、漫画・小説、プラグインを使うなら **リソース → 右上メニュー → 秘密基地** へ。

アップデート時は手付かずのサンプルカタログだけが消え、自分でインポート・生成・改名・更新したカタログは残ります。

## 秘密基地：APK のもう一人の住人

リソース右上の **秘密基地** が同梱の LeePark です。Flutter 製のプラグイン式マルチソースクライアントで、外側の HolyVideo は Compose + Miuix のホストです。

<p align="center">
  <img src="../../../assets/readme/secret-base.svg" width="100%" alt="HolyVideo ホスト（Compose + Miuix）がリソースの秘密基地入口から、独立した :leepark プロセスの LeePark（Flutter）に接続する図">
</p>

LeePark は独立した `:leepark` プロセスで動くので、メインプレイヤーとデコーダを取り合いません。サイトのホーム、詳細、検索、フィルタ、購読、漫画、動画、小説、音声、小さなゲームを担当し、何が動くかは入れるサイトスクリプトやプラグイン次第。見た目はホストの明暗、Monet、ぼかし、リキッドグラスに追随し、サイト管理にはプラグイン更新の対象選択や内蔵サイトの一括復元もあります。詳細は [LeePark の開発メモ](../../../leepark/docs/DEVELOPMENT.md) へ。

## 見た目

ホストは Compose + Miuix 製：ライト/ダーク、Android 12+ の Monet 配色、Android 13+ の背景ぼかしとリキッドグラス、ミニ/固定ボトムバー、カスタム背景画像。重くなったときやシステムが「アニメーションを減らす」と言ったときは、美しさのためにスマホを焼かず自動で控えめになります。ホスト UI は簡体字中国語で、同梱の LeePark とこの README は 8 言語（簡繁中国語、英語、日本語、韓国語、スペイン語、ロシア語、アラビア語）に対応しています。

## ビルド

現在の開発版は **1.7.261**（versionCode `286`）、`minSdk 26`、既定では `arm64-v8a` のみビルド。どのストアにも載っておらず、ワンタップで落とせる公式 Release もありません。自分でビルドするか、信頼できる人からテスト版をもらってください。

準備：Android SDK（`compileSdk 37.2`、`targetSdk 36`）と JDK 17 以上。Flutter 3.50.x（Dart 3.14+）と Python 3。Rust / Cargo、Android NDK、`bash`（Windows は Git Bash か WSL）。

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export FLUTTER_ROOT="$HOME/flutter"   # 自分の Flutter パスに変更
./gradlew :app:assembleDebug
```

出力は `app/build/outputs/apk/debug/app-debug.apk`。デバッグなしのテスト版は `./gradlew :app:assembleNodebug`（公式 debug 鍵で署名されます。ストア用だと思わないでください）。本番は `:app:assembleRelease` で、署名は自己責任。`local.properties` や鍵はコミットせず、リポジトリに API キーもありません。Flutter や AAR が見つからないときは `FLUTTER_ROOT` と `ANDROID_HOME` を確認し、Windows なら Git Bash か WSL から Gradle を実行してください。

## よくある質問

**動画が永遠に回る / 「直リンクなし」と出る？**
まずネットワークとプロキシ、次にカタログの直リンクが切れていないか確認。X のリンクは短命なのでカタログを更新し、サイトソースなら「秘密基地」でプラグインの更新を確認してください。

**リソースが空なのはなぜ？**
新規インストールは空です。**リソース → 右上メニュー → インポート** からカタログを生成またはインポートしてください。Telegram、PikPak、X はそれぞれ自分のアカウントかキーが必要です。

**動画はダウンロードできる？**
X / Telegram / PikPak のルートはカタログとメタデータが中心で、既定ではダウンロードしません。LeePark 側のプラグインがダウンロードやオフライン閲覧に対応していれば別の話で、動くかどうかはサイトスクリプト次第です。

**なぜ APK の中に Flutter がいる？**
秘密基地が LeePark だからです。ホストがカタログと再生、Flutter の離れがサイトとプラグインを担当。APK は少々太りますが、サイト機能の更新だけでホスト全体を煮直さずに済みます。

## 免責事項とライセンス

- 成人限定、かつ現地の法律で認められる範囲でのみ使用してください。内容が自分に合うか、見る権利があるかは自分で判断してください。
- アクセスする権利のある内容だけをインポート・生成し、対象プラットフォームの規約を守ってください。課金や法律の抜け道にする魔法の鍵ではありません。
- 内容は第三者サイト、または自分でインポートしたカタログとスクリプトに由来します。リポジトリはメディアファイルや鍵をホストせず、第三者の内容・可用性・安全性について責任を負いません。
- X、Telegram、PikPak、TikTok、その他のコンテンツサイトとは提携・関係ありません。商標と内容は各権利者に帰属します。
- [GPLv3](../../../LICENSE) のもとで提供し、OpenSSL と Google Play サービスライブラリのリンク例外を付しています（詳細は LICENSE）。見たいものが必ず見つかる保証も、どのサイトも明日まで無事という保証もありません。バグを見つけたらバージョンと再現手順を添えて [issue](https://github.com/0924lee/HolyVideo/issues) へ。直した方は [PR](https://github.com/0924lee/HolyVideo/pulls) をどうぞ。

## 謝辞

https://github.com/twobirdsfly/Hentai-Parkプロジェクトとhttps://github.com/zxsos/HGhubXプロジェクトのご尽力に感謝します（継ぎ接ぎの怪物みたいな感じはありますが、独自の最適化と革新もあります）。

<p align="center">
  <img src="../../../assets/readme/thanks.svg" width="100%" alt="謝辞の図：HolyVideo は Hentai-Park と HGhubX の両プロジェクトの尽力と着想に感謝しています">
</p>

更新履歴：[docs/CHANGELOG.md](../../../docs/CHANGELOG.md)

Copyright (c) 2026 [0924lee](https://github.com/0924lee)
