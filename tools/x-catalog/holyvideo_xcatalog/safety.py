"""Drop sexual or exploitative posts about minors, or anyone presented as under 21.

Non-sexual mentions of minors stay. Other adult posts stay. This is an exclusion
check on text the account already published, not a search for that material.
"""

from __future__ import annotations

import re

# Unambiguous tags. Matched on their own, including inside a hashtag.
_ALWAYS = re.compile(
    r"(?i)"
    r"(?<![a-z])(?:loli|lolicon|shota|shotacon|jailbait|preteen|underage|csam|"
    r"pedophile|paedophile|pedo)(?![a-z])"
    r"|萝莉|正太|幼女|炼铜|恋童|儿童色情|child\s*porn"
)

# Fashion "lolita" is not the tag above. Block it only together with sexual wording.
_LOLITA = re.compile(r"(?i)(?<![a-z])lolita(?![a-z])")

# 0–20 only. 21 is not under 21. The suffix keeps dates like 2018 from matching.
_AGE = re.compile(
    r"(?i)(?<!\d)(?:[0-9]|1[0-9]|20)\s*(?:yo|y\.o\.|y/o|years?\s*old|yrs?\b|岁)"
)
_UNDER_21 = re.compile(r"(?i)under\s*21|未成年")

_SEXUAL = re.compile(
    r"(?i)(?:nudes?|naked|porn|hentai|onlyfans|lewd|nsfw|sexual|erotic|\bxxx\b|"
    r"r-?18|裸|色情|性爱|做爱)|(?<![a-z])sex(?![a-z])"
)


def is_disallowed(*parts: str) -> bool:
    text = " ".join(part for part in parts if part).strip()
    if not text:
        return False
    if _ALWAYS.search(text):
        return True
    sexual = _SEXUAL.search(text) is not None
    if not sexual:
        return False
    if _LOLITA.search(text) or _AGE.search(text) or _UNDER_21.search(text):
        return True
    return False
