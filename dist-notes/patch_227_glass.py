#!/usr/bin/env python3
from pathlib import Path

ROOT = Path("/workspace/holyvideo-plaza-import")
browse = ROOT / "app/src/main/java/com/holyvideo/app/ui/compose/CmsBrowseScreens.kt"
drama = ROOT / "app/src/main/java/com/holyvideo/app/ui/compose/DramaSpaceScreen.kt"
gradle = ROOT / "app/build.gradle.kts"

# --- version bump ---
g = gradle.read_text()
g2 = g.replace("versionCode = 251", "versionCode = 252", 1).replace('versionName = "1.7.226"', 'versionName = "1.7.227"', 1)
assert g2 != g, "version bump failed"
gradle.write_text(g2)

# --- DramaSpaceScreen.kt ---
d = drama.read_text()

# Add glass imports if missing
if "glassPanel" not in d:
    d = d.replace(
        "import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported\n",
        "import top.yukonga.miuix.kmp.glass.glassPanel\n"
        "import top.yukonga.miuix.kmp.material.GlassDefaults\n"
        "import top.yukonga.miuix.kmp.material.GlassShape\n"
        "import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported\n",
        1,
    )

# Search field: dark glass
old_search = '''                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(MiuixTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 14.dp, vertical = 10.dp),'''

new_search = '''                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .then(
                            if (darkButtons) {
                                val backdrop = LocalCatalogPageBackdrop.current
                                if (backdrop != null && isRuntimeShaderSupported()) {
                                    Modifier.glassPanel(
                                        backdrop = backdrop,
                                        shape = GlassShape(20.dp),
                                        style = GlassDefaults.style(true),
                                        shadow = null,
                                        shading = true,
                                    )
                                } else {
                                    Modifier.clip(RoundedCornerShape(20.dp)).background(MiuixTheme.colorScheme.surfaceContainer)
                                }
                            } else {
                                Modifier.clip(RoundedCornerShape(20.dp)).background(MiuixTheme.colorScheme.surfaceContainer)
                            },
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),'''
assert old_search in d, "search field block missing"
d = d.replace(old_search, new_search, 1)

# Unselected filter chips in dark: glass like CmsDarkGlassAction
old_filter = '''                            } else if (darkButtons) {
                                // Unselected filter: same dark rounded fill and light text as the
                                // home drama card's 收藏 / 历史 squares.
                                Text(
                                    label,
                                    color = onSurface,
                                    style = MiuixTheme.textStyles.footnote1,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(MiuixTheme.colorScheme.surfaceContainer)
                                        .clickable { filter = index }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            } else {'''

new_filter = '''                            } else if (darkButtons) {
                                // Unselected filter: same glass as selected / source-home chips.
                                CmsDarkGlassAction(
                                    label,
                                    style = MiuixTheme.textStyles.footnote1,
                                ) { filter = index }
                            } else {'''
assert old_filter in d, "filter block missing"
d = d.replace(old_filter, new_filter, 1)

# WidgetSquare: dark glass
old_widget = '''@Composable
private fun WidgetSquare(
    label: String,
    icon: Int,
    onClick: () -> Unit,
    subtle: Color,
    onSurface: Color,
) {
    Column(
        Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(subtle)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painterResource(icon),
            contentDescription = label,
            modifier = Modifier.size(20.dp),
            colorFilter = ColorFilter.tint(onSurface),
        )
        Spacer(Modifier.height(4.dp))
        Text(label, color = onSurface, style = MiuixTheme.textStyles.footnote2, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}'''

new_widget = '''@Composable
private fun WidgetSquare(
    label: String,
    icon: Int,
    onClick: () -> Unit,
    subtle: Color,
    onSurface: Color,
) {
    // Dark: same glass as source-home label chips. Light keeps the solid fill.
    val dark = catalogWashDark()
    val backdrop = LocalCatalogPageBackdrop.current
    val shell = Modifier.size(56.dp).then(
        if (dark && backdrop != null && isRuntimeShaderSupported()) {
            Modifier.glassPanel(
                backdrop = backdrop,
                shape = GlassShape(14.dp),
                style = GlassDefaults.style(true),
                shadow = null,
                shading = true,
            )
        } else {
            Modifier.clip(RoundedCornerShape(14.dp)).background(subtle)
        },
    ).clickable(onClick = onClick)
    Column(
        shell,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painterResource(icon),
            contentDescription = label,
            modifier = Modifier.size(20.dp),
            colorFilter = ColorFilter.tint(onSurface),
        )
        Spacer(Modifier.height(4.dp))
        Text(label, color = onSurface, style = MiuixTheme.textStyles.footnote2, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}'''
assert old_widget in d, "WidgetSquare missing"
d = d.replace(old_widget, new_widget, 1)
drama.write_text(d)
print("DramaSpaceScreen.kt patched")

# --- CmsBrowseScreens.kt ---
b = browse.read_text()

# Insert cmsDarkGlassFill helper after CmsDarkGlassAction
helper_anchor = '''@Composable
internal fun CmsDoorMark(icon: ImageVector) {'''

helper = '''/**
 * Dark glass fill for pills, search shells, and small cards on catalog wash pages.
 * Same glass as [CmsDoorChip] / [CmsDarkGlassAction]. Light and no-backdrop keep [fallback].
 */
@Composable
internal fun Modifier.cmsDarkGlassFill(
    fallback: Color,
    corner: Dp = 16.dp,
): Modifier {
    val dark = catalogWashDark()
    val backdrop = LocalCatalogPageBackdrop.current
    return if (dark && backdrop != null && isRuntimeShaderSupported()) {
        this.glassPanel(
            backdrop = backdrop,
            shape = GlassShape(corner),
            style = GlassDefaults.style(true),
            shadow = null,
            shading = true,
        )
    } else {
        this.clip(RoundedCornerShape(corner)).background(fallback)
    }
}

@Composable
internal fun CmsDoorMark(icon: ImageVector) {'''

assert helper_anchor in b, "CmsDoorMark anchor missing"
if "fun Modifier.cmsDarkGlassFill(" not in b:
    b = b.replace(helper_anchor, helper, 1)

# CmsDirectoryCard
old_card = '''@Composable
private fun CmsDirectoryCard(
    palette: CmsDirectoryPalette,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(palette.card),
        content = content,
    )
}'''

new_card = '''@Composable
private fun CmsDirectoryCard(
    palette: CmsDirectoryPalette,
    content: @Composable ColumnScope.() -> Unit,
) {
    // Dark: source-home label glass. Light keeps the white card from the design.
    if (palette.dark) {
        CatalogGlassPanel(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            content = content,
        )
    } else {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(palette.card),
            content = content,
        )
    }
}'''
assert old_card in b, "CmsDirectoryCard missing"
b = b.replace(old_card, new_card, 1)

# CmsDirectorySearch fill
old_dir_search = '''    Row(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(CircleShape)
            .background(palette.searchFill)
            .then(
                if (focused) Modifier.border(1.dp, palette.accentBorder.copy(alpha = 0.6f), CircleShape) else Modifier,
            )
            .padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {'''

new_dir_search = '''    Row(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .cmsDarkGlassFill(fallback = palette.searchFill, corner = 23.dp)
            .then(
                if (focused) Modifier.border(1.dp, palette.accentBorder.copy(alpha = 0.6f), CircleShape) else Modifier,
            )
            .padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {'''
assert old_dir_search in b, "CmsDirectorySearch missing"
b = b.replace(old_dir_search, new_dir_search, 1)

# CmsPlainTagChip
old_plain = '''    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val active = selected || pressed
    val shape = CircleShape
    Row(
        Modifier
            .height(40.dp)
            .clip(shape)
            .background(if (active) palette.accentFill else palette.chip)
            .then(if (active) Modifier.border(1.5.dp, palette.accentBorder, shape) else Modifier)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {'''

new_plain = '''    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val active = selected || pressed
    val shape = CircleShape
    // Active keeps the blue outline fill. Idle dark uses source-home glass; light keeps chip gray.
    val shell = if (active) {
        Modifier
            .clip(shape)
            .background(palette.accentFill)
            .border(1.5.dp, palette.accentBorder, shape)
    } else {
        Modifier.cmsDarkGlassFill(fallback = palette.chip, corner = 20.dp)
    }
    Row(
        Modifier
            .height(40.dp)
            .then(shell)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {'''
assert old_plain in b, "CmsPlainTagChip missing"
b = b.replace(old_plain, new_plain, 1)

# CmsSearchHistoryChip
old_hist = '''@Composable
private fun CmsSearchHistoryChip(label: String, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Box(
        Modifier
            .heightIn(min = 36.dp)
            .cmsPressed(onClick = onClick)
            .clip(RoundedCornerShape(999.dp))
            .background(colors.surfaceContainer)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {'''

new_hist = '''@Composable
private fun CmsSearchHistoryChip(label: String, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Box(
        Modifier
            .heightIn(min = 36.dp)
            .cmsDarkGlassFill(fallback = colors.surfaceContainer, corner = 999.dp)
            .cmsPressed(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {'''
assert old_hist in b, "CmsSearchHistoryChip missing"
b = b.replace(old_hist, new_hist, 1)

# CmsEpisodeChip
old_ep = '''@Composable
internal fun CmsEpisodeChip(
    label: String,
    cleartext: Boolean,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val fill = if (selected) colors.primary else colors.surfaceContainer
    val ink = when {
        selected -> colors.onPrimary
        cleartext -> colors.primary
        else -> colors.onSurface
    }
    Box(
        modifier
            .heightIn(min = 48.dp)
            .cmsPressed(onClick = onClick)
            .clip(RoundedCornerShape(16.dp))
            .background(fill)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = ink, style = MiuixTheme.textStyles.button, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}'''

new_ep = '''@Composable
internal fun CmsEpisodeChip(
    label: String,
    cleartext: Boolean,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ink = when {
        selected -> colors.onPrimary
        cleartext -> colors.primary
        else -> colors.onSurface
    }
    // Selected stays primary. Idle dark uses source-home glass; light keeps surfaceContainer.
    val shell = if (selected) {
        Modifier.clip(RoundedCornerShape(16.dp)).background(colors.primary)
    } else {
        Modifier.cmsDarkGlassFill(fallback = colors.surfaceContainer, corner = 16.dp)
    }
    Box(
        modifier
            .heightIn(min = 48.dp)
            .then(shell)
            .cmsPressed(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = ink, style = MiuixTheme.textStyles.button, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}'''
assert old_ep in b, "CmsEpisodeChip missing"
b = b.replace(old_ep, new_ep, 1)

# CmsChips - replace the forEachIndexed body carefully
old_chips_loop = '''        labels.forEachIndexed { index, label ->
            val on = index == selected
            val fill by animateColorAsState(
                if (on) colors.primary else colors.surfaceContainer,
                tween(motion),
                label = "cms-chip",
            )
            val ink by animateColorAsState(
                if (on) colors.onPrimary else colors.onSurface,
                tween(motion),
                label = "cms-chip-ink",
            )
            Surface(
                onClick = { onSelect(index) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .onGloballyPositioned { coordinates ->
                        val start = coordinates.positionInParent().x.roundToInt()
                        val width = coordinates.size.width
                        val known = frames[index]
                        if (known == null || known.first != start || known.second != width) {
                            frames[index] = start to width
                        }
                    },
                shape = RoundedCornerShape(16.dp),
                color = fill,
            ) {
                Box(
                    Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = ink,
                        style = MiuixTheme.textStyles.button,
                        maxLines = 1,
                    )
                }
            }
        }'''

new_chips_loop = '''        val darkGlass = catalogWashDark()
        labels.forEachIndexed { index, label ->
            val on = index == selected
            val position = Modifier
                .heightIn(min = 48.dp)
                .onGloballyPositioned { coordinates ->
                    val start = coordinates.positionInParent().x.roundToInt()
                    val width = coordinates.size.width
                    val known = frames[index]
                    if (known == null || known.first != start || known.second != width) {
                        frames[index] = start to width
                    }
                }
            if (darkGlass && !on) {
                // Idle dark filter: source-home glass. Selected stays primary below.
                Box(
                    position
                        .cmsDarkGlassFill(fallback = colors.surfaceContainer, corner = 16.dp)
                        .clickable { onSelect(index) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = colors.onSurface,
                        style = MiuixTheme.textStyles.button,
                        maxLines = 1,
                    )
                }
            } else {
                val fill by animateColorAsState(
                    if (on) colors.primary else colors.surfaceContainer,
                    tween(motion),
                    label = "cms-chip",
                )
                val ink by animateColorAsState(
                    if (on) colors.onPrimary else colors.onSurface,
                    tween(motion),
                    label = "cms-chip-ink",
                )
                Surface(
                    onClick = { onSelect(index) },
                    modifier = position,
                    shape = RoundedCornerShape(16.dp),
                    color = fill,
                ) {
                    Box(
                        Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            color = ink,
                            style = MiuixTheme.textStyles.button,
                            maxLines = 1,
                        )
                    }
                }
            }
        }'''
assert old_chips_loop in b, "CmsChips loop missing"
b = b.replace(old_chips_loop, new_chips_loop, 1)

# PluginChoicePanel background
old_panel = '''        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = cap)
                .clip(RoundedCornerShape(CmsSheetChrome.RADIUS_DP.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .padding(16.dp),
        ) {'''

new_panel = '''        val sheetCorner = CmsSheetChrome.RADIUS_DP.dp
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = cap)
                .cmsDarkGlassFill(fallback = MiuixTheme.colorScheme.surfaceContainer, corner = sheetCorner)
                .padding(16.dp),
        ) {'''
assert old_panel in b, "PluginChoicePanel missing"
b = b.replace(old_panel, new_panel, 1)

# Detail line button (surface -> glass in dark)
old_line = '''                if (shown.lines.isNotEmpty()) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MiuixTheme.colorScheme.surface)
                            .cmsPressed(onClick = onLines),
                        contentAlignment = Alignment.Center,
                    ) {'''

new_line = '''                if (shown.lines.isNotEmpty()) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .cmsDarkGlassFill(fallback = MiuixTheme.colorScheme.surface, corner = 16.dp)
                            .cmsPressed(onClick = onLines),
                        contentAlignment = Alignment.Center,
                    ) {'''
assert old_line in b, "detail line button missing"
b = b.replace(old_line, new_line, 1)

browse.write_text(b)
print("CmsBrowseScreens.kt patched")
print("done")
