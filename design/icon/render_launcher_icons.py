#!/usr/bin/env python3
"""Build HolyVideo launcher icons from the selected design D artwork.

The concept image is a rounded preview on a white page. That frame is not
part of the icon. The adaptive background is the artwork's flat warm ivory,
full bleed, and the foreground is the coral play emblem with the white H.
Launcher masks supply the circle, squircle, and rounded square.

1.7.25 scales that foreground — coral emblem, white H, and shadow together —
to 0.8 of the 1.7.24 raster, about the center of its visual bounding box.
The ivory field and the mask canvases stay full size. The system splash uses
this same adaptive icon, so it is not inset a second time.
"""

from __future__ import annotations

from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont
from scipy import ndimage

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "design" / "icon" / "holyvideo-icon-d-source.jpg"
RES = ROOT / "app" / "src" / "main" / "res"
OUT = ROOT / "design" / "icon"

CORAL = np.array([255, 98, 91], np.float32)
# Measured from the flat field inside the concept, away from the emblem.
IVORY = np.array([253, 250, 243], np.float32)
# Linear scale of the 1.7.24 foreground artwork. The ivory container is not scaled.
ARTWORK_SCALE = 0.8
# Low enough to include the soft outer shadow, high enough to ignore resampling dust.
BOUNDS_ALPHA = 16

DENSITIES = {
    "mdpi": 1,
    "hdpi": 1.5,
    "xhdpi": 2,
    "xxhdpi": 3,
    "xxxhdpi": 4,
}


def build_layers(rgb: np.ndarray):
    red, green, blue = rgb[:, :, 0], rgb[:, :, 1], rgb[:, :, 2]
    score = red - np.maximum(green, blue)
    height, width = score.shape
    # Soft coverage follows the artwork's own edge instead of a jagged threshold.
    coral_cover = np.clip((score - 55.0) / 28.0, 0.0, 1.0).astype(np.float32)
    whitest = np.minimum(np.minimum(red, green), blue)
    white_cover = np.clip((whitest - 236.0) / 16.0, 0.0, 1.0).astype(np.float32)

    coral_core = ndimage.binary_opening(coral_cover > 0.55, iterations=1)
    coral_core = ndimage.binary_closing(coral_core, iterations=1)
    page_labels, _ = ndimage.label(whitest > 250)
    page = page_labels == page_labels[0, 0]
    dist_coral = ndimage.distance_transform_edt(~coral_core)
    letter_core = (white_cover > 0.72) & ~page & ~coral_core & (dist_coral < 55)
    letter_core = ndimage.binary_opening(letter_core, iterations=1)
    labels, count = ndimage.label(letter_core)
    if count:
        sizes = np.bincount(labels.ravel())
        letter_core = (labels > 0) & (sizes[labels] >= 80)
    # Fill the whole counter. Clearly white pixels may sit far from the coral;
    # the ivory field is not that white, so the fill stops at the open side of the H.
    # The last few pixels of the fringe are included only beside the coral.
    letter_region = letter_core.copy()
    for _ in range(48):
        grown = ndimage.binary_dilation(letter_region) & ~coral_core & ~page
        grown &= (white_cover > 0.65) | (dist_coral <= 6)
        if np.array_equal(grown, letter_region):
            break
        letter_region = grown
    letter_region |= ndimage.binary_fill_holes(coral_core) & ~coral_core
    coral_zone = ndimage.binary_dilation(coral_core, iterations=2) & ~letter_region
    letter_zone = ndimage.binary_dilation(letter_region, iterations=1) & ~coral_core

    coral = coral_cover * coral_zone
    letter = white_cover * letter_zone * (1.0 - coral)
    # Where the two covers both fade, give the remainder to whichever is closer
    # so the ivory background cannot show through the counter.
    fringe = (dist_coral <= 4) & letter_zone & (coral + letter < 0.85)
    coral = np.maximum(coral, fringe * (1.0 - letter) * (dist_coral <= ndimage.distance_transform_edt(~letter_region)))
    letter = np.clip(letter + fringe * (1.0 - coral), 0, 1)

    content = ~page
    left, right, top, bottom = [], [], [], []
    for y in range(height // 2 - 24, height // 2 + 24):
        xs = np.flatnonzero(content[y])
        left.append(xs[0])
        right.append(xs[-1])
    for x in range(width // 2 - 24, width // 2 + 24):
        ys = np.flatnonzero(content[:, x])
        top.append(ys[0])
        bottom.append(ys[-1])
    left_edge, right_edge = float(np.median(left)), float(np.median(right))
    top_edge, bottom_edge = float(np.median(top)), float(np.median(bottom))
    side = int(round(max(right_edge - left_edge, bottom_edge - top_edge)))
    origin_x = int(round((left_edge + right_edge) / 2 - side / 2))
    origin_y = int(round((top_edge + bottom_edge) / 2 - side / 2))

    silhouette = (coral > 0.45) | (letter > 0.45)
    outside = ndimage.distance_transform_edt(~silhouette)
    luminance = 0.2126 * red + 0.7152 * green + 0.0722 * blue
    reference = float(0.2126 * IVORY[0] + 0.7152 * IVORY[1] + 0.0722 * IVORY[2])
    darkening = reference - luminance
    shadow_region = (outside >= 1.0) & (outside <= 28.0) & (score < 24) & (darkening > 6) & ~page
    shadow = np.zeros((height, width), np.float32)
    shadow[shadow_region] = np.clip((darkening[shadow_region] - 4.0) / (reference * 0.9), 0, 0.40)
    shadow = np.asarray(
        Image.fromarray(np.clip(shadow * 255, 0, 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(1.5)),
        np.float32,
    ) / 255.0

    tile = (slice(origin_y, origin_y + side), slice(origin_x, origin_x + side))
    return coral[tile], letter[tile], shadow[tile]


def downsample(mask: np.ndarray, size: int) -> np.ndarray:
    image = Image.fromarray(np.clip(mask * 255.0, 0, 255).astype(np.uint8))
    return np.asarray(image.resize((size, size), Image.Resampling.BOX), np.float32) / 255.0


def composite(size: int, coral: np.ndarray, letter: np.ndarray, shadow: np.ndarray):
    coverage_coral = downsample(coral.astype(np.float32), size)
    coverage_letter = downsample(letter.astype(np.float32), size)
    coverage_shadow = downsample(shadow, size)
    # The letter and the coral share the edge. Coral stays on top.
    coverage_letter = np.clip(coverage_letter * (1.0 - coverage_coral), 0, 1)
    coverage_shadow = np.clip(coverage_shadow * (1.0 - coverage_coral) * (1.0 - coverage_letter), 0, 1)

    def over(base_rgb, base_alpha, src_rgb, src_alpha):
        src_alpha = src_alpha[..., None]
        out_alpha = src_alpha + base_alpha * (1.0 - src_alpha)
        out_rgb = src_rgb * src_alpha + base_rgb * base_alpha * (1.0 - src_alpha)
        return out_rgb, out_alpha

    transparent = np.zeros((size, size, 1), np.float32)
    black = np.zeros((size, size, 3), np.float32)
    white = np.ones((size, size, 3), np.float32) * 255.0
    coral_rgb = np.ones((size, size, 3), np.float32) * CORAL

    rgb, alpha = over(black, transparent, black, coverage_shadow)
    rgb, alpha = over(rgb, alpha, white, coverage_letter)
    rgb, alpha = over(rgb, alpha, coral_rgb, coverage_coral)
    straight = np.divide(rgb, np.maximum(alpha, 1e-6))
    foreground = np.concatenate([np.clip(straight, 0, 255), np.clip(alpha * 255.0, 0, 255)], axis=2)

    ivory = np.ones((size, size, 3), np.float32) * IVORY
    opaque = np.ones((size, size, 1), np.float32)
    rgb, alpha = over(ivory, opaque, black, coverage_shadow)
    rgb, alpha = over(rgb, alpha, white, coverage_letter)
    rgb, alpha = over(rgb, alpha, coral_rgb, coverage_coral)
    composed = np.clip(rgb, 0, 255)
    monochrome = np.concatenate(
        [np.ones((size, size, 3), np.float32) * 255.0, coverage_coral[..., None] * 255.0],
        axis=2,
    )
    return foreground.astype(np.uint8), composed.astype(np.uint8), monochrome.astype(np.uint8)


def visual_bounds(alpha: np.ndarray, threshold: int = BOUNDS_ALPHA):
    ys, xs = np.nonzero(alpha >= threshold)
    if xs.size == 0:
        raise SystemExit("artwork bounds are empty")
    left, right = int(xs.min()), int(xs.max())
    top, bottom = int(ys.min()), int(ys.max())
    # Center of the pixel span, not the center of the first and last indices.
    center = ((left + right + 1) / 2.0, (top + bottom + 1) / 2.0)
    return left, top, right, bottom, center


def scale_rgba(image: np.ndarray, scale: float, center: tuple[float, float]) -> np.ndarray:
    """Scale straight-alpha RGBA about center. Output canvas size is unchanged."""
    cx, cy = center
    inverse = 1.0 / scale
    matrix = np.array([[inverse, 0.0], [0.0, inverse]], np.float64)
    offset = np.array([cy * (1.0 - inverse), cx * (1.0 - inverse)], np.float64)
    straight = image.astype(np.float64)
    premul = straight.copy()
    premul[:, :, :3] *= straight[:, :, 3:4] / 255.0
    scaled = np.empty_like(premul)
    for channel in range(4):
        scaled[:, :, channel] = ndimage.affine_transform(
            premul[:, :, channel],
            matrix,
            offset=offset,
            order=3,
            mode="constant",
            cval=0.0,
            prefilter=True,
        )
    scaled = np.clip(scaled, 0.0, 255.0)
    alpha = scaled[:, :, 3]
    result = np.zeros_like(scaled)
    result[:, :, 3] = alpha
    visible = alpha >= 1.0
    for channel in range(3):
        color = np.zeros_like(alpha)
        np.divide(scaled[:, :, channel], alpha / 255.0, out=color, where=visible)
        result[:, :, channel] = np.clip(color, 0.0, 255.0)
    return np.rint(result).astype(np.uint8)


def recompose_ivory(foreground: np.ndarray) -> np.ndarray:
    """Lay the foreground on a new full-bleed ivory field. The field is not scaled."""
    cover = foreground[:, :, 3:4].astype(np.float64) / 255.0
    rgb = foreground[:, :, :3].astype(np.float64) * cover + IVORY.astype(np.float64) * (1.0 - cover)
    composed = np.clip(np.rint(rgb), 0, 255).astype(np.uint8)
    composed[foreground[:, :, 3] == 0] = np.rint(IVORY).astype(np.uint8)
    return composed


def place_artwork(foreground: np.ndarray, monochrome: np.ndarray):
    """Shrink the emblem, the H, and the shadow together around their shared center."""
    *_, center = visual_bounds(foreground[:, :, 3])
    placed = scale_rgba(foreground, ARTWORK_SCALE, center)
    placed_mono = scale_rgba(monochrome, ARTWORK_SCALE, center)
    return placed, recompose_ivory(placed), placed_mono


def assert_scaled(before: np.ndarray, after: np.ndarray, label: str, center: tuple[float, float]):
    left, top, right, bottom, old_center = visual_bounds(before[:, :, 3])
    new_left, new_top, new_right, new_bottom, new_center = visual_bounds(after[:, :, 3])
    old_w = right - left + 1
    old_h = bottom - top + 1
    new_w = new_right - new_left + 1
    new_h = new_bottom - new_top + 1
    expected = (
        center[0] + ARTWORK_SCALE * (old_center[0] - center[0]),
        center[1] + ARTWORK_SCALE * (old_center[1] - center[1]),
    )
    width_ratio = new_w / old_w
    height_ratio = new_h / old_h
    if abs(width_ratio - ARTWORK_SCALE) > 0.03 or abs(height_ratio - ARTWORK_SCALE) > 0.03:
        raise SystemExit(f"{label} scale {width_ratio:.4f} x {height_ratio:.4f}, expected {ARTWORK_SCALE}")
    if abs(width_ratio - height_ratio) > 0.02:
        raise SystemExit(f"{label} stretched {width_ratio:.4f} x {height_ratio:.4f}")
    if abs(new_center[0] - expected[0]) > 1.6 or abs(new_center[1] - expected[1]) > 1.6:
        raise SystemExit(f"{label} center {new_center} expected {expected}")
    print(
        f"{label} {old_w}x{old_h} -> {new_w}x{new_h} "
        f"ratio {width_ratio:.4f} x {height_ratio:.4f} center {new_center[0]:.2f},{new_center[1]:.2f}"
    )


def mask_alpha(size: int, kind: str) -> np.ndarray:
    yy, xx = np.mgrid[0:size, 0:size]
    if kind == "circle":
        radius = np.sqrt((xx + 0.5 - size / 2) ** 2 + (yy + 0.5 - size / 2) ** 2)
        return np.clip(size / 2 - radius + 0.65, 0, 1)
    if kind == "squircle":
        nx = (xx + 0.5) / size * 2 - 1
        ny = (yy + 0.5) / size * 2 - 1
        norm = (np.abs(nx) ** 4.5 + np.abs(ny) ** 4.5) ** (1 / 4.5)
        return np.clip((1 - norm) * (size / 5.0), 0, 1)
    if kind == "roundrect":
        radius = size * 0.22
        ax = np.abs(xx + 0.5 - size / 2)
        ay = np.abs(yy + 0.5 - size / 2)
        dx = np.maximum(ax - (size / 2 - radius), 0)
        dy = np.maximum(ay - (size / 2 - radius), 0)
        return np.clip(radius - np.sqrt(dx * dx + dy * dy) + 0.7, 0, 1)
    raise ValueError(kind)


def apply_mask(composed: np.ndarray, kind: str) -> Image.Image:
    size = composed.shape[0]
    image = Image.fromarray(composed, "RGB").convert("RGBA")
    alpha = (mask_alpha(size, kind) * 255).astype(np.uint8)
    image.putalpha(Image.fromarray(alpha))
    return image


def save_png(path: Path, array: np.ndarray, mode: str):
    path.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(array, mode).save(path, optimize=True)


def assert_clean(foreground: np.ndarray, composed: np.ndarray):
    alpha = foreground[:, :, 3]
    opaque = alpha > 240
    coral = opaque & (foreground[:, :, 0] > 220) & (foreground[:, :, 1] < 140)
    white = opaque & (foreground[:, :, 0] > 248) & (foreground[:, :, 1] > 248) & (foreground[:, :, 2] > 248)
    if coral.sum() < 100 or white.sum() < 20:
        raise SystemExit(f"emblem separated poorly: coral {coral.sum()} white {white.sum()}")
    size = alpha.shape[0]
    ys, xs = np.nonzero(alpha > 24)
    radius = np.sqrt((xs - (size - 1) / 2) ** 2 + (ys - (size - 1) / 2) ** 2)
    limit = size * 0.46
    if radius.max() >= limit:
        raise SystemExit(f"emblem reaches {radius.max():.1f}px, circle limit is {limit:.1f}px")
    # Ivory squeezed between coral and the white H is a crack, not the open counter.
    coral_body = (composed[:, :, 0] > 220) & (composed[:, :, 1] < 150)
    white_body = (composed[:, :, 0] > 246) & (composed[:, :, 1] > 246) & (composed[:, :, 2] > 246)
    ivory_body = (
        (np.abs(composed[:, :, 0].astype(np.int16) - 253) < 4)
        & (np.abs(composed[:, :, 1].astype(np.int16) - 250) < 4)
        & (np.abs(composed[:, :, 2].astype(np.int16) - 243) < 5)
    )
    crack = ivory_body & ndimage.binary_dilation(coral_body) & ndimage.binary_dilation(white_body)
    if int(crack.sum()) > 8:
        raise SystemExit(f"ivory crack between coral and H: {int(crack.sum())} px")
    corners = [composed[0, 0], composed[0, -1], composed[-1, 0], composed[-1, -1]]
    for pixel in corners:
        if abs(int(pixel[0]) - 253) > 2 or abs(int(pixel[1]) - 250) > 2 or abs(int(pixel[2]) - 243) > 2:
            raise SystemExit(f"square corner is not full-bleed ivory: {tuple(int(v) for v in pixel)}")
    if foreground[0, 0, 3] != 0 or foreground[-1, -1, 3] != 0:
        raise SystemExit("foreground corner is not transparent")


def contact_sheet(source: Image.Image, coral, letter, shadow):
    try:
        font = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", 22)
    except OSError:
        font = ImageFont.load_default()

    def label(image: Image.Image, text: str, cell: int = 300) -> Image.Image:
        canvas = Image.new("RGB", (cell, cell + 44), (24, 24, 24))
        fitted = image.convert("RGBA")
        resample = Image.Resampling.NEAREST if fitted.size[0] <= 96 else Image.Resampling.LANCZOS
        fitted = fitted.resize((cell - 28, cell - 28), resample)
        canvas.paste(fitted, (14, 12), fitted)
        draw = ImageDraw.Draw(canvas)
        draw.text((14, cell + 10), text, font=font, fill=(245, 245, 245))
        return canvas

    def framed(array, mode):
        return Image.fromarray(array, mode)

    tiles = []
    tiles.append(label(source, "source artwork"))
    raw = composite(512, coral, letter, shadow)
    master = place_artwork(raw[0], raw[2])
    tiles.append(label(framed(master[0], "RGBA"), "foreground x0.8"))
    tiles.append(label(framed(master[1], "RGB"), "full-bleed square"))
    tiles.append(label(apply_mask(master[1], "circle"), "circle mask"))
    tiles.append(label(apply_mask(master[1], "squircle"), "squircle mask"))
    tiles.append(label(apply_mask(master[1], "roundrect"), "rounded-rect mask"))

    guided = framed(master[1], "RGB").convert("RGBA")
    draw = ImageDraw.Draw(guided)
    for fraction, color in ((66 / 108, (20, 20, 20, 220)), (72 / 108, (20, 70, 170, 220))):
        inset = 512 * (1 - fraction) / 2
        draw.ellipse([inset, inset, 512 - inset, 512 - inset], outline=color, width=2)
    tiles.append(label(guided, "guides 66dp and 72dp"))

    mono_dark = Image.alpha_composite(Image.new("RGBA", (512, 512), (18, 18, 18, 255)), framed(master[2], "RGBA"))
    mono_light = Image.alpha_composite(Image.new("RGBA", (512, 512), (236, 236, 236, 255)), framed(master[2], "RGBA"))
    tiles.append(label(mono_dark, "monochrome on dark"))
    tiles.append(label(mono_light, "monochrome on light"))

    for name, scale in DENSITIES.items():
        legacy = int(round(48 * scale))
        foreground, _, monochrome = composite(legacy, coral, letter, shadow)
        _, composed, _ = place_artwork(foreground, monochrome)
        tiles.append(label(framed(composed, "RGB"), f"{name} {legacy}px"))
        tiles.append(label(apply_mask(composed, "circle"), f"{name} round"))

    columns = 6
    cell_w, cell_h = tiles[0].size
    rows = (len(tiles) + columns - 1) // columns
    sheet = Image.new("RGB", (columns * cell_w, rows * cell_h), (12, 12, 12))
    for index, tile in enumerate(tiles):
        sheet.paste(tile, ((index % columns) * cell_w, (index // columns) * cell_h))
    sheet.save(OUT / "preview-contact-sheet.png", optimize=True)


def fit_masked(composed: np.ndarray, kind: str, size: int) -> Image.Image:
    image = Image.fromarray(composed, "RGB").resize((size, size), Image.Resampling.LANCZOS)
    return apply_mask(np.asarray(image), kind)


def splash_panel(icon: Image.Image, title: str, font: ImageFont.ImageFont) -> Image.Image:
    panel = Image.new("RGB", (440, 620), (0, 0, 0))
    placed = icon if icon.size == (268, 268) else icon.resize((268, 268), Image.Resampling.LANCZOS)
    panel.paste(placed, ((440 - 268) // 2, 150), placed)
    draw = ImageDraw.Draw(panel)
    draw.text((24, 28), title, font=font, fill=(245, 245, 245))
    draw.text((24, 568), "system splash uses this icon", font=font, fill=(180, 180, 180))
    return panel


def outline_overlay(before_alpha: np.ndarray, after_alpha: np.ndarray, size: int) -> Image.Image:
    before = np.asarray(
        Image.fromarray((before_alpha >= BOUNDS_ALPHA).astype(np.uint8) * 255).resize(
            (size, size), Image.Resampling.NEAREST
        )
    ) > 0
    after = np.asarray(
        Image.fromarray((after_alpha >= BOUNDS_ALPHA).astype(np.uint8) * 255).resize(
            (size, size), Image.Resampling.NEAREST
        )
    ) > 0
    field = np.ones((size, size, 3), np.uint8)
    field[:, :] = np.rint(IVORY).astype(np.uint8)
    before_edge = before & ~ndimage.binary_erosion(before, iterations=3)
    after_edge = after & ~ndimage.binary_erosion(after, iterations=3)
    field[before_edge] = (90, 78, 70)
    field[after_edge] = (255, 98, 91)
    masked = apply_mask(field, "squircle")
    return masked


def comparison_sheet(coral, letter, shadow):
    try:
        font = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", 22)
        small = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", 18)
    except OSError:
        font = ImageFont.load_default()
        small = font

    raw_fg, raw_square, raw_mono = composite(432, coral, letter, shadow)
    new_fg, new_square, _ = place_artwork(raw_fg, raw_mono)
    masks = ("square", "circle", "squircle", "roundrect")

    def present(square: np.ndarray, kind: str, size: int = 268) -> Image.Image:
        if kind == "square":
            return Image.fromarray(square, "RGB").resize((size, size), Image.Resampling.LANCZOS).convert("RGBA")
        return fit_masked(square, kind, size)

    def cell(image: Image.Image, caption: str) -> Image.Image:
        tile = Image.new("RGB", (300, 348), (18, 18, 18))
        fitted = image.convert("RGBA")
        if fitted.size != (268, 268):
            fitted = fitted.resize((268, 268), Image.Resampling.LANCZOS)
        tile.paste(fitted, (16, 16), fitted)
        ImageDraw.Draw(tile).text((16, 300), caption, font=small, fill=(235, 235, 235))
        return tile

    before_row = [cell(present(raw_square, kind), f"1.7.24 {kind}") for kind in masks]
    after_row = [cell(present(new_square, kind), f"1.7.25 {kind} x0.8") for kind in masks]
    before_splash = splash_panel(present(raw_square, "squircle"), "1.7.24", font)
    after_splash = splash_panel(present(new_square, "squircle"), "1.7.25  artwork x0.8", font)
    overlay = cell(outline_overlay(raw_fg[:, :, 3], new_fg[:, :, 3], 268), "brown 1.7.24, coral 1.7.25")

    grid_w = 300 * 4
    width = max(440 * 2 + 24 * 3, grid_w + 48)
    splash_top = 64
    grid_top = splash_top + 620 + 28
    height = grid_top + 348 * 2 + 28 + 348 + 48
    sheet = Image.new("RGB", (width, height), (12, 12, 12))
    draw = ImageDraw.Draw(sheet)
    draw.text(
        (24, 18),
        "Artwork scaled to 0.8 about its center. Ivory and the icon mask stay full size.",
        font=font,
        fill=(245, 245, 245),
    )
    splash_left = (width - (440 * 2 + 24)) // 2
    sheet.paste(before_splash, (splash_left, splash_top))
    sheet.paste(after_splash, (splash_left + 440 + 24, splash_top))
    grid_left = (width - grid_w) // 2
    for index, tile in enumerate(before_row):
        sheet.paste(tile, (grid_left + index * 300, grid_top))
    for index, tile in enumerate(after_row):
        sheet.paste(tile, (grid_left + index * 300, grid_top + 348))
    sheet.paste(overlay, (grid_left, grid_top + 348 * 2 + 28))
    sheet.save(OUT / "preview-inset-comparison.png", optimize=True)


def main():
    raise SystemExit(
        "1.7.95 icons come from render_vector_icons.py. "
        "This extractor would scale the old raster by 0.8 and redraw the shadow. Do not run it."
    )
    if not SOURCE.is_file():
        raise SystemExit(f"missing source artwork: {SOURCE}")
    rgb = np.asarray(Image.open(SOURCE).convert("RGB"), np.float32)
    coral, letter, shadow = build_layers(rgb)
    raw_foreground, raw_composed, raw_monochrome = composite(432, coral, letter, shadow)
    foreground, composed, monochrome = place_artwork(raw_foreground, raw_monochrome)
    center = visual_bounds(raw_foreground[:, :, 3])[4]
    assert_scaled(raw_foreground, foreground, "foreground", center)
    assert_scaled(raw_monochrome, monochrome, "monochrome", center)
    assert_clean(foreground, composed)
    if not np.array_equal(composed[0, 0], np.rint(IVORY).astype(np.uint8)):
        raise SystemExit("ivory corner changed")
    if composed.shape != raw_composed.shape:
        raise SystemExit("ivory canvas was resized")

    master_fg, _, master_mono = composite(1024, coral, letter, shadow)
    placed_master = place_artwork(master_fg, master_mono)
    save_png(OUT / "foreground-master.png", placed_master[0], "RGBA")
    save_png(OUT / "monochrome-master.png", placed_master[2], "RGBA")
    for name, scale in DENSITIES.items():
        legacy = int(round(48 * scale))
        adaptive = int(round(108 * scale))
        raw_fg, _, raw_mono = composite(adaptive, coral, letter, shadow)
        fg, _, mono = place_artwork(raw_fg, raw_mono)
        assert_scaled(raw_fg, fg, f"{name} foreground", visual_bounds(raw_fg[:, :, 3])[4])
        raw_legacy_fg, _, raw_legacy_mono = composite(legacy, coral, letter, shadow)
        _, legacy_square, _ = place_artwork(raw_legacy_fg, raw_legacy_mono)
        if legacy_square.shape != (legacy, legacy, 3):
            raise SystemExit(f"{name} legacy canvas changed")
        save_png(RES / f"drawable-{name}" / "ic_launcher_foreground.png", fg, "RGBA")
        save_png(RES / f"drawable-{name}" / "ic_launcher_monochrome.png", mono, "RGBA")
        save_png(RES / f"mipmap-{name}" / "ic_launcher.png", legacy_square, "RGB")
        round_icon = apply_mask(legacy_square, "circle")
        round_icon.save(RES / f"mipmap-{name}" / "ic_launcher_round.png", optimize=True)
    contact_sheet(Image.open(SOURCE), coral, letter, shadow)
    comparison_sheet(coral, letter, shadow)
    print("rendered launcher icons")


if __name__ == "__main__":
    main()
