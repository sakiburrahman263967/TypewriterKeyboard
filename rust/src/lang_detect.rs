use serde::{Deserialize, Serialize};

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum DetectedLanguage {
    Bn,
    En,
    Banglish,
}

impl DetectedLanguage {
    pub fn as_str(self) -> &'static str {
        match self {
            DetectedLanguage::Bn => "bn",
            DetectedLanguage::En => "en",
            DetectedLanguage::Banglish => "banglish",
        }
    }
}

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum DominantScript {
    Bengali,
    Latin,
    Mixed,
}

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
pub struct LanguageDetectResult {
    pub primary: DetectedLanguage,
    pub confidence: f32,
    pub mixed: bool,
    pub dominant_script: DominantScript,
}

pub fn has_bengali_unicode(text: &str) -> bool {
    text.chars().any(|c| ('\u{0980}'..='\u{09FF}').contains(&c))
}

const BANGLISH_MARKERS: &[&str] = &[
    "ami", "tumi", "apni", "bhai", "bon", "amar", "tomar", "apnar", "kemon", "acho", "achen",
    "bhalo", "valo", "onek", "kal", "aj", "ajke", "porhshu", "porshu", "bikal", "sokal", "rat",
    "pathao", "pathay", "dimu", "dibo", "korbo", "koro", "kore", "korchi", "korte", "hobe",
    "hoyeche", "holo", "ache", "achhe", "nai", "na", "mane", "tahole", "asole", "ashbo", "asbo",
    "jabo", "geche", "taka", "kothay", "lagbe", "ekhon", "ektu", "bolchi", "bolo", "bol", "dio",
    "diben", "thamo", "thak", "bhadro", "muche", "felo", "kato", "sob", "ekta", "koto", "keno",
    "ki", "je", "ar", "ebong", "er", "te", "tay", "e", "ke",
];

/// Prompt 4: Language detection for Bangla, English, and Banglish transcripts.
pub fn detect_language(transcript: &str) -> LanguageDetectResult {
    let trimmed = transcript.trim();
    if trimmed.is_empty() {
        return LanguageDetectResult {
            primary: DetectedLanguage::Bn,
            confidence: 0.5,
            mixed: false,
            dominant_script: DominantScript::Latin,
        };
    }

    let mut bengali_chars = 0usize;
    let mut latin_chars = 0usize;

    for ch in trimmed.chars() {
        if ('\u{0980}'..='\u{09FF}').contains(&ch) {
            bengali_chars += 1;
        } else if ch.is_ascii_alphabetic() {
            latin_chars += 1;
        }
    }

    let has_bn = bengali_chars > 0;
    let has_latin = latin_chars > 0;
    let mixed = has_bn && has_latin;

    let dominant_script = if mixed {
        DominantScript::Mixed
    } else if has_bn {
        DominantScript::Bengali
    } else {
        DominantScript::Latin
    };

    if has_bn && bengali_chars >= latin_chars {
        let ratio = bengali_chars as f32 / (bengali_chars + latin_chars).max(1) as f32;
        return LanguageDetectResult {
            primary: DetectedLanguage::Bn,
            confidence: (0.75 + ratio * 0.23).min(0.99),
            mixed,
            dominant_script,
        };
    }

    if has_bn && latin_chars > bengali_chars {
        return LanguageDetectResult {
            primary: DetectedLanguage::Banglish,
            confidence: 0.88,
            mixed: true,
            dominant_script: DominantScript::Mixed,
        };
    }

    // Pure Latin script: distinguish Banglish vs English
    let words: Vec<String> = trimmed
        .split(|c: char| !c.is_alphanumeric())
        .filter(|w| !w.is_empty())
        .map(|w| w.to_lowercase())
        .collect();

    if words.is_empty() {
        return LanguageDetectResult {
            primary: DetectedLanguage::Bn,
            confidence: 0.55,
            mixed: false,
            dominant_script: DominantScript::Latin,
        };
    }

    // Evidence counting. Short / ambiguous tokens ("e", "er", "ar", "rat", "ache", "sob"...) are
    // common English words or particles and must never decide the language on their own.
    const PARTICLES: &[&str] = &[
        "e", "er", "te", "ke", "ki", "je", "ar", "na", "o", "ta", "ti", "ok", "se", "ma", "ba", "ha", "ji",
    ];
    const BN_SUFFIXES: &[&str] = &[
        "bo", "be", "ben", "chi", "cho", "chhe", "che", "lam", "yechi", "echhe", "tay", "gulo", "der", "shi", "khon",
    ];
    let mut strong = 0usize; // clearly Bangla in Roman letters
    let mut weak = 0usize; // Bangla particles
    let mut english = 0usize; // clearly English
    let mut unknown_bn_like = 0usize; // unknown words that look Bangla
    for w in &words {
        let is_en = crate::lexicon::is_english_word(w);
        let is_bn = crate::lexicon::lookup_banglish(w).is_some() || BANGLISH_MARKERS.contains(&w.as_str());
        if PARTICLES.contains(&w.as_str()) {
            weak += 1;
        } else if is_bn && !is_en && w.len() >= 3 {
            strong += 1;
        } else if is_en && !is_bn && w.len() >= 2 {
            english += 1;
        } else if !is_en && !is_bn && w.len() >= 4 && w.chars().all(|c| c.is_ascii_alphabetic()) {
            if BN_SUFFIXES.iter().any(|s| w.ends_with(s)) {
                unknown_bn_like += 1;
            }
        }
    }
    let bn_score = strong as f32 + if strong > 0 { weak as f32 * 0.3 } else { 0.0 } + unknown_bn_like as f32 * 0.7;
    let en_score = english as f32;
    let is_banglish = (strong >= 1 && bn_score >= en_score * 0.6)
        || (strong == 0 && unknown_bn_like >= 1 && bn_score > en_score);
    if is_banglish {
        let ratio = (strong + unknown_bn_like) as f32 / words.len() as f32;
        return LanguageDetectResult {
            primary: DetectedLanguage::Banglish,
            confidence: (0.76 + ratio * 0.22).min(0.98),
            mixed: english > 0,
            dominant_script: DominantScript::Latin,
        };
    }

    let en_conf = if words.len() >= 2 { 0.91 } else { 0.78 };
    let primary = if en_conf < 0.6 {
        DetectedLanguage::Bn
    } else {
        DetectedLanguage::En
    };

    LanguageDetectResult {
        primary,
        confidence: en_conf,
        mixed: false,
        dominant_script: DominantScript::Latin,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn detects_bengali_unicode() {
        let r = detect_language("আমি কাল অফিসে যাবো");
        assert_eq!(r.primary, DetectedLanguage::Bn);
        assert_eq!(r.dominant_script, DominantScript::Bengali);
        assert!(!r.mixed);
    }

    #[test]
    fn detects_banglish() {
        let r = detect_language("bhai parcel ta kal pathay dimu");
        assert_eq!(r.primary, DetectedLanguage::Banglish);
        assert!(r.confidence >= 0.75);
    }

    #[test]
    fn short_words_do_not_turn_english_into_banglish() {
        for t in [
            "the rat ran away from the ache",
            "I will send the file e-mail later",
            "she started to sob at the end",
            "please call me when you are free",
            "what is the age of the building",
        ] {
            assert_eq!(detect_language(t).primary, DetectedLanguage::En, "{t}");
        }
    }

    #[test]
    fn banglish_with_english_words_stays_banglish() {
        for t in [
            "bhai please send the file ami kal jabo",
            "ami office e jabo na",
            "tomake dhonnobad bhai",
            "kemon acho tumi",
        ] {
            assert_eq!(detect_language(t).primary, DetectedLanguage::Banglish, "{t}");
        }
    }

    #[test]
    fn detects_english() {
        let r = detect_language("Please send the report tomorrow morning");
        assert_eq!(r.primary, DetectedLanguage::En);
        assert_eq!(r.dominant_script, DominantScript::Latin);
    }
}
