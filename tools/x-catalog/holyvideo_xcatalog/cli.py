"""`python -m holyvideo_xcatalog x HANDLE --out DIR`."""

from __future__ import annotations

import argparse
import json
import re
import sys
from datetime import datetime
from pathlib import Path

from holyvideo_xcatalog.cookies import CookieError, load_pairs, require_session
from holyvideo_xcatalog.convert import build_catalog
from holyvideo_xcatalog.handles import HandleError, normalize_handle, user_id
from holyvideo_xcatalog.markdown import write_catalog
from holyvideo_xcatalog.timeutil import parse_time

_HANDLE = re.compile(r"[A-Za-z0-9_]{1,15}\Z")
_REMINDER = (
    "说明：只收集这个账号公开的视频，转帖和他人来源视频默认跳过。不下载 mp4。"
    "X 会分页，部分时间线大约到 3200 条就停，也会限流。"
    "video.twimg.com / pbs.twimg.com 直链会过期或 403，需要时重新生成；"
    "JSON 里的 x.com 帖子链接可以长期打开。"
)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        prog="holyvideo-xcatalog",
        description="把一个公开 X 账号的原视频写成 HolyVideo 可导入的 JSON。不打进 APK。",
    )
    sub = parser.add_subparsers(dest="command", required=True)

    live = sub.add_parser("x", help="从 X 收集一个账号的公开原视频")
    live.add_argument("handle", help="用户名、@用户名，或 x.com / twitter.com 主页链接")
    live.add_argument("--out", required=True, help="输出目录，不要写进 app assets")
    live.add_argument("--cookies", help="Netscape、JSON，或 auth_token= / ct0= 文本。不自动读浏览器")
    live.add_argument("--user-id", help="可选，数字用户 id。和用户名不一致就停止")
    live.add_argument("--limit", type=int, default=0, help="最多读多少条带视频的帖子，0 表示直到接口停")
    live.add_argument("--backend", choices=("auto", "twscrape", "gallery-dl"), default="auto")
    live.add_argument("--include-retweets", action="store_true", help="默认关闭。打开后才保留转帖")
    live.add_argument(
        "--keep-foreign-videos",
        action="store_true",
        help="默认关闭。打开后保留他人来源的视频，转帖视频也会导入（即使没有 --include-retweets）",
    )
    live.add_argument("--skip-replies", action="store_true", help="跳过回复。默认保留这个账号自己的视频回复")
    live.add_argument("--name", help="目录名，默认用账号")
    live.add_argument("--split-after", type=int, default=400, help="Markdown 超过这么多条才按年拆开")

    offline = sub.add_parser("convert", help="把已保存的原始 JSON 转成目录，不访问网络")
    offline.add_argument("raw_json")
    offline.add_argument("--out", required=True)
    offline.add_argument("--account", required=True)
    offline.add_argument("--name")
    offline.add_argument("--owner-id", default="")
    offline.add_argument("--collected-at", help="UTC 时间，测试或补跑时固定收集时间")
    offline.add_argument("--include-retweets", action="store_true")
    offline.add_argument(
        "--keep-foreign-videos",
        action="store_true",
        help="默认关闭。打开后保留他人来源的视频，转帖视频也会导入（即使没有 --include-retweets）",
    )
    offline.add_argument("--skip-replies", action="store_true")
    offline.add_argument("--split-after", type=int, default=400)

    args = parser.parse_args(argv)
    try:
        if args.command == "convert":
            return _convert(args)
        return _live(args)
    except (CookieError, ValueError, RuntimeError, OSError, json.JSONDecodeError) as exc:
        print(exc, file=sys.stderr)
        return 1


def _live(args) -> int:
    handle = _handle(args.handle)
    user_id = _user_id(args.user_id)
    out_dir = _out_dir(args.out)
    pairs = load_pairs(args.cookies)
    backend = _backend(args.backend, pairs)
    if backend == "twscrape":
        require_session(pairs)
        from holyvideo_xcatalog.sources.twscrape_source import TwscrapeError, collect

        try:
            account, owner_id, raw_posts, warnings = collect(
                handle,
                user_id,
                pairs,
                limit=max(0, args.limit),
            )
        except TwscrapeError as exc:
            if args.backend == "auto" and "没有安装 twscrape" in str(exc):
                print(f"没有 twscrape，改用 gallery-dl。{exc}", file=sys.stderr)
                account, owner_id, raw_posts, warnings = _gallery(handle, pairs, args)
            else:
                raise
    else:
        if not pairs:
            raise CookieError("需要 cookie 文件，或环境变量 X_AUTH_TOKEN 和 X_CT0。不会自动读取浏览器。")
        account, owner_id, raw_posts, warnings = _gallery(handle, pairs, args)
    return _emit(
        raw_posts,
        account=account,
        owner_id=owner_id,
        name=args.name,
        out_dir=out_dir,
        handle=account if _HANDLE.fullmatch(account) else handle,
        include_retweets=args.include_retweets,
        skip_replies=args.skip_replies,
        keep_foreign_videos=args.keep_foreign_videos,
        split_after=args.split_after,
        warnings=warnings,
        collected_at=None,
    )


def _gallery(handle: str, pairs: dict[str, str], args):
    from holyvideo_xcatalog.sources.gallery_dl import GalleryDlError, collect

    try:
        raw_posts, warnings = collect(
            handle,
            pairs,
            include_retweets=args.include_retweets,
            skip_replies=args.skip_replies,
            limit=max(0, args.limit),
            keep_foreign_videos=args.keep_foreign_videos,
        )
    except GalleryDlError:
        raise
    account = handle
    for post in raw_posts:
        author = str(post.get("account") or "")
        if author.lower() == handle.lower():
            account = author
            break
    return account, "", raw_posts, warnings


def _convert(args) -> int:
    account = _handle(args.account)
    out_dir = _out_dir(args.out)
    raw_posts = json.loads(Path(args.raw_json).read_text(encoding="utf-8"))
    if not isinstance(raw_posts, list):
        raise ValueError("原始 JSON 必须是帖子数组")
    collected = parse_time(args.collected_at) if args.collected_at else None
    return _emit(
        raw_posts,
        account=account,
        owner_id=str(args.owner_id or ""),
        name=args.name,
        out_dir=out_dir,
        handle=account,
        include_retweets=args.include_retweets,
        skip_replies=args.skip_replies,
        keep_foreign_videos=args.keep_foreign_videos,
        split_after=args.split_after,
        warnings=[],
        collected_at=collected,
    )


def _emit(
    raw_posts: list[dict],
    *,
    account: str,
    owner_id: str,
    name: str | None,
    out_dir: Path,
    handle: str,
    include_retweets: bool,
    skip_replies: bool,
    keep_foreign_videos: bool,
    split_after: int,
    warnings: list[str],
    collected_at: datetime | None,
) -> int:
    build = build_catalog(
        raw_posts,
        account=account,
        name=name,
        collected_at=collected_at,
        owner_id=owner_id,
        include_retweets=include_retweets,
        skip_replies=skip_replies,
        keep_foreign_videos=keep_foreign_videos,
    )
    paths = write_catalog(build, out_dir, handle, split_after=split_after)
    print(f"写入 {paths[0]}")
    for path in paths[1:]:
        print(f"写入 {path}")
    print(
        "帖子 {posts}，跳过转帖 {retweets}，回复 {replies}，无视频 {empty}，"
        "非原创 {foreign}，安全过滤 {safety}".format(
            posts=len(build.posts),
            retweets=build.skipped_retweets,
            replies=build.skipped_replies,
            empty=build.skipped_no_video,
            foreign=build.skipped_not_original,
            safety=build.skipped_safety,
        )
    )
    if build.safety_ids:
        shown = ", ".join(build.safety_ids[:20])
        extra = "" if len(build.safety_ids) <= 20 else " …"
        print(f"安全过滤的帖子 id（不含正文）：{shown}{extra}")
    for warning in warnings:
        print(warning, file=sys.stderr)
    print(_REMINDER, file=sys.stderr)
    return 0


def _backend(requested: str, pairs: dict[str, str]) -> str:
    if requested != "auto":
        return requested
    if pairs.get("auth_token") and pairs.get("ct0"):
        return "twscrape"
    return "gallery-dl"


def _handle(raw: str) -> str:
    try:
        return normalize_handle(raw)
    except HandleError as exc:
        raise ValueError(str(exc)) from exc


def _user_id(raw: str | None) -> str:
    try:
        return user_id(raw)
    except HandleError as exc:
        raise ValueError("--user-id 必须是数字") from exc


def _out_dir(raw: str) -> Path:
    path = Path(raw).expanduser().resolve()
    text = str(path).replace("\\", "/")
    if "/app/src/main/assets" in text:
        raise ValueError("不要写进 APK 的 assets。换一个目录，例如 out/。")
    return path
