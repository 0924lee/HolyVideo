package com.holyvideo.app.leepark.miuix3

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import top.yukonga.miuix.kmp.basic.Badge as MiuixBadge
import top.yukonga.miuix.kmp.basic.Button as MiuixButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults as MiuixButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator as MiuixCircular
import top.yukonga.miuix.kmp.basic.HorizontalDivider as MiuixDivider
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator as MiuixLinear
import top.yukonga.miuix.kmp.basic.Slider as MiuixSlider
import top.yukonga.miuix.kmp.basic.Switch as MiuixSwitch
import top.yukonga.miuix.kmp.basic.VerticalDivider as MiuixVDivider
import top.yukonga.miuix.kmp.theme.MiuixTheme

// ---------- Text / Icon ----------

@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) {
    val merged = LocalTextStyle.current.merge(style)
    val resolved = merged.copy(
        color = when {
            color != Color.Unspecified -> color
            merged.color != Color.Unspecified -> merged.color
            else -> LocalContentColor.current
        },
        fontSize = if (fontSize != TextUnit.Unspecified) fontSize else merged.fontSize,
        fontStyle = fontStyle ?: merged.fontStyle,
        fontWeight = fontWeight ?: merged.fontWeight,
        fontFamily = fontFamily ?: merged.fontFamily,
        letterSpacing = if (letterSpacing != TextUnit.Unspecified) letterSpacing else merged.letterSpacing,
        textDecoration = textDecoration ?: merged.textDecoration,
        textAlign = textAlign ?: merged.textAlign,
        lineHeight = if (lineHeight != TextUnit.Unspecified) lineHeight else merged.lineHeight,
    )
    BasicText(
        text = text,
        modifier = modifier,
        style = resolved,
        onTextLayout = { onTextLayout?.invoke(it) },
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
    )
}

@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) {
    val merged = LocalTextStyle.current.merge(style)
    val resolved = merged.copy(
        color = if (color != Color.Unspecified) color else if (merged.color != Color.Unspecified) merged.color else LocalContentColor.current,
        fontSize = if (fontSize != TextUnit.Unspecified) fontSize else merged.fontSize,
        fontStyle = fontStyle ?: merged.fontStyle,
        fontWeight = fontWeight ?: merged.fontWeight,
        fontFamily = fontFamily ?: merged.fontFamily,
        letterSpacing = if (letterSpacing != TextUnit.Unspecified) letterSpacing else merged.letterSpacing,
        textDecoration = textDecoration ?: merged.textDecoration,
        textAlign = textAlign ?: merged.textAlign,
        lineHeight = if (lineHeight != TextUnit.Unspecified) lineHeight else merged.lineHeight,
    )
    BasicText(
        text = text,
        modifier = modifier,
        style = resolved,
        onTextLayout = { onTextLayout?.invoke(it) },
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
    )
}

@Composable
fun Icon(
    painter: androidx.compose.ui.graphics.painter.Painter,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Image(
        painter = painter,
        contentDescription = contentDescription,
        modifier = modifier,
        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(tint),
    )
}

// ---------- Buttons ----------

data class ButtonColors(
    val containerColor: Color,
    val contentColor: Color,
    val disabledContainerColor: Color,
    val disabledContentColor: Color,
)

object ButtonDefaults {
    val ContentPadding: PaddingValues get() = MiuixButtonDefaults.InsideMargin
    val InsideMargin: PaddingValues get() = MiuixButtonDefaults.InsideMargin
    val MinWidth: Dp get() = MiuixButtonDefaults.MinWidth
    val MinHeight: Dp get() = MiuixButtonDefaults.MinHeight
    val CornerRadius: Dp get() = MiuixButtonDefaults.CornerRadius

    @Composable
    fun buttonColors(
        containerColor: Color = MaterialTheme.colorScheme.primary,
        contentColor: Color = MaterialTheme.colorScheme.onPrimary,
        disabledContainerColor: Color = MiuixTheme.colorScheme.disabledPrimaryButton,
        disabledContentColor: Color = MiuixTheme.colorScheme.disabledOnPrimaryButton,
    ) = ButtonColors(containerColor, contentColor, disabledContainerColor, disabledContentColor)

    @Composable
    fun textButtonColors(
        containerColor: Color = Color.Transparent,
        contentColor: Color = LocalContentColor.current,
        disabledContainerColor: Color = Color.Transparent,
        disabledContentColor: Color = contentColor.copy(alpha = 0.38f),
    ) = ButtonColors(containerColor, contentColor, disabledContainerColor, disabledContentColor)

    @Composable
    fun filledTonalButtonColors(
        containerColor: Color = MiuixTheme.colorScheme.secondaryVariant,
        contentColor: Color = MiuixTheme.colorScheme.onSecondaryVariant,
        disabledContainerColor: Color = MiuixTheme.colorScheme.disabledSecondaryVariant,
        disabledContentColor: Color = MiuixTheme.colorScheme.disabledOnSecondaryVariant,
    ) = ButtonColors(containerColor, contentColor, disabledContainerColor, disabledContentColor)

    @Composable
    fun outlinedButtonColors(
        containerColor: Color = Color.Transparent,
        contentColor: Color = MaterialTheme.colorScheme.primary,
        disabledContainerColor: Color = Color.Transparent,
        disabledContentColor: Color = contentColor.copy(alpha = 0.38f),
    ) = ButtonColors(containerColor, contentColor, disabledContainerColor, disabledContentColor)
}

@Composable
private fun hostButtonColors(colors: ButtonColors) = MiuixButtonDefaults.buttonColors(
    color = colors.containerColor,
    disabledColor = colors.disabledContainerColor,
    contentColor = colors.contentColor,
    disabledContentColor = colors.disabledContentColor,
)

object IconButtonDefaults {
    @Composable
    fun iconButtonColors(
        contentColor: Color = LocalContentColor.current,
        disabledContentColor: Color = contentColor.copy(alpha = 0.38f),
    ) = Pair(contentColor, disabledContentColor)
}

@Composable
fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    contentPadding: PaddingValues = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val transparent = ButtonColors(
        containerColor = Color.Transparent,
        contentColor = colors.contentColor,
        disabledContainerColor = Color.Transparent,
        disabledContentColor = colors.disabledContentColor,
    )
    val host = hostButtonColors(transparent)
    MiuixButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        minWidth = 0.dp,
        minHeight = 48.dp,
        colors = host,
        insideMargin = contentPadding,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (enabled) colors.contentColor else colors.disabledContentColor,
            LocalTextStyle provides MaterialTheme.typography.bodyMedium,
        ) { content() }
    }
}

@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = ButtonDefaults.InsideMargin,
    content: @Composable RowScope.() -> Unit,
) {
    val host = hostButtonColors(colors)
    MiuixButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = host,
        insideMargin = contentPadding,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (enabled) colors.contentColor else colors.disabledContentColor,
        ) { content() }
    }
}

@Composable
fun FilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    content: @Composable RowScope.() -> Unit,
) = Button(onClick, modifier, enabled, colors, content = content)

@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    border: BorderStroke? = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = if (enabled) 1f else 0.38f)),
    contentPadding: PaddingValues = ButtonDefaults.InsideMargin,
    content: @Composable RowScope.() -> Unit,
) {
    val transparent = ButtonColors(
        containerColor = Color.Transparent,
        contentColor = colors.contentColor,
        disabledContainerColor = Color.Transparent,
        disabledContentColor = colors.disabledContentColor,
    )
    val host = hostButtonColors(transparent)
    val shape = RoundedCornerShape(ButtonDefaults.CornerRadius)
    MiuixButton(
        onClick = onClick,
        modifier = modifier.then(if (border != null) Modifier.border(border, shape) else Modifier),
        enabled = enabled,
        colors = host,
        insideMargin = contentPadding,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (enabled) colors.contentColor else colors.disabledContentColor,
        ) { content() }
    }
}

@Composable
fun IconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: Pair<Color, Color> = IconButtonDefaults.iconButtonColors(),
    content: @Composable () -> Unit,
) {
    MiuixIconButton(onClick = onClick, modifier = modifier, enabled = enabled) {
        CompositionLocalProvider(
            LocalContentColor provides if (enabled) colors.first else colors.second,
        ) { content() }
    }
}

@Composable
fun IconToggleButton(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    MiuixIconButton(
        onClick = { onCheckedChange(!checked) },
        modifier = modifier,
        enabled = enabled,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (checked) colors.primary else colors.onSurfaceVariant,
        ) { content() }
    }
}

@Composable
fun FilledTonalIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val tint = if (enabled) colors.secondaryVariant else colors.disabledSecondaryVariant
    MiuixIconButton(
        onClick = onClick,
        modifier = modifier.clip(CircleShape).background(tint),
        enabled = enabled,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (enabled) colors.onSecondaryVariant else colors.disabledOnSecondaryVariant,
        ) { content() }
    }
}

@Composable
fun ExtendedFloatingActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    icon: @Composable () -> Unit = {},
    text: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .heightIn(min = 56.dp)
            .shadow(6.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(containerColor)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                icon()
                text()
            }
        }
    }
}

@Composable
fun FilledIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) = FilledTonalIconButton(onClick, modifier, enabled, content)
