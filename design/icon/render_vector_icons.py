#!/usr/bin/env python3
"""Rasterize HolyVideo launcher icons from the finalized vector.

drawable-anydpi/ic_launcher_foreground.xml holds the emblem in the official
1024 foreground layer. Those coordinates are already at the current placement.
This script draws them 1:1. It does not multiply by 0.8, and it does not read
holyvideo-icon-d-source.jpg.

The splash drawables are rewritten from the same path data so the strings
cannot drift. Splash framing (scale 1.5 about 512, 512, clipped to the ivory
plate) lives only in those drawables. They are not adaptive icons.
"""

from __future__ import annotations

import math
import re
import sys
from pathlib import Path

import cairo
import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / "app" / "src" / "main" / "res"
OUT = ROOT / "design" / "icon"
FOREGROUND = RES / "drawable-anydpi" / "ic_launcher_foreground.xml"

IVORY = (253, 250, 243)
CORAL = (255, 98, 91)
WHITE = (255, 255, 255)
PLATE = (
    "M 256 0 H 768 A 256 256 0 0 1 1024 256 V 768 "
    "A 256 256 0 0 1 768 1024 H 256 A 256 256 0 0 1 0 768 "
    "V 256 A 256 256 0 0 1 256 0 Z"
)
DENSITIES = {
    "mdpi": 1.0,
    "hdpi": 1.5,
    "xhdpi": 2.0,
    "xxhdpi": 3.0,
    "xxxhdpi": 4.0,
}


def path_data(name: str) -> str:
    text = FOREGROUND.read_text()
    match = re.search(
        rf'android:name="{name}"[^>]*android:pathData="([^"]+)"',
        text,
    )
    if not match:
        raise SystemExit(f"missing {name} path in {FOREGROUND}")
    return match.group(1)


def tokens(data: str) -> list[str]:
    return re.findall(r"[MLCZHVA]|-?\d+(?:\.\d+)?", data)


def draw_path(ctx: cairo.Context, data: str) -> None:
    tok = tokens(data)
    index = 0
    while index < len(tok):
        op = tok[index]
        index += 1
        if op in ("M", "L"):
            x, y = float(tok[index]), float(tok[index + 1])
            index += 2
            (ctx.move_to if op == "M" else ctx.line_to)(x, y)
        elif op == "H":
            x = float(tok[index])
            index += 1
            ctx.line_to(x, ctx.get_current_point()[1])
        elif op == "V":
            y = float(tok[index])
            index += 1
            ctx.line_to(ctx.get_current_point()[0], y)
        elif op == "C":
            nums = [float(item) for item in tok[index : index + 6]]
            index += 6
            ctx.curve_to(*nums)
        elif op == "A":
            rx, ry, rotation, large, sweep, x, y = (
                float(tok[index]),
                float(tok[index + 1]),
                float(tok[index + 2]),
                int(float(tok[index + 3])),
                int(float(tok[index + 4])),
                float(tok[index + 5]),
                float(tok[index + 6]),
            )
            index += 7
            arc_to(ctx, rx, ry, rotation, large, sweep, x, y)
        elif op in ("Z", "z"):
            ctx.close_path()
        else:
            raise SystemExit(f"unsupported path command {op}")


def arc_to(
    ctx: cairo.Context,
    rx: float,
    ry: float,
    rotation: float,
    large: int,
    sweep: int,
    x: float,
    y: float,
) -> None:
    """SVG elliptical arc. The splash plate only uses circular 90-degree turns."""
    x0, y0 = ctx.get_current_point()
    if rx == 0 or ry == 0:
        ctx.line_to(x, y)
        return
    rotation *= math.pi / 180.0
    cos_r, sin_r = math.cos(rotation), math.sin(rotation)
    dx, dy = (x0 - x) / 2.0, (y0 - y) / 2.0
    x1 = cos_r * dx + sin_r * dy
    y1 = -sin_r * dx + cos_r * dy
    radii = rx * rx * y1 * y1 + ry * ry * x1 * x1
    if radii == 0:
        ctx.line_to(x, y)
        return
    scale = math.sqrt(max(0.0, (rx * rx * ry * ry / radii) - 1.0))
    if large == sweep:
        scale = -scale
    cx1 = scale * rx * y1 / ry
    cy1 = -scale * ry * x1 / rx
    cx = cos_r * cx1 - sin_r * cy1 + (x0 + x) / 2.0
    cy = sin_r * cx1 + cos_r * cy1 + (y0 + y) / 2.0
    start = math.atan2((y1 - cy1) / ry, (x1 - cx1) / rx)
    end = math.atan2((-y1 - cy1) / ry, (-x1 - cx1) / rx)
    delta = end - start
    if sweep == 0 and delta > 0:
        delta -= 2 * math.pi
    elif sweep == 1 and delta < 0:
        delta += 2 * math.pi
    steps = max(8, int(math.ceil(abs(delta) / (math.pi / 18))))
    for step in range(1, steps + 1):
        angle = start + delta * step / steps
        px = cx + rx * math.cos(angle) * cos_r - ry * math.sin(angle) * sin_r
        py = cy + rx * math.cos(angle) * sin_r + ry * math.sin(angle) * cos_r
        ctx.line_to(px, py)


def surface_rgba(surface: cairo.ImageSurface) -> np.ndarray:
    surface.flush()
    width, height = surface.get_width(), surface.get_height()
    stride = surface.get_stride()
    raw = np.frombuffer(surface.get_data(), dtype=np.uint8).reshape(height, stride)
    bgra = raw[:, : width * 4].reshape(height, width, 4).copy()
    alpha = bgra[:, :, 3].astype(np.float32)
    scale = np.ones_like(alpha)
    np.divide(255.0, alpha, out=scale, where=alpha > 0)
    image = np.zeros((height, width, 4), np.uint8)
    image[:, :, 0] = np.clip(np.rint(bgra[:, :, 2].astype(np.float32) * scale), 0, 255)
    image[:, :, 1] = np.clip(np.rint(bgra[:, :, 1].astype(np.float32) * scale), 0, 255)
    image[:, :, 2] = np.clip(np.rint(bgra[:, :, 0].astype(np.float32) * scale), 0, 255)
    image[:, :, 3] = bgra[:, :, 3]
    return image


def new_surface(size: int) -> tuple[cairo.ImageSurface, cairo.Context]:
    surface = cairo.ImageSurface(cairo.FORMAT_ARGB32, size, size)
    ctx = cairo.Context(surface)
    ctx.set_fill_rule(cairo.FILL_RULE_WINDING)
    ctx.set_antialias(cairo.ANTIALIAS_DEFAULT)
    ctx.scale(size / 1024.0, size / 1024.0)
    return surface, ctx


def paint_emblem(ctx: cairo.Context, coral: str, letter: str, mono: bool) -> None:
    ctx.new_path()
    draw_path(ctx, coral)
    if mono:
        ctx.set_source_rgba(1, 1, 1, 1)
    else:
        ctx.set_source_rgba(CORAL[0] / 255, CORAL[1] / 255, CORAL[2] / 255, 1)
    ctx.fill()
    ctx.new_path()
    draw_path(ctx, letter)
    if mono:
        ctx.set_operator(cairo.OPERATOR_DEST_OUT)
        ctx.set_source_rgba(0, 0, 0, 1)
        ctx.fill()
        ctx.set_operator(cairo.OPERATOR_OVER)
    else:
        ctx.set_source_rgba(1, 1, 1, 1)
        ctx.fill()


def save_png(path: Path, image: np.ndarray, mode: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    if mode == "RGB":
        Image.fromarray(image[:, :, :3], "RGB").save(path, optimize=True)
    else:
        Image.fromarray(image, "RGBA").save(path, optimize=True)


def splash_xml(coral: str, letter: str, rising: bool) -> str:
    translate = "720" if rising else "0"
    alpha = "0" if rising else "1"
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Splash plate is the center 2/3 of the 1024 layer: the emblem is scaled
     1.5x about (512, 512) and clipped to the 25% ivory plate. This drawable
     is not an adaptive icon. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="1024"
    android:viewportHeight="1024">
    <path
        android:name="plate"
        android:fillColor="#FDFAF3"
        android:pathData="{PLATE}" />
    <group>
        <clip-path
            android:name="plateClip"
            android:pathData="{PLATE}" />
        <group
            android:name="frame"
            android:pivotX="512"
            android:pivotY="512"
            android:scaleX="1.5"
            android:scaleY="1.5">
            <group
                android:name="rise"
                android:translateY="{translate}">
                <path
                    android:name="coral"
                    android:fillAlpha="{alpha}"
                    android:fillColor="#FF625B"
                    android:pathData="{coral}" />
                <path
                    android:name="letter"
                    android:fillAlpha="{alpha}"
                    android:fillColor="#FFFFFF"
                    android:pathData="{letter}" />
            </group>
        </group>
    </group>
</vector>
"""


def write_splash(coral: str, letter: str) -> None:
    static = RES / "drawable" / "ic_splash.xml"
    mark = RES / "drawable-v31" / "ic_splash_mark.xml"
    static.parent.mkdir(parents=True, exist_ok=True)
    mark.parent.mkdir(parents=True, exist_ok=True)
    static.write_text(splash_xml(coral, letter, rising=False))
    mark.write_text(splash_xml(coral, letter, rising=True))


def bounds(image: np.ndarray, threshold: int = 16) -> tuple[int, int, int, int]:
    alpha = image[:, :, 3]
    ys, xs = np.where(alpha >= threshold)
    if len(xs) == 0:
        raise SystemExit("empty artwork")
    return int(xs.min()), int(ys.min()), int(xs.max()), int(ys.max())


def check_foreground(name: str, image: np.ndarray, mono: np.ndarray) -> None:
    size = image.shape[0]
    if image[0, 0, 3] != 0 or image[-1, -1, 3] != 0:
        raise SystemExit(f"{name} foreground corner is not transparent")
    center = image[size // 2, size // 2]
    if center[3] != 255 or center[0] < 248 or center[1] < 248 or center[2] < 248:
        raise SystemExit(f"{name} center is not the white H: {tuple(int(v) for v in center)}")
    if mono[size // 2, size // 2, 3] != 0:
        raise SystemExit(f"{name} monochrome center is not punched out")
    coral = (
        (image[:, :, 3] == 255)
        & (image[:, :, 0] > 220)
        & (image[:, :, 1] < 140)
        & (image[:, :, 2] < 140)
    )
    exact = coral & (image[:, :, 0] == 255) & (image[:, :, 1] == 98) & (image[:, :, 2] == 91)
    letter = (
        (image[:, :, 3] > 240)
        & (image[:, :, 0] > 248)
        & (image[:, :, 1] > 248)
        & (image[:, :, 2] > 248)
    )
    if name == "xxxhdpi":
        coral_count = int(coral.sum())
        exact_count = int(exact.sum())
        letter_count = int(letter.sum())
        if coral_count <= 1000 or exact_count <= 1000 or exact_count * 10 <= coral_count * 9:
            raise SystemExit(f"coral pixels {exact_count} of {coral_count}")
        if letter_count <= 1000:
            raise SystemExit(f"white H pixels {letter_count}")
        if int((mono[:, :, 3] >= 250)[exact].sum()) != exact_count:
            raise SystemExit("exact coral is not opaque in the monochrome icon")
        if int((mono[:, :, 3] <= 16)[letter].sum()) != letter_count:
            raise SystemExit("white H is not transparent in the monochrome icon")
    ys, xs = np.where(image[:, :, 3] > 24)
    mid = (size - 1) / 2.0
    radius = np.sqrt((xs - mid) ** 2 + (ys - mid) ** 2).max()
    if radius >= size * 0.46:
        raise SystemExit(f"{name} emblem radius {radius} escapes the circular mask")


def check_legacy(name: str, legacy: np.ndarray, round_icon: np.ndarray) -> None:
    if tuple(int(v) for v in legacy[0, 0]) != IVORY or tuple(int(v) for v in legacy[-1, -1]) != IVORY:
        raise SystemExit(f"{name} legacy corner is not ivory")
    if round_icon[0, 0, 3] != 0 or round_icon[0, -1, 3] != 0:
        raise SystemExit(f"{name} round corner is not transparent")
    center = round_icon[round_icon.shape[0] // 2, round_icon.shape[1] // 2]
    if center[3] != 255 or min(int(center[0]), int(center[1]), int(center[2])) <= 248:
        raise SystemExit(f"{name} round center is not white")
    top = round_icon[3, round_icon.shape[1] // 2]
    if tuple(int(v) for v in top) != (*IVORY, 255):
        raise SystemExit(f"{name} round top is not ivory: {tuple(int(v) for v in top)}")


def render(coral: str, letter: str) -> None:
    master_surface, master_ctx = new_surface(1024)
    paint_emblem(master_ctx, coral, letter, mono=False)
    master = surface_rgba(master_surface)
    mono_surface, mono_ctx = new_surface(1024)
    paint_emblem(mono_ctx, coral, letter, mono=True)
    mono_master = surface_rgba(mono_surface)
    save_png(OUT / "foreground-master.png", master, "RGBA")
    save_png(OUT / "monochrome-master.png", mono_master, "RGBA")
    for name, scale in DENSITIES.items():
        foreground_size = int(round(108 * scale))
        legacy_size = int(round(48 * scale))
        surface, ctx = new_surface(foreground_size)
        paint_emblem(ctx, coral, letter, mono=False)
        foreground = surface_rgba(surface)
        surface, ctx = new_surface(foreground_size)
        paint_emblem(ctx, coral, letter, mono=True)
        mono = surface_rgba(surface)
        surface, ctx = new_surface(legacy_size)
        ctx.set_source_rgba(IVORY[0] / 255, IVORY[1] / 255, IVORY[2] / 255, 1)
        ctx.paint()
        paint_emblem(ctx, coral, letter, mono=False)
        legacy = surface_rgba(surface)
        surface, ctx = new_surface(legacy_size)
        ctx.set_source_rgba(IVORY[0] / 255, IVORY[1] / 255, IVORY[2] / 255, 1)
        ctx.paint()
        paint_emblem(ctx, coral, letter, mono=False)
        ctx.set_operator(cairo.OPERATOR_DEST_IN)
        ctx.identity_matrix()
        ctx.arc(legacy_size / 2.0, legacy_size / 2.0, legacy_size / 2.0, 0, 2 * math.pi)
        ctx.set_source_rgba(0, 0, 0, 1)
        ctx.fill()
        round_icon = surface_rgba(surface)
        check_foreground(name, foreground, mono)
        check_legacy(name, legacy[:, :, :3], round_icon)
        save_png(RES / f"drawable-{name}" / "ic_launcher_foreground.png", foreground, "RGBA")
        save_png(RES / f"drawable-{name}" / "ic_launcher_monochrome.png", mono, "RGBA")
        save_png(RES / f"mipmap-{name}" / "ic_launcher.png", legacy, "RGB")
        save_png(RES / f"mipmap-{name}" / "ic_launcher_round.png", round_icon, "RGBA")
        left, top, right, bottom = bounds(foreground)
        print(
            f"{name} foreground {foreground_size} bounds {left},{top},{right},{bottom}"
        )


def main() -> None:
    coral, letter = path_data("coral"), path_data("letter")
    write_splash(coral, letter)
    render(coral, letter)
    print("rendered vector launcher icons")


if __name__ == "__main__":
    sys.exit(main())
