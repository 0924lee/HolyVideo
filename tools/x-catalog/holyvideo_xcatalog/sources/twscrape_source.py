"""twscrape user_media. Metadata only; the library already talks to X."""

from __future__ import annotations

import asyncio
import os
import tempfile
from pathlib import Path

# twscrape can batch usage events to PostHog. This companion does not.
os.environ["TWS_TELEMETRY"] = "0"


class TwscrapeError(RuntimeError):
    pass


def collect(
    handle: str,
    user_id: str,
    pairs: dict[str, str],
    *,
    limit: int,
) -> tuple[str, str, list[dict], list[str]]:
    try:
        return asyncio.run(_collect(handle, user_id, pairs, limit=limit))
    except TwscrapeError:
        raise
    except Exception as exc:
        raise TwscrapeError(f"twscrape 没有完成：{exc.__class__.__name__}: {exc}") from exc


async def _collect(handle: str, user_id: str, pairs: dict[str, str], *, limit: int):
    try:
        from twscrape import API
        from twscrape.accounts_pool import NoAccountError
    except ImportError as exc:
        raise TwscrapeError("没有安装 twscrape。在 tools/x-catalog 里执行 pip install -r requirements.txt") from exc

    from holyvideo_xcatalog.cookies import header

    warnings: list[str] = []
    with tempfile.TemporaryDirectory(prefix="holyvideo-x-") as temp:
        database = str(Path(temp) / "accounts.db")
        api = API(database, raise_when_no_account=False, wait_timeout=120, wait_interval=5)
        await api.pool.add_account_cookies("holyvideo-session", header(pairs))
        if user_id:
            user = await api.user_by_id(int(user_id))
        else:
            user = await api.user_by_login(handle)
        if user is None:
            raise TwscrapeError("找不到这个账号。cookie 可能无效，或账号不存在。")
        if getattr(user, "protected", False):
            raise TwscrapeError(f"@{user.username} 不是公开账号，不采集。")
        username = str(user.username or handle).lstrip("@")
        if handle and username.lower() != handle.lower():
            raise TwscrapeError(f"用户 id 对应的是 @{username}，和输入的 @{handle} 不一致。")
        owner_id = str(user.id)
        posts: list[dict] = []
        kept = 0
        try:
            async for tweet in api.user_media(int(user.id), limit=-1):
                raw = tweet_to_raw(tweet)
                if not raw["videos"]:
                    continue
                posts.append(raw)
                kept += 1
                if limit > 0 and kept >= limit:
                    break
        except NoAccountError:
            warnings.append("X 限流，已停下。已拿到的帖子仍会写入。稍后可以再跑一次。")
        except Exception as exc:
            if not posts:
                raise
            warnings.append(f"采集中断（{exc.__class__.__name__}）。已拿到的帖子仍会写入。")
    return username, owner_id, posts, warnings


def tweet_to_raw(tweet) -> dict:
    user = tweet.user
    videos = []
    media = getattr(tweet, "media", None)
    for video in getattr(media, "videos", None) or []:
        videos.append(_video(video))
    for gif in getattr(media, "animated", None) or []:
        mapped = _gif(gif)
        if mapped is not None:
            videos.append(mapped)
    post_id = str(getattr(tweet, "id_str", None) or tweet.id)
    username = str(getattr(user, "username", "") or "").lstrip("@")
    created = getattr(tweet, "date", None)
    return {
        "id": post_id,
        "account": username,
        "url": getattr(tweet, "url", None) or f"https://x.com/{username}/status/{post_id}",
        "caption": getattr(tweet, "rawContent", "") or "",
        "created_at": created.isoformat() if hasattr(created, "isoformat") else str(created or ""),
        "possibly_sensitive": bool(getattr(tweet, "possibly_sensitive", False)),
        "is_retweet": getattr(tweet, "retweetedTweet", None) is not None
        or bool(getattr(tweet, "retweetedTweetId", None)),
        "is_reply": bool(getattr(tweet, "inReplyToTweetId", None)),
        "hashtags": list(getattr(tweet, "hashtags", None) or []),
        "videos": videos,
    }


def _video(video) -> dict:
    variants = []
    for variant in getattr(video, "variants", None) or []:
        url = str(getattr(variant, "url", "") or "")
        if not url:
            continue
        variants.append(
            {
                "url": url,
                "bit_rate": int(getattr(variant, "bitrate", 0) or 0),
                "content_type": str(getattr(variant, "contentType", "") or ""),
            }
        )
    payload = {
        "media_type": "video",
        "duration_ms": int(getattr(video, "duration", 0) or 0),
        "width": int(getattr(video, "width", 0) or 0),
        "height": int(getattr(video, "height", 0) or 0),
        "preview_image_url": str(getattr(video, "thumbnailUrl", "") or ""),
        "source_user_id": str(getattr(video, "sourceUserIdStr", "") or ""),
        "variants": variants,
    }
    media_key = str(getattr(video, "id_str", "") or "")
    if media_key:
        payload["media_key"] = media_key
    return payload


def _gif(gif) -> dict | None:
    url = str(getattr(gif, "videoUrl", "") or "")
    if not url.startswith("http://") and not url.startswith("https://"):
        return None
    return {
        "media_type": "animated_gif",
        "duration_ms": 0,
        "width": int(getattr(gif, "width", 0) or 0),
        "height": int(getattr(gif, "height", 0) or 0),
        "preview_image_url": str(getattr(gif, "thumbnailUrl", "") or ""),
        "source_user_id": str(getattr(gif, "sourceUserIdStr", "") or ""),
        "variants": [{"url": url, "bit_rate": 0, "content_type": "video/mp4"}],
    }
