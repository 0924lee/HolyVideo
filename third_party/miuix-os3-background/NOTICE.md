These about-page background sources are adapted from the compose-miuix-ui example at tag v0.9.4 and stay under Apache 2.0. They are not copied from KernelSU.

Source tree: https://github.com/compose-miuix-ui/miuix/tree/v0.9.4/example/shared/src/commonMain/kotlin/component/effect

Upstream license: https://github.com/compose-miuix-ui/miuix/blob/v0.9.4/LICENSE

The Apache 2.0 license text already in this repository is `third_party/miuix-liquid-example/LICENSE`.

HolyVideo itself is licensed under GNU GPLv3 with the linking exceptions in the repository root `LICENSE`.

Copied into `app/src/main/java/com/holyvideo/app/ui/compose/effect/`, with the package renamed and the notes in each file:

- `OS3BgFrag.kt` from `component/effect/OS3BgFrag.kt` (the OS3 AGSL shader, unchanged aside from the package)
- `BgEffectPainter.kt` from `component/effect/BgEffectPainter.kt` (OS3 only; the OS2 shader branch is not included)
- `BgEffectModifier.kt` from `component/effect/BgEffectModifier.kt` (same detach cancellation; a frame clock that returns immediately waits out the rest of 16ms)
- `BgEffectBackground.kt` from `component/effect/BgEffectBackground.kt` (always the phone preset; HolyVideo has no tablet split)
- `BgEffectConfig.kt` from `component/effect/BgEffectConfig.kt` (OS3 phone and pad tables; OS2 tables omitted)
- `DeviceType.kt` from `component/effect/DeviceType.kt`
- `AboutCardBlend.kt` keeps only `Pured_Regular_Light` and `Pured_Regular_Dark` from `component/blend/ColorBlendToken.kt`

The about page calls Maven Central `top.yukonga.miuix.kmp:miuix-blur-android:0.9.5-rc01` (`textureBlur`, `layerBackdrop`, `BlurDefaults`) and `miuix-material-android:0.9.5-rc01` (`isRuntimeShaderSupported`). The developer card still samples the background with `layerBackdrop`, then `textureBlur` on a rounded panel using `Pured_Regular` blend colors. `textureBlur` no longer takes a highlight, so the card does not draw a rim. Below Android 13, or when a runtime shader cannot be created, the card is a translucent fill instead of an opaque white or black plate.
