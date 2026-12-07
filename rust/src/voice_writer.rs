use serde::{Deserialize, Serialize};

use crate::banglish::{clean_and_convert, convert_banglish_to_bengali};
use crate::commands::{check_command, CommandCheckResult, VoiceCommand};
use crate::gemini::GeminiPipelineResponse;
use crate::lang_detect::{detect_language, DetectedLanguage, LanguageDetectResult};
use crate::refiner::{refine_tone, RelationshipType, TonePreset};
use crate::safety::{check_safety, SafetyCategory, SafetyCheckResult};
use crate::vocab::apply_vocab_guard;

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "lowercase")]
pub enum LanguageMode {
    #[default]
    Auto,
    Bangla,
    English,
    Banglish,
}

impl LanguageMode {
    pub fn as_str(self) -> &'static str {
        match self {
            LanguageMode::Auto => "auto",
            LanguageMode::Bangla => "bangla",
            LanguageMode::English => "english",
            LanguageMode::Banglish => "banglish",
        }
    }
}

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "lowercase")]
pub enum OutputMode {
    #[default]
    Auto,
    Clean,
    Refine,
    Translate,
}

impl OutputMode {
    pub fn as_str(self) -> &'static str {
        match self {
            OutputMode::Auto => "auto",
            OutputMode::Clean => "clean",
            OutputMode::Refine => "refine",
            OutputMode::Translate => "translate",
        }
    }
}

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "lowercase")]
pub enum TargetLanguage {
    Bn,
    #[default]
    En,
}

impl TargetLanguage {
    pub fn as_str(self) -> &'static str {
        match self {
            TargetLanguage::Bn => "bn",
            TargetLanguage::En => "en",
        }
    }
}

#[derive(Serialize, Deserialize, Debug, Clone)]
pub struct VoiceSettings {
    #[serde(default)]
    pub language_mode: LanguageMode,
    #[serde(default)]
    pub output_mode: OutputMode,
    #[serde(default)]
    pub target_language: TargetLanguage,
    #[serde(default)]
    pub tone: TonePreset,
    #[serde(default = "default_relationship")]
    pub relationship: RelationshipType,
    #[serde(default = "default_true")]
    pub enable_context_fix: bool,
    #[serde(default = "default_true")]
    pub auto_correct_before_send: bool,
    #[serde(default = "default_true")]
    pub background_auto_listen: bool,
    #[serde(default = "default_vocab")]
    pub custom_vocabulary: Vec<String>,
    #[serde(default)]
    pub gemini_api_key: String,
}

fn default_relationship() -> RelationshipType {
    RelationshipType::Customer
}

fn default_true() -> bool {
    true
}

fn default_vocab() -> Vec<String> {
    vec![
        "Vellum".into(),
        "Webix Solution".into(),
        "Tanvir".into(),
        "Mirpur 12".into(),
        "Gulshan 2".into(),
        "COD".into(),
        "Pathao".into(),
        "bKash".into(),
    ]
}

impl Default for VoiceSettings {
    fn default() -> Self {
        Self {
            language_mode: LanguageMode::Auto,
            output_mode: OutputMode::Auto,
            target_language: TargetLanguage::En,
            tone: TonePreset::Polite,
            relationship: RelationshipType::Customer,
            enable_context_fix: true,
            auto_correct_before_send: true,
            background_auto_listen: true,
            custom_vocabulary: default_vocab(),
            gemini_api_key: String::new(),
        }
    }
}

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum RouterAction {
    Clean,
    Refine,
    Translate,
    Command,
}

#[derive(Serialize, Deserialize, Debug, Clone)]
pub struct IntentResult {
    pub detected_language: DetectedLanguage,
    pub action: RouterAction,
    pub command: Option<VoiceCommand>,
    pub confidence: f32,
}

#[derive(Serialize, Deserialize, Debug, Clone)]
pub struct PipelineResult {
    pub blocked: bool,
    pub safety: SafetyCheckResult,
    pub language_detect: LanguageDetectResult,
    pub command_check: CommandCheckResult,
    pub intent: IntentResult,
    pub cleaned_text: String,
    pub processed_text: String,
    pub applied_vocab: Vec<String>,
    /// Exact action string for the IME (`COMMIT:<text>`, `REPLACE:<text>`, `CMD:SEND`, `CMD:CLEAR`, `CMD:DELETE_LAST`, `CMD:CANCEL`, `BLOCKED:<reason>`)
    pub ime_action: String,
}

pub struct VoiceWriter {
    pub settings: VoiceSettings,
    pub composing_buffer: String,
    pub recent_context: Vec<String>,
    pub history: Vec<String>,
    pub last_result: Option<PipelineResult>,
}

impl Default for VoiceWriter {
    fn default() -> Self {
        Self::new()
    }
}

impl VoiceWriter {
    pub fn new() -> Self {
        Self {
            settings: VoiceSettings::default(),
            composing_buffer: String::new(),
            recent_context: Vec::new(),
            history: Vec::new(),
            last_result: None,
        }
    }

    pub fn update_settings_json(&mut self, json: &str) -> Result<(), String> {
        let parsed: VoiceSettings = serde_json::from_str(json).map_err(|e| e.to_string())?;
        self.settings = parsed;
        Ok(())
    }

    pub fn settings_json(&self) -> String {
        serde_json::to_string(&self.settings).unwrap_or_else(|_| "{}".into())
    }

    pub fn record_typed_char(&mut self, ch: &str) {
        self.composing_buffer.push_str(ch);
    }

    pub fn record_backspace(&mut self) {
        self.composing_buffer.pop();
    }

    pub fn clear_buffer(&mut self) {
        self.composing_buffer.clear();
    }

    pub fn push_context_message(&mut self, msg: &str) {
        let trimmed = msg.trim();
        if trimmed.is_empty() {
            return;
        }
        self.recent_context.push(trimmed.to_string());
        if self.recent_context.len() > 5 {
            self.recent_context.remove(0);
        }
    }

    pub fn cycle_output_mode(&mut self) -> OutputMode {
        self.settings.output_mode = match self.settings.output_mode {
            OutputMode::Auto => OutputMode::Clean,
            OutputMode::Clean => OutputMode::Refine,
            OutputMode::Refine => OutputMode::Translate,
            OutputMode::Translate => OutputMode::Auto,
        };
        self.settings.output_mode
    }

    pub fn toggle_auto_correct(&mut self) -> bool {
        self.settings.auto_correct_before_send = !self.settings.auto_correct_before_send;
        self.settings.auto_correct_before_send
    }

    /// Runs the full Vellum Voice Writer pipeline offline in pure Rust (zero-latency).
    pub fn process_local(&mut self, transcript: &str, existing_draft: &str) -> PipelineResult {
        let trimmed = transcript.trim();

        // 1. Safety Check (Prompt 9)
        let safety = check_safety(trimmed);
        if !safety.allowed {
            let res = PipelineResult {
                blocked: true,
                ime_action: format!("BLOCKED:{}", safety.reason),
                safety,
                language_detect: detect_language(trimmed),
                command_check: CommandCheckResult {
                    is_command: false,
                    command: None,
                    confidence: 0.0,
                    remainder_text: String::new(),
                },
                intent: IntentResult {
                    detected_language: DetectedLanguage::En,
                    action: RouterAction::Command,
                    command: Some(VoiceCommand::Cancel),
                    confidence: 1.0,
                },
                cleaned_text: String::new(),
                processed_text: String::new(),
                applied_vocab: Vec::new(),
            };
            self.last_result = Some(res.clone());
            return res;
        }

        // 2. Language Detect (Prompt 4) & Command Check (Prompt 5)
        let language_detect = detect_language(trimmed);
        let command_check = check_command(trimmed);

        let mut action = RouterAction::Clean;
        let mut command = None;

        if command_check.is_command {
            if let Some(cmd) = command_check.command {
                command = Some(cmd);
                action = match cmd {
                    VoiceCommand::Send
                    | VoiceCommand::Clear
                    | VoiceCommand::DeleteLast
                    | VoiceCommand::Cancel => RouterAction::Command,
                    VoiceCommand::Refine => RouterAction::Refine,
                    VoiceCommand::TranslateEn | VoiceCommand::TranslateBn => RouterAction::Translate,
                };
            }
        } else if self.settings.output_mode != OutputMode::Auto {
            action = match self.settings.output_mode {
                OutputMode::Auto | OutputMode::Clean => RouterAction::Clean,
                OutputMode::Refine => RouterAction::Refine,
                OutputMode::Translate => RouterAction::Translate,
            };
        }

        let intent = IntentResult {
            detected_language: language_detect.primary,
            action,
            command,
            confidence: if command_check.is_command {
                command_check.confidence
            } else {
                language_detect.confidence
            },
        };

        // Pure non-text voice commands without remainder
        if matches!(
            command,
            Some(VoiceCommand::Clear)
                | Some(VoiceCommand::DeleteLast)
                | Some(VoiceCommand::Cancel)
                | Some(VoiceCommand::Send)
        ) && command_check.remainder_text.is_empty()
        {
            let ime_action = match command.unwrap() {
                VoiceCommand::Send => "CMD:SEND".to_string(),
                VoiceCommand::Clear => "CMD:CLEAR".to_string(),
                VoiceCommand::DeleteLast => "CMD:DELETE_LAST".to_string(),
                VoiceCommand::Cancel => "CMD:CANCEL".to_string(),
                _ => unreachable!(),
            };
            let res = PipelineResult {
                blocked: false,
                safety,
                language_detect,
                command_check,
                intent,
                cleaned_text: String::new(),
                processed_text: String::new(),
                applied_vocab: Vec::new(),
                ime_action,
            };
            self.last_result = Some(res.clone());
            return res;
        }

        let text_to_process = if command_check.is_command && !command_check.remainder_text.is_empty() {
            command_check.remainder_text.as_str()
        } else if matches!(
            command,
            Some(VoiceCommand::Refine) | Some(VoiceCommand::TranslateEn) | Some(VoiceCommand::TranslateBn)
        ) && !existing_draft.trim().is_empty()
        {
            existing_draft.trim()
        } else {
            trimmed
        };

        // 3. Post-Processor Cleanup & Banglish -> Bengali (Prompt 1 & 3)
        let keep_roman = self.settings.language_mode == LanguageMode::Banglish;
        let sub_lang = detect_language(text_to_process).primary;
        let cleaned_text = clean_and_convert(
            text_to_process,
            sub_lang,
            keep_roman,
            &self.settings.custom_vocabulary,
        );

        let mut working = cleaned_text.clone();

        // 4. Context Fix (Prompt 8 lightweight offline resolution)
        if self.settings.enable_context_fix && !self.recent_context.is_empty() {
            working = apply_lightweight_context_fix(&working, &self.recent_context);
        }

        // 5. Tone Refiner (Prompt 2)
        if action == RouterAction::Refine || command == Some(VoiceCommand::Refine) {
            working = refine_tone(
                &working,
                sub_lang,
                self.settings.tone,
                self.settings.relationship,
            );
        }

        // 6. Offline lightweight Banglish->Bn translation when translate_bn is requested
        if command == Some(VoiceCommand::TranslateBn)
            || (action == RouterAction::Translate && self.settings.target_language == TargetLanguage::Bn)
        {
            working = convert_banglish_to_bengali(&working, &self.settings.custom_vocabulary);
        }

        // 7. Vocab Guard (Prompt 7)
        let (final_text, applied_vocab) =
            apply_vocab_guard(&working, &self.settings.custom_vocabulary);

        let ime_action = if command == Some(VoiceCommand::Send) {
            format!("CMD:SEND_TEXT:{}", final_text)
        } else if matches!(
            command,
            Some(VoiceCommand::Refine) | Some(VoiceCommand::TranslateEn) | Some(VoiceCommand::TranslateBn)
        ) && command_check.remainder_text.is_empty()
        {
            format!("REPLACE:{}", final_text)
        } else {
            format!("COMMIT:{}", final_text)
        };

        self.push_context_message(&final_text);
        self.history.insert(0, final_text.clone());
        if self.history.len() > 25 {
            self.history.truncate(25);
        }

        let res = PipelineResult {
            blocked: false,
            safety,
            language_detect,
            command_check,
            intent,
            cleaned_text,
            processed_text: final_text,
            applied_vocab,
            ime_action,
        };
        self.last_result = Some(res.clone());
        res
    }

    /// Merges a parsed Gemini API pipeline response with local Vocab Guard & IME action formatting.
    pub fn apply_gemini_result(
        &mut self,
        transcript: &str,
        g: GeminiPipelineResponse,
    ) -> PipelineResult {
        if !g.allowed {
            let safety = SafetyCheckResult {
                allowed: false,
                category: SafetyCategory::Illegal,
                reason: format!("Blocked ({})", g.safety_category),
            };
            let res = PipelineResult {
                blocked: true,
                ime_action: format!("BLOCKED:{}", safety.reason),
                safety,
                language_detect: detect_language(transcript),
                command_check: check_command(transcript),
                intent: IntentResult {
                    detected_language: DetectedLanguage::En,
                    action: RouterAction::Command,
                    command: Some(VoiceCommand::Cancel),
                    confidence: 1.0,
                },
                cleaned_text: String::new(),
                processed_text: String::new(),
                applied_vocab: Vec::new(),
            };
            self.last_result = Some(res.clone());
            return res;
        }

        let detected_language = match g.detected_language.as_str() {
            "bn" => DetectedLanguage::Bn,
            "banglish" => DetectedLanguage::Banglish,
            _ => DetectedLanguage::En,
        };

        let command = g.command.as_deref().and_then(|c| match c {
            "send" => Some(VoiceCommand::Send),
            "clear" => Some(VoiceCommand::Clear),
            "delete_last" => Some(VoiceCommand::DeleteLast),
            "cancel" => Some(VoiceCommand::Cancel),
            "refine" => Some(VoiceCommand::Refine),
            "translate_en" => Some(VoiceCommand::TranslateEn),
            "translate_bn" => Some(VoiceCommand::TranslateBn),
            _ => None,
        });

        let action = match g.action.as_str() {
            "refine" => RouterAction::Refine,
            "translate" => RouterAction::Translate,
            "command" => RouterAction::Command,
            _ => RouterAction::Clean,
        };

        let (guarded_text, applied_vocab) =
            apply_vocab_guard(&g.final_text, &self.settings.custom_vocabulary);

        let remainder = g.remainder_text.unwrap_or_default();
        let ime_action = match command {
            Some(VoiceCommand::Clear) => "CMD:CLEAR".into(),
            Some(VoiceCommand::DeleteLast) => "CMD:DELETE_LAST".into(),
            Some(VoiceCommand::Cancel) => "CMD:CANCEL".into(),
            Some(VoiceCommand::Send) if remainder.trim().is_empty() && guarded_text.trim().is_empty() => {
                "CMD:SEND".into()
            }
            Some(VoiceCommand::Send) => format!("CMD:SEND_TEXT:{}", guarded_text),
            Some(VoiceCommand::Refine)
            | Some(VoiceCommand::TranslateEn)
            | Some(VoiceCommand::TranslateBn)
                if remainder.trim().is_empty() =>
            {
                format!("REPLACE:{}", guarded_text)
            }
            _ => format!("COMMIT:{}", guarded_text),
        };

        if !guarded_text.trim().is_empty() {
            self.push_context_message(&guarded_text);
            self.history.insert(0, guarded_text.clone());
            if self.history.len() > 25 {
                self.history.truncate(25);
            }
        }

        let res = PipelineResult {
            blocked: false,
            safety: SafetyCheckResult {
                allowed: true,
                category: SafetyCategory::None,
                reason: String::new(),
            },
            language_detect: detect_language(transcript),
            command_check: CommandCheckResult {
                is_command: command.is_some(),
                command,
                confidence: g.confidence,
                remainder_text: remainder,
            },
            intent: IntentResult {
                detected_language,
                action,
                command,
                confidence: g.confidence,
            },
            cleaned_text: g.cleaned_text,
            processed_text: guarded_text,
            applied_vocab,
            ime_action,
        };
        self.last_result = Some(res.clone());
        res
    }
}

fn apply_lightweight_context_fix(text: &str, recent_context: &[String]) -> String {
    let mut out = text.to_string();
    let ctx_joined = recent_context.join(" ").to_lowercase();
    if ctx_joined.contains("meeting") && out.contains("হ্যাঁ কাল") {
        out = out.replace("হ্যাঁ কাল", "হ্যাঁ, কাল");
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn full_offline_pipeline_processes_banglish_and_vocab() {
        let mut vw = VoiceWriter::new();
        vw.settings.output_mode = OutputMode::Refine;
        vw.settings.relationship = RelationshipType::Customer;

        let res = vw.process_local("bhai parcel ta kal pathay dimu, tanbir ke dio", "");
        assert!(!res.blocked);
        assert_eq!(res.intent.detected_language, DetectedLanguage::Banglish);
        assert!(res.processed_text.contains("Tanvir"));
        assert!(res.processed_text.contains("আগামীকাল পাঠিয়ে দেওয়া হবে"));
        assert!(res.ime_action.starts_with("COMMIT:"));
    }

    #[test]
    fn hybrid_command_send_returns_send_text_action() {
        let mut vw = VoiceWriter::new();
        let res = vw.process_local("send koro ami asbo", "");
        assert_eq!(res.intent.command, Some(VoiceCommand::Send));
        assert!(res.ime_action.starts_with("CMD:SEND_TEXT:"));
        assert!(res.processed_text.contains("আমি আসব"));
    }
}
