[简体中文](../../../README.md) · [繁體中文](../zh-Hant/README.md) · [日本語](../ja/README.md) · [한국어](README.md) · [English](../en/README.md) · [Español](../es/README.md) · [Русский](../ru/README.md) · [العربية](../ar/README.md)

<p align="center">
  <img src="../../../assets/readme/hero.svg" width="100%" alt="HolyVideo — X, Telegram, PikPak, 로컬 파일과 플러그인 소스를 하나의 세로 영상 피드로 모으는 Android 카탈로그 플레이어">
</p>

<p align="center"><strong>꽤 개인적인 Android 카탈로그 플레이어: 내 카탈로그와 사이트 소스를 한 줄의 매끄러운 세로 영상 피드로 바꿔 줍니다.</strong></p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/UI-Compose%20%2B%20Miuix-3482FF?style=flat-square" alt="Compose + Miuix">
  <img src="https://img.shields.io/badge/inside-LeePark%20%2F%20Flutter-46B4E7?style=flat-square&logo=flutter&logoColor=white" alt="LeePark / Flutter">
  <img src="https://img.shields.io/badge/license-GPL--3.0-2EA44F?style=flat-square" alt="GPL-3.0">
</p>

> **먼저 할 말**: 이 프로젝트는 성인이 현지 법률이 허용하는 범위에서만 사용해야 합니다. 저장소는 영상, 이미지, 만화, 소설을 호스팅하지 않고 API 키, 쿠키, mp4도 넣지 않습니다. 모든 내용은 직접 가져온 카탈로그와 소스에서 나옵니다. HolyVideo는 X, Telegram, PikPak, TikTok 및 어떤 콘텐츠 사이트와도 제휴 관계가 없습니다.

## 할 수 있는 일

HolyVideo는 한 Android 앱에 세 가지 일을 담았습니다.

- **재생**: 가져온 세로 영상을 한 화면에 하나씩 올리고 내리는 피드로 만듭니다. 배속, 반복, 자동 다음 항목, 길게 눌러 2배속, 스크롤 시 재생, 위치 기억을 지원합니다. 가로 영상은 세로로 들고 봐도 비율 그대로 검은 여백과 함께 들어가고, 누구도 납작한 피자처럼 늘어나지 않습니다.
- **수집**: 리소스 탭에서 여러 카탈로그를 관리합니다. 업데이트, 이름 바꾸기, 삭제, 일괄 처리, 재생까지 한 번에. 출처는 X, Telegram, PikPak, 로컬 Markdown / CSV / JSON, 구독 목록, 웹사이트 소스와 플러그인 소스입니다.
- **연결**: 리소스 오른쪽 위 메뉴의 **‘비밀 기지’** 를 열면 내장 LeePark(Flutter 멀티소스 클라이언트)가 나옵니다. 만화, 영상, 소설, 오디오, 작은 브라우저 게임과 사이트 플러그인은 LeePark이 맡습니다.

## 지원 소스

- **X / Twitter**: 사용자 이름이나 프로필 링크를 넣고 본인 쿠키를 붙이면 `auth_token`과 `ct0`만 보관하며 로그인 상태는 기기 안에 암호화됩니다. 카탈로그에는 메타데이터와 직링크만 저장하고 영상은 저장하지 않습니다. 수명이 짧은 링크가 만료되면 카탈로그를 다시 만드세요.
- **Telegram**: 공식 TDLib와 본인의 `api_id`, `api_hash`, 계정으로 로그인합니다. 카탈로그에는 채널과 메시지 번호만 기록하고 재생할 때 데이터를 가져옵니다. 기기를 바꾸면 다시 로그인해야 합니다.
- **PikPak**: 본인 계정 로그인이 필요하며 카탈로그에는 파일 번호만 저장하고 재생할 때 주소를 가져옵니다. 비공식 API이니 잘 동작할 때 고맙게 쓰세요.
- **로컬 파일**: Markdown, CSV, JSON을 지원합니다(UTF-8+BOM 우선, 안 되면 GB18030). JSON은 `best_mp4_url`, `preview_image_url`, `variants` 같은 필드를 읽습니다. Markdown / CSV에는 mp4가 없으므로 게시물 ID를 가져온 JSON과 대조합니다.
- **구독 / 웹사이트 소스 / 플러그인**: JSON, 공유 코드, HTTPS 매니페스트, 플러그인 소스 주소를 붙이고 확인하면 리소스에 들어옵니다. 믿을 수 있는 소스만 설치하세요. 스크립트는 네트워크에 접근하고 자기 사이트의 로그인 정보를 읽을 수 있습니다.

## 첫 실행

새로 설치한 라이브러리는 비어 있습니다. 포장 누락이 아니라 빈칸 채우기 숙제입니다.

1. **리소스 → 오른쪽 위 메뉴 → 가져오기**에서 소스를 골라 카탈로그를 가져오거나 생성하세요.
2. **재생**으로 돌아가 위아래로 넘기세요. 화질은 카탈로그에 이미 있는 주소만 보여 줍니다.
3. 사이트 구경, 만화·소설, 플러그인을 원하면 **리소스 → 오른쪽 위 메뉴 → 비밀 기지**로 가세요.

업그레이드 때는 손대지 않은 샘플 카탈로그만 지워지고, 직접 가져오거나 만들었거나 이름을 바꾸거나 업데이트한 카탈로그는 남습니다.

## 비밀 기지: APK 안의 또 다른 세입자

리소스 오른쪽 위의 **비밀 기지**가 바로 내장 LeePark입니다. Flutter로 만든 플러그인 방식 멀티소스 클라이언트이고, 바깥의 HolyVideo는 Compose + Miuix 호스트입니다.

<p align="center">
  <img src="../../../assets/readme/secret-base.svg" width="100%" alt="HolyVideo 호스트(Compose + Miuix)가 리소스의 비밀 기지 메뉴를 통해 별도 :leepark 프로세스의 LeePark(Flutter)로 연결되는 구조">
</p>

LeePark은 별도의 `:leepark` 프로세스에서 돌아 메인 플레이어와 디코더를 두고 싸우지 않습니다. 사이트 홈, 상세, 검색, 필터, 구독, 만화, 영상, 소설, 오디오, 작은 게임을 맡으며 뭐가 되는지는 설치한 사이트 스크립트와 플러그인에 달려 있습니다. UI는 호스트의 밝기/어둡기, Monet 색상, 블러, 리퀴드 글래스를 따라가고, 사이트 관리에는 업데이트할 플러그인 선택과 기본 제공 사이트 일괄 복원 같은 도구도 있습니다. 자세한 내용은 [LeePark 개발 노트](../../../leepark/docs/DEVELOPMENT.md)에.

## 겉모습

호스트는 Compose + Miuix 기반입니다. 라이트/다크 테마, Android 12+ Monet 색상, Android 13+ 배경 블러와 리퀴드 글래스, 미니 또는 고정 하단 바, 사용자 배경 이미지를 지원합니다. 프레임이 빡빡하거나 시스템이 애니메이션 제거를 요청하면 예쁘게 보이자고 폰을 구워 먹지 않고 효과를 알아서 줄입니다. 호스트 UI는 중국어 간체이며, 내장 LeePark과 이 README는 8개 언어(중국어 간체/번체, 영어, 일본어, 한국어, 스페인어, 러시아어, 아랍어)를 지원합니다.

## 빌드

현재 개발 버전은 **1.7.261**(versionCode `286`), `minSdk 26`이며 기본 빌드는 `arm64-v8a`만 담습니다. 어떤 앱 스토어에도 없고 한 번에 받는 공식 Release 패키지도 없습니다. 직접 빌드하거나 믿을 만한 사람에게 테스트 빌드를 받으세요.

준비물: Android SDK(`compileSdk 37.2`, `targetSdk 36`)와 JDK 17 이상, Flutter 3.50.x(Dart 3.14+)와 Python 3, Rust / Cargo, Android NDK, `bash`(Windows는 Git Bash 또는 WSL).

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export FLUTTER_ROOT="$HOME/flutter"   # 본인 Flutter 경로로 바꾸세요
./gradlew :app:assembleDebug
```

결과물은 `app/build/outputs/apk/debug/app-debug.apk`입니다. 디버그 없는 테스트 빌드는 `./gradlew :app:assembleNodebug`(공식 debug 키로 서명되니 스토어용으로 쓰지 마세요). 실제 배포는 `:app:assembleRelease`이고 서명은 본인 몫입니다. `local.properties`와 키는 커밋하지 마세요. 저장소에 API 키도 없습니다. Flutter나 AAR을 못 찾으면 `FLUTTER_ROOT`와 `ANDROID_HOME`을 확인하고, Windows에서는 Git Bash나 WSL에서 Gradle을 실행하세요.

## 자주 묻는 질문

**영상이 계속 돌기만 하거나 "직링크 없음"이 뜹니다.**
네트워크와 프록시를 먼저 보고, 카탈로그의 직링크가 만료되지 않았는지 확인하세요. X 링크는 원래 수명이 짧으니 카탈로그를 새로 만드세요. 사이트 소스라면 비밀 기지에서 플러그인 업데이트를 확인하세요.

**리소스가 왜 비어 있나요?**
새 설치는 비어 있습니다. **리소스 → 오른쪽 위 메뉴 → 가져오기**에서 카탈로그를 만들거나 가져오세요. Telegram, PikPak, X는 모두 자기 계정이나 키가 필요합니다.

**영상을 다운로드할 수 있나요?**
X / Telegram / PikPak 경로는 카탈로그와 메타데이터가 중심이고 기본적으로 다운로드하지 않습니다. LeePark 플러그인이 다운로드나 오프라인 읽기를 지원하면 그건 별개 능력이며, 되는지는 사이트 스크립트에 달렸습니다.

**APK 안에 왜 Flutter가 있나요?**
비밀 기지가 바로 LeePark이기 때문입니다. 호스트는 카탈로그와 재생을, Flutter 곁방은 사이트와 플러그인을 맡습니다. 덩치는 좀 커지지만 사이트 기능을 업데이트할 때 호스트 전체를 다시 끓이지 않아도 됩니다.

## 면책 고지 및 라이선스

- 성인만, 현지 법률이 허용하는 범위에서만 사용하세요. 내용이 자신에게 맞는지, 볼 권리가 있는지는 직접 판단해야 합니다.
- 접근 권리가 있는 내용만 가져오거나 생성하고 대상 플랫폼의 약관을 지키세요. 유료 장벽이나 법을 우회하는 만능 열쇠가 아닙니다.
- 내용은 제3자 사이트 또는 직접 가져온 카탈로그와 스크립트에서 비롯됩니다. 저장소는 미디어 파일이나 키를 호스팅하지 않으며 제3자 내용, 가용성, 안전에 책임을 지지 않습니다.
- X, Telegram, PikPak, TikTok 및 어떤 콘텐츠 사이트와도 제휴하거나 협력하지 않습니다. 상표와 내용은 각 소유자에게 있습니다.
- [GPLv3](../../../LICENSE) 라이선스로 제공하며, OpenSSL과 Google Play 서비스 라이브러리에 대한 링크 예외가 포함되어 있습니다(자세한 내용은 LICENSE 참고). 보고 싶은 걸 꼭 찾는다는 보장도, 모든 사이트가 내일까지 멀쩡하다는 보장도 없습니다. 버그를 찾으면 버전과 재현 절차를 붙여 [이슈](https://github.com/0924lee/HolyVideo/issues)로 알려 주세요. 직접 고쳤다면 [PR](https://github.com/0924lee/HolyVideo/pulls)을 보내 주세요.

## 감사의 말

https://github.com/twobirdsfly/Hentai-Park 프로젝트와 https://github.com/zxsos/HGhubX 프로젝트의 노고에 감사드립니다 (뭔가 짜깁기 괴물 같지만 그래도 나름의 최적화와 혁신도 있습니다).

<p align="center">
  <img src="../../../assets/readme/thanks.svg" width="100%" alt="감사 다이어그램: HolyVideo는 Hentai-Park와 HGhubX 프로젝트의 노고와 영감에 감사드립니다">
</p>

변경 기록: [docs/CHANGELOG.md](../../../docs/CHANGELOG.md)

Copyright (c) 2026 [0924lee](https://github.com/0924lee)
