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

    let banglish_hits = words
        .iter()
        .filter(|w| {
            BANGLISH_MARKERS.contains(&w.as_str())
                || (w.len() >= 3
                    && crate::lexicon::lookup_banglish(w).is_some()
                    && !crate::lexicon::is_english_word(w))
        })
        .count();

    let hit_ratio = banglish_hits as f32 / words.len() as f32;

    if banglish_hits >= 1 && hit_ratio >= 0.18 {
        let conf = (0.76 + hit_ratio * 0.22).min(0.98);
        return LanguageDetectResult {
            primary: DetectedLanguage::Banglish,
            confidence: conf,
            mixed: words.len() > banglish_hits,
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
    fn detects_english() {
        let r = detect_language("Please send the report tomorrow morning");
        assert_eq!(r.primary, DetectedLanguage::En);
        assert_eq!(r.dominant_script, DominantScript::Latin);
    }
}
