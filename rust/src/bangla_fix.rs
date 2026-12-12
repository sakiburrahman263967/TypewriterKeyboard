//! Clean-up for Bangla speech-recognition output: stray spaces inside words, split suffixes
//! ("বই টা" -> "বইটা"), spaces before punctuation, and a few frequent spelling variants.

/// Internal tables (refiner phrases, dictionaries) use the canonical decomposed form of the nukta
/// letters (base + U+09BC). Speech engines sometimes return the precomposed code points.
pub fn to_canonical(text: &str) -> String {
    text.replace('\u{09DC}', "\u{09A1}\u{09BC}")
        .replace('\u{09DD}', "\u{09A2}\u{09BC}")
        .replace('\u{09DF}', "\u{09AF}\u{09BC}")
}

const SUFFIXES: &[&str] = &[
    "টা", "টি", "টার", "টায়", "টাকে", "টাও", "গুলো", "গুলি", "গুলোর", "গুলোকে", "খানা", "খানি", "টুকু",
    "দের", "দেরকে",
];

const VARIANTS: &[(&str, &str)] = &[
    ("হ্যা", "হ্যাঁ"),
    ("ঠিকাছে", "ঠিক আছে"),
    ("ঠিকআছে", "ঠিক আছে"),
    ("আসসালামুয়ালাইকুম", "আসসালামু আলাইকুম"),
    ("আসসালামুআলাইকুম", "আসসালামু আলাইকুম"),
    ("কোরে", "করে"),
    ("কোরবো", "করব"),
    ("কোরবে", "করবে"),
    ("কোরতে", "করতে"),
    ("কোরছি", "করছি"),
    ("কোরেছি", "করেছি"),
    ("হোবে", "হবে"),
    ("হোলো", "হলো"),
    ("হোয়েছে", "হয়েছে"),
    ("জাবো", "যাব"),
    ("জাবে", "যাবে"),
    ("জাচ্ছি", "যাচ্ছি"),
    ("ধন্নবাদ", "ধন্যবাদ"),
    ("ধন্যোবাদ", "ধন্যবাদ"),
];

fn is_bn(c: char) -> bool {
    ('\u{0980}'..='\u{09FF}').contains(&c)
}

fn is_punct(c: char) -> bool {
    !c.is_alphanumeric() && !is_bn(c) && c != '\u{200C}' && c != '\u{200D}'
}

pub fn normalize_bangla(text: &str) -> String {
    if !text.chars().any(is_bn) {
        return text.to_string();
    }
    let folded = to_canonical(text);
    let mut out: Vec<String> = Vec::new();
    for tok in folded.split_whitespace() {
        let lead_end = tok.find(|c: char| !is_punct(c)).unwrap_or(tok.len());
        let core_end = tok
            .rfind(|c: char| !is_punct(c))
            .map(|i| i + tok[i..].chars().next().map(|c| c.len_utf8()).unwrap_or(0))
            .unwrap_or(lead_end);
        if lead_end >= core_end {
            // punctuation only: glue to the previous word
            if let Some(last) = out.last_mut() {
                last.push_str(tok);
            } else {
                out.push(tok.to_string());
            }
            continue;
        }
        let (lead, core, trail) = (&tok[..lead_end], &tok[lead_end..core_end], &tok[core_end..]);
        // drop zero-width joiners that sit at the edge of a word
        let core = core.trim_matches(|c| c == '\u{200C}' || c == '\u{200D}');

        // split suffix -> glue to the previous Bangla word / number
        if lead.is_empty() && SUFFIXES.contains(&core) {
            if let Some(last) = out.last_mut() {
                let ok = last.chars().last().map(|c| is_bn(c) || c.is_ascii_digit()).unwrap_or(false);
                if ok {
                    last.push_str(core);
                    last.push_str(trail);
                    continue;
                }
            }
        }
        let fixed = VARIANTS
            .iter()
            .find(|(bad, _)| *bad == core)
            .map(|(_, good)| good.to_string())
            .unwrap_or_else(|| core.to_string());
        out.push(format!("{}{}{}", lead, fixed, trail));
    }
    out.join(" ")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn joins_split_suffixes() {
        assert_eq!(normalize_bangla("বই টা কোথাও"), "বইটা কোথাও");
        assert_eq!(normalize_bangla("৫ টায় আসব"), "৫টায় আসব");
        assert_eq!(normalize_bangla("ছেলে গুলো খেলছে"), "ছেলেগুলো খেলছে");
    }

    #[test]
    fn fixes_variants_and_leaves_english() {
        assert_eq!(normalize_bangla("হ্যা ঠিকাছে"), "হ্যাঁ ঠিক আছে");
        assert_eq!(normalize_bangla("hello world"), "hello world");
        assert_eq!(normalize_bangla("আমি যাব ।"), "আমি যাব।");
    }
}
