"""Read cookies the user exported. Never log the values."""

from __future__ import annotations

import json
import os
import time
import urllib.parse
from pathlib import Path


class CookieError(ValueError):
    pass


def redact(text: str, secrets: list[str]) -> str:
    cleaned = text
    for secret in secrets:
        if secret and len(secret) >= 6:
            cleaned = cleaned.replace(secret, "***")
    return cleaned


def load_pairs(path: str | None) -> dict[str, str]:
    if path:
        file = Path(path)
        if not file.is_file():
            raise CookieError(f"找不到 cookie 文件：{file}")
        return parse_cookie_text(file.read_text(encoding="utf-8"))
    token = os.environ.get("X_AUTH_TOKEN", "").strip()
    ct0 = os.environ.get("X_CT0", "").strip()
    pairs: dict[str, str] = {}
    if token:
        pairs["auth_token"] = token
    if ct0:
        pairs["ct0"] = ct0
    return pairs


def parse_cookie_text(text: str) -> dict[str, str]:
    stripped = text.strip()
    if stripped.lower().startswith("cookie:"):
        stripped = stripped.split(":", 1)[1].strip()
    if not stripped:
        return {}
    if stripped[0] in "[{":
        pairs = _parse_json(stripped)
    else:
        pairs = _parse_lines(stripped)
    return {name: value for name, value in pairs.items() if name in ("auth_token", "ct0") and value}


def _parse_lines(text: str) -> dict[str, str]:
    pairs: dict[str, str] = {}
    for raw_line in text.splitlines():
        line = raw_line.strip()
        if not line:
            continue
        if line.startswith("#HttpOnly_"):
            line = line[len("#HttpOnly_") :]
        elif line.startswith("#"):
            continue
        if "\t" in line:
            parts = line.split("\t")
            if len(parts) >= 7 and parts[5]:
                _reject_expired(parts[5], _unix_seconds(parts[4]))
                pairs[parts[5]] = _decode(parts[6])
            continue
        for piece in line.split(";"):
            piece = piece.strip()
            if not piece or "=" not in piece:
                continue
            name, value = piece.split("=", 1)
            name = name.strip()
            if name:
                pairs[name] = _decode(value.strip().strip('"').strip("'"))
    return pairs


def _parse_json(text: str) -> dict[str, str]:
    try:
        data = json.loads(text)
    except json.JSONDecodeError as exc:
        raise CookieError("cookie JSON 无法解析") from exc
    pairs: dict[str, str] = {}
    _collect_json(data, pairs)
    return pairs


def _collect_json(data: object, pairs: dict[str, str]) -> None:
    if isinstance(data, list):
        for item in data:
            _collect_json(item, pairs)
        return
    if not isinstance(data, dict):
        return
    name = str(data.get("name") or data.get("Name") or "").strip()
    if name:
        value = data.get("value", data.get("Value", ""))
        _reject_expired(name, _json_expiry(data))
        pairs[name] = _decode("" if value is None else str(value))
        return
    nested = data.get("cookies")
    if isinstance(nested, list):
        _collect_json(nested, pairs)
        return
    for key, value in data.items():
        if isinstance(value, str):
            pairs[str(key)] = _decode(value)


def _decode(value: str) -> str:
    text = value.strip()
    if "%" not in text:
        return text
    return urllib.parse.unquote(text.replace("+", "%2B")).strip()


def _unix_seconds(value: str) -> int | None:
    try:
        number = int(value)
    except ValueError:
        return None
    return number or None


def _json_expiry(item: dict) -> int | None:
    for key in ("expirationDate", "expires", "expiry", "expiration"):
        if key not in item:
            continue
        raw = item[key]
        if isinstance(raw, (int, float)) and not isinstance(raw, bool):
            number = int(raw)
            if number <= 0:
                return None
            return number if number < 10_000_000_000 else number // 1000
        if isinstance(raw, str) and raw.strip():
            return _unix_seconds(raw.strip())
    return None


def _reject_expired(name: str, expires_at: int | None) -> None:
    if name not in ("auth_token", "ct0") or not expires_at:
        return
    if expires_at <= time.time():
        raise CookieError("cookie 里的登录已经过期。")


def header(pairs: dict[str, str]) -> str:
    names = [name for name in ("auth_token", "ct0") if pairs.get(name)]
    names.extend(name for name in pairs if name not in names)
    return "; ".join(f"{name}={pairs[name]}" for name in names)


def require_session(pairs: dict[str, str]) -> None:
    missing = [name for name in ("auth_token", "ct0") if not pairs.get(name)]
    if missing:
        raise CookieError("cookie 里需要 auth_token 和 ct0。工具不会读取浏览器配置。")


def write_netscape(pairs: dict[str, str], path: Path) -> None:
    lines = ["# Netscape HTTP Cookie File", ""]
    for domain in (".x.com", ".twitter.com"):
        for name, value in pairs.items():
            lines.append(f"{domain}\tTRUE\t/\tTRUE\t0\t{name}\t{value}")
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")
