import unittest

from holyvideo_xcatalog.handles import HandleError, normalize_handle, user_id


class HandleTests(unittest.TestCase):
    def test_plain_names_and_profile_links(self):
        self.assertEqual(normalize_handle("vodimtenigranku"), "vodimtenigranku")
        self.assertEqual(normalize_handle("@vodimtenigranku"), "vodimtenigranku")
        self.assertEqual(normalize_handle("  @vodimtenigranku  "), "vodimtenigranku")
        self.assertEqual(normalize_handle("https://x.com/vodimtenigranku"), "vodimtenigranku")
        self.assertEqual(normalize_handle("https://x.com/vodimtenigranku/"), "vodimtenigranku")
        self.assertEqual(
            normalize_handle("https://www.x.com/vodimtenigranku?s=21&t=abc#top"),
            "vodimtenigranku",
        )
        self.assertEqual(normalize_handle("http://twitter.com/vodimtenigranku"), "vodimtenigranku")
        self.assertEqual(normalize_handle("https://www.twitter.com/vodimtenigranku/"), "vodimtenigranku")
        self.assertEqual(normalize_handle("https://mobile.twitter.com/vodimtenigranku/"), "vodimtenigranku")
        self.assertEqual(normalize_handle("https://mobile.x.com/vodimtenigranku"), "vodimtenigranku")
        self.assertEqual(normalize_handle("x.com/vodimtenigranku"), "vodimtenigranku")
        self.assertEqual(normalize_handle("HTTPS://X.com/VodimTenigranku"), "VodimTenigranku")

    def test_numeric_screen_names_stay_distinct_from_user_ids(self):
        self.assertEqual(normalize_handle("44196397"), "44196397")
        self.assertEqual(normalize_handle("https://x.com/44196397"), "44196397")
        self.assertEqual(normalize_handle("123456789012345"), "123456789012345")
        self._rejected("1234567890123456", "用户名不符合")
        self.assertEqual(user_id("  "), "")
        self.assertEqual(user_id("123456789012345678"), "123456789012345678")
        self._rejected_id("44196397a")
        self._rejected_id("https://x.com/i/user/44196397")

    def test_reserved_status_and_spoofed_hosts(self):
        self._rejected("https://x.com/home", "功能页")
        self._rejected("https://x.com/search?q=vodimtenigranku", "功能页")
        self._rejected("https://twitter.com/explore/", "功能页")
        self._rejected("https://x.com/vodimtenigranku/status/123456", "不是博主主页")
        self._rejected("https://x.com/i/status/123456", "不是博主主页")
        self._rejected("https://twitter.com/vodimtenigranku/media", "不是博主主页")
        self._rejected("https://x.com.evil.com/vodimtenigranku", "不是 X 主页链接")
        self._rejected("https://notx.com/vodimtenigranku", "不是 X 主页链接")
        self._rejected("https://twitter.com.attacker.net/vodimtenigranku", "不是 X 主页链接")
        self._rejected("https://x.com@evil.com/vodimtenigranku", "不是 X 主页链接")
        self._rejected("https://evil.example/x.com/vodimtenigranku", "不是 X 主页链接")
        self._rejected("https://user:secret@x.com/vodimtenigranku", "不是 X 主页链接")
        self._rejected("https://x.com:8443/vodimtenigranku", "不是 X 主页链接")
        self._rejected("https://x.com/this_name_is_too_long", "用户名不符合")
        self._rejected("@", "用户名不符合")
        self._rejected("not a name", "用户名不符合")
        self._rejected("   ", "请填写")
        with self.assertRaises(HandleError) as caught:
            normalize_handle("https://x.com/vodimtenigranku/status/99")
        self.assertNotIn("vodimtenigranku", str(caught.exception))

    def _rejected(self, raw: str, snippet: str) -> None:
        with self.assertRaises(HandleError) as caught:
            normalize_handle(raw)
        self.assertIn(snippet, str(caught.exception))

    def _rejected_id(self, raw: str) -> None:
        with self.assertRaises(HandleError) as caught:
            user_id(raw)
        self.assertIn("用户 id 必须是数字", str(caught.exception))


if __name__ == "__main__":
    unittest.main()
