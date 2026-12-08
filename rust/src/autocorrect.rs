//! Language-independent text polishing: spacing, capital letters, punctuation (comma, dari `।`,
//! `?`), small typo fixes and spoken punctuation ("comma", "দাঁড়ি", "new line"...).
//! Works for English, Bangla and mixed text.

use serde::{Deserialize, Serialize};

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq)]
pub struct PolishOpts {
    /// Add `.` / `।` / `?` at the end of sentences that have none.
    pub punctuation: bool,
    /// Add commas after openers ("Hi,", "হ্যাঁ,") and before "but" / "কিন্তু".
    pub commas: bool,
    /// Capitalize English sentences and fix standalone "i".
    pub capitalize: bool,
    /// Fix common English typos (teh -> the, dont -> don't ...).
    pub typos: bool,
    /// Convert ASCII digits to Bengali digits inside Bangla sentences.
    pub bangla_digits: bool,
}

impl Default for PolishOpts {
    fn default() -> Self {
        Self { punctuation: true, commas: true, capitalize: true, typos: true, bangla_digits: false }
    }
}

pub fn is_bengali_char(c: char) -> bool {
    ('\u{0980}'..='\u{09FF}').contains(&c)
}

fn is_word_char(c: char) -> bool {
    c.is_alphanumeric() || is_bengali_char(c)
}

fn bengali_ratio(s: &str) -> f32 {
    let mut bn = 0usize;
    let mut lat = 0usize;
    for c in s.chars() {
        if is_bengali_char(c) {
            bn += 1;
        } else if c.is_ascii_alphabetic() {
            lat += 1;
        }
    }
    if bn + lat == 0 {
        0.0
    } else {
        bn as f32 / (bn + lat) as f32
    }
}

// ------------------------------------------------------------------ spoken punctuation

enum Spoken {
    Punct(&'static str),
    Period,
    Newline(&'static str),
}

fn spoken_match(tokens: &[String], i: usize) -> Option<(Spoken, usize)> {
    let low = |k: usize| -> Option<String> {
        tokens.get(i + k).map(|t| t.to_lowercase().trim_matches(|c: char| ",.?!।".contains(c)).to_string())
    };
    let w1 = low(0)?;
    let w2 = low(1).unwrap_or_default();
    let w3 = low(2).unwrap_or_default();
    let last_word = i + 1 == tokens.len();

    // three-word
    if w1 == "নতুন" && w2 == "প্যারাগ্রাফ" {
        return Some((Spoken::Newline("\n\n"), 2));
    }
    if (w1 == "প্রশ্নবোধক" && (w2 == "চিহ্ন" || w2 == "চিন্হ")) || (w1 == "proshno" && w2 == "chinho") {
        return Some((Spoken::Punct("?"), 2));
    }
    if w1 == "বিস্ময়সূচক" && (w2 == "চিহ্ন" || w2 == "চিন্হ") {
        return Some((Spoken::Punct("!"), 2));
    }
    let _ = w3;
    // two-word
    match (w1.as_str(), w2.as_str()) {
        ("question", "mark") => return Some((Spoken::Punct("?"), 2)),
        ("exclamation", "mark") | ("exclamation", "point") => return Some((Spoken::Punct("!"), 2)),
        ("full", "stop") => return Some((Spoken::Period, 2)),
        ("new", "line") | ("next", "line") => return Some((Spoken::Newline("\n"), 2)),
        ("new", "paragraph") => return Some((Spoken::Newline("\n\n"), 2)),
        ("নতুন", "লাইন") | ("নিউ", "লাইন") | ("nutun", "line") => return Some((Spoken::Newline("\n"), 2)),
        ("নতুন", "প্যারা") => return Some((Spoken::Newline("\n\n"), 2)),
        ("semi", "colon") => return Some((Spoken::Punct(";"), 2)),
        _ => {}
    }
    // one-word
    match w1.as_str() {
        "comma" | "coma" | "কমা" | "কোমা" => Some((Spoken::Punct(","), 1)),
        "colon" | "কোলন" => Some((Spoken::Punct(":"), 1)),
        "semicolon" | "সেমিকোলন" => Some((Spoken::Punct(";"), 1)),
        "hyphen" | "হাইফেন" => Some((Spoken::Punct("-"), 1)),
        "দাঁড়ি" | "দাড়ি" | "দাঁড়ী" | "dari" | "fullstop" | "ফুলস্টপ" => Some((Spoken::Period, 1)),
        // "period" is also a normal noun: only at the very end of the utterance
        "period" if last_word => Some((Spoken::Period, 1)),
        _ => None,
    }
}

/// "hello comma how are you question mark" -> "hello, how are you?"
pub fn apply_spoken_punctuation(text: &str) -> String {
    let tokens: Vec<String> = text.split_whitespace().map(|s| s.to_string()).collect();
    if tokens.is_empty() {
        return String::new();
    }
    let bangla = bengali_ratio(text) >= 0.5;
    let mut out = String::new();
    let mut i = 0;
    let mut no_space = true;
    while i < tokens.len() {
        if let Some((sp, used)) = spoken_match(&tokens, i) {
            match sp {
                Spoken::Punct(p) => {
                    while out.ends_with(' ') {
                        out.pop();
                    }
                    out.push_str(p);
                    no_space = false;
                }
                Spoken::Period => {
                    while out.ends_with(' ') {
                        out.pop();
                    }
                    out.push_str(if bangla { "।" } else { "." });
                    no_space = false;
                }
                Spoken::Newline(nl) => {
                    while out.ends_with(' ') {
                        out.pop();
                    }
                    out.push_str(nl);
                    no_space = true;
                }
            }
            i += used;
            continue;
        }
        if !no_space {
            out.push(' ');
        }
        out.push_str(&tokens[i]);
        no_space = false;
        i += 1;
    }
    out.trim().to_string()
}

// ------------------------------------------------------------------ repeats

const REPEAT_KEEP: &[&str] = &["no", "na", "ha", "haha", "bye", "yes", "ok", "so", "hi", "না", "হা", "হাহা"];

/// "I I think the the file" -> "I think the file". Long words and intentional doubles are kept.
pub fn collapse_repeats(text: &str) -> String {
    let tokens: Vec<&str> = text.split_whitespace().collect();
    let mut out: Vec<&str> = Vec::with_capacity(tokens.len());
    for t in tokens {
        if let Some(prev) = out.last() {
            let a = prev.trim_matches(|c: char| !is_word_char(c)).to_lowercase();
            let b = t.trim_matches(|c: char| !is_word_char(c)).to_lowercase();
            let numeric = a.chars().all(|c| c.is_ascii_digit());
            if !a.is_empty()
                && a == b
                && !numeric
                && a.chars().count() <= if a.chars().any(is_bengali_char) { 6 } else { 3 }
                && !REPEAT_KEEP.contains(&a.as_str())
                && !prev.ends_with(|c: char| ",.?!।;:".contains(c))
            {
                continue;
            }
        }
        out.push(t);
    }
    out.join(" ")
}

// ------------------------------------------------------------------ English helpers

const TYPOS: &[(&str, &str)] = &[
    ("teh", "the"), ("taht", "that"), ("recieve", "receive"), ("adress", "address"),
    ("definately", "definitely"), ("seperate", "separate"), ("occured", "occurred"),
    ("untill", "until"), ("wich", "which"), ("becuase", "because"), ("beacuse", "because"),
    ("thier", "their"), ("alot", "a lot"), ("dont", "don't"), ("doesnt", "doesn't"),
    ("didnt", "didn't"), ("cant", "can't"), ("wont", "won't"), ("isnt", "isn't"),
    ("arent", "aren't"), ("wasnt", "wasn't"), ("werent", "weren't"), ("couldnt", "couldn't"),
    ("shouldnt", "shouldn't"), ("wouldnt", "wouldn't"), ("hasnt", "hasn't"), ("havent", "haven't"),
    ("hadnt", "hadn't"), ("im", "I'm"), ("ive", "I've"), ("youre", "you're"), ("theyre", "they're"),
    ("thats", "that's"), ("whats", "what's"), ("pls", "please"), ("plz", "please"),
    ("thx", "thanks"), ("tomorow", "tomorrow"), ("tommorow", "tomorrow"), ("tomorrw", "tomorrow"),
    ("wensday", "Wednesday"), ("freind", "friend"), ("realy", "really"), ("wierd", "weird"),
    ("goverment", "government"), ("enviroment", "environment"), ("neccessary", "necessary"),
    ("acommodate", "accommodate"), ("embarass", "embarrass"), ("calender", "calendar"),
];

fn fix_english_word(core: &str) -> Option<String> {
    let lower = core.to_lowercase();
    if lower == "i" {
        return Some("I".into());
    }
    if let Some(rest) = lower.strip_prefix("i'") {
        if matches!(rest, "m" | "ll" | "ve" | "d") {
            return Some(format!("I'{}", rest));
        }
    }
    for (bad, good) in TYPOS {
        if lower == *bad {
            // keep leading capital
            if core.chars().next().map(|c| c.is_uppercase()).unwrap_or(false) && !good.starts_with('I') {
                let mut cs = good.chars();
                let f = cs.next().unwrap().to_uppercase().collect::<String>();
                return Some(format!("{}{}", f, cs.as_str()));
            }
            return Some((*good).to_string());
        }
    }
    None
}

/// Live correction for one finished English word (typed + space). Returns None when the word
/// is fine. Only fixes things that are always wrong (teh -> the, dont -> don't, standalone i).
pub fn fix_word(word: &str) -> Option<String> {
    if word.is_empty() || !word.chars().all(|c| c.is_ascii_alphabetic() || c == '\'') {
        return None;
    }
    let fixed = fix_english_word(word)?;
    if fixed == word {
        None
    } else {
        Some(fixed)
    }
}

const AUX: &[&str] = &[
    "is", "are", "am", "was", "were", "do", "does", "did", "can", "could", "will", "would",
    "shall", "should", "may", "might", "have", "has", "had",
];
const SUBJ: &[&str] = &[
    "you", "i", "we", "they", "he", "she", "it", "this", "that", "there", "these", "those", "anyone",
    "anybody", "someone", "everyone", "somebody", "everybody", "my", "your", "the", "his", "her",
    "our", "their", "any",
];
const WH: &[&str] = &["what", "why", "how", "when", "where", "who", "whom", "whose", "which"];
const WH_FOLLOW: &[&str] = &[
    "much", "many", "long", "old", "far", "about", "else", "time", "day", "kind", "type", "happened",
    "if", "next",
];

fn english_is_question(words: &[String]) -> bool {
    if words.is_empty() {
        return false;
    }
    let w1 = words[0].as_str();
    let w2 = words.get(1).map(|s| s.as_str()).unwrap_or("");
    let n = words.len();
    // tag questions: "..., right" / "..., okay"
    if n >= 3 && matches!(words[n - 1].as_str(), "right" | "okay" | "ok" | "yeah") && words[n - 2].ends_with(',') {
        return true;
    }
    if WH.contains(&w1) {
        return match w1 {
            "what" | "why" | "how" => !matches!(w2, "a" | "an"),
            _ => AUX.contains(&w2) || WH_FOLLOW.contains(&w2) || SUBJ.contains(&w2) && w1 != "when",
        };
    }
    if AUX.contains(&w1) {
        if w1 == "do" && matches!(w2, "it" | "not" | "this" | "that" | "the") {
            return false;
        }
        if matches!(w1, "have" | "has") && matches!(w2, "a" | "an" | "the" | "some") {
            return false;
        }
        return SUBJ.contains(&w2);
    }
    false
}

// ------------------------------------------------------------------ Bangla helpers

const BN_Q_ANY: &[&str] = &[
    "কেন", "কোথায়", "কখন", "কবে", "কত", "কেমন", "কিভাবে", "কীভাবে", "কোন", "কার", "কাকে", "কারা",
    "কী", "নাকি", "কিনা", "কি", "কোনটা", "কোনটি", "কয়টা", "কয়টি", "কতটা", "কতদিন",
];
const BN_VOCATIVE: &[&str] = &[
    "হ্যাঁ", "জি", "আচ্ছা", "দেখুন", "শুনুন", "ভাই", "ভাইয়া", "স্যার", "আপু", "ম্যাডাম", "ঠিক",
    "ওকে", "অবশ্যই",
];
const BN_BUT: &[&str] = &["কিন্তু", "তবে", "অথচ", "যদিও"];

fn bangla_is_question(words: &[String]) -> bool {
    if words.iter().any(|w| BN_Q_ANY.contains(&w.as_str())) {
        return true;
    }
    matches!(words.first().map(|s| s.as_str()), Some("কে"))
}

// ------------------------------------------------------------------ sentence processing

fn is_special_token(tok: &str) -> bool {
    tok.contains("://") || tok.starts_with("www.") || tok.contains('@') || tok.starts_with('#')
}

fn split_sentences(text: &str) -> Vec<(String, String)> {
    // returns (sentence body, terminator incl. following whitespace/newlines)
    let chars: Vec<char> = text.chars().collect();
    let mut res = Vec::new();
    let mut cur = String::new();
    let mut i = 0;
    while i < chars.len() {
        let c = chars[i];
        let is_term = matches!(c, '?' | '!' | '।')
            || (c == '.'
                && !(i > 0 && chars[i - 1].is_ascii_digit() && i + 1 < chars.len() && chars[i + 1].is_ascii_digit())
                && !(i + 1 < chars.len() && is_word_char(chars[i + 1]))
                && !cur.split_whitespace().last().map(is_special_token).unwrap_or(false));
        if c == '\n' {
            res.push((std::mem::take(&mut cur), "\n".to_string()));
            i += 1;
            continue;
        }
        if is_term {
            let mut term = String::new();
            while i < chars.len() && matches!(chars[i], '?' | '!' | '।' | '.') {
                term.push(chars[i]);
                i += 1;
            }
            res.push((std::mem::take(&mut cur), term));
            continue;
        }
        cur.push(c);
        i += 1;
    }
    if !cur.trim().is_empty() {
        res.push((cur, String::new()));
    }
    res
}

fn to_bengali_digits_str(s: &str) -> String {
    s.chars()
        .map(|c| match c {
            '0'..='9' => char::from_u32('০' as u32 + (c as u32 - '0' as u32)).unwrap(),
            _ => c,
        })
        .collect()
}

fn polish_sentence(body: &str, term: &str, opts: &PolishOpts, is_last: bool) -> (String, String) {
    let trimmed = body.trim();
    if trimmed.is_empty() {
        return (String::new(), term.to_string());
    }
    let ratio = bengali_ratio(trimmed);
    let last_alpha_script_bn = trimmed
        .chars()
        .rev()
        .find(|c| c.is_alphabetic() || is_bengali_char(*c))
        .map(is_bengali_char)
        .unwrap_or(false);
    let bangla = ratio >= 0.5 || (ratio > 0.0 && last_alpha_script_bn);

    let mut words: Vec<String> = trimmed.split_whitespace().map(|s| s.to_string()).collect();

    // English word fixes
    if opts.typos {
        for w in words.iter_mut() {
            if is_special_token(w) {
                continue;
            }
            let lead_len = w.find(is_word_char).unwrap_or(0);
            let end = w.rfind(is_word_char).map(|p| p + w[p..].chars().next().unwrap().len_utf8()).unwrap_or(0);
            if end <= lead_len {
                continue;
            }
            let core = &w[lead_len..end];
            if !core.chars().all(|c| c.is_ascii_alphabetic() || c == '\'') {
                continue;
            }
            if let Some(fixed) = fix_english_word(core) {
                *w = format!("{}{}{}", &w[..lead_len], fixed, &w[end..]);
            }
        }
    }

    // commas
    if opts.commas && words.len() >= 2 {
        if !bangla {
            let first = words[0].to_lowercase();
            let first = first.trim_matches(|c: char| !c.is_alphanumeric()).to_string();
            if matches!(
                first.as_str(),
                "hi" | "hello" | "hey" | "yes" | "okay" | "ok" | "however" | "anyway" | "therefore"
                    | "moreover" | "thanks" | "sorry" | "well"
            ) && !words[0].ends_with(',')
                && !(first == "well" && !matches!(words[1].to_lowercase().as_str(), "i" | "we" | "you" | "it" | "that" | "this" | "then"))
            {
                words[0].push(',');
            }
            for k in 2..words.len() {
                let lw = words[k].to_lowercase();
                if (lw == "but" || lw == "although") && !words[k - 1].ends_with(',') {
                    words[k - 1].push(',');
                }
            }
        } else {
            if BN_VOCATIVE.contains(&words[0].as_str()) && !words[0].ends_with(',') {
                // "ঠিক আছে" is a phrase, not a vocative
                if !(words[0] == "ঠিক" && words.get(1).map(|s| s.as_str()) == Some("আছে")) {
                    words[0].push(',');
                }
            }
            for k in 2..words.len() {
                if BN_BUT.contains(&words[k].as_str()) && !words[k - 1].ends_with(',') {
                    words[k - 1].push(',');
                }
            }
        }
    }

    // plain (punctuation-stripped, lower-cased) words for question detection
    let plain: Vec<String> = words
        .iter()
        .map(|w| w.trim_matches(|c: char| !is_word_char(c) && c != ',').to_lowercase())
        .collect();
    let plain_nc: Vec<String> = plain.iter().map(|w| w.trim_matches(',').to_string()).collect();

    // capitalization (English sentences)
    if opts.capitalize && !bangla {
        let first = &words[0];
        if !is_special_token(first) {
            if let Some((pos, ch)) = first.char_indices().find(|(_, c)| c.is_alphabetic()) {
                if ch.is_ascii_lowercase()
                    && first[..pos].chars().all(|c| !c.is_alphanumeric())
                    && !first.chars().any(|c| c.is_ascii_digit())
                {
                    let up: String = ch.to_uppercase().collect();
                    words[0] = format!("{}{}{}", &first[..pos], up, &first[pos + ch.len_utf8()..]);
                }
            }
        }
    }

    let mut text = words.join(" ");
    if bangla && opts.bangla_digits {
        text = to_bengali_digits_str(&text);
    }

    // terminator
    let mut out_term = term.to_string();
    if opts.punctuation {
        let last = text.chars().last().unwrap_or(' ');
        let last_tok = words.last().map(|s| s.as_str()).unwrap_or("");
        let skip = last_tok.is_empty()
            || is_special_token(last_tok)
            || !(last.is_alphanumeric() || is_bengali_char(last))
            || (words.len() < 2 && !bangla_is_question(&plain_nc));
        if term.is_empty() && !skip {
            let q = if bangla {
                bangla_is_question(&plain_nc)
            } else {
                // also test the clause after the last comma ("Hello, how are you")
                let clause_start = words.iter().rposition(|w| w.ends_with(',')).map(|k| k + 1).unwrap_or(0);
                english_is_question(&plain) || (clause_start > 0 && clause_start < plain.len() && english_is_question(&plain_nc[clause_start..]))
            };
            out_term = if q { "?".into() } else if bangla { "।".into() } else { ".".into() };
            let _ = is_last;
        } else if !term.is_empty() {
            // normalize dari / full stop to match the sentence script, keep ? and !
            if term == "." && bangla {
                out_term = "।".into();
            } else if term == "।" && !bangla {
                out_term = ".".into();
            }
        }
    }
    (text, out_term)
}

fn fix_spacing(text: &str) -> String {
    let chars: Vec<char> = text.chars().collect();
    let mut out = String::with_capacity(text.len() + 8);
    let mut i = 0;
    while i < chars.len() {
        let c = chars[i];
        if c == ' ' || c == '\t' {
            // collapse runs, drop space before closing punctuation
            let mut j = i;
            while j < chars.len() && (chars[j] == ' ' || chars[j] == '\t') {
                j += 1;
            }
            let next = chars.get(j).copied();
            let drop = match next {
                Some(n) => matches!(n, ',' | ';' | ':' | '?' | '!' | '।' | ')' | ']' | '\n')
                    || (n == '.' && !(j + 1 < chars.len() && is_word_char(chars[j + 1]))),
                None => true,
            };
            if !drop && !out.ends_with('\n') && !out.is_empty() {
                out.push(' ');
            }
            i = j;
            continue;
        }
        out.push(c);
        // ensure a space after , ; ? ! । when followed directly by a letter
        if matches!(c, ',' | ';' | '?' | '!' | '।') {
            if let Some(&n) = chars.get(i + 1) {
                if is_word_char(n) && !(c == ',' && n.is_ascii_digit() && i > 0 && chars[i - 1].is_ascii_digit()) {
                    out.push(' ');
                }
            }
        }
        i += 1;
    }
    out
}

/// Polishes arbitrary text. Safe to call repeatedly (idempotent for already clean text).
pub fn polish(text: &str, opts: &PolishOpts) -> String {
    if text.trim().is_empty() {
        return String::new();
    }
    let spaced = fix_spacing(text.trim());
    let sentences = split_sentences(&spaced);
    let n = sentences.len();
    let mut out = String::new();
    for (idx, (body, term)) in sentences.into_iter().enumerate() {
        if body.trim().is_empty() {
            // lone terminator or newline
            if term == "\n" {
                while out.ends_with(' ') {
                    out.pop();
                }
                out.push('\n');
            } else if !term.is_empty() && !out.is_empty() {
                out.push_str(&term);
            }
            continue;
        }
        let (t, term2) = polish_sentence(&body, &term, opts, idx + 1 == n);
        if !out.is_empty() && !out.ends_with('\n') && !out.ends_with(' ') {
            out.push(' ');
        }
        out.push_str(&t);
        if term2 == "\n" {
            out.push('\n');
        } else {
            out.push_str(&term2);
        }
    }
    out.trim_end_matches(' ').to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn p(s: &str) -> String {
        polish(s, &PolishOpts::default())
    }

    #[test]
    fn english_basics() {
        assert_eq!(p("i dont know teh answer"), "I don't know the answer.");
        assert_eq!(p("hello how are you"), "Hello, how are you?");
        assert_eq!(p("what time is it"), "What time is it?");
        assert_eq!(p("do it now"), "Do it now.");
        assert_eq!(p("i wanted to go but it rained"), "I wanted to go, but it rained.");
        assert_eq!(p("can you send the file"), "Can you send the file?");
    }

    #[test]
    fn bangla_basics() {
        assert_eq!(p("আপনি কেমন আছেন"), "আপনি কেমন আছেন?");
        assert_eq!(p("আমি কাল অফিসে যাব"), "আমি কাল অফিসে যাব।");
        assert_eq!(p("ভাই আপনি কোথায়"), "ভাই, আপনি কোথায়?");
        assert_eq!(p("আমি যাব."), "আমি যাব।");
        assert_eq!(p("আমি যাব কিন্তু সে আসবে না"), "আমি যাব, কিন্তু সে আসবে না।");
    }

    #[test]
    fn spacing_and_idempotent() {
        assert_eq!(p("hello ,world  ."), "Hello, world.");
        let once = p("আমি কাল অফিসে যাব");
        assert_eq!(p(&once), once);
        let en = p("i dont know");
        assert_eq!(p(&en), en);
    }

    #[test]
    fn live_word_fix() {
        assert_eq!(fix_word("teh").as_deref(), Some("the"));
        assert_eq!(fix_word("dont").as_deref(), Some("don't"));
        assert_eq!(fix_word("Teh").as_deref(), Some("The"));
        assert_eq!(fix_word("i").as_deref(), Some("I"));
        assert_eq!(fix_word("hello"), None);
        assert_eq!(fix_word("I"), None);
    }

    #[test]
    fn leaves_urls_and_single_words() {
        assert_eq!(p("https://example.com"), "https://example.com");
        assert_eq!(p("ok"), "Ok");
    }

    #[test]
    fn spoken_punct() {
        assert_eq!(apply_spoken_punctuation("hello comma how are you question mark"), "hello, how are you?");
        assert_eq!(apply_spoken_punctuation("আমি যাব দাঁড়ি"), "আমি যাব।");
        assert_eq!(apply_spoken_punctuation("one new line two"), "one\ntwo");
        assert_eq!(apply_spoken_punctuation("the period of time"), "the period of time");
    }

    #[test]
    fn repeats() {
        assert_eq!(collapse_repeats("I I think the the file"), "I think the file");
        assert_eq!(collapse_repeats("very very good"), "very very good");
        assert_eq!(collapse_repeats("ami ami jabo"), "ami jabo");
    }
}
