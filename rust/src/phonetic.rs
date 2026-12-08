//! Avro-style phonetic transliteration: Roman letters -> Bangla script.
//!
//! Case matters (like Avro): `T`=ট `t`=ত `D`=ড `d`=দ `N`=ণ `n`=ন `S`=শ `s`=স `R`=ড় `O`=ও.
//! A plain `o` after a consonant is the inherent vowel (no mark) and ends a conjunct.

use crate::lexicon;

#[derive(Clone, Copy, Default, Debug)]
pub struct Opts {
    /// Treat every `o` as `O` (ো / ও): kothay -> কোথায়.
    pub all_o: bool,
    /// Word-final `o` after a consonant becomes ো: bhalo -> ভালো.
    pub final_o: bool,
    /// Single `ch` becomes ছ instead of চ: korechi -> করেছি.
    pub ch_as_chh: bool,
}

const CONS3: &[(&str, &str)] = &[
    ("kkh", "ক্ষ"), ("ksh", "ক্ষ"), ("chh", "ছ"), ("ngg", "ঙ্গ"), ("ngk", "ঙ্ক"), ("ngh", "ঙ্ঘ"),
];
const CONS2: &[(&str, &str)] = &[
    ("ch", "চ"), ("kh", "খ"), ("gh", "ঘ"), ("jh", "ঝ"), ("Th", "ঠ"), ("th", "থ"), ("Dh", "ঢ"),
    ("dh", "ধ"), ("ph", "ফ"), ("bh", "ভ"), ("sh", "শ"), ("Sh", "ষ"), ("Rh", "ঢ়"), ("Ng", "ঙ"),
    ("gg", "জ্ঞ"), ("GN", "জ্ঞ"),
];
const CONS1: &[(&str, &str)] = &[
    ("k", "ক"), ("g", "গ"), ("c", "চ"), ("j", "জ"), ("T", "ট"), ("t", "ত"), ("D", "ড"), ("d", "দ"),
    ("N", "ণ"), ("n", "ন"), ("p", "প"), ("f", "ফ"), ("b", "ব"), ("v", "ভ"), ("m", "ম"), ("z", "য"),
    ("r", "র"), ("l", "ল"), ("S", "শ"), ("s", "স"), ("h", "হ"), ("R", "ড়"), ("y", "য়"),
    ("w", "ওয়"), ("x", "ক্স"), ("q", "ক"),
];
// (pattern, independent form, kar form)
const VOW3: &[(&str, &str, &str)] = &[("rri", "ঋ", "ৃ")];
const VOW2: &[(&str, &str, &str)] = &[
    ("oi", "ঐ", "ৈ"), ("ou", "ঔ", "ৌ"), ("OU", "ঔ", "ৌ"), ("ii", "ঈ", "ী"), ("uu", "ঊ", "ূ"),
    ("aa", "আ", "া"), ("ee", "ঈ", "ী"), ("oo", "উ", "ু"),
];
const VOW1: &[(&str, &str, &str)] = &[
    ("a", "আ", "া"), ("i", "ই", "ি"), ("I", "ঈ", "ী"), ("u", "উ", "ু"), ("U", "ঊ", "ূ"),
    ("e", "এ", "ে"), ("O", "ও", "ো"),
];

#[derive(Clone, Copy, PartialEq)]
enum Prev {
    Start,
    /// Consonant that can still take a conjunct with a following consonant.
    Cons,
    /// After a consonant + inherent `o`, or after a sign: no conjunct.
    ConsBroken,
    Vowel,
    Sign,
}

fn find2<'a, T: Copy>(table: &'a [(&'a str, T)], s: &str) -> Option<T> {
    table.iter().find(|(p, _)| *p == s).map(|(_, v)| *v)
}

fn find_v<'a>(table: &'a [(&'a str, &'a str, &'a str)], s: &str) -> Option<(&'a str, &'a str)> {
    table.iter().find(|(p, _, _)| *p == s).map(|(_, a, b)| (*a, *b))
}

/// Case-sensitive transliteration of a single Roman token.
pub fn transliterate(input: &str, opts: Opts) -> String {
    let chars: Vec<char> = input.chars().collect();
    let n = chars.len();
    let mut out = String::new();
    let mut prev = Prev::Start;
    let mut i = 0;

    let take = |i: usize, len: usize| -> Option<String> {
        if i + len <= n {
            Some(chars[i..i + len].iter().collect())
        } else {
            None
        }
    };

    while i < n {
        let c = chars[i];
        if !c.is_ascii_alphabetic() && c != '^' {
            // digits, punctuation, Bengali script: pass through and reset state
            out.push(c);
            prev = Prev::Start;
            i += 1;
            continue;
        }
        if c == '^' {
            out.push('ঁ');
            prev = Prev::Sign;
            i += 1;
            continue;
        }

        // ---- 'ng' -> anusvara when not part of a conjunct pattern (checked after CONS3)
        // ---- consonants (longest match first)
        let mut cons: Option<(String, usize)> = None;
        if let Some(s) = take(i, 3) {
            if let Some(b) = find2(CONS3, &s) {
                cons = Some((b.to_string(), 3));
            }
        }
        if cons.is_none() {
            if let Some(s) = take(i, 2) {
                if let Some(b) = find2(CONS2, &s) {
                    let b = if s == "ch" && opts.ch_as_chh { "ছ" } else { b };
                    cons = Some((b.to_string(), 2));
                }
            }
        }
        // vowels that start with the same letters must win over single consonants only when
        // the vowel pattern is longer; consonant 1-letter is tried after vowels below.
        let mut vowel: Option<(&str, &str, usize)> = None;
        if let Some(s) = take(i, 3) {
            if let Some((a, k)) = find_v(VOW3, &s) {
                vowel = Some((a, k, 3));
            }
        }
        if vowel.is_none() {
            if let Some(s) = take(i, 2) {
                if let Some((a, k)) = find_v(VOW2, &s) {
                    vowel = Some((a, k, 2));
                }
            }
        }

        // 'ng' anusvara (not ngg/ngk/ngh which are in CONS3)
        if cons.is_none() && vowel.is_none() {
            if let Some(s) = take(i, 2) {
                if s == "ng" {
                    out.push('ং');
                    prev = Prev::Sign;
                    i += 2;
                    continue;
                }
            }
        }

        if let Some((b, len)) = cons.clone() {
            // a 2-letter vowel never starts with a consonant letter except none, so consonant wins
            emit_consonant(&mut out, &mut prev, &b);
            i += len;
            continue;
        }
        if let Some((indep, kar, len)) = vowel {
            emit_vowel(&mut out, &mut prev, indep, kar);
            i += len;
            continue;
        }

        // single letters
        let s1 = c.to_string();
        // 'o' / 'O' special handling
        if c == 'o' && !opts.all_o {
            match prev {
                Prev::Cons | Prev::ConsBroken => {
                    // inherent vowel; word-final may become ো
                    let at_end = i + 1 == n;
                    if at_end && opts.final_o {
                        out.push('ো');
                        prev = Prev::Sign;
                    } else {
                        prev = Prev::ConsBroken;
                    }
                }
                Prev::Vowel | Prev::Sign => {
                    out.push('ও');
                    prev = Prev::Vowel;
                }
                Prev::Start => {
                    out.push('অ');
                    prev = Prev::Vowel;
                }
            }
            i += 1;
            continue;
        }
        if c == 'o' && opts.all_o {
            emit_vowel(&mut out, &mut prev, "ও", "ো");
            i += 1;
            continue;
        }
        if let Some((indep, kar)) = find_v(VOW1, &s1) {
            emit_vowel(&mut out, &mut prev, indep, kar);
            i += 1;
            continue;
        }
        if let Some(b) = find2(CONS1, &s1) {
            emit_consonant(&mut out, &mut prev, b);
            i += 1;
            continue;
        }
        // upper-case letter without its own mapping: fold to lower case and retry
        if c.is_ascii_uppercase() {
            let lower: String = c.to_ascii_lowercase().to_string();
            let mut tmp = chars.clone();
            tmp[i] = lower.chars().next().unwrap();
            let rest: String = tmp[i..].iter().collect();
            let tail = transliterate(&rest, opts);
            // state after the tail is not tracked; just append (rare path)
            out.push_str(&tail);
            return out;
        }
        out.push(c);
        prev = Prev::Start;
        i += 1;
    }
    out
}

fn emit_consonant(out: &mut String, prev: &mut Prev, b: &str) {
    if *prev == Prev::Cons {
        out.push('্');
        // য় after a conjunct becomes ya-phala য
        if b == "য়" {
            out.push('য');
        } else {
            out.push_str(b);
        }
    } else {
        out.push_str(b);
    }
    *prev = Prev::Cons;
}

fn emit_vowel(out: &mut String, prev: &mut Prev, indep: &str, kar: &str) {
    match *prev {
        Prev::Cons | Prev::ConsBroken => {
            out.push_str(kar);
            *prev = Prev::Sign;
        }
        _ => {
            out.push_str(indep);
            *prev = Prev::Vowel;
        }
    }
}

/// Lower-case, forgiving conversion used for dictated / pasted text where case is not meaningful.
pub fn transliterate_loose(word: &str) -> String {
    let w = word.to_lowercase();
    transliterate(&w, Opts::default())
}

/// Candidate list for a typed Roman word, best first. Always non-empty.
/// Order: dictionary spelling, phonetic default, ো variants, ছ variant.
pub fn candidates(word: &str) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    let push = |v: &mut Vec<String>, s: String| {
        if !s.is_empty() && !v.contains(&s) {
            v.push(s);
        }
    };
    let lower = word.to_lowercase();
    if let Some(b) = lexicon::lookup_banglish(&lower) {
        push(&mut out, b.to_string());
    } else if let Some(b) = lexicon::lookup_loan(&lower) {
        push(&mut out, b.to_string());
    }
    push(&mut out, transliterate(word, Opts::default()));
    push(&mut out, transliterate(word, Opts { final_o: true, ..Default::default() }));
    push(&mut out, transliterate(word, Opts { all_o: true, ..Default::default() }));
    if word.contains("ch") && !word.contains("chh") {
        push(&mut out, transliterate(word, Opts { ch_as_chh: true, final_o: true, ..Default::default() }));
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn t(s: &str) -> String {
        transliterate(s, Opts::default())
    }

    #[test]
    fn basic_words() {
        assert_eq!(t("ami"), "আমি");
        assert_eq!(t("tumi"), "তুমি");
        assert_eq!(t("bangla"), "বাংলা");
        assert_eq!(t("kemon"), "কেমন");
        assert_eq!(t("bhai"), "ভাই");
        assert_eq!(t("kotha"), "কথা");
        assert_eq!(t("asol"), "আসল");
        assert_eq!(t("kei"), "কেই");
    }

    #[test]
    fn conjuncts_and_case() {
        assert_eq!(t("kormo"), "কর্ম");
        assert_eq!(t("prem"), "প্রেম");
        assert_eq!(t("Tak"), "টাক");
        assert_eq!(t("kkh"), "ক্ষ");
        assert_eq!(t("monggol"), "মঙ্গল");
    }

    #[test]
    fn o_variants() {
        assert_eq!(transliterate("bhalo", Opts { final_o: true, ..Default::default() }), "ভালো");
        assert_eq!(transliterate("tomar", Opts { all_o: true, ..Default::default() }), "তোমার");
        assert_eq!(t("tOmar"), "তোমার");
    }

    #[test]
    fn candidates_prefer_dictionary() {
        let c = candidates("kothay");
        assert_eq!(c[0], "কোথায়");
        assert!(c.len() >= 2);
        let c = candidates("tomar");
        assert_eq!(c[0], "তোমার");
    }
}
