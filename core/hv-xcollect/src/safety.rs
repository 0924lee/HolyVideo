use std::sync::OnceLock;

use regex::Regex;

/// 对照 Android `XSafety`：过滤涉及未成年人或被呈现为未满 21 岁的性/剥削内容。
/// 不涉及性的未成年人提及保留；其他成人内容保留。仅检查已有文本，不做搜索。
pub struct XSafety;

impl XSafety {
    pub fn disallowed<'a>(parts: impl IntoIterator<Item = &'a str>) -> bool {
        let text = parts
            .into_iter()
            .filter(|part| !part.trim().is_empty())
            .collect::<Vec<_>>()
            .join(" ");
        let text = text.trim();
        if text.is_empty() {
            return false;
        }
        if always_re().is_match(text) {
            return true;
        }
        if !sexual_re().is_match(text) {
            return false;
        }
        lolita_re().is_match(text) || age_re().is_match(text) || under21_re().is_match(text)
    }
}

fn always_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"(?i)(?:^|[^a-z])(?:loli|lolicon|shota|shotacon|jailbait|preteen|underage|csam|pedophile|paedophile|pedo)(?:[^a-z]|$)|萝莉|正太|幼女|炼铜|恋童|儿童色情|child\s*porn",
        )
        .expect("safety always regex")
    })
}

fn lolita_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r"(?i)(?:^|[^a-z])lolita(?:[^a-z]|$)").expect("safety lolita regex")
    })
}

fn age_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"(?i)(?:^|[^0-9])(?:[0-9]|1[0-9]|20)\s*(?:yo|y\.o\.|y/o|years?\s*old|yrs?\b|岁)",
        )
        .expect("safety age regex")
    })
}

fn under21_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?i)under\s*21|未成年").expect("safety under21 regex"))
}

fn sexual_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"(?i)(?:nudes?|naked|porn|hentai|onlyfans|lewd|nsfw|sexual|erotic|(?:^|[^a-z])xxx(?:[^a-z]|$)|r-?18|裸|色情|性爱|做爱)|(?:^|[^a-z])sex(?:[^a-z]|$)",
        )
        .expect("safety sexual regex")
    })
}
