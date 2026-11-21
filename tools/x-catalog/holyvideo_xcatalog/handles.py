"""Screen-name input shared with the Android 「从 X 生成」 field."""

from __future__ import annotations

from urllib.parse import urlsplit

_SCREEN = __import__("re").compile(r"[A-Za-z0-9_]{1,15}\Z")
_HOSTS = frozenset(
    {
        "x.com",
        "www.x.com",
        "mobile.x.com",
        "twitter.com",
        "www.twitter.com",
        "mobile.twitter.com",
    }
)
_RESERVED = frozenset(
    {
        "about",
        "accessibility",
        "account",
        "ads",
        "announcements",
        "api",
        "articles",
        "blog",
        "bookmarks",
        "brand",
        "branding",
        "business",
        "careers",
        "communities",
        "compose",
        "cookies",
        "creator",
        "creators",
        "display",
        "download",
        "embed",
        "explore",
        "favicon",
        "favicon.ico",
        "flow",
        "followers",
        "following",
        "forms",
        "graphql",
        "hashtag",
        "help",
        "home",
        "i",
        "intent",
        "jobs",
        "keyboard_shortcuts",
        "legal",
        "lists",
        "live",
        "login",
        "logout",
        "manifest",
        "media",
        "messages",
        "moments",
        "more",
        "notifications",
        "oauth",
        "oembed",
        "onboarding",
        "photo",
        "photos",
        "premium",
        "privacy",
        "professionals",
        "robots",
        "rules",
        "safety",
        "search",
        "serviceworker",
        "session",
        "settings",
        "share",
        "signin",
        "signout",
        "signup",
        "spaces",
        "start",
        "status",
        "subscribe",
        "subscriptions",
        "sw",
        "tools",
        "topics",
        "tos",
        "verified",
        "video",
        "videos",
        "welcome",
        "who_to_follow",
        "widget",
        "widgets",
    }
)
_NOT_PROFILE = "这不是 X 主页链接。可以填用户名、@用户名，或 x.com/用户名。"


class HandleError(ValueError):
    pass


def normalize_handle(raw: str) -> str:
    text = raw.strip()
    if not text:
        raise HandleError("请填写用户名或主页链接。")
    if not _looks_like_link(text):
        return _screen_name(text)
    return _profile_name(text)


def user_id(raw: str | None) -> str:
    if not raw:
        return ""
    text = raw.strip()
    if not text:
        return ""
    if not text.isdigit():
        raise HandleError("用户 id 必须是数字。")
    return text


def _screen_name(raw: str) -> str:
    handle = raw[1:] if raw.startswith("@") else raw
    if handle.startswith("@") or _SCREEN.fullmatch(handle) is None:
        raise HandleError("用户名不符合 X 账号格式。")
    return handle


def _looks_like_link(text: str) -> bool:
    lower = text.lower()
    if "://" in lower or lower.startswith("www."):
        return True
    return lower.startswith(
        (
            "x.com/",
            "twitter.com/",
            "mobile.x.com/",
            "mobile.twitter.com/",
        )
    )


def _profile_name(raw: str) -> str:
    candidate = raw if "://" in raw else "https://" + raw
    try:
        parts = urlsplit(candidate)
    except ValueError as exc:
        raise HandleError(_NOT_PROFILE) from exc
    scheme = (parts.scheme or "").lower()
    if scheme not in {"http", "https"}:
        raise HandleError(_NOT_PROFILE)
    if parts.username or parts.password:
        raise HandleError(_NOT_PROFILE)
    host = (parts.hostname or "").lower()
    if host not in _HOSTS:
        raise HandleError(_NOT_PROFILE)
    if parts.port not in (None, 80, 443):
        raise HandleError(_NOT_PROFILE)
    segments = [piece for piece in parts.path.split("/") if piece]
    if not segments:
        raise HandleError("这不是博主主页。请带上用户名，例如 x.com/用户名。")
    if len(segments) != 1:
        raise HandleError("这是帖子或其它页面，不是博主主页。请填主页链接或用户名。")
    name = segments[0]
    if name.lower() in _RESERVED:
        raise HandleError("这是 X 的功能页，不是博主主页。")
    if _SCREEN.fullmatch(name) is None:
        raise HandleError("用户名不符合 X 账号格式。")
    return name
