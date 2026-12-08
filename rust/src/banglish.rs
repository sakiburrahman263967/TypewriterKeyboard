use crate::autocorrect::{apply_spoken_punctuation, collapse_repeats, polish, PolishOpts};
use crate::lang_detect::DetectedLanguage;
use crate::lexicon;
use crate::phonetic;
use crate::vocab::fuzzy_vocab_token;

/// Disfluencies that are never real words.
const HARD_FILLERS: &[&str] = &["umm", "ummm", "uhh", "uh", "um", "erm", "hmm", "hmmm", "ahh", "উম", "ইয়ে", "আঁ"];
/// Words that are *usually* fillers in dictation ("mane" = "I mean"). Optional.
const SOFT_FILLERS: &[&str] = &["mane", "asole", "basically", "actually", "মানে", "আসলে", "মতলব"];

#[derive(Debug, Clone, Copy)]
pub struct CleanOpts {
    pub soft_fillers: bool,
    pub spoken_punct: bool,
    pub dedupe: bool,
}

impl Default for CleanOpts {
    fn default() -> Self {
        Self { soft_fillers: true, spoken_punct: true, dedupe: true }
    }
}

/// Legacy entry point: clean + convert + punctuation with default options.
pub fn clean_and_convert(
    transcript: &str,
    detected: DetectedLanguage,
    keep_roman: bool,
    custom_vocab: &[String],
) -> String {
    let cleaned = clean_text(transcript, detected, keep_roman, custom_vocab, &CleanOpts::default());
    polish(&cleaned, &PolishOpts { bangla_digits: false, ..PolishOpts::default() })
}

/// Cleanup (spoken punctuation, self-corrections, fillers, stutters) and, for Banglish/Bangla,
/// conversion to Bangla script (unless `keep_roman`). Does not add sentence punctuation.
pub fn clean_text(
    transcript: &str,
    detected: DetectedLanguage,
    keep_roman: bool,
    custom_vocab: &[String],
    opts: &CleanOpts,
) -> String {
    let mut s = transcript.trim().to_string();
    if opts.spoken_punct {
        s = apply_spoken_punctuation(&s);
    }
    let resolved = resolve_self_corrections(&s);
    let tokens = strip_fillers(&resolved, opts.soft_fillers);
    let mut joined = normalize_spaces(&tokens);
    if opts.dedupe {
        joined = collapse_repeats(&joined);
    }
    if joined.is_empty() {
        return String::new();
    }
    let convert = match detected {
        DetectedLanguage::Banglish => !keep_roman,
        DetectedLanguage::Bn => true,
        DetectedLanguage::En => false,
    };
    if convert {
        convert_banglish_to_bengali(&joined, custom_vocab)
    } else {
        joined
    }
}

fn is_bn(c: char) -> bool {
    ('\u{0980}'..='\u{09FF}').contains(&c)
}

fn ends_with_consonant(s: &str) -> bool {
    s.chars().last().map(|c| ('\u{0995}'..='\u{09B9}').contains(&c) || c == '\u{09DC}' || c == '\u{09DD}' || c == '\u{09DF}' || c == '\u{09CE}').unwrap_or(false)
}

fn looks_english(w: &str) -> bool {
    if w.len() < 4 {
        return false;
    }
    const SUF: &[&str] = &[
        "ing", "tion", "sion", "ment", "ness", "able", "ible", "ful", "less", "ally", "ious", "ous",
        "ity", "ize", "ise", "ence", "ance",
    ];
    const SUB: &[&str] = &["ck", "ght", "ough", "qu", "wh", "sch", "tch", "ew"];
    SUF.iter().any(|s| w.ends_with(s)) || SUB.iter().any(|s| w.contains(s))
}

/// Suffix particles written as a separate word in chat Banglish ("office e", "parcel ta").
fn clitic(next_lower: &str, stem: &str) -> Option<String> {
    let cons = ends_with_consonant(stem);
    Some(match next_lower {
        "ta" => "টা".into(),
        "ti" => "টি".into(),
        "ke" => "কে".into(),
        "gulo" => "গুলো".into(),
        "guli" => "গুলি".into(),
        "khana" => "খানা".into(),
        "ra" => "রা".into(),
        "der" => "দের".into(),
        "e" => if cons { "ে".into() } else { return None },
        "te" => if cons { "ে".into() } else { "তে".into() },
        "er" => if cons { "ের".into() } else { "র".into() },
        _ => return None,
    })
}

/// Converts one lower-cased Roman core token. None = keep it as is.
fn convert_word(core: &str) -> Option<String> {
    if core.chars().any(is_bn) {
        return None;
    }
    if let Some(b) = lexicon::lookup_banglish(core) {
        return Some(b.to_string());
    }
    if let Some(b) = lexicon::lookup_loan(core) {
        return Some(b.to_string());
    }
    if lexicon::is_english_word(core) || looks_english(core) {
        return None;
    }
    if core.contains('\'') || core.chars().any(|c| c.is_ascii_digit()) {
        return None;
    }
    if !core.chars().all(|c| c.is_ascii_alphabetic()) {
        return None;
    }
    Some(phonetic::transliterate_loose(core))
}

/// Prompt 3: Banglish -> Bengali Unicode converter (dictionary first, phonetic fallback).
pub fn convert_banglish_to_bengali(input: &str, custom_vocab: &[String]) -> String {
    let raw_tokens: Vec<&str> = input.split_whitespace().collect();
    let mut out_tokens: Vec<String> = Vec::with_capacity(raw_tokens.len());
    // true when the previous output token is a converted Bangla word that may take a clitic
    let mut prev_stem_ok = false;
    let mut i = 0;

    while i < raw_tokens.len() {
        let tok = raw_tokens[i];
        let (lead, core, trail) = split_punct(tok);
        let core_lower = core.to_lowercase();

        if core.is_empty() {
            out_tokens.push(tok.to_string());
            prev_stem_ok = false;
            i += 1;
            continue;
        }

        // clitic that belongs to the previous word
        if prev_stem_ok && lead.is_empty() {
            if let Some(last) = out_tokens.last().cloned() {
                if let Some(suffix) = clitic(&core_lower, &last) {
                    // previous token must not already end with punctuation
                    if last.chars().last().map(|c| is_bn(c) || c.is_ascii_digit()).unwrap_or(false) {
                        let merged = format!("{}{}{}", last, suffix, trail);
                        out_tokens.pop();
                        out_tokens.push(merged);
                        prev_stem_ok = trail.is_empty();
                        i += 1;
                        continue;
                    }
                }
            }
        }

        // custom vocabulary (exact or phonetic near-match) stays as typed in the vocabulary
        if let Some(v) = fuzzy_vocab_token(core, custom_vocab) {
            out_tokens.push(format!("{}{}{}", lead, v, trail));
            prev_stem_ok = false;
            i += 1;
            continue;
        }

        // "5-tay" -> "৫টায়"
        if let Some(num) = core_lower.strip_suffix("-tay") {
            if !num.is_empty() && num.chars().all(|c| c.is_ascii_digit()) {
                out_tokens.push(format!("{}{}টায়{}", lead, to_bengali_digits(num), trail));
                prev_stem_ok = false;
                i += 1;
                continue;
            }
        }
        // "5 tay" / "5 ta"
        if core_lower.chars().all(|c| c.is_ascii_digit()) && i + 1 < raw_tokens.len() {
            let (_, nc, nt) = split_punct(raw_tokens[i + 1]);
            let nl = nc.to_lowercase();
            if nl == "tay" || nl == "ta" {
                let suf = if nl == "tay" { "টায়" } else { "টা" };
                out_tokens.push(format!("{}{}{}{}", lead, to_bengali_digits(core), suf, nt));
                prev_stem_ok = false;
                i += 2;
                continue;
            }
        }

        if core.chars().all(|c| c.is_ascii_digit() || c == '-') && core.chars().any(|c| c.is_ascii_digit()) {
            out_tokens.push(format!("{}{}{}", lead, to_bengali_digits(core), trail));
            prev_stem_ok = trail.is_empty();
            i += 1;
            continue;
        }

        // ALL-CAPS acronyms stay Latin
        if core.len() >= 2 && core.chars().all(|c| c.is_ascii_uppercase()) {
            out_tokens.push(tok.to_string());
            prev_stem_ok = false;
            i += 1;
            continue;
        }

        match convert_word(&core_lower) {
            Some(bn) => {
                out_tokens.push(format!("{}{}{}", lead, bn, trail));
                prev_stem_ok = trail.is_empty();
            }
            None => {
                out_tokens.push(tok.to_string());
                prev_stem_ok = core.chars().any(is_bn) && trail.is_empty();
            }
        }
        i += 1;
    }

    let joined = out_tokens.join(" ");
    if let Some(stripped) = joined.strip_suffix('.') {
        format!("{}।", stripped)
    } else {
        joined
    }
}

fn find_case_insensitive_ascii(haystack: &str, needle_lower: &str) -> Option<(usize, usize)> {
    let hay_lower = haystack.to_lowercase();
    // to_lowercase can change byte length only for exotic chars; fall back to None in that case
    if hay_lower.len() != haystack.len() {
        return None;
    }
    hay_lower.find(needle_lower).map(|p| (p, p + needle_lower.len()))
}

fn resolve_self_corrections(input: &str) -> String {
    let mut s = input.to_string();

    // "no wait" / "wait no": drop the clause before the marker
    for marker in ["no wait,", "no wait", "wait no,", "wait no", "wait na na", "মানে না না", "ভুল বলেছি", "bhul bolechi"] {
        if let Some((idx, end)) = find_case_insensitive_ascii(&s, marker) {
            let after = s[end..].trim().to_string();
            let before = s[..idx].trim().to_string();
            s = match before.rfind(',') {
                Some(comma) => format!("{} {}", before[..comma].trim(), after),
                None => after,
            };
        }
    }

    // "kal na na porhshu" -> "porhshu": drop the word before a doubled "na"
    let tokens: Vec<&str> = s.split_whitespace().collect();
    let mut out: Vec<&str> = Vec::with_capacity(tokens.len());
    let mut i = 0;
    while i < tokens.len() {
        let t = tokens[i].trim_matches(|c: char| !c.is_alphanumeric() && !is_bn(c));
        if i + 1 < tokens.len() {
            let n = tokens[i + 1].trim_matches(|c: char| !c.is_alphanumeric() && !is_bn(c));
            let is_na = |x: &str| x.eq_ignore_ascii_case("na") || x == "না";
            if is_na(t) && is_na(n) {
                out.pop();
                i += 2;
                continue;
            }
        }
        out.push(tokens[i]);
        i += 1;
    }
    out.join(" ")
}

fn strip_fillers(input: &str, soft: bool) -> Vec<String> {
    let mut out = Vec::new();
    let tokens: Vec<&str> = input.split_whitespace().collect();
    let mut i = 0;
    while i < tokens.len() {
        let lower = tokens[i]
            .trim_matches(|c: char| !c.is_alphanumeric() && !is_bn(c))
            .to_lowercase();

        if i + 1 < tokens.len() {
            let next_lower = tokens[i + 1].trim_matches(|c: char| !c.is_alphanumeric()).to_lowercase();
            if (lower == "you" && next_lower == "know") || (lower == "i" && next_lower == "mean") {
                if soft {
                    i += 2;
                    continue;
                }
            }
        }

        if HARD_FILLERS.contains(&lower.as_str()) || (soft && SOFT_FILLERS.contains(&lower.as_str())) {
            i += 1;
            continue;
        }
        out.push(tokens[i].to_string());
        i += 1;
    }
    out
}

fn normalize_spaces(tokens: &[String]) -> String {
    tokens.join(" ").split_whitespace().collect::<Vec<_>>().join(" ")
}

fn split_punct(tok: &str) -> (&str, &str, &str) {
    let is_core = |c: char| c.is_alphanumeric() || is_bn(c) || c == '\'';
    let start = tok.find(is_core).unwrap_or(tok.len());
    let end = tok
        .rfind(is_core)
        .map(|idx| idx + tok[idx..].chars().next().map(|c| c.len_utf8()).unwrap_or(0))
        .unwrap_or(start);
    if start >= end {
        ("", "", tok)
    } else {
        (&tok[..start], &tok[start..end], &tok[end..])
    }
}

pub fn to_bengali_digits(s: &str) -> String {
    s.chars()
        .map(|c| match c {
            '0'..='9' => char::from_u32('০' as u32 + (c as u32 - '0' as u32)).unwrap_or(c),
            _ => c,
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn resolves_self_correction_and_converts_banglish() {
        let out = clean_and_convert("kal na na porhshu bikal 5-tay ashbo", DetectedLanguage::Banglish, false, &[]);
        assert_eq!(out, "পরশু বিকাল ৫টায় আসব।");
    }

    #[test]
    fn cleans_english_fillers() {
        let out = clean_and_convert("umm I was actually thinking we could meet tomorrow", DetectedLanguage::En, false, &[]);
        assert_eq!(out, "I was thinking we could meet tomorrow.");
    }

    #[test]
    fn clitics_and_loanwords() {
        let out = convert_banglish_to_bengali("ami kal office e jabo", &[]);
        assert_eq!(out, "আমি কাল অফিসে যাব");
        let out = convert_banglish_to_bengali("bhai parcel ta kal pathay dimu", &[]);
        assert_eq!(out, "ভাই পার্সেলটা কাল পাঠিয়ে দিমু");
    }

    #[test]
    fn english_words_stay_and_unknown_words_are_transliterated() {
        let out = convert_banglish_to_bengali("bhai please send the file", &[]);
        assert!(out.contains("please") && out.contains("send") && out.contains("file") || out.contains("ফাইল"));
        let out = convert_banglish_to_bengali("amra rahim ke dekhbo", &[]);
        assert_eq!(out, "আমরা রাহিমকে দেখব");
    }

    #[test]
    fn tahole_is_not_a_filler() {
        let out = clean_text("tahole ami jabo", DetectedLanguage::Banglish, false, &[], &CleanOpts::default());
        assert!(out.contains("তাহলে"));
    }
}
