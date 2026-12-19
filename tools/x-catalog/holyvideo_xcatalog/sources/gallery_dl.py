"""gallery-dl --simulate --dump-json. No media files are written."""

from __future__ import annotations

import json
import subprocess
import sys
import tempfile
from pathlib import Path

from holyvideo_xcatalog.cookies import redact, write_netscape

MESSAGE_URL = 3


class GalleryDlError(RuntimeError):
    pass


def build_command(
    handle: str,
    cookie_file: Path,
    *,
    include_retweets: bool,
    skip_replies: bool,
    limit: int,
    keep_foreign_videos: bool = False,
) -> list[str]:
    command = [
        sys.executable,
        "-m",
        "gallery_dl",
        "--simulate",
        "--dump-json",
    ]
    if limit > 0:
        command.extend(["--post-range", f"1-{limit}"])
    command.extend(
        [
            "--cookies",
            str(cookie_file),
            "-o",
            f"extractor.twitter.retweets={'true' if include_retweets or keep_foreign_videos else 'false'}",
            "-o",
            "extractor.twitter.quoted=false",
            "-o",
            f"extractor.twitter.replies={'false' if skip_replies else 'true'}",
            "-o",
            "extractor.twitter.videos=true",
            "-o",
            "extractor.twitter.text-tweets=false",
            "-o",
            "extractor.twitter.cards=false",
            "-o",
            "extractor.twitter.articles=false",
            "-o",
            "extractor.twitter.previews=false",
            f"https://x.com/{handle}/media",
        ]
    )
    return command


def collect(
    handle: str,
    pairs: dict[str, str],
    *,
    include_retweets: bool,
    skip_replies: bool,
    limit: int,
    keep_foreign_videos: bool = False,
) -> tuple[list[dict], list[str]]:
    if _module_missing():
        raise GalleryDlError("没有安装 gallery-dl。在 tools/x-catalog 里执行 pip install -r requirements.txt")
    secrets = [value for value in pairs.values() if value]
    with tempfile.TemporaryDirectory(prefix="holyvideo-x-") as temp:
        cookie_file = Path(temp) / "cookies.txt"
        write_netscape(pairs, cookie_file)
        command = build_command(
            handle,
            cookie_file,
            include_retweets=include_retweets,
            skip_replies=skip_replies,
            limit=limit,
            keep_foreign_videos=keep_foreign_videos,
        )
        completed = subprocess.run(command, capture_output=True, text=True, check=False)
    stderr = redact(completed.stderr or "", secrets)
    if completed.returncode != 0:
        tail = stderr.strip()[-2000:]
        raise GalleryDlError(f"gallery-dl 退出码 {completed.returncode}。{tail}")
    posts = records_to_posts(parse_dump(completed.stdout or ""), handle)
    warnings: list[str] = []
    lowered = stderr.lower()
    if not posts and any(token in lowered for token in ("authrequired", "401", "403", "login required")):
        warnings.append("gallery-dl 没有拿到帖子。cookie 可能无效，或这个账号不可见。")
    return posts, warnings


def parse_dump(text: str) -> list[dict]:
    stripped = text.strip()
    if not stripped:
        return []
    try:
        data = json.loads(stripped)
    except json.JSONDecodeError:
        records: list[dict] = []
        for line in stripped.splitlines():
            line = line.strip()
            if not line:
                continue
            records.extend(_file_records(json.loads(line)))
        return records
    return list(_file_records(data))


def records_to_posts(records: list[dict], handle: str) -> list[dict]:
    grouped: dict[str, dict] = {}
    order: list[str] = []
    for record in records:
        url = str(record.get("url") or "").strip()
        if not url.startswith("http://") and not url.startswith("https://"):
            continue
        media_type = str(record.get("type") or "")
        if media_type and media_type not in {"video", "animated_gif"}:
            continue
        if not media_type and not _looks_like_video(url):
            continue
        post_id = str(record.get("tweet_id") or "").strip()
        if not post_id:
            continue
        author = record.get("author") if isinstance(record.get("author"), dict) else {}
        author_name = str(author.get("name") or handle).lstrip("@")
        post = grouped.get(post_id)
        if post is None:
            post = {
                "id": post_id,
                "account": author_name,
                "url": f"https://x.com/{author_name}/status/{post_id}",
                "caption": record.get("content") or "",
                "created_at": record.get("date") or "",
                "possibly_sensitive": bool(record.get("sensitive")),
                "is_retweet": _nonzero(record.get("retweet_id")),
                "is_reply": _nonzero(record.get("reply_id")),
                "hashtags": list(record.get("hashtags") or []),
                "videos": [],
            }
            grouped[post_id] = post
            order.append(post_id)
        source = record.get("source_user") if isinstance(record.get("source_user"), dict) else {}
        source_name = str(source.get("name") or "").lstrip("@")
        source_id = str(source.get("id") or "").strip()
        if not _nonzero(record.get("source_id")):
            source_name = ""
            source_id = ""
        post["videos"].append(
            {
                "media_type": media_type or "video",
                "duration_ms": int(round(float(record.get("duration") or 0) * 1000)),
                "width": _int(record.get("width")),
                "height": _int(record.get("height")),
                "source_username": source_name,
                "source_user_id": source_id if source_id != "0" else "",
                "variants": [
                    {
                        "url": url,
                        "bit_rate": _int(record.get("bitrate") or record.get("bit_rate")),
                        "content_type": _content_type(url),
                    }
                ],
            }
        )
    return [grouped[post_id] for post_id in order]


def _file_records(data: object) -> list[dict]:
    if isinstance(data, dict):
        return [data] if data.get("url") or data.get("tweet_id") else []
    if not isinstance(data, list):
        return []
    if data and isinstance(data[0], int):
        return _one_message(data)
    records: list[dict] = []
    for item in data:
        if isinstance(item, dict):
            records.extend(_file_records(item))
        elif isinstance(item, list):
            records.extend(_one_message(item))
    return records


def _one_message(message: list) -> list[dict]:
    if len(message) >= 3 and message[0] == MESSAGE_URL and isinstance(message[2], dict):
        data = dict(message[2])
        data.setdefault("url", message[1])
        return [data]
    return []


def _looks_like_video(url: str) -> bool:
    lowered = url.lower()
    return ".mp4" in lowered or ".m3u8" in lowered or ".mpd" in lowered or ".mov" in lowered


def _content_type(url: str) -> str:
    lowered = url.lower()
    if ".m3u8" in lowered:
        return "application/x-mpegURL"
    if ".mpd" in lowered:
        return "application/dash+xml"
    if ".mp4" in lowered or ".mov" in lowered:
        return "video/mp4"
    return ""


def _nonzero(value: object) -> bool:
    if value in (None, "", 0, "0"):
        return False
    return True


def _int(value: object) -> int:
    try:
        return int(value or 0)
    except (TypeError, ValueError):
        return 0


def _module_missing() -> bool:
    import importlib.util

    return importlib.util.find_spec("gallery_dl") is None
