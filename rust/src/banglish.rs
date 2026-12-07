use crate::lang_detect::DetectedLanguage;
use std::collections::HashMap;

const FILLERS: &[&str] = &[
    "umm", "uhh", "uh", "um", "ah", "ahh", "mane", "tahole", "asole", "basically", "actually",
    "মানে", "আসলে", "মতলব", "তাহলে", "ইয়ে",
];

fn banglish_dict() -> HashMap<&'static str, &'static str> {
    HashMap::from([
        ("ami", "আমি"),
        ("tumi", "তুমি"),
        ("apni", "আপনি"),
        ("amar", "আমার"),
        ("tomar", "তোমার"),
        ("apnar", "আপনার"),
        ("bhai", "ভাই"),
        ("bon", "বোন"),
        ("sir", "স্যার"),
        ("kemon", "কেমন"),
        ("acho", "আছো"),
        ("achen", "আছেন"),
        ("bhalo", "ভালো"),
        ("valo", "ভালো"),
        ("onek", "অনেক"),
        ("din", "দিন"),
        ("por", "পর"),
        ("kotha", "কথা"),
        ("holo", "হলো"),
        ("kal", "কাল"),
        ("aj", "আজ"),
        ("ajke", "আজকে"),
        ("porhshu", "পরশু"),
        ("porshu", "পরশু"),
        ("bikal", "বিকাল"),
        ("sokal", "সকাল"),
        ("sokale", "সকালে"),
        ("rat", "রাত"),
        ("ekhon", "এখন"),
        ("ektu", "একটু"),
        ("ashbo", "আসব"),
        ("asbo", "আসব"),
        ("asbe", "আসবে"),
        ("jabo", "যাবো"),
        ("jabe", "যাবে"),
        ("office", "অফিস"),
        ("office e", "অফিসে"),
        ("meeting", "মিটিং"),
        ("parcel", "পার্সেল"),
        ("phone", "ফোন"),
        ("charge", "চার্জ"),
        ("taka", "টাকা"),
        ("report", "রিপোর্ট"),
        ("number", "নম্বর"),
        ("ache", "আছে"),
        ("achhe", "আছে"),
        ("nai", "নাই"),
        ("na", "না"),
        ("ha", "হ্যাঁ"),
        ("haan", "হ্যাঁ"),
        ("ji", "জি"),
        ("kothay", "কোথায়"),
        ("dekha", "দেখা"),
        ("hobe", "হবে"),
        ("hoyeche", "হয়েছে"),
        ("pathay", "পাঠিয়ে"),
        ("pathao", "পাঠাও"),
        ("pathabo", "পাঠাব"),
        ("dimu", "দিমু"),
        ("dibo", "দিব"),
        ("diye", "দিয়ে"),
        ("dio", "দিও"),
        ("de", "দে"),
        ("korbo", "করব"),
        ("koro", "করো"),
        ("kore", "করে"),
        ("korchi", "করছি"),
        ("bolchi", "বলছি"),
        ("bolo", "বলো"),
        ("call", "কল"),
        ("lagbe", "লাগবে"),
        ("ekta", "একটা"),
        ("ekti", "একটি"),
        ("shift", "শিফট"),
        ("tomorrow", "আগামীকাল"),
        ("today", "আজ"),
        ("ar", "আর"),
        ("ebong", "এবং"),
        ("je", "যে"),
        ("ki", "কি"),
        ("keno", "কেন"),
        ("ta", "টা"),
        ("te", "তে"),
        ("er", "এর"),
        ("ke", "কে"),
        ("e", "এ"),
        ("bhadro", "ভদ্র"),
        ("doya", "দয়া"),
        ("kore", "করে"),
        ("oshustho", "অসুস্থ"),
    ])
}

/// Prompt 1 + Prompt 3: Clean fillers/self-corrections and convert Banglish -> Bengali Unicode
/// unless `keep_roman` is true (when user explicitly selected language_mode = "banglish").
pub fn clean_and_convert(
    transcript: &str,
    detected: DetectedLanguage,
    keep_roman: bool,
    custom_vocab: &[String],
) -> String {
    let resolved = resolve_self_corrections(transcript);
    let cleaned_tokens = strip_fillers(&resolved);
    let joined = normalize_spaces(&cleaned_tokens);

    if joined.is_empty() {
        return String::new();
    }

    let should_convert_to_bn = match detected {
        DetectedLanguage::Banglish => !keep_roman,
        DetectedLanguage::Bn => true,
        DetectedLanguage::En => false,
    };

    if should_convert_to_bn {
        let converted = convert_banglish_to_bengali(&joined, custom_vocab);
        ensure_punctuation(&converted, true)
    } else {
        let capitalized = capitalize_first(&joined);
        ensure_punctuation(&capitalized, false)
    }
}

/// Prompt 3: Dedicated Banglish -> Bengali Unicode converter.
pub fn convert_banglish_to_bengali(input: &str, custom_vocab: &[String]) -> String {
    let dict = banglish_dict();
    let vocab_lowers: Vec<String> = custom_vocab.iter().map(|v| v.to_lowercase()).collect();

    let raw_tokens: Vec<&str> = input.split_whitespace().collect();
    let mut out_tokens: Vec<String> = Vec::with_capacity(raw_tokens.len());
    let mut i = 0;

    while i < raw_tokens.len() {
        let tok = raw_tokens[i];
        let (lead, core, trail) = split_punct(tok);
        let core_lower = core.to_lowercase();

        // Preserve multi-word or single-word custom vocabulary untouched
        if vocab_lowers.iter().any(|v| v == &core_lower || v.split_whitespace().any(|w| w == core_lower)) {
            out_tokens.push(format!("{}{}{}", lead, core, trail));
            i += 1;
            continue;
        }

        // Handle "5-tay" / "5 tay" -> "৫টায়"
        if let Some(bn_time) = convert_time_token(&core_lower) {
            out_tokens.push(format!("{}{}{}", lead, bn_time, trail));
            i += 1;
            continue;
        }
        if core_lower.chars().all(|c| c.is_ascii_digit())
            && i + 1 < raw_tokens.len()
            && raw_tokens[i + 1].trim_matches(|c: char| !c.is_alphanumeric()).eq_ignore_ascii_case("tay")
        {
            let (_, next_core, next_trail) = split_punct(raw_tokens[i + 1]);
            let _ = next_core;
            out_tokens.push(format!("{}{}টায়{}", lead, to_bengali_digits(core), next_trail));
            i += 2;
            continue;
        }

        // Handle clitics attached with spaces like "office e", "parcel ta", "taka ta"
        if i + 1 < raw_tokens.len() {
            let next_clean = raw_tokens[i + 1]
                .trim_matches(|c: char| !c.is_alphanumeric())
                .to_lowercase();
            if let Some(bn_stem) = dict.get(core_lower.as_str()) {
                if next_clean == "ta" {
                    let (_, _, next_trail) = split_punct(raw_tokens[i + 1]);
                    out_tokens.push(format!("{}{}টা{}", lead, bn_stem, next_trail));
                    i += 2;
                    continue;
                }
                if next_clean == "e" && !bn_stem.ends_with('এ') {
                    let (_, _, next_trail) = split_punct(raw_tokens[i + 1]);
                    out_tokens.push(format!("{}{}ে{}", lead, bn_stem, next_trail));
                    i += 2;
                    continue;
                }
                if next_clean == "te" {
                    let (_, _, next_trail) = split_punct(raw_tokens[i + 1]);
                    out_tokens.push(format!("{}{}তে{}", lead, bn_stem, next_trail));
                    i += 2;
                    continue;
                }
                if next_clean == "ke" {
                    let (_, _, next_trail) = split_punct(raw_tokens[i + 1]);
                    out_tokens.push(format!("{}{}কে{}", lead, bn_stem, next_trail));
                    i += 2;
                    continue;
                }
            }
        }

        if let Some(bn) = dict.get(core_lower.as_str()) {
            out_tokens.push(format!("{}{}{}", lead, bn, trail));
        } else if core.chars().all(|c| c.is_ascii_digit() || c == '-') && core.chars().any(|c| c.is_ascii_digit()) {
            out_tokens.push(format!("{}{}{}", lead, to_bengali_digits(core), trail));
        } else {
            out_tokens.push(tok.to_string());
        }

        i += 1;
    }

    let joined = out_tokens.join(" ");
    // Convert trailing ASCII '.' to Bangla dari '।'
    if let Some(stripped) = joined.strip_suffix('.') {
        format!("{}।", stripped)
    } else {
        joined
    }
}

fn find_case_insensitive_ascii(haystack: &str, needle_lower: &str) -> Option<(usize, usize)> {
    let needle_chars = needle_lower.chars().count();
    for (idx, _) in haystack.char_indices() {
        if haystack[idx..].to_lowercase().starts_with(needle_lower) {
            let mut end = idx;
            let mut taken = 0;
            for (off, ch) in haystack[idx..].char_indices() {
                if taken == needle_chars {
                    end = idx + off;
                    break;
                }
                taken += 1;
                end = idx + off + ch.len_utf8();
            }
            if taken == needle_chars {
                return Some((idx, end));
            }
        }
    }
    None
}

fn resolve_self_corrections(input: &str) -> String {
    let mut s = input.to_string();

    // Handle "no wait" / "wait no" self-corrections: drop immediate preceding phrase
    for marker in ["no wait,", "no wait", "wait na na", "মানে না না"] {
        if let Some((idx, end)) = find_case_insensitive_ascii(&s, marker) {
            let after = s[end..].trim();
            let before = s[..idx].trim();
            // Keep prefix before the last comma if any, plus corrected clause
            if let Some(comma) = before.rfind(',') {
                s = format!("{} {}", before[..comma].trim(), after);
            } else {
                s = after.to_string();
            }
        }
    }

    // Handle repeated "na na" self-correction (e.g. "kal na na porhshu" -> "porhshu")
    let tokens: Vec<&str> = s.split_whitespace().collect();
    let mut out: Vec<&str> = Vec::with_capacity(tokens.len());
    let mut i = 0;
    while i < tokens.len() {
        if i + 1 < tokens.len()
            && tokens[i].eq_ignore_ascii_case("na")
            && tokens[i + 1].eq_ignore_ascii_case("na")
        {
            // Pop the immediately preceding spoken word being corrected
            out.pop();
            i += 2;
            continue;
        }
        out.push(tokens[i]);
        i += 1;
    }

    out.join(" ")
}

fn strip_fillers(input: &str) -> Vec<String> {
    let mut out = Vec::new();
    let tokens: Vec<&str> = input.split_whitespace().collect();
    let mut i = 0;
    while i < tokens.len() {
        let lower = tokens[i]
            .trim_matches(|c: char| !c.is_alphanumeric() && !('\u{0980}'..='\u{09FF}').contains(&c))
            .to_lowercase();

        // Two-word filler "you know", "i mean"
        if i + 1 < tokens.len() {
            let next_lower = tokens[i + 1]
                .trim_matches(|c: char| !c.is_alphanumeric())
                .to_lowercase();
            if (lower == "you" && next_lower == "know") || (lower == "i" && next_lower == "mean") {
                i += 2;
                continue;
            }
        }

        if FILLERS.contains(&lower.as_str()) {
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
    let start = tok
        .find(|c: char| c.is_alphanumeric() || ('\u{0980}'..='\u{09FF}').contains(&c))
        .unwrap_or(tok.len());
    let end = tok
        .rfind(|c: char| c.is_alphanumeric() || ('\u{0980}'..='\u{09FF}').contains(&c))
        .map(|idx| idx + tok[idx..].chars().next().map(|c| c.len_utf8()).unwrap_or(0))
        .unwrap_or(start);
    if start >= end {
        ("", tok, "")
    } else {
        (&tok[..start], &tok[start..end], &tok[end..])
    }
}

fn convert_time_token(lower: &str) -> Option<String> {
    if let Some(num) = lower.strip_suffix("-tay") {
        if num.chars().all(|c| c.is_ascii_digit()) && !num.is_empty() {
            return Some(format!("{}টায়", to_bengali_digits(num)));
        }
    }
    None
}

pub fn to_bengali_digits(s: &str) -> String {
    s.chars()
        .map(|c| match c {
            '0' => '০',
            '1' => '১',
            '2' => '২',
            '3' => '৩',
            '4' => '৪',
            '5' => '৫',
            '6' => '৬',
            '7' => '৭',
            '8' => '৮',
            '9' => '৯',
            _ => c,
        })
        .collect()
}

fn capitalize_first(s: &str) -> String {
    let mut chars = s.chars();
    match chars.next() {
        Some(first) => first.to_uppercase().collect::<String>() + chars.as_str(),
        None => String::new(),
    }
}

fn ensure_punctuation(s: &str, bangla: bool) -> String {
    let trimmed = s.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    if trimmed.ends_with(['.', '!', '?', '।']) {
        return trimmed.to_string();
    }
    let lower = trimmed.to_lowercase();
    let is_question = lower.contains("kemon")
        || lower.contains("kothay")
        || lower.contains("কোথায়")
        || lower.contains("কেমন")
        || lower.starts_with("can ")
        || lower.starts_with("could ")
        || lower.starts_with("are ")
        || lower.starts_with("is ");
    if is_question {
        format!("{}?", trimmed)
    } else if bangla {
        format!("{}।", trimmed)
    } else {
        format!("{}.", trimmed)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn resolves_self_correction_and_converts_banglish() {
        let out = clean_and_convert(
            "kal na na porhshu bikal 5-tay ashbo",
            DetectedLanguage::Banglish,
            false,
            &[],
        );
        assert_eq!(out, "পরশু বিকাল ৫টায় আসব।");
    }

    #[test]
    fn cleans_english_fillers() {
        let out = clean_and_convert(
            "umm I was actually thinking we could meet tomorrow",
            DetectedLanguage::En,
            false,
            &[],
        );
        assert_eq!(out, "I was thinking we could meet tomorrow.");
    }
}
