// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0
//
// Excerpt of Pured_Regular_Light and Pured_Regular_Dark from
// example/shared/src/commonMain/kotlin/component/blend/ColorBlendToken.kt
// at compose-miuix-ui/miuix tag v0.9.4. The other tokens in that file are not
// used. Not copied from a GPL manager tree.
// See third_party/miuix-os3-background/NOTICE.md.

package com.holyvideo.app.ui.compose.effect

import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurBlendMode

internal object AboutCardBlend {
    val PuredRegularLight = listOf(
        BlendColorEntry(Color(0x340034F9), BlurBlendMode.Overlay),
        BlendColorEntry(Color(0xB3FFFFFF), BlurBlendMode.HardLight),
    )

    val PuredRegularDark = listOf(
        BlendColorEntry(Color(0x75000000), BlurBlendMode.ColorBurn),
        BlendColorEntry(Color(0x52000000), BlurBlendMode.SrcOver),
    )
}
