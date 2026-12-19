"""Turn normalized raw posts into the HolyVideo `{meta, posts}` catalog."""

from __future__ import annotations

from dataclasses import dataclass, field
from datetime import datetime, timezone

from holyvideo_xcatalog.rank import Variant, label_for_size, rank_variants
from holyvideo_xcatalog.safety import is_disallowed
from holyvideo_xcatalog.timeutil import format_clock, format_shanghai, format_utc, parse_time


@dataclass
class CatalogBuild:
    account: str
    name: str
    collected_at: datetime
    posts: list[dict] = field(default_factory=list)
    skipped_retweets: int = 0
    skipped_replies: int = 0
    skipped_no_video: int = 0
    skipped_safety: int = 0
    skipped_not_original: int = 0
    safety_ids: list[str] = field(default_factory=list)

    def as_json(self) -> dict:
        return {
            "meta": {
                "name": self.name,
                "account": self.account,
                "post_count": len(self.posts),
                "collected_at_shanghai": format_shanghai(self.collected_at),
            },
            "posts": self.posts,
        }


def build_catalog(
    raw_posts: list[dict],
    *,
    account: str,
    name: str | None = None,
    collected_at: datetime | None = None,
    owner_id: str = "",
    include_retweets: bool = False,
    skip_replies: bool = False,
    keep_foreign_videos: bool = False,
) -> CatalogBuild:
    account = account.lstrip("@").strip()
    build = CatalogBuild(
        account=account,
        name=(name or account).strip() or account,
        collected_at=collected_at or datetime.now(timezone.utc),
    )
    seen: set[str] = set()
    for raw in raw_posts:
        post_id = str(raw.get("id") or "").strip()
        if not post_id or post_id in seen:
            continue
        if raw.get("is_retweet") and not include_retweets and not keep_foreign_videos:
            build.skipped_retweets += 1
            continue
        if raw.get("is_reply") and skip_replies:
            build.skipped_replies += 1
            continue
        caption = _caption(raw.get("caption"))
        hashtags = " ".join(f"#{tag}" for tag in raw.get("hashtags") or [])
        if is_disallowed(caption, hashtags):
            build.skipped_safety += 1
            build.safety_ids.append(post_id)
            continue
        videos = _videos(
            raw,
            account=account,
            owner_id=owner_id,
            keep_foreign=keep_foreign_videos or bool(raw.get("is_retweet")),
        )
        if videos is None:
            build.skipped_not_original += 1
            continue
        if not videos:
            build.skipped_no_video += 1
            continue
        seen.add(post_id)
        created = parse_time(raw.get("created_at") or "1970-01-01T00:00:00Z")
        post = {
            "account": account,
            "id": post_id,
            "url": _post_url(raw.get("url"), account, post_id),
            "caption": caption,
            "created_at_utc": format_utc(created),
            "created_at_shanghai": format_shanghai(created),
            "videos": videos,
        }
        if raw.get("possibly_sensitive"):
            post["possibly_sensitive"] = True
        build.posts.append(post)
    build.posts.sort(key=lambda post: post["created_at_utc"], reverse=True)
    return build


def _videos(raw: dict, *, account: str, owner_id: str, keep_foreign: bool) -> list[dict] | None:
    videos: list[dict] = []
    saw_foreign = False
    for item in raw.get("videos") or []:
        if not isinstance(item, dict):
            continue
        if not keep_foreign and _foreign_source(item, account, owner_id):
            saw_foreign = True
            continue
        selected = _select_video(item)
        if selected is not None:
            videos.append(selected)
    if videos:
        return videos
    if saw_foreign:
        return None
    return []


def _foreign_source(item: dict, account: str, owner_id: str) -> bool:
    source_id = str(item.get("source_user_id") or "").strip()
    source_name = str(item.get("source_username") or "").lstrip("@").strip()
    if source_name and account and source_name.lower() != account.lower():
        return True
    if source_id and owner_id and source_id != owner_id:
        return True
    return False


def _select_video(raw: dict) -> dict | None:
    variants: list[Variant] = []
    for item in raw.get("variants") or []:
        if not isinstance(item, dict):
            continue
        url = str(item.get("url") or "").strip()
        variants.append(
            Variant(
                url=url,
                width=_int(item.get("width")),
                height=_int(item.get("height")),
                bit_rate=_int(item.get("bit_rate") or item.get("bitRate") or item.get("bitrate")),
                content_type=str(item.get("content_type") or item.get("contentType") or ""),
                label=str(item.get("label") or ""),
            )
        )
    ranked = rank_variants(variants)
    if not ranked:
        return None
    best = ranked[0]
    original_w = _int(raw.get("width"))
    original_h = _int(raw.get("height"))
    if (best.width <= 0 or best.height <= 0) and original_w > 0 and original_h > 0:
        best = Variant(
            best.url,
            original_w,
            original_h,
            best.bit_rate,
            best.content_type,
            best.label,
        )
        ranked[0] = best
    duration_ms = _int(raw.get("duration_ms") or raw.get("durationMs"))
    video = {
        "media_type": raw.get("media_type") or "video",
        "duration_ms": duration_ms,
        "duration": format_clock(duration_ms),
        "width": best.width,
        "height": best.height,
        "best_mp4_url": best.url,
        "best_mp4_bit_rate": best.bit_rate,
        "variants": [_variant_dict(item) for item in ranked],
    }
    media_key = str(raw.get("media_key") or "").strip()
    if media_key:
        video["media_key"] = media_key
    preview = str(raw.get("preview_image_url") or "").strip()
    if preview.startswith("http://") or preview.startswith("https://"):
        video["preview_image_url"] = preview
    return video


def _variant_dict(variant: Variant) -> dict:
    label = label_for_size(variant.width, variant.height) or variant.label
    payload = {
        "url": variant.url,
        "width": variant.width,
        "height": variant.height,
        "bitRate": variant.bit_rate,
        "contentType": variant.content_type,
    }
    if label:
        payload["label"] = label
    return payload


def _post_url(raw_url: object, account: str, post_id: str) -> str:
    url = str(raw_url or "").strip()
    if url.startswith("http://") or url.startswith("https://"):
        return url
    return f"https://x.com/{account}/status/{post_id}"


def _caption(value: object) -> str:
    return " ".join(str(value or "").split())


def _int(value: object) -> int:
    try:
        return int(value or 0)
    except (TypeError, ValueError):
        return 0
