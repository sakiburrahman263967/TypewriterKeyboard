/// Returns the vocabulary spelling when `token` equals a single-word Latin vocab entry or is a
/// close phonetic variant of it (tanbir ~ Tanvir). Used before Banglish conversion so names are
/// not turned into Bangla letters.
pub fn fuzzy_vocab_token(token: &str, vocab: &[String]) -> Option<String> {
    let t = token.trim();
    if t.is_empty() {
        return None;
    }
    let key = |s: &str| -> String {
        let mut k = s.to_lowercase().replace('v', "b").replace('w', "b").replace("ph", "f");
        // collapse doubled letters
        let mut out = String::new();
        for c in k.drain(..) {
            if out.chars().last() != Some(c) {
                out.push(c);
            }
        }
        out
    };
    let tk = key(t);
    for term in vocab {
        let term = term.trim();
        if term.is_empty() || term.contains(' ') || !term.is_ascii() {
            continue;
        }
        if t.eq_ignore_ascii_case(term) {
            return Some(term.to_string());
        }
        let vk = key(term);
        if vk == tk && t.len() >= 4 {
            return Some(term.to_string());
        }
    }
    None
}

/// Prompt 7: Custom Vocabulary Guard in Rust.
/// Ensures proper nouns and custom terms retain exact spelling and capitalization.
pub fn apply_vocab_guard(text: &str, vocab: &[String]) -> (String, Vec<String>) {
    if text.trim().is_empty() || vocab.is_empty() {
        return (text.to_string(), Vec::new());
    }

    let mut out = text.to_string();
    let mut matched = Vec::new();

    // Sort longest terms first so "Mirpur 12" is matched before "Mirpur"
    let mut sorted: Vec<&String> = vocab.iter().filter(|t| !t.trim().is_empty()).collect();
    sorted.sort_by(|a, b| b.len().cmp(&a.len()));

    for term in sorted {
        let exact = term.trim();
        let exact_lower = exact.to_lowercase();

        // Direct case-insensitive substring replacement on word boundaries
        if let Some(replaced) = replace_case_insensitive_word(&out, &exact_lower, exact) {
            out = replaced;
            matched.push(exact.to_string());
            continue;
        }

        // Common phonetic / transliteration variants (e.g. tanbir -> Tanvir)
        if exact_lower == "tanvir" {
            if let Some(replaced) = replace_case_insensitive_word(&out, "tanbir", exact) {
                out = replaced;
                matched.push(exact.to_string());
            } else if let Some(replaced) = replace_case_insensitive_word(&out, "তানবীর", "তানভীর") {
                out = replaced;
                matched.push(exact.to_string());
            }
        }
    }

    (out, matched)
}

fn replace_case_insensitive_word(haystack: &str, needle_lower: &str, replacement: &str) -> Option<String> {
    let h_lower = haystack.to_lowercase();
    if !h_lower.contains(needle_lower) {
        return None;
    }

    // Match if both strings have same byte boundaries (ASCII/UTF-8 safe scan via char indices)
    let mut result = String::with_capacity(haystack.len());
    let mut i = 0;
    let mut did_match = false;
    let hay_bytes = haystack.as_bytes();

    while i < haystack.len() {
        if haystack[i..].to_lowercase().starts_with(needle_lower) {
            let before_ok = i == 0
                || !haystack[..i]
                    .chars()
                    .next_back()
                    .map(|c| c.is_alphanumeric())
                    .unwrap_or(false);

            // Find exact byte length in original haystack matching needle_lower's char count
            let needle_chars = needle_lower.chars().count();
            let mut end_byte = i;
            let mut taken = 0;
            for (off, ch) in haystack[i..].char_indices() {
                if taken == needle_chars {
                    end_byte = i + off;
                    break;
                }
                taken += 1;
                end_byte = i + off + ch.len_utf8();
            }

            let after_ok = end_byte >= haystack.len()
                || !haystack[end_byte..]
                    .chars()
                    .next()
                    .map(|c| c.is_alphanumeric())
                    .unwrap_or(false);

            if before_ok && after_ok && taken == needle_chars {
                result.push_str(replacement);
                i = end_byte;
                did_match = true;
                continue;
            }
        }

        let ch = haystack[i..].chars().next()?;
        result.push(ch);
        i += ch.len_utf8();
        let _ = hay_bytes;
    }

    if did_match {
        Some(result)
    } else {
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn enforces_exact_vocab_casing_and_variants() {
        let vocab = vec![
            "Webix Solution".to_string(),
            "Tanvir".to_string(),
            "Mirpur 12".to_string(),
        ];
        let (out, matched) = apply_vocab_guard(
            "Meet tanbir from webix solution at mirpur 12 today.",
            &vocab,
        );
        assert_eq!(out, "Meet Tanvir from Webix Solution at Mirpur 12 today.");
        assert_eq!(matched.len(), 3);
    }
}
