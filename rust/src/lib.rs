//! Typewriter keyboard core: layout parsing, key geometry, hit-testing and
//! shift / layer / language state. The Kotlin side only draws and talks to
//! the Android InputConnection.

pub mod bridge;
pub mod engine;
