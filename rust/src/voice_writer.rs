use serde::{Deserialize, Serialize};

use crate::autocorrect::{polish, PolishOpts};
use crate::banglish::{clean_text, convert_banglish_to_bengali, CleanOpts};
use crate::romanize::{fold_nukta, romanize};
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
    /// "system" = Android SpeechRecognizer, "cloud" = record audio and transcribe with Gemini.
    #[serde(default = "default_stt")]
    pub stt_engine: String,
    #[serde(default = "default_text_model")]
    pub gemini_model: String,
    #[serde(default = "default_transcribe_model")]
    pub transcribe_model: String,
    /// Let Gemini double-check every dictated sentence (when an API key is set).
    #[serde(default = "default_true")]
    pub cloud_fix: bool,
    /// Use Gemini speech-to-text for Bangla / Banglish dictation when a key is set (more accurate).
    #[serde(default = "default_true")]
    pub bangla_cloud: bool,
    #[serde(default = "default_true")]
    pub soft_fillers: bool,
    #[serde(default = "default_true")]
    pub spoken_punctuation: bool,
    #[serde(default = "default_true")]
    pub auto_punctuation: bool,
    #[serde(default = "default_true")]
    pub auto_commas: bool,
    #[serde(default = "default_true")]
    pub auto_capitalize: bool,
    #[serde(default = "default_true")]
    pub fix_typos: bool,
    #[serde(default = "default_true")]
    pub bangla_digits: bool,
    #[serde(default = "default_true")]
    pub voice_commands: bool,
    #[serde(default = "default_true")]
    pub safety_filter: bool,
    /// Convert typed Roman Banglish to Bangla when auto-correcting a typed line.
    #[serde(default)]
    pub convert_typed_banglish: bool,
    #[serde(default = "default_silence")]
    pub silence_ms: u32,
    #[serde(default)]
    pub continuous_dictation: bool,
    #[serde(default)]
    pub prefer_offline: bool,
}

fn default_stt() -> String {
    "system".into()
}
fn default_text_model() -> String {
    "gemini-3.5-flash-lite".into()
}
fn default_transcribe_model() -> String {
    "gemini-3.5-transcribe".into()
}
fn default_silence() -> u32 {
    1400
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
            stt_engine: default_stt(),
            gemini_model: default_text_model(),
            transcribe_model: default_transcribe_model(),
            cloud_fix: true,
            bangla_cloud: true,
            soft_fillers: true,
            spoken_punctuation: true,
            auto_punctuation: true,
            auto_commas: true,
            auto_capitalize: true,
            fix_typos: true,
            bangla_digits: true,
            voice_commands: true,
            safety_filter: true,
            convert_typed_banglish: false,
            silence_ms: default_silence(),
            continuous_dictation: false,
            prefer_offline: false,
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

    pub fn polish_opts(&self) -> PolishOpts {
        PolishOpts {
            punctuation: self.settings.auto_punctuation,
            commas: self.settings.auto_commas,
            capitalize: self.settings.auto_capitalize,
            typos: self.settings.fix_typos,
            bangla_digits: self.settings.bangla_digits,
        }
    }

    /// Auto-correct a line the user typed (any language): spacing, capitals, typos, commas,
    /// dari / full stop / question mark. Optionally converts Roman Banglish to Bangla.
    pub fn correct_typed_line(&self, line: &str, finalize: bool) -> String {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            return String::new();
        }
        let mut text = trimmed.to_string();
        if self.settings.convert_typed_banglish {
            let lang = detect_language(&text).primary;
            if lang == DetectedLanguage::Banglish {
                text = convert_banglish_to_bengali(&text, &self.settings.custom_vocabulary);
            }
        }
        // while the user may still be typing (soft pass) never add closing punctuation
        let mut opts = self.polish_opts();
        if !finalize {
            opts.punctuation = false;
        }
        let polished = polish(&text, &opts);
        let (guarded, _) = apply_vocab_guard(&polished, &self.settings.custom_vocabulary);
        guarded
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
        let safety = if self.settings.safety_filter {
            check_safety(trimmed)
        } else {
            SafetyCheckResult { allowed: true, category: SafetyCategory::None, reason: String::new() }
        };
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
        let command_check = if self.settings.voice_commands {
            check_command(trimmed)
        } else {
            CommandCheckResult { is_command: false, command: None, confidence: 0.0, remainder_text: String::new() }
        };

        let mut action = RouterAction::Clean;
        let mut command = None;

        if command_check.is_command {
            if let Some(cmd) = command_check.command {
                command = Some(cmd);
                action = match cmd {
                    VoiceCommand::Send
                    | VoiceCommand::Clear
                    | VoiceCommand::DeleteLast
                    | VoiceCommand::NewLine
                    | VoiceCommand::Undo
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
                | Some(VoiceCommand::NewLine)
                | Some(VoiceCommand::Undo)
                | Some(VoiceCommand::Send)
        ) && command_check.remainder_text.is_empty()
        {
            let ime_action = match command.unwrap() {
                VoiceCommand::Send => "CMD:SEND".to_string(),
                VoiceCommand::Clear => "CMD:CLEAR".to_string(),
                VoiceCommand::DeleteLast => "CMD:DELETE_LAST".to_string(),
                VoiceCommand::Cancel => "CMD:CANCEL".to_string(),
                VoiceCommand::NewLine => "CMD:NEWLINE".to_string(),
                VoiceCommand::Undo => "CMD:UNDO".to_string(),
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
        // The user's language mode decides what happens; Auto detects per utterance.
        let keep_roman = self.settings.language_mode == LanguageMode::Banglish;
        let sub_lang = match self.settings.language_mode {
            LanguageMode::English => DetectedLanguage::En,
            LanguageMode::Bangla => DetectedLanguage::Bn,
            LanguageMode::Banglish => DetectedLanguage::Banglish,
            LanguageMode::Auto => detect_language(text_to_process).primary,
        };
        let clean_opts = CleanOpts {
            soft_fillers: self.settings.soft_fillers,
            spoken_punct: self.settings.spoken_punctuation,
            dedupe: true,
        };
        let mut cleaned = clean_text(
            text_to_process,
            sub_lang,
            keep_roman,
            &self.settings.custom_vocabulary,
            &clean_opts,
        );
        // Banglish mode: the recognizer may still return Bangla script -> write it in Roman.
        if keep_roman && cleaned.chars().any(|c| ('\u{0980}'..='\u{09FF}').contains(&c)) {
            cleaned = romanize(&cleaned);
        }
        if cleaned.chars().any(|c| ('\u{0980}'..='\u{09FF}').contains(&c)) {
            cleaned = crate::bangla_fix::normalize_bangla(&cleaned);
        }
        let cleaned_text = polish(&cleaned, &self.polish_opts());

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

        if !self.settings.bangla_digits {
            working = to_ascii_digits(&fold_nukta(&working));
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
            "new_line" | "newline" => Some(VoiceCommand::NewLine),
            "undo" => Some(VoiceCommand::Undo),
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
            Some(VoiceCommand::NewLine) => "CMD:NEWLINE".into(),
            Some(VoiceCommand::Undo) => "CMD:UNDO".into(),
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

pub fn to_ascii_digits(s: &str) -> String {
    s.chars()
        .map(|c| match c {
            '\u{09E6}'..='\u{09EF}' => char::from_u32('0' as u32 + (c as u32 - 0x09E6)).unwrap_or(c),
            _ => c,
        })
        .collect()
}

/// Scores one speech-recognition hypothesis (higher is better). `confidence` is the recognizer's
/// own score (0..1) or a negative number when unknown.
pub fn score_candidate(text: &str, mode: LanguageMode, confidence: f32, vocab: &[String]) -> f32 {
    let t = text.trim();
    if t.is_empty() {
        return -1.0;
    }
    let mut bn = 0usize;
    let mut lat = 0usize;
    for c in t.chars() {
        if ('\u{0980}'..='\u{09FF}').contains(&c) {
            bn += 1;
        } else if c.is_ascii_alphabetic() {
            lat += 1;
        }
    }
    let letters = (bn + lat).max(1) as f32;
    let (bn_r, lat_r) = (bn as f32 / letters, lat as f32 / letters);
    let script = match mode {
        LanguageMode::Bangla => bn_r * 0.25,
        LanguageMode::English => lat_r * 0.25,
        LanguageMode::Banglish => lat_r * 0.2,
        LanguageMode::Auto => 0.12 + (bn_r.max(lat_r)) * 0.08,
    };
    let words: Vec<String> = t
        .split(|c: char| !c.is_alphanumeric() && !('\u{0980}'..='\u{09FF}').contains(&c))
        .filter(|w| !w.is_empty())
        .map(|w| w.to_lowercase())
        .collect();
    let n = words.len().max(1) as f32;
    let known = words
        .iter()
        .filter(|w| {
            crate::lexicon::is_english_word(w)
                || crate::lexicon::lookup_banglish(w).is_some()
                || crate::lexicon::bangla_known_words().contains(w.as_str())
                || vocab.iter().any(|v| v.to_lowercase() == **w)
        })
        .count() as f32;
    let lex = (known / n) * 0.25;
    let singles = words.iter().filter(|w| w.chars().count() == 1).count() as f32 / n;
    let mut repeats = 0usize;
    for pair in words.windows(2) {
        if pair[0] == pair[1] {
            repeats += 1;
        }
    }
    let penalty = singles * 0.2 + (repeats as f32 / n) * 0.2;
    let conf = if confidence >= 0.0 { confidence * 0.45 } else { 0.22 };
    conf + script + lex - penalty + (t.chars().count() as f32 / 400.0).min(0.05)
}

/// Index of the best hypothesis.
pub fn pick_best_candidate(cands: &[(String, f32)], mode: LanguageMode, vocab: &[String]) -> usize {
    let mut best = 0usize;
    let mut best_score = f32::MIN;
    for (i, (text, conf)) in cands.iter().enumerate() {
        // the recognizer's first hypothesis gets a small head start
        let sc = score_candidate(text, mode, *conf, vocab) + if i == 0 { 0.03 } else { 0.0 };
        if sc > best_score {
            best_score = sc;
            best = i;
        }
    }
    best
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

    #[test]
    fn plain_sentence_is_not_swallowed_as_command() {
        let mut vw = VoiceWriter::new();
        let res = vw.process_local("send me the file tomorrow", "");
        assert!(res.ime_action.starts_with("COMMIT:"), "{}", res.ime_action);
        assert!(res.processed_text.starts_with("Send me the file tomorrow"));
    }

    #[test]
    fn typed_lines_are_corrected_in_every_language() {
        let vw = VoiceWriter::new();
        assert_eq!(vw.correct_typed_line("i dont know what to do", true), "I don't know what to do.");
        assert_eq!(vw.correct_typed_line("আপনি কেমন আছেন", true), "আপনি কেমন আছেন?");
        assert_eq!(vw.correct_typed_line("আমি কাল যাব", true), "আমি কাল যাব।");
        // soft pass (user may keep typing): no closing punctuation yet
        assert_eq!(vw.correct_typed_line("i dont know", false), "I don't know");
    }

    #[test]
    fn english_mode_never_converts() {
        let mut vw = VoiceWriter::new();
        vw.settings.language_mode = LanguageMode::English;
        let res = vw.process_local("kal ami ashbo", "");
        assert_eq!(res.processed_text, "Kal ami ashbo.");
    }

    #[test]
    fn banglish_mode_romanizes_bangla_script() {
        let mut vw = VoiceWriter::new();
        vw.settings.language_mode = LanguageMode::Banglish;
        let res = vw.process_local("আমি কাল অফিসে যাব", "");
        assert!(res.processed_text.starts_with("Ami kal ofise"), "{}", res.processed_text);
    }

    #[test]
    fn candidate_picker_prefers_matching_script_and_known_words() {
        let c = vec![
            ("আমি কাল অফিসে যাব".to_string(), 0.6),
            ("a m i k a l".to_string(), 0.7),
        ];
        assert_eq!(pick_best_candidate(&c, LanguageMode::Bangla, &[]), 0);
    }
}
