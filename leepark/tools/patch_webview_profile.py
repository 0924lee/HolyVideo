#!/usr/bin/env python3
"""Apply LeePark's game/web-video profile bind before flutter_inappwebview configures the view.

The standalone Android build does this from android/build.gradle.kts. `flutter build aar`
compiles the plugin from the pub cache, so the same edit has to land there first.
"""

from pathlib import Path
import os
import sys

ANCHOR = "    displayListenerProxy.onPostWebViewInitialization(displayManager);"
MARKER = "String parkIsolatedProfile = null;"
REPLACEMENT = """    // Bind an explicitly marked game or web-video view before the plugin configures it.
    String parkIsolatedProfile = null;
    boolean ambiguousParkIsolatedProfile = false;
    for (UserScript script : userScripts) {
      String name = script.getGroupName();
      if (name != null &&
          (name.matches("park_game_[a-f0-9]{64}") ||
           name.matches("park_web_video_[0-9a-f-]{36}"))) {
        if (parkIsolatedProfile != null) ambiguousParkIsolatedProfile = true;
        parkIsolatedProfile = name;
      }
    }
    if (!ambiguousParkIsolatedProfile && parkIsolatedProfile != null &&
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
      try {
        androidx.webkit.WebViewCompat.setProfile(webView, parkIsolatedProfile);
      } catch (Exception ignored) {
        // Dart refuses to load the page unless the expected profile is bound.
      }
    }
    displayListenerProxy.onPostWebViewInitialization(displayManager);"""


def main() -> int:
    roots = []
    pub = os.environ.get("PUB_CACHE")
    if pub:
        roots.append(Path(pub))
    roots.append(Path.home() / ".pub-cache")
    found = []
    for root in roots:
        if not root.is_dir():
            continue
        found.extend(root.glob("hosted/*/flutter_inappwebview_android-*/android/src/main/java/com/pichillilorenzo/flutter_inappwebview_android/webview/in_app_webview/FlutterWebView.java"))
    if not found:
        print("找不到 flutter_inappwebview 的 FlutterWebView.java", file=sys.stderr)
        return 1
    for path in found:
        text = path.read_text()
        if MARKER in text:
            print(f"already patched {path}")
            continue
        anchor_at = text.find(ANCHOR)
        if anchor_at < 0 or anchor_at != text.rfind(ANCHOR):
            print(f"WebView 创建流程已改变，无法绑定 Profile: {path}", file=sys.stderr)
            return 1
        before = text[:anchor_at].rstrip()
        if not before.endswith("customSettings.useHybridComposition ? null : plugin.flutterView, userScripts);"):
            print(f"WebView 创建流程已改变，无法绑定 Profile: {path}", file=sys.stderr)
            return 1
        path.write_text(text.replace(ANCHOR, REPLACEMENT, 1))
        print(f"patched {path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
