"""Read cookies the user exported. Never log the values."""

from __future__ import annotations

import json
import os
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
    if not stripped:
        return {}
    if stripped[0] in "[{":
        return _parse_json(stripped)
    pairs: dict[str, str] = {}
    for raw_line in stripped.splitlines():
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
                pairs[parts[5]] = parts[6]
            continue
        for piece in line.split(";"):
            piece = piece.strip()
            if not piece or "=" not in piece:
                continue
            name, value = piece.split("=", 1)
            name = name.strip()
            if name:
                pairs[name] = value.strip()
    return pairs


def _parse_json(text: str) -> dict[str, str]:
    try:
        data = json.loads(text)
    except json.JSONDecodeError as exc:
        raise CookieError("cookie JSON 无法解析") from exc
    pairs: dict[str, str] = {}
    items = data if isinstance(data, list) else [data]
    for item in items:
        if not isinstance(item, dict):
            continue
        name = str(item.get("name") or item.get("Name") or "").strip()
        if not name:
            continue
        value = item.get("value", item.get("Value", ""))
        pairs[name] = "" if value is None else str(value)
    return pairs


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
