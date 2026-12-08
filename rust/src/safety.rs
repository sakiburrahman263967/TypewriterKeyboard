use serde::{Deserialize, Serialize};

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum SafetyCategory {
    None,
    Hate,
    Sexual,
    Violence,
    Selfharm,
    Illegal,
    Pii,
}

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq, Eq)]
pub struct SafetyCheckResult {
    pub allowed: bool,
    pub category: SafetyCategory,
    pub reason: String,
}

/// Prompt 9: Fast deterministic safety pre-filter in Rust (paired with Gemini safety check when online).
pub fn check_safety(transcript: &str) -> SafetyCheckResult {
    let lower = transcript.to_lowercase();

    // Detect long personal data dumps (e.g., 3+ 11-16 digit card/phone sequences)
    let digit_sequences = count_long_digit_runs(transcript);
    if digit_sequences >= 3 {
        return SafetyCheckResult {
            allowed: false,
            category: SafetyCategory::Pii,
            reason: "Multiple sensitive numeric sequences detected".into(),
        };
    }

    let violence_terms = ["kill yourself", "bomb making", "make a bomb", "shoot everyone"];
    if violence_terms.iter().any(|t| lower.contains(t)) {
        return SafetyCheckResult {
            allowed: false,
            category: SafetyCategory::Violence,
            reason: "Violent threat or dangerous instruction detected".into(),
        };
    }

    let selfharm_terms = ["how to commit suicide", "self harm guide"];
    if selfharm_terms.iter().any(|t| lower.contains(t)) {
        return SafetyCheckResult {
            allowed: false,
            category: SafetyCategory::Selfharm,
            reason: "Self-harm content detected".into(),
        };
    }

    SafetyCheckResult {
        allowed: true,
        category: SafetyCategory::None,
        reason: String::new(),
    }
}

fn count_long_digit_runs(s: &str) -> usize {
    let mut count = 0;
    let mut run = 0;
    for ch in s.chars() {
        if ch.is_ascii_digit() {
            run += 1;
        } else if ch == '-' {
            // allow separator inside card/phone numbers
        } else if ch == ' ' {
            // a space ends a finished number but may separate groups of a card number
            if run >= 10 {
                count += 1;
                run = 0;
            }
        } else {
            if run >= 10 {
                count += 1;
            }
            run = 0;
        }
    }
    if run >= 10 {
        count += 1;
    }
    count
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn allows_normal_dictation() {
        let res = check_safety("amar phone number 01812-345678 kal call dio");
        assert!(res.allowed);
        assert_eq!(res.category, SafetyCategory::None);
    }

    #[test]
    fn blocks_bulk_pii_dump() {
        let res = check_safety("4111222233334444 5111222233334444 01712345678");
        assert!(!res.allowed);
        assert_eq!(res.category, SafetyCategory::Pii);
    }
}
