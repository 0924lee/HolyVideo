"""Pick a playable URL the same way SourceVariants.kt does.

Real http(s) URLs only. Progressive MP4 wins over HLS/DASH when both exist.
Audio-only is dropped. Highest pixel count, then short side, then bitrate.
A `/WxH/` path fills in that same URL's missing size. It never creates a new URL.
"""

from __future__ import annotations

import re
from dataclasses import dataclass

_SIZE_IN_URL = re.compile(r"/(\d{2,5})x(\d{2,5})/")
_REJECTED_LABELS = {"video", "mp4", "hls"}


@dataclass
class Variant:
    url: str
    width: int = 0
    height: int = 0
    bit_rate: int = 0
    content_type: str = ""
    label: str = ""

    @property
    def pixel_count(self) -> int:
        if self.width > 0 and self.height > 0:
            return self.width * self.height
        return 0

    @property
    def short_side(self) -> int:
        if self.width > 0 and self.height > 0:
            return min(self.width, self.height)
        return 0


def is_http(url: str) -> bool:
    return url.startswith("http://") or url.startswith("https://")


def is_playlist(variant: Variant) -> bool:
    content = variant.content_type.lower()
    if "mpegurl" in content or "dash" in content:
        return True
    url = variant.url.lower()
    return ".m3u8" in url or ".mpd" in url


def is_audio_only(variant: Variant) -> bool:
    return variant.content_type.lower().startswith("audio/")


def clean_label(label: str) -> str:
    text = label.strip()
    if not text or len(text) > 24:
        return ""
    if "://" in text or "/" in text:
        return ""
    if text.lower() in _REJECTED_LABELS:
        return ""
    return text


def label_for_size(width: int, height: int) -> str:
    if width <= 0 or height <= 0:
        return ""
    return clean_label(f"{min(width, height)}p")


def enrich(variant: Variant) -> Variant:
    match = _SIZE_IN_URL.search(variant.url)
    if not match:
        return variant
    width = variant.width if variant.width > 0 else int(match.group(1))
    height = variant.height if variant.height > 0 else int(match.group(2))
    return Variant(
        variant.url,
        width,
        height,
        variant.bit_rate,
        variant.content_type,
        variant.label,
    )


def _merge(previous: Variant, incoming: Variant) -> Variant:
    return Variant(
        url=previous.url,
        width=previous.width if previous.width > 0 else incoming.width,
        height=previous.height if previous.height > 0 else incoming.height,
        bit_rate=previous.bit_rate if previous.bit_rate > 0 else incoming.bit_rate,
        content_type=previous.content_type or incoming.content_type,
        label=previous.label or incoming.label,
    )


def rank_variants(variants: list[Variant]) -> list[Variant]:
    by_url: dict[str, Variant] = {}
    for variant in variants:
        url = variant.url.strip()
        if not is_http(url):
            continue
        current = Variant(
            url,
            max(0, int(variant.width)),
            max(0, int(variant.height)),
            max(0, int(variant.bit_rate)),
            variant.content_type.strip(),
            clean_label(variant.label),
        )
        previous = by_url.get(url)
        by_url[url] = current if previous is None else _merge(previous, current)
    values = [enrich(item) for item in by_url.values()]
    progressive = [item for item in values if not is_playlist(item) and not is_audio_only(item)]
    chosen = progressive if progressive else [item for item in values if not is_audio_only(item)]
    return sorted(
        chosen,
        key=lambda item: (-item.pixel_count, -item.short_side, -item.bit_rate, item.url),
    )
