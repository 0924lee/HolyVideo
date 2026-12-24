package com.holyvideo.app.leepark.miuix3

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.platform.LocalContext
import com.holyvideo.app.leepark.ParkAppearance
import com.holyvideo.app.leepark.rememberParkAppearance
import com.holyvideo.app.leepark.ParkTheme

@Immutable
data class ColorScheme(
    val primary: Color = Color(0xFF3482FF),
    val onPrimary: Color = Color.White,
    val primaryContainer: Color = Color(0xFFDDE8FF),
    val onPrimaryContainer: Color = Color(0xFF0A2A5C),
    val inversePrimary: Color = Color(0xFF9DBEFF),
    val secondary: Color = Color(0xFF5E6B84),
    val onSecondary: Color = Color.White,
    val secondaryContainer: Color = Color(0xFFE3E8F2),
    val onSecondaryContainer: Color = Color(0xFF1B2638),
    val tertiary: Color = Color(0xFF5E6B84),
    val onTertiary: Color = Color.White,
    val tertiaryContainer: Color = Color(0xFFE3E8F2),
    val onTertiaryContainer: Color = Color(0xFF1B2638),
    val background: Color = Color(0xFFF5F5F5),
    val onBackground: Color = Color(0xFF1A1A1A),
    val surface: Color = Color(0xFFFAFAFA),
    val onSurface: Color = Color(0xFF1A1A1A),
    val surfaceVariant: Color = Color(0xFFE8E8E8),
    val onSurfaceVariant: Color = Color(0xFF6B6B6B),
    val surfaceTint: Color = Color.Transparent,
    val inverseSurface: Color = Color(0xFF303030),
    val inverseOnSurface: Color = Color(0xFFF2F2F2),
    val error: Color = Color(0xFFBA1A1A),
    val onError: Color = Color.White,
    val errorContainer: Color = Color(0xFFFFDAD6),
    val onErrorContainer: Color = Color(0xFF410002),
    val outline: Color = Color(0xFF8A8A8A),
    val outlineVariant: Color = Color(0xFFDDDDDD),
    val scrim: Color = Color.Black,
    val surfaceBright: Color = Color(0xFFFFFFFF),
    val surfaceContainer: Color = Color(0xFFEFEFEF),
    val surfaceContainerHigh: Color = Color(0xFFE9E9E9),
    val surfaceContainerHighest: Color = Color(0xFFE3E3E3),
    val surfaceContainerLow: Color = Color(0xFFF5F5F5),
    val surfaceContainerLowest: Color = Color.White,
    val surfaceDim: Color = Color(0xFFDDDDDD),
)

@Immutable
data class Typography(
    val displayLarge: TextStyle = TextStyle(fontSize = 57.sp, lineHeight = 64.sp, fontWeight = FontWeight.Normal),
    val displayMedium: TextStyle = TextStyle(fontSize = 45.sp, lineHeight = 52.sp, fontWeight = FontWeight.Normal),
    val displaySmall: TextStyle = TextStyle(fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.Normal),
    val headlineLarge: TextStyle = TextStyle(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Normal),
    val headlineMedium: TextStyle = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Normal),
    val headlineSmall: TextStyle = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Normal),
    val titleLarge: TextStyle = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Normal),
    val titleMedium: TextStyle = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.15.sp),
    val titleSmall: TextStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
    val bodyLarge: TextStyle = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.5.sp),
    val bodyMedium: TextStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.25.sp),
    val bodySmall: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.4.sp),
    val labelLarge: TextStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
    val labelMedium: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp),
    val labelSmall: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp),
)

@Immutable
data class Shapes(
    val extraSmall: Shape = RoundedCornerShape(6.dp),
    val small: Shape = RoundedCornerShape(8.dp),
    val medium: Shape = RoundedCornerShape(12.dp),
    val large: Shape = RoundedCornerShape(16.dp),
    val extraLarge: Shape = RoundedCornerShape(24.dp),
)

fun lightColorScheme(): ColorScheme = ColorScheme()
fun darkColorScheme(): ColorScheme = ColorScheme(
    primary = Color(0xFF8AB4FF),
    onPrimary = Color(0xFF0A2A5C),
    primaryContainer = Color(0xFF1B2E4D),
    onPrimaryContainer = Color(0xFFDDE8FF),
    inversePrimary = Color(0xFF2F5FA8),
    secondary = Color(0xFFBFC6D6),
    onSecondary = Color(0xFF232B3A),
    secondaryContainer = Color(0xFF2A313E),
    onSecondaryContainer = Color(0xFFDDE2F0),
    tertiary = Color(0xFFBFC6D6),
    onTertiary = Color(0xFF232B3A),
    tertiaryContainer = Color(0xFF2A313E),
    onTertiaryContainer = Color(0xFFDDE2F0),
    background = Color(0xFF0E0E10),
    onBackground = Color(0xFFECECEC),
    surface = Color(0xFF121214),
    onSurface = Color(0xFFECECEC),
    surfaceVariant = Color(0xFF2A2A2E),
    onSurfaceVariant = Color(0xFFA8A8AE),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFFE6E6E6),
    inverseOnSurface = Color(0xFF303030),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF8F8F94),
    outlineVariant = Color(0xFF3A3A3F),
    scrim = Color.Black,
    surfaceBright = Color(0xFF38383D),
    surfaceContainer = Color(0xFF1D1D20),
    surfaceContainerHigh = Color(0xFF26262A),
    surfaceContainerHighest = Color(0xFF303034),
    surfaceContainerLow = Color(0xFF18181B),
    surfaceContainerLowest = Color(0xFF0A0A0C),
    surfaceDim = Color(0xFF0E0E10),
)

val LocalColorScheme = compositionLocalOf { lightColorScheme() }
val LocalTypography = compositionLocalOf { Typography() }
val LocalShapes = compositionLocalOf { Shapes() }
val LocalContentColor = compositionLocalOf { Color(0xFF1A1A1A) }
val LocalTextStyle = compositionLocalOf { TextStyle.Default }

/** 宿主 Miuix 配色 → HentaiPark 结构所用的语义色槽；保持上游布局的同时外观跟随 Host。 */
@Composable
fun hostColorScheme(): ColorScheme {
    val c = MiuixTheme.colorScheme
    return remember(
        c.primary, c.onPrimary, c.primaryContainer, c.onPrimaryContainer,
        c.secondary, c.onSecondary, c.secondaryContainer, c.onSecondaryContainer,
        c.background, c.onBackground, c.surface, c.onSurface, c.surfaceVariant,
        c.onSurfaceVariantSummary, c.error, c.onError, c.outline, c.dividerLine,
        c.surfaceContainer, c.surfaceContainerHigh, c.surfaceContainerHighest,
    ) {
        ColorScheme(
            primary = c.primary,
            onPrimary = c.onPrimary,
            primaryContainer = c.primaryContainer,
            onPrimaryContainer = c.onPrimaryContainer,
            secondary = c.secondary,
            onSecondary = c.onSecondary,
            secondaryContainer = c.secondaryContainer,
            onSecondaryContainer = c.onSecondaryContainer,
            tertiary = c.secondary,
            onTertiary = c.onSecondary,
            tertiaryContainer = c.tertiaryContainer,
            onTertiaryContainer = c.onTertiaryContainer,
            background = c.background,
            onBackground = c.onBackground,
            surface = c.surface,
            onSurface = c.onSurface,
            surfaceVariant = c.surfaceVariant,
            onSurfaceVariant = c.onSurfaceVariantSummary,
            surfaceTint = Color.Transparent,
            error = c.error,
            onError = c.onError,
            errorContainer = c.errorContainer,
            onErrorContainer = c.onErrorContainer,
            outline = c.outline,
            outlineVariant = c.dividerLine,
            surfaceContainer = c.surfaceContainer,
            surfaceContainerHigh = c.surfaceContainerHigh,
            surfaceContainerHighest = c.surfaceContainerHighest,
            surfaceContainerLow = c.surfaceContainer,
            surfaceContainerLowest = c.background,
            surfaceDim = c.background,
            surfaceBright = c.surfaceContainerHigh,
            inverseSurface = c.onSurface,
            inverseOnSurface = c.surface,
        )
    }
}

object MaterialTheme {
    val colorScheme: ColorScheme
        @Composable @ReadOnlyComposable get() = LocalColorScheme.current
    val typography: Typography
        @Composable @ReadOnlyComposable get() = LocalTypography.current
    val shapes: Shapes
        @Composable @ReadOnlyComposable get() = LocalShapes.current

    @Composable
    operator fun invoke(
        colorScheme: ColorScheme = lightColorScheme(),
        shapes: Shapes = Shapes(),
        typography: Typography = Typography(),
        content: @Composable () -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        val dialogHost = remember { ParkDialogHostState(scope) }
        CompositionLocalProvider(
            LocalColorScheme provides colorScheme,
            LocalShapes provides shapes,
            LocalTypography provides typography,
            LocalContentColor provides colorScheme.onSurface,
            LocalTextStyle provides typography.bodyLarge,
            LocalParkDialogHost provides dialogHost,
        ) {
            // 弹层与页面同窗口叠放：ModalBottomSheet 使用宿主 GlassBottomSheet 自绘遮罩与退场动画，
            // 不再创建带平台 dim 的 Dialog 窗口，关闭立即释放遮罩、不闪暗。
            Box(Modifier.fillMaxSize()) {
                content()
                ParkDialogHostRenderer(dialogHost)
            }
        }
    }
}

@RequiresOptIn
annotation class ExperimentalMaterial3Api


/** 宿主 Miuix 0.9.5 文本层级映射到 LeePark 语义排版槽，保证字号/行高/字重与宿主统一。 */
@Composable
private fun hostTypography(): Typography {
    val styles = MiuixTheme.textStyles
    return remember(styles) {
        Typography(
            displayLarge = styles.title1,
            displayMedium = styles.title1,
            displaySmall = styles.title2,
            // headline* 用于次级页面/弹层标题，不再放大到 title1/title2，避免与顶栏字阶脱节。
            headlineLarge = styles.title2,
            headlineMedium = styles.title3,
            headlineSmall = styles.title4,
            titleLarge = styles.title2,
            titleMedium = styles.title3,
            titleSmall = styles.title4,
            bodyLarge = styles.body1,
            bodyMedium = styles.body2,
            bodySmall = styles.footnote1,
            labelLarge = styles.button,
            labelMedium = styles.footnote1,
            labelSmall = styles.footnote2,
        )
    }
}

/** 根主题：应用宿主外观到 MiuixTheme，并把宿主 Miuix 配色/排版映射为 HentaiPark 结构使用的语义色。 */
@Composable
fun HostMaterialTheme(
    shapes: Shapes = Shapes(),
    typography: Typography? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val appearance by rememberParkAppearance(context)
    ParkTheme(appearance) {
        val scheme = hostColorScheme()
        val text = typography ?: hostTypography()
        MaterialTheme(colorScheme = scheme, shapes = shapes, typography = text, content = content)
    }
}
