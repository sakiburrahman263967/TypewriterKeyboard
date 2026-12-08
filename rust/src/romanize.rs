//! Bangla script -> Roman ("Banglish"). Simple, readable output for chat.

fn cons(c: char) -> Option<&'static str> {
    Some(match c {
        'ক' => "k", 'খ' => "kh", 'গ' => "g", 'ঘ' => "gh", 'ঙ' => "ng", 'চ' => "ch", 'ছ' => "chh",
        'জ' => "j", 'ঝ' => "jh", 'ঞ' => "n", 'ট' => "t", 'ঠ' => "th", 'ড' => "d", 'ঢ' => "dh",
        'ণ' => "n", 'ত' => "t", 'থ' => "th", 'দ' => "d", 'ধ' => "dh", 'ন' => "n", 'প' => "p",
        'ফ' => "f", 'ব' => "b", 'ভ' => "bh", 'ম' => "m", 'য' => "j", 'র' => "r", 'ল' => "l",
        'শ' => "sh", 'ষ' => "sh", 'স' => "s", 'হ' => "h", '\u{09DC}' => "r", '\u{09DD}' => "rh", '\u{09DF}' => "y",
        'ৎ' => "t",
        _ => return None,
    })
}

fn indep_vowel(c: char) -> Option<&'static str> {
    Some(match c {
        'অ' => "o", 'আ' => "a", 'ই' => "i", 'ঈ' => "i", 'উ' => "u", 'ঊ' => "u", 'ঋ' => "ri",
        'এ' => "e", 'ঐ' => "oi", 'ও' => "o", 'ঔ' => "ou",
        _ => return None,
    })
}

fn kar(c: char) -> Option<&'static str> {
    Some(match c {
        'া' => "a", 'ি' => "i", 'ী' => "i", 'ু' => "u", 'ূ' => "u", 'ৃ' => "ri", 'ে' => "e",
        'ৈ' => "oi", 'ো' => "o", 'ৌ' => "ou",
        _ => return None,
    })
}

/// Bengali nukta letters exist both precomposed and as base + U+09BC; fold to precomposed.
pub fn fold_nukta(text: &str) -> String {
    text.replace("\u{09A1}\u{09BC}", "\u{09DC}")
        .replace("\u{09A2}\u{09BC}", "\u{09DD}")
        .replace("\u{09AF}\u{09BC}", "\u{09DF}")
}

pub fn romanize(text: &str) -> String {
    let folded = fold_nukta(text);
    let chars: Vec<char> = folded.chars().collect();
    let mut out = String::new();
    let mut i = 0;
    while i < chars.len() {
        let c = chars[i];
        if let Some(r) = cons(c) {
            out.push_str(r);
            let next = chars.get(i + 1).copied();
            match next {
                Some(n) if kar(n).is_some() => {}
                Some('্') => {
                    i += 1; // hasanta: conjunct, no vowel
                }
                Some('ং') | Some('ঃ') | Some('ঁ') => out.push('o'),
                Some(n) if cons(n).is_some() || indep_vowel(n).is_some() => out.push('o'),
                _ => {} // word final: no inherent vowel
            }
            i += 1;
            continue;
        }
        if let Some(r) = indep_vowel(c).or_else(|| kar(c)) {
            out.push_str(r);
        } else {
            match c {
                'ং' => out.push_str("ng"),
                'ঃ' => out.push('h'),
                'ঁ' => out.push('n'),
                '।' => out.push('.'),
                '০'..='৯' => out.push(char::from_u32('0' as u32 + (c as u32 - '০' as u32)).unwrap()),
                _ => out.push(c),
            }
        }
        i += 1;
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn romanizes_simple_sentences() {
        assert_eq!(romanize("আমি কাল অফিসে যাব"), "ami kal ofise jab");
        assert_eq!(romanize("বাংলা"), "bangla");
        assert_eq!(romanize("১২৩ টাকা।"), "123 taka.");
    }
}
