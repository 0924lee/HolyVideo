fn ascii_lower_chars(text: &str) -> Vec<char> {
    text.chars()
        .map(|c| {
            if c.is_ascii_uppercase() {
                c.to_ascii_lowercase()
            } else {
                c
            }
        })
        .collect()
}

fn is_ascii_alpha(c: char) -> bool {
    c.is_ascii_alphabetic()
}

fn is_ascii_digit(c: char) -> bool {
    c.is_ascii_digit()
}

fn is_ascii_word(c: char) -> bool {
    c.is_ascii_alphanumeric() || c == '_'
}

fn is_ascii_space(c: char) -> bool {
    matches!(c, ' ' | '\t' | '\n' | '\u{000B}' | '\u{000C}' | '\r')
}

fn starts_with_chars(chars: &[char], pos: usize, needle: &str) -> bool {
    let needle_chars: Vec<char> = needle.chars().collect();
    if pos + needle_chars.len() > chars.len() {
        return false;
    }
    for (offset, ch) in needle_chars.iter().enumerate() {
        if chars[pos + offset] != *ch {
            return false;
        }
    }
    true
}

fn has_alpha_boundary_word(text: &str, word: &str) -> bool {
    let chars = ascii_lower_chars(text);
    let word_chars: Vec<char> = word.chars().collect();
    if word_chars.is_empty() || chars.len() < word_chars.len() {
        return false;
    }
    for start in 0..=chars.len() - word_chars.len() {
        if chars[start..start + word_chars.len()] != word_chars[..] {
            continue;
        }
        let prev_ok = start == 0 || !is_ascii_alpha(chars[start - 1]);
        let next_index = start + word_chars.len();
        let next_ok = next_index >= chars.len() || !is_ascii_alpha(chars[next_index]);
        if prev_ok && next_ok {
            return true;
        }
    }
    false
}

fn has_word_boundary_word(text: &str, word: &str) -> bool {
    let chars = ascii_lower_chars(text);
    let word_chars: Vec<char> = word.chars().collect();
    if word_chars.is_empty() || chars.len() < word_chars.len() {
        return false;
    }
    for start in 0..=chars.len() - word_chars.len() {
        if chars[start..start + word_chars.len()] != word_chars[..] {
            continue;
        }
        let prev_ok = start == 0 || !is_ascii_word(chars[start - 1]);
        let next_index = start + word_chars.len();
        let next_ok = next_index >= chars.len() || !is_ascii_word(chars[next_index]);
        if prev_ok && next_ok {
            return true;
        }
    }
    false
}

fn contains_ci(text: &str, needle: &str) -> bool {
    let hay = ascii_lower_chars(text);
    let needle_chars: Vec<char> = needle
        .chars()
        .map(|c| if c.is_ascii_uppercase() { c.to_ascii_lowercase() } else { c })
        .collect();
    if needle_chars.is_empty() {
        return true;
    }
    if hay.len() < needle_chars.len() {
        return false;
    }
    for start in 0..=hay.len() - needle_chars.len() {
        if hay[start..start + needle_chars.len()] == needle_chars[..] {
            return true;
        }
    }
    false
}

fn child_porn_match(text: &str) -> bool {
    let chars = ascii_lower_chars(text);
    let mut index = 0usize;
    while index + 5 <= chars.len() {
        if chars[index..index + 5] == ['c', 'h', 'i', 'l', 'd'] {
            let mut after = index + 5;
            while after < chars.len() && is_ascii_space(chars[after]) {
                after += 1;
            }
            if after + 4 <= chars.len() && chars[after..after + 4] == ['p', 'o', 'r', 'n'] {
                return true;
            }
        }
        index += 1;
    }
    false
}

fn always_match(text: &str) -> bool {
    for word in [
        "loli", "lolicon", "shota", "shotacon", "jailbait", "preteen", "underage", "csam",
        "pedophile", "paedophile", "pedo",
    ] {
        if has_alpha_boundary_word(text, word) {
            return true;
        }
    }
    for literal in ["萝莉", "正太", "幼女", "炼铜", "恋童", "儿童色情"] {
        if text.contains(literal) {
            return true;
        }
    }
    child_porn_match(text)
}

fn lolita_match(text: &str) -> bool {
    has_alpha_boundary_word(text, "lolita")
}

fn under21_match(text: &str) -> bool {
    if text.contains("未成年") {
        return true;
    }
    let chars = ascii_lower_chars(text);
    let mut index = 0usize;
    while index + 5 <= chars.len() {
        if chars[index..index + 5] == ['u', 'n', 'd', 'e', 'r'] {
            let mut after = index + 5;
            while after < chars.len() && is_ascii_space(chars[after]) {
                after += 1;
            }
            if after + 2 <= chars.len() && chars[after] == '2' && chars[after + 1] == '1' {
                return true;
            }
        }
        index += 1;
    }
    false
}

fn age_match(text: &str) -> bool {
    let chars = ascii_lower_chars(text);
    let len = chars.len();
    let mut index = 0usize;
    while index < len {
        if index > 0 && is_ascii_digit(chars[index - 1]) {
            index += 1;
            continue;
        }
        let first = chars[index];
        if !is_ascii_digit(first) {
            index += 1;
            continue;
        }
        let consumed;
        if index + 1 < len {
            let second = chars[index + 1];
            if (first == '1' && is_ascii_digit(second)) || (first == '2' && second == '0') {
                consumed = 2;
            } else {
                consumed = 1;
            }
        } else {
            consumed = 1;
        }
        let mut after = index + consumed;
        while after < len && is_ascii_space(chars[after]) {
            after += 1;
        }
        let mut matched = false;
        if starts_with_chars(&chars, after, "yo") {
            matched = true;
        } else if starts_with_chars(&chars, after, "y.o.") {
            matched = true;
        } else if starts_with_chars(&chars, after, "y/o") {
            matched = true;
        } else if starts_with_chars(&chars, after, "year") {
            let mut p = after + 4;
            let save = p;
            if p < len && chars[p] == 's' {
                p += 1;
            }
            let mut p_ws = p;
            while p_ws < len && is_ascii_space(chars[p_ws]) {
                p_ws += 1;
            }
            if starts_with_chars(&chars, p_ws, "old") {
                matched = true;
            } else {
                // Backtrack to "year" without the optional s.
                let mut q = save;
                while q < len && is_ascii_space(chars[q]) {
                    q += 1;
                }
                if starts_with_chars(&chars, q, "old") {
                    matched = true;
                }
            }
        } else if starts_with_chars(&chars, after, "yrs") {
            let end = after + 3;
            let boundary = end >= len || !is_ascii_word(chars[end]);
            if boundary {
                matched = true;
            } else {
                let end2 = after + 2;
                let boundary2 = end2 >= len || !is_ascii_word(chars[end2]);
                if boundary2 {
                    matched = true;
                }
            }
        } else if starts_with_chars(&chars, after, "yr") {
            let end = after + 2;
            let boundary = end >= len || !is_ascii_word(chars[end]);
            if boundary {
                matched = true;
            }
        } else if after < len && chars[after] == '岁' {
            matched = true;
        }
        if matched {
            return true;
        }
        index += 1;
    }
    false
}

fn sexual_match(text: &str) -> bool {
    for alt in [
        "nude", "nudes", "naked", "porn", "hentai", "onlyfans", "lewd", "nsfw", "sexual",
        "erotic", "裸", "色情", "性爱", "做爱",
    ] {
        if contains_ci(text, alt) {
            return true;
        }
    }
    if has_word_boundary_word(text, "xxx") {
        return true;
    }
    if contains_ci(text, "r18") || contains_ci(text, "r-18") {
        return true;
    }
    has_alpha_boundary_word(text, "sex")
}

pub fn disallowed(parts: &[&str]) -> bool {
    let joined = parts
        .iter()
        .filter(|p| !p.trim().is_empty())
        .copied()
        .collect::<Vec<_>>()
        .join(" ");
    let text = joined.trim();
    if text.is_empty() {
        return false;
    }
    if always_match(text) {
        return true;
    }
    if !sexual_match(text) {
        return false;
    }
    lolita_match(text) || age_match(text) || under21_match(text)
}
