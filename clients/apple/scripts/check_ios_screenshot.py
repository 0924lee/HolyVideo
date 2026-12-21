#!/usr/bin/env python3
"""检查 iOS 模拟器截图：拒绝空白页，并可通过主屏基准图识别误截到的系统主屏幕。

依赖 macOS 自带的 sips 将截图缩放并转成 BMP 后抽样；在没有 sips 的环境
（例如本地 Linux 校验）若安装了 Pillow 则回退到 Pillow。

退出码：
  0  通过（或工具无法采样时仅告警）
  1  截图疑似空白/纯色/白屏
  2  截图与主屏基准图高度相似，疑似截到了系统主屏幕
"""

import argparse
import os
import shutil
import struct
import subprocess
import sys
import tempfile

SAMPLE_WIDTH = 74
SAMPLE_HEIGHT = 160
# 74x160 采样下，正常内容页的量化颜色数远高于该阈值；白屏截图即使保留状态栏与底部 TabBar，
# 通常也只有几十种量化颜色，且占比最大的主色接近纯白。
WHITE_SCREEN_MAX_UNIQUE_COLORS = 40
WHITE_DOMINANT_MIN_CHANNEL = 245


def read_bmp_rgb(path):
    """读取未压缩 24/32 位 BMP，返回 (width, height, [(r, g, b), ...])。"""
    with open(path, "rb") as handle:
        data = handle.read()
    if len(data) < 54 or data[:2] != b"BM":
        raise ValueError("不是有效的 BMP 文件")
    pixel_offset = struct.unpack_from("<I", data, 10)[0]
    dib_size = struct.unpack_from("<I", data, 14)[0]
    if dib_size == 12:
        width, height = struct.unpack_from("<hh", data, 18)
        bpp = struct.unpack_from("<H", data, 24)[0]
        compression = 0
    elif dib_size >= 40:
        width, height = struct.unpack_from("<ii", data, 18)
        bpp = struct.unpack_from("<H", data, 28)[0]
        compression = struct.unpack_from("<I", data, 30)[0]
    else:
        raise ValueError("不支持的 BMP 头：{}".format(dib_size))
    top_down = height < 0
    height = abs(height)
    if width <= 0 or height <= 0:
        raise ValueError("BMP 尺寸无效")
    if bpp not in (24, 32):
        raise ValueError("不支持的 BMP 位深：{}".format(bpp))
    if compression not in (0, 3):
        raise ValueError("不支持的 BMP 压缩方式：{}".format(compression))

    bytes_per_pixel = bpp // 8
    row_stride = ((width * bytes_per_pixel + 3) // 4) * 4
    if pixel_offset + row_stride * height > len(data):
        raise ValueError("BMP 数据不完整")

    pixels = []
    for y in range(height):
        row_index = y if top_down else height - 1 - y
        start = pixel_offset + row_index * row_stride
        row = data[start:start + width * bytes_per_pixel]
        for x in range(width):
            base = x * bytes_per_pixel
            b = row[base]
            g = row[base + 1]
            r = row[base + 2]
            pixels.append((r, g, b))
    return width, height, pixels


def load_via_sips(path):
    with tempfile.TemporaryDirectory() as tmp:
        out = os.path.join(tmp, "sample.bmp")
        result = subprocess.run(
            [
                "sips",
                "-s",
                "format",
                "bmp",
                "-z",
                str(SAMPLE_HEIGHT),
                str(SAMPLE_WIDTH),
                path,
                "--out",
                out,
            ],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.PIPE,
            check=False,
        )
        if result.returncode != 0 or not os.path.isfile(out):
            raise RuntimeError(
                "sips 失败（code={}）：{}".format(
                    result.returncode,
                    result.stderr.decode("utf-8", "replace").strip(),
                )
            )
        return read_bmp_rgb(out)


def load_via_pillow(path):
    try:
        from PIL import Image
    except ImportError as exc:
        raise RuntimeError("未安装 Pillow") from exc
    with Image.open(path) as image:
        resized = image.convert("RGB").resize(
            (SAMPLE_WIDTH, SAMPLE_HEIGHT),
            Image.Resampling.BILINEAR,
        )
        pixels = list(resized.get_flattened_data() if hasattr(resized, "get_flattened_data") else resized.getdata())
    return SAMPLE_WIDTH, SAMPLE_HEIGHT, pixels


def load_sample(path):
    errors = []
    if shutil.which("sips"):
        try:
            return load_via_sips(path)
        except Exception as exc:  # noqa: BLE001
            errors.append("sips: {}".format(exc))
    try:
        return load_via_pillow(path)
    except Exception as exc:  # noqa: BLE001
        errors.append("pillow: {}".format(exc))
    raise RuntimeError("; ".join(errors))


def analyze(pixels):
    count = len(pixels)
    quantized = {}
    lum_sum = 0.0
    lum_sq_sum = 0.0
    for r, g, b in pixels:
        key = ((r >> 4) << 8) | ((g >> 4) << 4) | (b >> 4)
        bucket = quantized.get(key)
        if bucket is None:
            bucket = [0, 0, 0, 0]
            quantized[key] = bucket
        bucket[0] += 1
        bucket[1] += r
        bucket[2] += g
        bucket[3] += b
        lum = 0.299 * r + 0.587 * g + 0.114 * b
        lum_sum += lum
        lum_sq_sum += lum * lum
    mean = lum_sum / count
    variance = max(0.0, lum_sq_sum / count - mean * mean)
    dominant_bucket = max(quantized.values(), key=lambda bucket: bucket[0])
    dominant_count = dominant_bucket[0]
    dominant_color = tuple(
        int(round(dominant_bucket[channel] / dominant_count)) for channel in (1, 2, 3)
    )
    return {
        "samples": count,
        "unique_colors": len(quantized),
        "dominant_ratio": dominant_count / count,
        "dominant_color": dominant_color,
        "mean_luminance": mean,
        "stddev_luminance": variance ** 0.5,
    }


def similarity(a, b, tolerance=18):
    count = min(len(a), len(b))
    if count == 0:
        return 0.0
    close = 0
    for index in range(count):
        ra, ga, ba = a[index]
        rb, gb, bb = b[index]
        if max(abs(ra - rb), abs(ga - gb), abs(ba - bb)) <= tolerance:
            close += 1
    return close / count


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--image", required=True)
    parser.add_argument("--reference", help="主屏基准截图路径")
    parser.add_argument("--label", default="")
    parser.add_argument("--home-threshold", type=float, default=0.72)
    args = parser.parse_args()

    prefix = "[screenshot-check]{}".format((" " + args.label) if args.label else "")
    if not os.path.isfile(args.image) or os.path.getsize(args.image) == 0:
        print("{} FAIL 截图文件不存在或为空：{}".format(prefix, args.image))
        return 1

    try:
        width, height, pixels = load_sample(args.image)
    except Exception as exc:  # noqa: BLE001
        print("{} WARN 无法采样像素（仅跳过像素启发式）：{}".format(prefix, exc))
        return 0

    stats = analyze(pixels)
    print(
        "{} sample={}x{} uniqueColors={} dominant={:.3f} dominantRgb={} meanLum={:.1f} stdLum={:.1f}".format(
            prefix,
            width,
            height,
            stats["unique_colors"],
            stats["dominant_ratio"],
            stats["dominant_color"],
            stats["mean_luminance"],
            stats["stddev_luminance"],
        )
    )
    if stats["unique_colors"] <= 2 or stats["stddev_luminance"] < 2.0:
        print("{} FAIL 疑似空白/纯色页面".format(prefix))
        return 1
    if (
        stats["unique_colors"] <= WHITE_SCREEN_MAX_UNIQUE_COLORS
        and min(stats["dominant_color"]) >= WHITE_DOMINANT_MIN_CHANNEL
    ):
        print(
            "{} FAIL 主色接近纯白 RGB={} 且 uniqueColors={} <= {}，疑似白屏页面".format(
                prefix,
                stats["dominant_color"],
                stats["unique_colors"],
                WHITE_SCREEN_MAX_UNIQUE_COLORS,
            )
        )
        return 1

    if args.reference and os.path.isfile(args.reference):
        try:
            _, _, reference_pixels = load_sample(args.reference)
        except Exception as exc:  # noqa: BLE001
            print("{} WARN 无法采样主屏基准图：{}".format(prefix, exc))
        else:
            score = similarity(pixels, reference_pixels)
            print("{} homeScreenSimilarity={:.3f}".format(prefix, score))
            if score >= args.home_threshold:
                print(
                    "{} FAIL 与主屏基准图高度相似（{:.3f} >= {:.2f}），疑似 App 已退出并截到主屏幕".format(
                        prefix,
                        score,
                        args.home_threshold,
                    )
                )
                return 2

    print("{} PASS".format(prefix))
    return 0


if __name__ == "__main__":
    sys.exit(main())
