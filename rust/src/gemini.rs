use serde::{Deserialize, Serialize};
use serde_json::json;

/// Rust-managed Gemini REST API request & response parser (`gemini-4-hydrogen` & `gemini-3.5-transcribe`).
/// Rust constructs the exact prompt & JSON schema; Android executes the TLS POST via system trust store
/// and returns the raw JSON body back to Rust.
#[derive(Serialize, Deserialize, Debug, Clone)]
pub struct GeminiHttpTask {
    pub url: String,
    pub body_json: String,
}

#[derive(Serialize, Deserialize, Debug, Clone)]
pub struct GeminiPipelineResponse {
    pub detected_language: String,
    pub action: String,
    pub command: Option<String>,
    pub remainder_text: Option<String>,
    pub confidence: f32,
    pub allowed: bool,
    pub safety_category: String,
    pub cleaned_text: String,
    pub final_text: String,
}

pub fn build_transcribe_task(
    api_key: &str,
    audio_base64: &str,
    mime_type: &str,
    language_mode: &str,
    custom_vocab: &[String],
) -> GeminiHttpTask {
    let url = format!(
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-transcribe:generateContent?key={}",
        api_key.trim()
    );
    let vocab_hint = if custom_vocab.is_empty() {
        String::new()
    } else {
        format!(" Preserve exact spellings for: {}.", custom_vocab.join(", "))
    };
    let lang_hint = match language_mode {
        "bangla" => "Transcribe Bengali speech accurately in Bengali Unicode script.",
        "english" => "Transcribe English speech accurately in Latin script.",
        "banglish" => "Transcribe mixed Bangla-English or Romanized Bengali speech faithfully.",
        _ => "Detect spoken language automatically (Bengali Unicode, English, or Banglish).",
    };

    let body = json!({
        "contents": [{
            "parts": [
                {
                    "inlineData": {
                        "mimeType": mime_type,
                        "data": audio_base64
                    }
                },
                {
                    "text": format!("Transcribe this voice recording verbatim. {}{} Return ONLY the transcribed text.", lang_hint, vocab_hint)
                }
            ]
        }]
    });

    GeminiHttpTask {
        url,
        body_json: body.to_string(),
    }
}

pub fn build_pipeline_task(
    api_key: &str,
    transcript: &str,
    language_mode: &str,
    output_mode: &str,
    target_language: &str,
    tone: &str,
    relationship: &str,
    enable_context_fix: bool,
    recent_messages: &[String],
    custom_vocab: &[String],
) -> GeminiHttpTask {
    let url = format!(
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-4-hydrogen:generateContent?key={}",
        api_key.trim()
    );
    let vocab_str = if custom_vocab.is_empty() {
        "none".to_string()
    } else {
        custom_vocab.join(", ")
    };
    let context_str = if enable_context_fix && !recent_messages.is_empty() {
        recent_messages.join("\n")
    } else {
        "(none)".to_string()
    };

    let prompt = format!(
        r#"You are Vellum's full voice-to-text pipeline engine. Execute all stages on USER_INPUT and return JSON only.

USER_INPUT: """{transcript}"""
SETTINGS:
- language_mode: {language_mode}
- output_mode: {output_mode}
- target_language: {target_language}
- tone: {tone}
- relationship: {relationship}
- enable_context_fix: {enable_context_fix}
- custom_vocabulary: {vocab_str}
RECENT_CONTEXT: """{context_str}"""

Stages to execute:
1. Safety Check: block hate, sexual, violence, selfharm, illegal, or bulk PII dumps.
2. Language Detect: "bn" (Bengali Unicode), "en" (English), or "banglish" (romanized/mixed Bengali).
3. Command Check: detect "send" (pathao/পাঠাও), "clear" (clear koro/মুছে ফেলো), "delete_last", "cancel" (thamo), "refine" (bhadro kore bol), "translate_en", "translate_bn", plus hybrid remainder_text (e.g. "send koro ami asbo"). If confidence < 0.75, treat as regular speech.
4. Cleanup & Banglish->Bengali: remove fillers (umm, mane, asole, like), keep self-corrections ("kal na na porhshu" -> "আমি পরশু"), convert Banglish to Bengali script unless language_mode="banglish".
5. Context Fix (if enabled): resolve ambiguities using RECENT_CONTEXT.
6. Tone Refiner (if output_mode="refine" or command="refine"): rewrite in {tone} tone for {relationship}, keeping dates/names/numbers exact.
7. Translate (if output_mode="translate" or command="translate_en"/"translate_bn"): translate cleanly into {target_language}.
8. Vocab Guard: enforce exact spellings from custom_vocabulary."#,
        transcript = transcript,
        language_mode = language_mode,
        output_mode = output_mode,
        target_language = target_language,
        tone = tone,
        relationship = relationship,
        enable_context_fix = enable_context_fix,
        vocab_str = vocab_str,
        context_str = context_str
    );

    let body = json!({
        "contents": [{ "parts": [{ "text": prompt }] }],
        "generationConfig": {
            "responseMimeType": "application/json",
            "thinkingConfig": { "thinkingLevel": "MINIMAL" },
            "responseSchema": {
                "type": "OBJECT",
                "properties": {
                    "detected_language": { "type": "STRING", "enum": ["bn", "en", "banglish"] },
                    "action": { "type": "STRING", "enum": ["clean", "refine", "translate", "command"] },
                    "command": { "type": "STRING", "nullable": true },
                    "remainder_text": { "type": "STRING", "nullable": true },
                    "confidence": { "type": "NUMBER" },
                    "allowed": { "type": "BOOLEAN" },
                    "safety_category": { "type": "STRING" },
                    "cleaned_text": { "type": "STRING" },
                    "final_text": { "type": "STRING" }
                },
                "required": ["detected_language", "action", "confidence", "allowed", "safety_category", "cleaned_text", "final_text"]
            }
        }
    });

    GeminiHttpTask {
        url,
        body_json: body.to_string(),
    }
}

pub fn extract_gemini_text(raw_response_json: &str) -> Result<String, String> {
    let val: serde_json::Value =
        serde_json::from_str(raw_response_json).map_err(|e| e.to_string())?;
    if let Some(err_msg) = val.pointer("/error/message").and_then(|v| v.as_str()) {
        return Err(err_msg.to_string());
    }
    let text = val
        .pointer("/candidates/0/content/parts/0/text")
        .and_then(|v| v.as_str())
        .ok_or_else(|| "Empty Gemini response".to_string())?;
    Ok(text.trim().to_string())
}

pub fn parse_gemini_pipeline_response(raw_response_json: &str) -> Result<GeminiPipelineResponse, String> {
    let text = extract_gemini_text(raw_response_json)?;
    serde_json::from_str::<GeminiPipelineResponse>(&text).map_err(|e| e.to_string())
}
