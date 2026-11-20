"""Chinese watch catalog. Official post links only; JSON holds the playable URLs."""

from __future__ import annotations

import json
from pathlib import Path

from holyvideo_xcatalog.convert import CatalogBuild


def write_catalog(build: CatalogBuild, out_dir: Path, handle: str, *, split_after: int = 400) -> list[Path]:
    out_dir.mkdir(parents=True, exist_ok=True)
    json_path = out_dir / f"{handle}.json"
    payload = build.as_json()
    json_path.write_text(
        json.dumps(payload, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    written = [json_path]
    if len(build.posts) > split_after:
        by_year: dict[str, list[dict]] = {}
        for post in build.posts:
            by_year.setdefault(post["created_at_shanghai"][:4], []).append(post)
        years = sorted(by_year, reverse=True)
        index = _index(build, handle, years)
        index_path = out_dir / f"{handle}目录.md"
        index_path.write_text(index, encoding="utf-8")
        written.append(index_path)
        for year in years:
            path = out_dir / f"{handle}目录-{year}.md"
            path.write_text(_table(build, by_year[year], f"{build.name} {year}"), encoding="utf-8")
            written.append(path)
        return written
    path = out_dir / f"{handle}目录.md"
    path.write_text(_table(build, build.posts, build.name), encoding="utf-8")
    written.append(path)
    return written


def _index(build: CatalogBuild, handle: str, years: list[str]) -> str:
    lines = [
        f"# {build.name} 目录",
        "",
        f"账号：@{build.account}",
        f"收集时间（上海）：{build.as_json()['meta']['collected_at_shanghai']}",
        f"帖子数：{len(build.posts)}",
        "",
        "帖子较多，按年份拆开。播放请导入同目录的 JSON。这里的链接只是原帖。",
        "",
    ]
    for year in years:
        lines.append(f"- [{year}]({handle}目录-{year}.md)")
    lines.append("")
    return "\n".join(lines)


def _table(build: CatalogBuild, posts: list[dict], title: str) -> str:
    collected = build.as_json()["meta"]["collected_at_shanghai"]
    lines = [
        f"# {title} 目录",
        "",
        f"账号：@{build.account}",
        f"收集时间（上海）：{collected}",
        f"帖子数：{len(posts)}",
        "",
        "这是观看目录。可播放的地址在 JSON 的 `posts[].videos[]` 里，直链会过期。下面的链接是原帖，可以长期打开。",
        "",
        "| 账号 | 发帖时间（上海时区） | 时长 | 帖子 |",
        "| --- | --- | --- | --- |",
    ]
    for post in posts:
        videos = post.get("videos") or []
        duration = videos[0].get("duration", "") if videos else ""
        caption = _cell(post.get("caption") or "原帖")
        url = post.get("url") or ""
        lines.append(
            "| {account} | {time} | {duration} | [{caption}]({url}) |".format(
                account=_cell(post.get("account") or build.account),
                time=_cell(post.get("created_at_shanghai") or ""),
                duration=_cell(duration),
                caption=caption,
                url=url,
            )
        )
    lines.append("")
    return "\n".join(lines)


def _cell(value: str) -> str:
    text = " ".join(str(value).replace("|", " ").split())
    if len(text) > 80:
        text = text[:79] + "…"
    return text or "原帖"
