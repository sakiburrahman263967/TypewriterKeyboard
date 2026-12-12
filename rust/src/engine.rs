use crate::banglish::convert_banglish_to_bengali;
use crate::gemini::{
    build_pipeline_task, build_transcribe_fallback_task, build_transcribe_task,
    parse_gemini_pipeline_response,
};
use crate::voice_writer::{OutputMode, VoiceWriter};
use serde::Deserialize;
use std::collections::HashMap;

#[derive(Deserialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "lowercase")]
pub enum Kind {
    #[default]
    Char,
    Shift,
    Del,
    Enter,
    Space,
    Layer,
    Lang,
    Gap,
}

impl Kind {
    pub fn code(self) -> i32 {
        match self {
            Kind::Char => 0,
            Kind::Shift => 1,
            Kind::Del => 2,
            Kind::Enter => 3,
            Kind::Space => 4,
            Kind::Layer => 5,
            Kind::Lang => 6,
            Kind::Gap => 7,
        }
    }
}

fn one() -> f32 {
    1.0
}

#[derive(Deserialize, Debug, Clone)]
pub struct KeyDef {
    #[serde(default)]
    pub kind: Kind,
    /// Text drawn on the key cap (and committed, unless `out` is set).
    #[serde(default)]
    pub label: String,
    /// Label shown while shift is on (defaults to the uppercased label).
    #[serde(default)]
    pub shift: Option<String>,
    /// Text committed when pressed (defaults to `label`).
    #[serde(default)]
    pub out: Option<String>,
    /// Text committed when pressed with shift (defaults to `shift`).
    #[serde(default)]
    pub shift_out: Option<String>,
    /// For `layer` keys: the layer to toggle to.
    #[serde(default)]
    pub target: Option<String>,
    /// Relative width.
    #[serde(default = "one")]
    pub w: f32,
    /// Red accent key.
    #[serde(default)]
    pub accent: bool,
    /// Small legend shown on the key (e.g. the Bangla sound of a Banglish key).
    #[serde(default)]
    pub hint: Option<String>,
    /// Same, while shift is active.
    #[serde(default)]
    pub shift_hint: Option<String>,
}

#[derive(Deserialize, Debug, Clone)]
pub struct Layout {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub short: String,
    /// Roman letters are converted to Bangla while typing (Banglish / phonetic layout).
    #[serde(default)]
    pub phonetic: bool,
    /// The first row of the base layer is a digit row that the user may hide.
    #[serde(default)]
    pub number_row: bool,
    pub layers: HashMap<String, Vec<Vec<KeyDef>>>,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Shift {
    Off,
    Once,
    Locked,
}

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Rect {
    pub x: f32,
    pub y: f32,
    pub w: f32,
    pub h: f32,
}

pub struct Engine {
    layouts: Vec<Layout>,
    cur: usize,
    layer: String,
    shift: Shift,
    last_shift_ms: i64,
    keys: Vec<KeyDef>,
    rects: Vec<Rect>,
    rows: Vec<usize>,
    row_bounds: Vec<(f32, f32)>,
    width: f32,
    height: f32,
    top: f32,
    pad: f32,
    show_number_row: bool,
    skipped_layouts: Vec<String>,
    pub voice: VoiceWriter,
}

impl Default for Engine {
    fn default() -> Self {
        Self::new()
    }
}

impl Engine {
    pub fn new() -> Self {
        Engine {
            layouts: Vec::new(),
            cur: 0,
            layer: "base".to_string(),
            shift: Shift::Off,
            last_shift_ms: -10_000,
            keys: Vec::new(),
            rects: Vec::new(),
            rows: Vec::new(),
            row_bounds: Vec::new(),
            width: 0.0,
            height: 0.0,
            top: 0.0,
            pad: 0.0,
            show_number_row: true,
            skipped_layouts: Vec::new(),
            voice: VoiceWriter::new(),
        }
    }

    /// Parse and register a layout. A layout with an existing id replaces it.
    /// Returns the layout index.
    pub fn add_layout(&mut self, json: &str) -> Result<usize, String> {
        let l: Layout = serde_json::from_str(json).map_err(|e| e.to_string())?;
        if !l.layers.contains_key("base") {
            return Err("layout needs a \"base\" layer".into());
        }
        for rows in l.layers.values() {
            if rows.is_empty() || rows.iter().any(|r| r.is_empty()) {
                return Err("layers must not contain empty rows".into());
            }
        }
        let idx = match self.layouts.iter().position(|x| x.id == l.id) {
            Some(i) => {
                self.layouts[i] = l;
                i
            }
            None => {
                self.layouts.push(l);
                self.layouts.len() - 1
            }
        };
        self.rebuild();
        Ok(idx)
    }

    pub fn layout_count(&self) -> usize {
        self.layouts.len()
    }

    pub fn current_index(&self) -> usize {
        self.cur
    }

    pub fn layout_id(&self) -> String {
        self.layouts.get(self.cur).map(|l| l.id.clone()).unwrap_or_default()
    }

    pub fn layout_is_phonetic(&self) -> bool {
        self.layouts.get(self.cur).map(|l| l.phonetic).unwrap_or(false)
    }

    /// JSON array of `{id,name,short,phonetic}` for every loaded layout.
    pub fn layouts_json(&self) -> String {
        let v: Vec<serde_json::Value> = self
            .layouts
            .iter()
            .map(|l| serde_json::json!({"id": l.id, "name": l.name, "short": l.short, "phonetic": l.phonetic}))
            .collect();
        serde_json::to_string(&v).unwrap_or_else(|_| "[]".into())
    }

    /// Rows of the base layer as they are drawn (number row hidden when the user turned it off).
    pub fn base_row_count(&self) -> usize {
        let l = match self.layouts.get(self.cur) {
            Some(l) => l,
            None => return 5,
        };
        let n = l.layers.get("base").map(|r| r.len()).unwrap_or(5);
        if l.number_row && !self.show_number_row && n > 1 {
            n - 1
        } else {
            n.max(1)
        }
    }

    pub fn set_show_number_row(&mut self, show: bool) {
        if self.show_number_row != show {
            self.show_number_row = show;
            self.rebuild();
        }
    }

    pub fn layout_name(&self) -> String {
        self.layouts
            .get(self.cur)
            .map(|l| l.name.clone())
            .unwrap_or_default()
    }

    pub fn set_layout(&mut self, i: usize) {
        if i < self.layouts.len() {
            self.cur = i;
            self.layer = "base".to_string();
            self.shift = Shift::Off;
            self.rebuild();
        }
    }

    /// Layouts (by id) that the language key skips. The current layout is never skipped.
    pub fn set_skipped_layouts(&mut self, ids: Vec<String>) {
        self.skipped_layouts = ids;
    }

    fn next_layout(&mut self) {
        let total = self.layouts.len();
        if total == 0 {
            return;
        }
        for step in 1..=total {
            let n = (self.cur + step) % total;
            if n == self.cur || !self.skipped_layouts.contains(&self.layouts[n].id) {
                self.set_layout(n);
                return;
            }
        }
    }

    pub fn resize(&mut self, width: f32, height: f32, top: f32, pad: f32) -> Vec<f32> {
        self.width = width;
        self.height = height;
        self.top = top;
        self.pad = pad;
        self.rebuild();
        self.rects_flat()
    }

    fn rebuild(&mut self) {
        self.keys.clear();
        self.rects.clear();
        self.rows.clear();
        self.row_bounds.clear();
        if self.layouts.is_empty() {
            return;
        }
        let rows: Vec<Vec<KeyDef>> = {
            let l = &self.layouts[self.cur];
            let mut rows = l
                .layers
                .get(&self.layer)
                .or_else(|| l.layers.get("base"))
                .cloned()
                .unwrap_or_default();
            if l.number_row && !self.show_number_row && self.layer == "base" && rows.len() > 1 {
                rows.remove(0);
            }
            rows
        };
        let n = rows.len().max(1) as f32;
        let area_h = (self.height - self.top - self.pad).max(1.0);
        let rh = area_h / n;
        for (ri, row) in rows.iter().enumerate() {
            let y = self.top + rh * ri as f32;
            self.row_bounds.push((y, y + rh));
            let total: f32 = row.iter().map(|k| k.w.max(0.01)).sum::<f32>().max(0.01);
            let unit = (self.width - 2.0 * self.pad).max(1.0) / total;
            let mut x = self.pad;
            for k in row {
                let w = k.w.max(0.01) * unit;
                self.rects.push(Rect { x, y, w, h: rh });
                self.keys.push(k.clone());
                self.rows.push(ri);
                x += w;
            }
        }
    }

    pub fn rects_flat(&self) -> Vec<f32> {
        let mut v = Vec::with_capacity(self.rects.len() * 4);
        for r in &self.rects {
            v.extend_from_slice(&[r.x, r.y, r.w, r.h]);
        }
        v
    }

    pub fn labels(&self) -> Vec<String> {
        let shifted = self.shift != Shift::Off;
        let n = self.layouts.len();
        self.keys
            .iter()
            .map(|k| match k.kind {
                Kind::Char => {
                    if shifted {
                        k.shift.clone().unwrap_or_else(|| k.label.to_uppercase())
                    } else {
                        k.label.clone()
                    }
                }
                Kind::Shift => {
                    if !k.label.is_empty() {
                        k.label.clone()
                    } else if self.shift == Shift::Locked {
                        "\u{21EA}".to_string()
                    } else {
                        "\u{21E7}".to_string()
                    }
                }
                Kind::Del => {
                    if k.label.is_empty() {
                        "\u{232B}".to_string()
                    } else {
                        k.label.clone()
                    }
                }
                Kind::Enter => {
                    if k.label.is_empty() {
                        "\u{23CE}".to_string()
                    } else {
                        k.label.clone()
                    }
                }
                Kind::Lang => {
                    if n == 0 {
                        k.label.clone()
                    } else {
                        let l = &self.layouts[self.cur.min(n - 1)];
                        if l.short.is_empty() {
                            l.name.chars().take(2).collect()
                        } else {
                            l.short.clone()
                        }
                    }
                }
                Kind::Layer => k.label.clone(),
                Kind::Space => self
                    .layouts
                    .get(self.cur)
                    .map(|l| l.name.clone())
                    .unwrap_or_default(),
                Kind::Gap => String::new(),
            })
            .collect()
    }

    /// Small secondary legend per key (e.g. "!" above "1"). Empty when a key has
    /// no distinct shifted symbol, or while shift is active.
    pub fn sub_labels(&self) -> Vec<String> {
        let shifted = self.shift != Shift::Off;
        self.keys
            .iter()
            .map(|k| {
                if k.kind != Kind::Char {
                    return String::new();
                }
                if shifted {
                    return k.shift_hint.clone().unwrap_or_default();
                }
                if let Some(h) = &k.hint {
                    return h.clone();
                }
                if let Some(s) = &k.shift {
                    if *s != k.label.to_uppercase() {
                        return s.clone();
                    }
                }
                String::new()
            })
            .collect()
    }

    pub fn kinds(&self) -> Vec<i32> {
        self.keys
            .iter()
            .map(|k| k.kind.code() | if k.accent { 0x100 } else { 0 })
            .collect()
    }

    pub fn shift_code(&self) -> i32 {
        match self.shift {
            Shift::Off => 0,
            Shift::Once => 1,
            Shift::Locked => 2,
        }
    }

    /// Index of the key under (x, y), or -1. Forgiving: inside a row the nearest
    /// key wins, so there are no dead zones between caps.
    pub fn hit_test(&self, x: f32, y: f32) -> i32 {
        if self.keys.is_empty() || y < self.top {
            return -1;
        }
        let mut row = self.row_bounds.len() - 1;
        for (i, (a, b)) in self.row_bounds.iter().enumerate() {
            if y >= *a && y < *b {
                row = i;
                break;
            }
        }
        let mut best = -1;
        let mut best_d = f32::MAX;
        for (i, r) in self.rects.iter().enumerate() {
            if self.rows[i] != row || self.keys[i].kind == Kind::Gap {
                continue;
            }
            if x >= r.x && x < r.x + r.w {
                return i as i32;
            }
            let d = (x - (r.x + r.w / 2.0)).abs();
            if d < best_d {
                best_d = d;
                best = i as i32;
            }
        }
        best
    }

    /// Press a key. Returns an action string for the Kotlin side:
    /// `T:<text>`, `DEL`, `ENTER`, `SPACE`, `SHIFT`, `LAYER`, `LANG`, `NONE`.
    pub fn press(&mut self, idx: i32, now_ms: i64) -> String {
        if idx < 0 || idx as usize >= self.keys.len() {
            return "NONE".into();
        }
        let k = self.keys[idx as usize].clone();
        match k.kind {
            Kind::Char => {
                let text = if self.shift != Shift::Off {
                    k.shift_out
                        .clone()
                        .or_else(|| k.shift.clone())
                        .unwrap_or_else(|| k.label.to_uppercase())
                } else {
                    k.out.clone().unwrap_or_else(|| k.label.clone())
                };
                if self.shift == Shift::Once {
                    self.shift = Shift::Off;
                }
                self.voice.record_typed_char(&text);
                format!("T:{}", text)
            }
            Kind::Shift => {
                self.shift = match self.shift {
                    Shift::Off => Shift::Once,
                    Shift::Once if now_ms - self.last_shift_ms < 350 => Shift::Locked,
                    _ => Shift::Off,
                };
                self.last_shift_ms = now_ms;
                "SHIFT".into()
            }
            Kind::Del => {
                self.voice.record_backspace();
                "DEL".into()
            }
            Kind::Enter => {
                self.voice.clear_buffer();
                "ENTER".into()
            }
            Kind::Space => {
                self.voice.record_typed_char(" ");
                "SPACE".into()
            }
            Kind::Layer => {
                let t = k.target.clone().unwrap_or_else(|| "symbols".to_string());
                self.layer = if self.layer == t { "base".to_string() } else { t };
                self.shift = Shift::Off;
                self.rebuild();
                "LAYER".into()
            }
            Kind::Lang => {
                self.next_layout();
                "LANG".into()
            }
            Kind::Gap => "NONE".into(),
        }
    }

    /// Human readable label for the toolbar chip.
    pub fn voice_mode_label(&self) -> String {
        match self.voice.settings.output_mode {
            OutputMode::Auto => "Auto-fix".to_string(),
            OutputMode::Clean => "Clean".to_string(),
            OutputMode::Refine => "Polish".to_string(),
            OutputMode::Translate => {
                if self.voice.settings.target_language.as_str() == "bn" {
                    "To Bangla".to_string()
                } else {
                    "To English".to_string()
                }
            }
        }
    }

    pub fn process_voice_local_json(&mut self, transcript: &str, existing_draft: &str) -> String {
        let res = self.voice.process_local(transcript, existing_draft);
        serde_json::to_string(&res).unwrap_or_else(|_| "{}".into())
    }

    pub fn build_gemini_pipeline_task_json(&self, transcript: &str) -> String {
        let key = self.voice.settings.gemini_api_key.trim();
        if key.is_empty() {
            return String::new();
        }
        let task = build_pipeline_task(
            &self.voice.settings.gemini_model,
            key,
            transcript,
            self.voice.settings.language_mode.as_str(),
            self.voice.settings.output_mode.as_str(),
            self.voice.settings.target_language.as_str(),
            match self.voice.settings.tone {
                crate::refiner::TonePreset::Polite => "polite",
                crate::refiner::TonePreset::Formal => "formal",
                crate::refiner::TonePreset::Friendly => "friendly",
                crate::refiner::TonePreset::Respectful => "respectful",
            },
            match self.voice.settings.relationship {
                crate::refiner::RelationshipType::Unknown => "unknown",
                crate::refiner::RelationshipType::Friend => "friend",
                crate::refiner::RelationshipType::Family => "family",
                crate::refiner::RelationshipType::Boss => "boss",
                crate::refiner::RelationshipType::Customer => "customer",
                crate::refiner::RelationshipType::Colleague => "colleague",
            },
            self.voice.settings.enable_context_fix,
            &self.voice.recent_context,
            &self.voice.settings.custom_vocabulary,
        );
        serde_json::to_string(&task).unwrap_or_default()
    }

    pub fn apply_gemini_pipeline_response_json(
        &mut self,
        transcript: &str,
        raw_response: &str,
        existing_draft: &str,
    ) -> String {
        let res = match parse_gemini_pipeline_response(raw_response) {
            Ok(parsed) => self.voice.apply_gemini_result(transcript, parsed),
            Err(_) => self.voice.process_local(transcript, existing_draft),
        };
        serde_json::to_string(&res).unwrap_or_else(|_| "{}".into())
    }

    pub fn build_gemini_transcribe_task_json(&self, audio_base64: &str, mime_type: &str) -> String {
        let key = self.voice.settings.gemini_api_key.trim();
        if key.is_empty() {
            return String::new();
        }
        let task = build_transcribe_task(
            &self.voice.settings.transcribe_model,
            key,
            audio_base64,
            mime_type,
            self.voice.settings.language_mode.as_str(),
            &self.voice.settings.custom_vocabulary,
        );
        serde_json::to_string(&task).unwrap_or_default()
    }

    pub fn build_gemini_transcribe_fallback_task_json(&self, audio_base64: &str, mime_type: &str) -> String {
        let key = self.voice.settings.gemini_api_key.trim();
        if key.is_empty() {
            return String::new();
        }
        let task = build_transcribe_fallback_task(
            &self.voice.settings.gemini_model,
            key,
            audio_base64,
            mime_type,
            self.voice.settings.language_mode.as_str(),
            &self.voice.settings.custom_vocabulary,
        );
        serde_json::to_string(&task).unwrap_or_default()
    }

    /// Candidate spellings for a typed Roman word (Banglish layout). JSON array, best first.
    pub fn banglish_candidates_json(&self, word: &str) -> String {
        let mut c = crate::phonetic::candidates(word);
        // user vocabulary wins: "tanbir" -> "Tanvir"
        if let Some(v) = crate::vocab::fuzzy_vocab_token(word, &self.voice.settings.custom_vocabulary) {
            c.retain(|x| *x != v);
            c.insert(0, v);
        }
        serde_json::to_string(&c).unwrap_or_else(|_| "[]".into())
    }

    /// Best English completions for a prefix (frequency ordered). JSON array.
    pub fn english_suggestions_json(&self, prefix: &str, max: usize) -> String {
        let p = prefix.to_lowercase();
        if p.is_empty() {
            return "[]".into();
        }
        let mut out: Vec<&str> = Vec::new();
        for w in crate::lexicon::english_ranked() {
            if w.len() > p.len() && w.starts_with(&p) {
                out.push(w);
                if out.len() >= max {
                    break;
                }
            }
        }
        serde_json::to_string(&out).unwrap_or_else(|_| "[]".into())
    }

    pub fn correct_typed_line(&self, line: &str, finalize: bool) -> String {
        self.voice.correct_typed_line(line, finalize)
    }

    pub fn correct_word(&self, word: &str) -> String {
        if !self.voice.settings.fix_typos {
            return String::new();
        }
        crate::autocorrect::fix_word(word).unwrap_or_default()
    }

    /// Auto-capitalisation: `true` arms a one-shot shift, `false` releases it (never touches caps lock).
    pub fn auto_shift(&mut self, on: bool) {
        match (on, self.shift) {
            (true, Shift::Off) => self.shift = Shift::Once,
            (false, Shift::Once) => self.shift = Shift::Off,
            _ => {}
        }
    }

    /// Index of the best speech hypothesis from a JSON array of `{"t":..,"c":..}`.
    pub fn pick_best_candidate(&self, json: &str) -> i32 {
        #[derive(serde::Deserialize)]
        struct C {
            t: String,
            #[serde(default = "neg")]
            c: f32,
        }
        fn neg() -> f32 {
            -1.0
        }
        let parsed: Vec<C> = serde_json::from_str(json).unwrap_or_default();
        if parsed.is_empty() {
            return 0;
        }
        let list: Vec<(String, f32)> = parsed.into_iter().map(|c| (c.t, c.c)).collect();
        crate::voice_writer::pick_best_candidate(
            &list,
            self.voice.settings.language_mode,
            &self.voice.settings.custom_vocabulary,
        ) as i32
    }

    pub fn convert_banglish_to_bn(&self, text: &str) -> String {
        convert_banglish_to_bengali(text, &self.voice.settings.custom_vocabulary)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE: &str = r#"{
      "id":"t","name":"Test","short":"TS",
      "layers":{
        "base":[
          [{"label":"a","shift":"A"},{"label":"b","shift":"B"}],
          [{"kind":"shift"},{"kind":"space","w":3.0}]
        ],
        "symbols":[[{"label":"1"}],[{"kind":"layer","target":"symbols","label":"abc"}]]
      }}"#;

    const SAMPLE2: &str = r#"{"id":"u","name":"Other","short":"OT",
      "layers":{"base":[[{"label":"x"}]]}}"#;

    fn eng() -> Engine {
        let mut e = Engine::new();
        e.add_layout(SAMPLE).unwrap();
        e.resize(400.0, 200.0, 40.0, 0.0);
        e
    }

    #[test]
    fn geometry_and_hit_test() {
        let e = eng();
        assert_eq!(e.rects_flat().len(), 4 * 4);
        assert_eq!(e.hit_test(10.0, 60.0), 0);
        assert_eq!(e.hit_test(300.0, 60.0), 1);
        assert_eq!(e.hit_test(10.0, 10.0), -1); // carriage area
        assert_eq!(e.hit_test(300.0, 190.0), 3); // space
    }

    #[test]
    fn shift_once_and_lock() {
        let mut e = eng();
        assert_eq!(e.press(0, 0), "T:a");
        assert_eq!(e.press(2, 1000), "SHIFT");
        assert_eq!(e.labels()[0], "A");
        assert_eq!(e.press(0, 1010), "T:A");
        assert_eq!(e.shift_code(), 0); // one-shot consumed
        e.press(2, 5000);
        e.press(2, 5100); // double tap
        assert_eq!(e.shift_code(), 2);
        assert_eq!(e.press(0, 5200), "T:A");
        assert_eq!(e.press(1, 5300), "T:B");
        e.press(2, 9000);
        assert_eq!(e.shift_code(), 0);
    }

    #[test]
    fn layer_toggle() {
        let mut e = eng();
        // base has 4 keys; open symbols via the layer key defined there
        e.add_layout(SAMPLE).unwrap();
        e.set_layout(0);
        e.resize(400.0, 200.0, 40.0, 0.0);
        // jump to symbols by pressing a layer key present in "symbols"
        let mut base_with_layer = Engine::new();
        base_with_layer
            .add_layout(
                r#"{"id":"l","name":"L","layers":{
                "base":[[{"kind":"layer","target":"symbols","label":"?123"}]],
                "symbols":[[{"label":"1"},{"kind":"layer","target":"symbols","label":"abc"}]]}}"#,
            )
            .unwrap();
        base_with_layer.resize(300.0, 100.0, 20.0, 0.0);
        assert_eq!(base_with_layer.rects_flat().len(), 4);
        assert_eq!(base_with_layer.press(0, 0), "LAYER");
        assert_eq!(base_with_layer.rects_flat().len(), 8);
        assert_eq!(base_with_layer.press(1, 0), "LAYER");
        assert_eq!(base_with_layer.rects_flat().len(), 4);
    }

    #[test]
    fn language_cycle_and_validation() {
        let mut e = eng();
        e.add_layout(SAMPLE2).unwrap();
        assert_eq!(e.layout_count(), 2);
        assert!(e.add_layout("{not json").is_err());
        assert!(e
            .add_layout(r#"{"id":"z","name":"Z","layers":{"x":[[{"label":"q"}]]}}"#)
            .is_err());
        e.set_layout(1);
        assert_eq!(e.layout_name(), "Other");
        e.set_layout(0);
        assert_eq!(e.current_index(), 0);
    }
}
