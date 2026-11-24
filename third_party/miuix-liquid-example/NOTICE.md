These files are vendored from the compose-miuix-ui example at tag v0.9.4 and stay under Apache 2.0. They are not copied from KernelSU.

Source tree: https://github.com/compose-miuix-ui/miuix/tree/v0.9.4/example/shared/src/commonMain/kotlin/component
Upstream license: https://github.com/compose-miuix-ui/miuix/blob/v0.9.4/LICENSE

The refraction, vibrancy, inner shadow, and drag code is adapted from Kyant0/AndroidLiquidGlass, also Apache 2.0: https://github.com/Kyant0/AndroidLiquidGlass

HolyVideo itself remains MIT. See the repository root `LICENSE`.

Copied into `app/src/main/java/com/holyvideo/app/ui/compose/liquid/`:

- `Lens.kt` from `component/liquid/Lens.kt`
- `Vibrancy.kt` from `component/liquid/Vibrancy.kt`
- `InnerShadow.kt` from `component/liquid/InnerShadow.kt`
- `CombinedBackdrop.kt` from `component/liquid/CombinedBackdrop.kt`
- `DampedDragAnimation.kt` from `component/animation/DampedDragAnimation.kt`

`InteractiveHighlight.kt` was adapted from `component/animation/InteractiveHighlight.kt` and is not in the tree. Its press rectangle was drawn on the icon row, outside the capsule clip, and a light page clamped that add to an opaque plate. The drag and the pill scale stay.

`HolyLiquidBar.kt` is HolyVideo layout code that calls those functions the way `LiquidGlassNavigationBar.kt` does at that tag. Background capture, blur, and `Highlight` come from Maven Central `top.yukonga.miuix.kmp:miuix-blur-android:0.9.4`, which brings `miuix-shader-android:0.9.4`.
