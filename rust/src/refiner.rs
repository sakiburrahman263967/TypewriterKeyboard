use crate::lang_detect::{has_bengali_unicode, DetectedLanguage};
use serde::{Deserialize, Serialize};

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "lowercase")]
pub enum TonePreset {
    #[default]
    Polite,
    Formal,
    Friendly,
    Respectful,
}

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "lowercase")]
pub enum RelationshipType {
    #[default]
    Unknown,
    Friend,
    Family,
    Boss,
    Customer,
    Colleague,
}

/// Prompt 2: Tone Refiner in Rust.
/// Applies Bangla & English tone rules while preserving factual numbers, dates, and names.
pub fn refine_tone(
    cleaned: &str,
    lang: DetectedLanguage,
    tone: TonePreset,
    relationship: RelationshipType,
) -> String {
    let trimmed = cleaned.trim();
    if trimmed.is_empty() {
        return String::new();
    }

    let is_bn = lang == DetectedLanguage::Bn || has_bengali_unicode(trimmed);
    let mut out = trimmed.to_string();

    if is_bn {
        // Exact Bangla Tone Mapping rules from Prompt 2
        let replacements = [
            ("কাল পাঠিয়ে দিমু", "আগামীকাল পাঠিয়ে দেওয়া হবে"),
            ("কাল পাঠায় দিমু", "আগামীকাল পাঠিয়ে দেওয়া হবে"),
            ("টাকাটা দে", "টাকাটা একটু দেওয়ার জন্য অনুরোধ করছি"),
            ("কোথায় আছো?", "আপনি এখন কোথায় আছেন?"),
            ("কল দিও", "একটু কল করবেন কি?"),
        ];
        for (casual, polite_form) in replacements {
            if out.contains(casual) {
                out = out.replace(casual, polite_form);
            }
        }

        // Relationship-aware honorifics
        match relationship {
            RelationshipType::Friend | RelationshipType::Family => {
                // Keep warm & casual-respectful
                out = out.replace("আপনি ", "তুমি ").replace("আপনার ", "তোমার ");
            }
            RelationshipType::Boss => {
                if !out.starts_with("স্যার") {
                    out = format!("স্যার, {}", out);
                }
            }
            RelationshipType::Customer => {
                if !out.starts_with("জি") && !out.starts_with("সম্মানিত") {
                    out = format!("জি, {}", out);
                }
            }
            RelationshipType::Colleague | RelationshipType::Unknown => {
                if tone == TonePreset::Formal && !out.contains("অনুগ্রহ করে") && !out.contains("দয়া করে") {
                    out = format!("দয়া করে, {}", out);
                }
            }
        }
        return out;
    }

    // English refinement
    let lower = out.to_lowercase();
    if lower.starts_with("i need ") {
        let rest = &out[7..];
        out = match relationship {
            RelationshipType::Friend | RelationshipType::Family => {
                format!("Hey, could you share {} when you can?", rest.trim_end_matches('.'))
            }
            RelationshipType::Boss => {
                format!("Could you please share {} at your convenience?", rest.trim_end_matches('.'))
            }
            _ => {
                format!("Hi, could you please share {} when you get a moment? Thanks.", rest.trim_end_matches('.'))
            }
        };
    } else if lower.starts_with("send ") {
        out = format!("Could you please {}", out);
    } else if tone == TonePreset::Polite && !lower.contains("please") && !lower.contains("thanks") {
        if relationship == RelationshipType::Colleague || relationship == RelationshipType::Customer {
            out = format!("Hi, {}", out);
        }
    }

    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn refines_bangla_customer_tone() {
        let res = refine_tone(
            "পার্সেলটা কাল পাঠিয়ে দিমু।",
            DetectedLanguage::Bn,
            TonePreset::Polite,
            RelationshipType::Customer,
        );
        assert!(res.contains("আগামীকাল পাঠিয়ে দেওয়া হবে"));
        assert!(res.starts_with("জি"));
    }

    #[test]
    fn refines_english_colleague_request() {
        let res = refine_tone(
            "I need the file now.",
            DetectedLanguage::En,
            TonePreset::Polite,
            RelationshipType::Colleague,
        );
        assert!(res.contains("could you please share"));
    }
}
