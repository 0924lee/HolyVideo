import json
import subprocess
import sys
import tempfile
import unittest
from datetime import datetime, timezone
from pathlib import Path
from types import SimpleNamespace

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from holyvideo_xcatalog.convert import build_catalog
from holyvideo_xcatalog.cookies import CookieError, load_pairs, parse_cookie_text, redact
from holyvideo_xcatalog.markdown import write_catalog
from holyvideo_xcatalog.rank import Variant, clean_label, rank_variants
from holyvideo_xcatalog.safety import is_disallowed
from holyvideo_xcatalog.sources.gallery_dl import build_command, parse_dump, records_to_posts
from holyvideo_xcatalog.sources.twscrape_source import tweet_to_raw
from holyvideo_xcatalog.timeutil import format_clock, format_shanghai

FIXTURE = ROOT / "tests" / "fixtures" / "raw_posts.json"
GALLERY = ROOT / "tests" / "fixtures" / "gallery_dl_dump.json"
REPO = ROOT.parents[1]


def _catalog(**kwargs):
    raw = json.loads(FIXTURE.read_text(encoding="utf-8"))
    options = {
        "account": "DemoUser",
        "collected_at": datetime(2026, 11, 20, tzinfo=timezone.utc),
        "owner_id": "111",
    }
    options.update(kwargs)
    return build_catalog(raw, **options)


class RankTests(unittest.TestCase):
    def test_pixels_beat_a_higher_bitrate(self):
        ranked = rank_variants(
            [
                Variant("https://video.twimg.com/ext_tw_video/1/pu/vid/1280x720/mid.mp4", bit_rate=2_000_000, content_type="video/mp4"),
                Variant("https://video.twimg.com/ext_tw_video/1/pu/vid/1920x1080/high.mp4", bit_rate=1_000_000, content_type="video/mp4"),
            ]
        )
        self.assertEqual(ranked[0].url.rsplit("/", 1)[-1], "high.mp4")
        self.assertEqual((ranked[0].width, ranked[0].height), (1920, 1080))

    def test_short_side_then_bitrate_then_url(self):
        square = "https://cdn.example/square.mp4"
        wide = "https://cdn.example/wide.mp4"
        ranked = rank_variants(
            [
                Variant(wide, 2000, 500, 9_000, "video/mp4"),
                Variant(square, 1000, 1000, 1, "video/mp4"),
            ]
        )
        self.assertEqual(ranked[0].url, square)
        low = "https://cdn.example/b.mp4"
        high = "https://cdn.example/a.mp4"
        ranked = rank_variants(
            [
                Variant(low, 100, 100, 10, "video/mp4"),
                Variant(high, 100, 100, 20, "video/mp4"),
            ]
        )
        self.assertEqual(ranked[0].url, high)
        ranked = rank_variants(
            [
                Variant("https://cdn.example/b.mp4", 100, 100, 10, "video/mp4"),
                Variant("https://cdn.example/a.mp4", 100, 100, 10, "video/mp4"),
            ]
        )
        self.assertEqual(ranked[0].url, "https://cdn.example/a.mp4")

    def test_mp4_beats_hls_and_audio_is_dropped(self):
        mp4 = "https://video.twimg.com/ext_tw_video/1/pu/vid/640x360/a.mp4"
        ranked = rank_variants(
            [
                Variant("https://video.twimg.com/ext_tw_video/1/pu/pl/a.m3u8", content_type="application/x-mpegURL"),
                Variant("https://video.twimg.com/ext_tw_video/1/pu/aud/a.mp4", content_type="audio/mp4"),
                Variant(mp4, content_type="video/mp4"),
            ]
        )
        self.assertEqual([item.url for item in ranked], [mp4])

    def test_hls_only_is_kept(self):
        url = "https://video.twimg.com/ext_tw_video/1/pu/pl/only.m3u8"
        ranked = rank_variants([Variant(url, content_type="application/x-mpegURL")])
        self.assertEqual([item.url for item in ranked], [url])

    def test_audio_only_is_empty(self):
        self.assertEqual(rank_variants([Variant("https://cdn.example/a.mp4", content_type="audio/mp4")]), [])

    def test_no_invented_url_and_first_nonzero_fields_win(self):
        url = "https://video.twimg.com/amplify_video/7/vid/only.mp4"
        ranked = rank_variants(
            [
                Variant(url, 0, 0, 10, "", ""),
                Variant(url, 720, 1280, 99, "video/mp4", ""),
                Variant("ftp://cdn.example/nope.mp4", 999, 999, 1, "video/mp4"),
            ]
        )
        self.assertEqual(len(ranked), 1)
        self.assertEqual(ranked[0].url, url)
        self.assertEqual(ranked[0].bit_rate, 10)
        self.assertEqual((ranked[0].width, ranked[0].height), (720, 1280))

    def test_labels_reject_urls_and_generic_words(self):
        self.assertEqual(clean_label("https://cdn.example/a.mp4"), "")
        self.assertEqual(clean_label("a/b"), "")
        self.assertEqual(clean_label("mp4"), "")
        self.assertEqual(clean_label("x" * 25), "")
        self.assertEqual(clean_label("1080p"), "1080p")


class SafetyTests(unittest.TestCase):
    def test_blocks_exploitative_tags_and_under_21_sexual_text(self):
        for text in ("loli dance", "LOLICON", "幼女", "正太", "csam", "child porn", "20岁 色情", "19yo nude", "未成年 色情", "lolita nude"):
            self.assertTrue(is_disallowed(text), text)

    def test_keeps_nonsexual_minors_and_adults(self):
        for text in ("今天带孩子去博物馆", "8 years old science fair", "21岁 色情", "wearing lolita fashion", "普通更新"):
            self.assertFalse(is_disallowed(text), text)


class ConvertTests(unittest.TestCase):
    def test_fixture_matches_holyvideo_rules(self):
        raw = json.loads(FIXTURE.read_text(encoding="utf-8"))
        build = _catalog()
        payload = build.as_json()
        self.assertEqual(payload["meta"]["name"], "DemoUser")
        self.assertEqual(payload["meta"]["account"], "DemoUser")
        self.assertEqual(payload["meta"]["post_count"], len(payload["posts"]))
        self.assertEqual(payload["meta"]["collected_at_shanghai"], "2026-11-20 08:00:00")
        by_id = {post["id"]: post for post in payload["posts"]}
        self.assertEqual(
            set(by_id),
            {
                "1880000000000000001",
                "1880000000000000005",
                "1880000000000000006",
                "1880000000000000007",
                "1880000000000000008",
                "1880000000000000011",
                "1880000000000000012",
                "1880000000000000013",
                "1880000000000000014",
            },
        )
        self.assertEqual(payload["posts"][0]["id"], "1880000000000000008")
        river = by_id["1880000000000000001"]
        self.assertNotIn("best_mp4_url", river)
        video = river["videos"][0]
        self.assertEqual(video["best_mp4_url"], "https://video.twimg.com/ext_tw_video/1/pu/vid/1920x1080/high.mp4")
        self.assertEqual(video["best_mp4_bit_rate"], 1000000)
        self.assertEqual(video["duration"], "0:15")
        self.assertEqual(video["duration_ms"], 15000)
        self.assertEqual(river["created_at_shanghai"], "2026-02-01 12:00:00")
        self.assertEqual(river["created_at_utc"], "2026-02-01T04:00:00Z")
        urls = [item["url"] for item in video["variants"]]
        self.assertEqual(
            urls,
            [
                "https://video.twimg.com/ext_tw_video/1/pu/vid/1920x1080/high.mp4",
                "https://video.twimg.com/ext_tw_video/1/pu/vid/1280x720/mid.mp4",
                "https://video.twimg.com/ext_tw_video/1/pu/vid/640x360/low.mp4",
            ],
        )
        self.assertEqual(video["variants"][0]["label"], "1080p")
        self.assertEqual(video["variants"][2]["width"], 640)
        self.assertTrue(all("://" not in item.get("label", "") for item in video["variants"]))
        source_urls = {
            variant["url"]
            for post in raw
            for video in post.get("videos") or []
            for variant in video.get("variants") or []
        }
        emitted = {
            variant["url"]
            for post in payload["posts"]
            for video in post["videos"]
            for variant in video["variants"]
        }
        self.assertTrue(emitted <= source_urls)
        single = by_id["1880000000000000007"]["videos"][0]
        self.assertEqual(len(single["variants"]), 1)
        self.assertEqual(single["best_mp4_url"], single["variants"][0]["url"])
        self.assertEqual(single["label"] if "label" in single else single["variants"][0]["label"], "720p")
        hls = by_id["1880000000000000006"]["videos"][0]
        self.assertTrue(hls["best_mp4_url"].endswith(".m3u8"))
        self.assertEqual(by_id["1880000000000000008"]["videos"][0]["duration"], "1:01:01")
        self.assertTrue(by_id["1880000000000000013"]["possibly_sensitive"])
        self.assertNotIn("possibly_sensitive", river)
        self.assertEqual(build.skipped_retweets, 1)
        self.assertEqual(build.skipped_safety, 3)
        self.assertIn("1880000000000000004", build.safety_ids)

    def test_flags(self):
        kept = {post["id"] for post in _catalog(include_retweets=True).posts}
        self.assertIn("1880000000000000002", kept)
        self.assertNotIn("1880000000000000009", kept)
        skipped = {post["id"] for post in _catalog(skip_replies=True).posts}
        self.assertNotIn("1880000000000000008", skipped)

    def test_keep_foreign_videos_keeps_embedded_and_retweets(self):
        defaults = _catalog()
        default_ids = {post["id"] for post in defaults.posts}
        self.assertNotIn("1880000000000000009", default_ids)
        self.assertNotIn("1880000000000000002", default_ids)
        self.assertEqual(defaults.skipped_not_original, 1)
        self.assertEqual(defaults.skipped_retweets, 1)

        kept = _catalog(keep_foreign_videos=True)
        by_id = {post["id"]: post for post in kept.posts}
        self.assertIn("1880000000000000002", by_id)
        self.assertIn("1880000000000000009", by_id)
        self.assertEqual(kept.skipped_not_original, 0)
        self.assertEqual(kept.skipped_retweets, 0)
        self.assertEqual(
            by_id["1880000000000000009"]["videos"][0]["best_mp4_url"],
            "https://video.twimg.com/ext_tw_video/9/pu/vid/640x360/foreign.mp4",
        )
        self.assertEqual(
            by_id["1880000000000000002"]["videos"][0]["best_mp4_url"],
            "https://video.twimg.com/ext_tw_video/2/pu/vid/640x360/rt.mp4",
        )


class MarkdownTests(unittest.TestCase):
    def test_table_and_year_split(self):
        build = _catalog()
        with tempfile.TemporaryDirectory() as temp:
            paths = write_catalog(build, Path(temp), "DemoUser")
            self.assertEqual(paths[0].name, "DemoUser.json")
            text = paths[1].read_text(encoding="utf-8")
            self.assertIn("| 账号 | 发帖时间（上海时区） | 时长 | 帖子 |", text)
            self.assertIn("https://x.com/DemoUser/status/1880000000000000005", text)
            self.assertNotIn("loli dance", text)
            self.assertNotIn("20岁 色情", text)
            saved = json.loads(paths[0].read_text(encoding="utf-8"))
            self.assertEqual(saved["meta"]["post_count"], len(saved["posts"]))
            split = write_catalog(build, Path(temp) / "years", "DemoUser", split_after=1)
            names = {path.name for path in split}
            self.assertIn("DemoUser目录.md", names)
            self.assertIn("DemoUser目录-2026.md", names)
            self.assertIn("DemoUser目录-2024.md", names)
            year = (Path(temp) / "years" / "DemoUser目录-2024.md").read_text(encoding="utf-8")
            self.assertIn("https://x.com/DemoUser/status/1880000000000000005", year)


class CookieTests(unittest.TestCase):
    def test_netscape_header_and_json(self):
        netscape = "\n".join(
            [
                "# Netscape HTTP Cookie File",
                "#HttpOnly_.x.com\tTRUE\t/\tTRUE\t0\tauth_token\ttoken-value",
                ".x.com\tTRUE\t/\tTRUE\t0\tct0\tct0-value",
            ]
        )
        pairs = parse_cookie_text(netscape)
        self.assertEqual(pairs["auth_token"], "token-value")
        self.assertEqual(pairs["ct0"], "ct0-value")
        header = parse_cookie_text("auth_token=token-value; ct0=ct0-value")
        self.assertEqual(header["ct0"], "ct0-value")
        as_json = parse_cookie_text('[{"name":"auth_token","value":"token-value"},{"name":"ct0","value":"ct0-value"},{"name":"guest_id","value":"guest-secret"}]')
        self.assertEqual(as_json["auth_token"], "token-value")
        self.assertNotIn("guest_id", as_json)
        encoded = parse_cookie_text("auth_token=token%2Dvalue; ct0=ct0-value")
        self.assertEqual(encoded["auth_token"], "token-value")
        self.assertNotIn("token-value", redact("token-value leaked", ["token-value"]))
        with self.assertRaises(CookieError):
            parse_cookie_text(".x.com\tTRUE\t/\tTRUE\t1\tauth_token\ttoken-value\n.x.com\tTRUE\t/\tTRUE\t0\tct0\tct0-value")

    def test_missing_file(self):
        with self.assertRaises(CookieError):
            load_pairs("/tmp/holyvideo-missing-cookies.txt")


class GalleryTests(unittest.TestCase):
    def test_dump_groups_videos_and_skips_the_rest(self):
        records = parse_dump(GALLERY.read_text(encoding="utf-8"))
        posts = records_to_posts(records, "DemoUser")
        by_id = {post["id"]: post for post in posts}
        self.assertEqual(set(by_id), {"100", "200", "300"})
        self.assertEqual(len(by_id["100"]["videos"]), 1)
        self.assertEqual(by_id["100"]["videos"][0]["duration_ms"], 15000)
        self.assertTrue(by_id["200"]["is_retweet"])
        build = build_catalog(posts, account="DemoUser", owner_id="111")
        kept = {post["id"] for post in build.posts}
        self.assertEqual(kept, {"100"})
        video = build.posts[0]["videos"][0]
        self.assertEqual(video["best_mp4_url"], "https://video.twimg.com/ext_tw_video/100/pu/vid/720x1280/own.mp4")
        self.assertEqual(video["variants"][0]["label"], "720p")
        self.assertEqual(format_shanghai(datetime.fromisoformat("2026-02-01T04:00:00+00:00")), "2026-02-01 12:00:00")

    def test_command_does_not_download_or_read_the_browser(self):
        command = build_command("DemoUser", Path("/tmp/cookies.txt"), include_retweets=False, skip_replies=True, limit=2)
        text = " ".join(command)
        self.assertIn("--simulate", command)
        self.assertIn("--dump-json", command)
        self.assertIn("--post-range", command)
        self.assertIn("1-2", command)
        self.assertIn("https://x.com/DemoUser/media", command)
        self.assertIn("extractor.twitter.retweets=false", text)
        self.assertIn("extractor.twitter.replies=false", text)
        self.assertNotIn("cookies-from-browser", text)
        self.assertNotIn("ytdl", text)
        foreign = build_command(
            "DemoUser",
            Path("/tmp/cookies.txt"),
            include_retweets=False,
            skip_replies=False,
            limit=0,
            keep_foreign_videos=True,
        )
        self.assertIn("extractor.twitter.retweets=true", " ".join(foreign))


class TwscrapeMapTests(unittest.TestCase):
    def test_tweet_objects_keep_real_variants(self):
        tweet = SimpleNamespace(
            id=99,
            id_str="1880000000000000099",
            url="https://x.com/DemoUser/status/1880000000000000099",
            date=datetime(2026, 2, 1, 4, 0, tzinfo=timezone.utc),
            user=SimpleNamespace(username="DemoUser"),
            rawContent="hello",
            possibly_sensitive=False,
            retweetedTweet=None,
            retweetedTweetId=None,
            inReplyToTweetId=None,
            hashtags=[],
            media=SimpleNamespace(
                videos=[
                    SimpleNamespace(
                        id_str="7",
                        duration=15000,
                        width=0,
                        height=0,
                        thumbnailUrl="https://pbs.twimg.com/thumb.jpg",
                        sourceUserIdStr="",
                        variants=[
                            SimpleNamespace(
                                url="https://video.twimg.com/ext_tw_video/1/pu/vid/320x568/small.mp4",
                                bitrate=832000,
                                contentType="video/mp4",
                            ),
                            SimpleNamespace(
                                url="https://video.twimg.com/ext_tw_video/1/pu/vid/720x1280/large.mp4",
                                bitrate=200000,
                                contentType="video/mp4",
                            ),
                            SimpleNamespace(
                                url="https://video.twimg.com/ext_tw_video/1/pu/pl/a.m3u8",
                                bitrate=0,
                                contentType="application/x-mpegURL",
                            ),
                        ],
                    )
                ],
                animated=[
                    SimpleNamespace(
                        videoUrl="https://video.twimg.com/tweet_video/anim.mp4",
                        width=200,
                        height=200,
                        thumbnailUrl="https://pbs.twimg.com/anim.jpg",
                        sourceUserIdStr="",
                    )
                ],
            ),
        )
        raw = tweet_to_raw(tweet)
        build = build_catalog([raw], account="DemoUser")
        videos = build.posts[0]["videos"]
        self.assertEqual(videos[0]["best_mp4_url"], "https://video.twimg.com/ext_tw_video/1/pu/vid/720x1280/large.mp4")
        self.assertEqual([item["url"] for item in videos[0]["variants"]], [
            "https://video.twimg.com/ext_tw_video/1/pu/vid/720x1280/large.mp4",
            "https://video.twimg.com/ext_tw_video/1/pu/vid/320x568/small.mp4",
        ])
        self.assertEqual(videos[1]["media_type"], "animated_gif")
        retweet = SimpleNamespace(**tweet.__dict__)
        retweet.retweetedTweet = object()
        skipped = build_catalog([tweet_to_raw(retweet)], account="DemoUser")
        self.assertEqual(skipped.posts, [])
        self.assertEqual(skipped.skipped_retweets, 1)
        self.assertEqual(format_clock(0), "0:00")


class CliTests(unittest.TestCase):
    def test_convert_command_writes_importable_json(self):
        with tempfile.TemporaryDirectory() as temp:
            out = Path(temp) / "out"
            proc = subprocess.run(
                [
                    sys.executable,
                    "-m",
                    "holyvideo_xcatalog",
                    "convert",
                    str(FIXTURE),
                    "--out",
                    str(out),
                    "--account",
                    "DemoUser",
                    "--collected-at",
                    "2026-11-20T00:00:00Z",
                    "--owner-id",
                    "111",
                ],
                cwd=ROOT,
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            data = json.loads((out / "DemoUser.json").read_text(encoding="utf-8"))
            self.assertEqual(data["meta"]["post_count"], 9)
            self.assertIn("videos", data["posts"][0])
            self.assertNotIn("loli dance", proc.stdout)
            self.assertIn("1880000000000000004", proc.stdout)
            blocked = subprocess.run(
                [
                    sys.executable,
                    "-m",
                    "holyvideo_xcatalog",
                    "convert",
                    str(FIXTURE),
                    "--out",
                    str(REPO / "app" / "src" / "main" / "assets" / "catalogs"),
                    "--account",
                    "DemoUser",
                ],
                cwd=ROOT,
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(blocked.returncode, 1)
            self.assertIn("assets", blocked.stderr)

    def test_convert_command_keep_foreign_videos(self):
        with tempfile.TemporaryDirectory() as temp:
            out = Path(temp) / "out"
            proc = subprocess.run(
                [
                    sys.executable,
                    "-m",
                    "holyvideo_xcatalog",
                    "convert",
                    str(FIXTURE),
                    "--out",
                    str(out),
                    "--account",
                    "DemoUser",
                    "--collected-at",
                    "2026-11-20T00:00:00Z",
                    "--owner-id",
                    "111",
                    "--keep-foreign-videos",
                ],
                cwd=ROOT,
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            data = json.loads((out / "DemoUser.json").read_text(encoding="utf-8"))
            ids = {post["id"] for post in data["posts"]}
            self.assertEqual(data["meta"]["post_count"], 11)
            self.assertIn("1880000000000000002", ids)
            self.assertIn("1880000000000000009", ids)


if __name__ == "__main__":
    unittest.main()
