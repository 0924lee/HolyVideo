These files are vendored from the compose-miuix-ui example at tag v0.9.4 and stay under Apache 2.0. They are not copied from KernelSU.

Source tree: https://github.com/compose-miuix-ui/miuix/tree/v0.9.4/example/shared/src/commonMain/kotlin/component
Upstream license: https://github.com/compose-miuix-ui/miuix/blob/v0.9.4/LICENSE

The refraction, vibrancy, inner shadow, and drag code is adapted from Kyant0/AndroidLiquidGlass, also Apache 2.0: https://github.com/Kyant0/AndroidLiquidGlass

HolyVideo itself is licensed under GNU GPLv3 with the linking exceptions in the repository root `LICENSE`.

Copied into `app/src/main/java/com/holyvideo/app/ui/compose/liquid/`:

- `Lens.kt` from `component/liquid/Lens.kt`
- `Vibrancy.kt` from `component/liquid/Vibrancy.kt`
- `InnerShadow.kt` from `component/liquid/InnerShadow.kt`
- `CombinedBackdrop.kt` from `component/liquid/CombinedBackdrop.kt`
- `DampedDragAnimation.kt` from `component/animation/DampedDragAnimation.kt`

`InteractiveHighlight.kt` was adapted from `component/animation/InteractiveHighlight.kt` and is not in the tree. Its press rectangle was drawn on the icon row, outside the capsule clip, and a light page clamped that add to an opaque plate. The drag and the pill scale stay.

`HolyLiquidBar.kt` is HolyVideo layout code. The capsule, lens, and drag follow `LiquidGlassNavigationBar.kt` at tag v0.9.4. The rim follows the same example at tag v0.9.5-rc01: `drawBackdrop` no longer takes `highlight`, and the stroke is `EdgeStroke` drawn with `drawEdgeStroke`. Background capture and blur come from Maven Central `top.yukonga.miuix.kmp:miuix-blur-android:0.9.5-rc01`. The stroke, device tilt, and runtime-shader check come from `miuix-material-android:0.9.5-rc01`. `miuix-shader` is not on this line. The bar does not use `miuix-glass` or `miuix-nav`. Catalog pages depend on `miuix-glass-android:0.9.5-rc01` for their own cards.
