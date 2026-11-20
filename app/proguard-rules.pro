# Debug builds are not minified. Kept so a release build can be added later.
-keep class com.shuyu.gsyvideoplayer.** { *; }
-keep class tv.danmaku.ijk.media.exo2.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keepclassmembers class com.holyvideo.app.youtube.YoutubeTokenPage$* {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
