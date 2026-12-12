//! Vellum keyboard core: layout parsing, key geometry, hit-testing,
//! shift / layer / language state, and Vellum Voice Writer Rust pipeline
//! (Safety Check, Language Detect, Voice Commands, Banglish->Bengali,
//! Tone Refiner, Custom Vocabulary Guard, and Auto-Correct Before Send).

pub mod autocorrect;
pub mod bangla_fix;
pub mod banglish;
pub mod bridge;
pub mod commands;
pub mod engine;
pub mod gemini;
pub mod lexicon;
pub mod lang_detect;
pub mod phonetic;
pub mod refiner;
pub mod romanize;
pub mod safety;
pub mod vocab;
pub mod voice_writer;
