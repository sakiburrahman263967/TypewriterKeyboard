//! Vellum keyboard core: layout parsing, key geometry, hit-testing,
//! shift / layer / language state, and Vellum Voice Writer Rust pipeline
//! (Safety Check, Language Detect, Voice Commands, Banglish->Bengali,
//! Tone Refiner, Custom Vocabulary Guard, and Auto-Correct Before Send).

pub mod banglish;
pub mod bridge;
pub mod commands;
pub mod engine;
pub mod gemini;
pub mod lang_detect;
pub mod refiner;
pub mod safety;
pub mod vocab;
pub mod voice_writer;
