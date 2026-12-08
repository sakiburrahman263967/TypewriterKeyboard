use serde::{Deserialize, Serialize};

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum VoiceCommand {
    Send,
    Clear,
    DeleteLast,
    Cancel,
    Refine,
    TranslateEn,
    TranslateBn,
    NewLine,
    Undo,
}

impl VoiceCommand {
    pub fn as_str(self) -> &'static str {
        match self {
            VoiceCommand::Send => "send",
            VoiceCommand::Clear => "clear",
            VoiceCommand::DeleteLast => "delete_last",
            VoiceCommand::Cancel => "cancel",
            VoiceCommand::Refine => "refine",
            VoiceCommand::TranslateEn => "translate_en",
            VoiceCommand::TranslateBn => "translate_bn",
            VoiceCommand::NewLine => "new_line",
            VoiceCommand::Undo => "undo",
        }
    }
}

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
pub struct CommandCheckResult {
    pub is_command: bool,
    pub command: Option<VoiceCommand>,
    pub confidence: f32,
    pub remainder_text: String,
}

struct CommandPattern {
    cmd: VoiceCommand,
    triggers: &'static [&'static str],
}

const PATTERNS: &[CommandPattern] = &[
    CommandPattern {
        cmd: VoiceCommand::NewLine,
        triggers: &["new line", "next line", "নতুন লাইন", "নিউ লাইন", "nutun line", "enter"],
    },
    CommandPattern {
        cmd: VoiceCommand::Undo,
        triggers: &["undo", "undo that", "আগের অবস্থায় যাও", "ফিরিয়ে নাও", "ফিরিয়ে দাও", "ager moto koro"],
    },
    CommandPattern {
        cmd: VoiceCommand::TranslateEn,
        triggers: &[
            "ইংরেজিতে অনুবাদ",
            "translate to english",
            "english e translate koro",
            "english e bolo",
        ],
    },
    CommandPattern {
        cmd: VoiceCommand::TranslateBn,
        triggers: &[
            "বাংলায় অনুবাদ",
            "translate to bangla",
            "bangla te bolo",
            "bangla te translate koro",
        ],
    },
    CommandPattern {
        cmd: VoiceCommand::Refine,
        triggers: &[
            "ভদ্র করে বলো",
            "make it polite",
            "bhadro kore bol",
            "bhadro kore bolo",
            "polish this",
        ],
    },
    CommandPattern {
        cmd: VoiceCommand::DeleteLast,
        triggers: &[
            "শেষটা মুছো",
            "শেষের লাইন কাটো",
            "delete that",
            "delete last",
            "last ta muche felo",
            "last line kato",
        ],
    },
    CommandPattern {
        cmd: VoiceCommand::Clear,
        triggers: &[
            "মুছে ফেলো",
            "ক্লিয়ার",
            "delete all",
            "clear koro",
            "muche felo",
            "sob kato",
            "clear",
        ],
    },
    CommandPattern {
        cmd: VoiceCommand::Cancel,
        triggers: &[
            "বাতিল করো",
            "বাতিল",
            "ক্যানসেল",
            "never mind",
            "cancel koro",
            "cancel",
            "thamo",
        ],
    },
    CommandPattern {
        cmd: VoiceCommand::Send,
        triggers: &[
            "সেন্ড করো",
            "পাঠাও",
            "send koro",
            "send it",
            "send now",
            "pathao",
            "send",
        ],
    },
];

/// Only explicit imperative phrases may carry dictated text after/before them. Plain words such as
/// "send", "clear" or "cancel" must be the *whole* utterance, otherwise normal sentences like
/// "send me the file" or "clear the cache" would trigger commands by accident.
fn hybrid_allowed(cmd: VoiceCommand, trig: &str) -> bool {
    match cmd {
        VoiceCommand::Refine | VoiceCommand::TranslateEn | VoiceCommand::TranslateBn => trig.contains(' '),
        VoiceCommand::Send => matches!(trig, "send koro" | "সেন্ড করো"),
        _ => false,
    }
}

/// Prompt 5: Detect standalone and hybrid voice commands (e.g., "send koro ami asbo").
pub fn check_command(transcript: &str) -> CommandCheckResult {
    let trimmed = transcript.trim();
    if trimmed.is_empty() {
        return CommandCheckResult {
            is_command: false,
            command: None,
            confidence: 0.0,
            remainder_text: String::new(),
        };
    }

    let lower = trimmed.to_lowercase();

    // 1. Exact trigger match
    for p in PATTERNS {
        for &trig in p.triggers {
            let clean_lower = lower.trim_matches(|c: char| matches!(c, '.' | '!' | '?' | '।' | ','));
            if clean_lower == trig {
                return CommandCheckResult {
                    is_command: true,
                    command: Some(p.cmd),
                    confidence: 0.96,
                    remainder_text: String::new(),
                };
            }
        }
    }

    // 2. Hybrid prefix match (e.g., "send koro ami asbo", "make it polite kal pathay dimu")
    for p in PATTERNS {
        for &trig in p.triggers {
            if !hybrid_allowed(p.cmd, trig) {
                continue;
            }
            if let Some(rest) = strip_prefix_word(&lower, trimmed, trig) {
                return CommandCheckResult {
                    is_command: true,
                    command: Some(p.cmd),
                    confidence: 0.88,
                    remainder_text: rest,
                };
            }
        }
    }

    // 3. Hybrid suffix match (e.g., "ami asbo send koro")
    for p in PATTERNS {
        for &trig in p.triggers {
            if hybrid_allowed(p.cmd, trig) {
                if let Some(rest) = strip_suffix_word(&lower, trimmed, trig) {
                    return CommandCheckResult {
                        is_command: true,
                        command: Some(p.cmd),
                        confidence: 0.84,
                        remainder_text: rest,
                    };
                }
            }
        }
    }

    CommandCheckResult {
        is_command: false,
        command: None,
        confidence: 0.25,
        remainder_text: String::new(),
    }
}

fn strip_prefix_word(lower: &str, original: &str, trigger: &str) -> Option<String> {
    if !lower.starts_with(trigger) {
        return None;
    }
    let after = &lower[trigger.len()..];
    if after.is_empty() || after.starts_with(' ') || after.starts_with(',') {
        let rem = original
            .get(trigger.len()..)
            .unwrap_or("")
            .trim_start_matches(|c: char| c.is_whitespace() || c == ',')
            .trim()
            .to_string();
        return Some(rem);
    }
    None
}

fn strip_suffix_word(lower: &str, original: &str, trigger: &str) -> Option<String> {
    let clean_lower = lower.trim_end_matches(|c: char| matches!(c, '.' | '!' | '?' | '।' | ' '));
    if !clean_lower.ends_with(trigger) {
        return None;
    }
    let cut = clean_lower.len() - trigger.len();
    if cut == 0 {
        return None;
    }
    let before = &clean_lower[..cut];
    if before.ends_with(' ') || before.ends_with(',') {
        let rem = original
            .get(..cut)
            .unwrap_or("")
            .trim_end_matches(|c: char| c.is_whitespace() || c == ',')
            .trim()
            .to_string();
        return Some(rem);
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn detects_exact_banglish_commands() {
        let c = check_command("clear koro");
        assert!(c.is_command);
        assert_eq!(c.command, Some(VoiceCommand::Clear));
        assert!(c.remainder_text.is_empty());

        let s = check_command("পাঠাও");
        assert!(s.is_command);
        assert_eq!(s.command, Some(VoiceCommand::Send));
    }

    #[test]
    fn detects_hybrid_command_with_remainder() {
        let c = check_command("send koro ami asbo");
        assert!(c.is_command);
        assert_eq!(c.command, Some(VoiceCommand::Send));
        assert_eq!(c.remainder_text, "ami asbo");
    }

    #[test]
    fn plain_sentences_starting_with_command_words_are_text() {
        for t in ["send me the file tomorrow", "clear the cache and restart", "cancel my order please", "thak, ami ashbo"] {
            assert!(!check_command(t).is_command, "{t}");
        }
        assert!(check_command("send").is_command);
        assert!(check_command("new line").is_command);
    }

    #[test]
    fn ignores_regular_speech() {
        let c = check_command("ami kal office e jabo na");
        assert!(!c.is_command);
        assert_eq!(c.command, None);
    }
}
