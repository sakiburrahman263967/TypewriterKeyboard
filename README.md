<div align="center">

<img src="docs/vellum-banner.svg" alt="Vellum — Voice &amp; Typewriter Keyboard" width="800">

[![Release](https://img.shields.io/github/v/release/sakiburrahman263967/Vellum?style=for-the-badge&logo=github&logoColor=white)](https://github.com/sakiburrahman263967/Vellum/releases/tag/v0.1)
[![Kotlin](https://img.shields.io/badge/Kotlin-1.9.24-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Rust](https://img.shields.io/badge/Rust-1.75+-DEA584?style=for-the-badge&logo=rust&logoColor=white)](https://www.rust-lang.org/)
[![Android](https://img.shields.io/badge/Android-minSdk%2026-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com/)
[![CI](https://img.shields.io/badge/CI-GitHub%20Actions-2088FF?style=for-the-badge&logo=githubactions&logoColor=white)](https://github.com/sakiburrahman263967/Vellum/actions)

**A typewriter keyboard for Android — with a voice-writing engine inside.**

[⬇️ Download the APK](https://github.com/sakiburrahman263967/Vellum/releases/download/v0.1/app-debug.apk)

</div>

---

## ⌨️ What is Vellum?

Vellum is an Android custom keyboard (IME) that brings back the feel of a real typewriter — round cream keycaps, red accent keys, a moving carriage bar, and the classic *clack* on every key press — plus a modern voice-writing engine that turns your speech into clean, corrected text.

Built with **Kotlin + Rust**: the Rust core handles layouts, geometry, hit-testing, the voice pipeline and auto-correct, while Kotlin draws the keyboard and talks to Android.

## ✨ Features

- 🔊 **Real typewriter sounds** — key press, space, delete and carriage-return clicks (SoundPool, `res/raw/*.wav`)
- 🇧🇩 **Bangla Bijoy layout** — English US + Bangla Bijoy bundled; new languages can be added as JSON
- 🔤 **Banglish keyboard** — type Roman letters, get Bangla while you type (Avro-style phonetic engine + ~300-word dictionary), up to 4 candidates above the keys; it remembers which spelling you pick
- ✍️ **Auto-correct in English, Bangla & Banglish** — spacing, capitals, typos, commas and the closing `।` / `.` / `?`; runs softly after a typing pause and fully before Enter / Send; Backspace right after a correction restores what you typed; skipped in password / email / URL / number fields
- 🎙️ **Voice writing (Gemini)** — speak and get clean text, with Banglish conversion and auto-correction; the phone recognizer returns 5 hypotheses and the Rust scorer picks the best one; silence wait adjustable (0.7–4 s); spoken punctuation (*comma, full stop, দাঁড়ি, কমা...*); stutter / duplicate removal; optional AI double-check of every sentence; hands-free dictation (long-press the mic)
- 🧰 **Toolbar** — labelled buttons for Voice, Fix text, mode chip (Auto-fix / Clean / Polish / To English / To Bangla), Clipboard, Emoji, Edit and Keys; while recording: big red **Stop**, live level, live text and **Cancel**
- 🔡 **Sub-labels on every key** — the shifted symbol sits tiny above each key
- ⌨️ **Keyboard your way** — key height 70–140%, one-handed mode (left / right), number row on/off, typewriter bar on/off, key preview, long-press accents & punctuation, space-bar cursor swipe, 6000-word English suggestions, double-space full stop, smart punctuation, auto capitals
- 😀 **Emoji panel, clipboard history & edit panel** — cursor, select, copy / cut / paste, UPPER / lower / Title, convert to Bangla / Roman, delete word, clear all
- 🌐 **Online layouts** — install more languages from Settings (Hindi, Arabic, Spanish, French, German, Russian)
- 🌙 **Light / dark / system theme** — auto black theme in Android dark mode
- 🎞️ **Carriage-bar animation** — the paper slot dips on every key press, the coil scrolls as you type, and snaps back on Enter
- 🛡️ **Safety filter** — blocks bulk personal-data dumps before they are ever typed

## 📥 Install

1. Download the APK from the [v0.1 release](https://github.com/sakiburrahman263967/Vellum/releases/tag/v0.1).
2. **Uninstall any older build first** — each CI build is signed with a fresh debug key, so it won't install over the old one.
3. Open the app → **"Enable keyboard"** → turn on Vellum, then pick it as your keyboard.
4. Allow the **microphone permission** to use voice writing.

> Enable path: **Settings → System → Languages &amp; input → On-screen keyboard → Vellum**

## 🛠️ Build from source

1. Android Studio (Hedgehog+), NDK 26 installed.
2. `rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-androideabi x86_64-linux-android`
3. Open this folder in Android Studio and Run — `cargoBuild` runs automatically (rust-android-gradle plugin).
4. Rust tests without a phone: `cd rust && cargo test`

## 🧩 How it works

| Part | File |
|---|---|
| Rust core (layout, geometry, hit-test, shift / layer / language, voice engine, auto-correct) | `rust/src/engine.rs`, `rust/src/voice_writer.rs`, `rust/src/autocorrect.rs`, `rust/src/phonetic.rs`, `rust/src/romanize.rs` |
| JNI bridge | `rust/src/bridge.rs` |
| IME service (InputConnection) | `app/src/main/kotlin/com/example/twkb/TypewriterIME.kt` |
| Drawing + carriage animation + touch | `.../KeyboardView.kt` |
| Sound (SoundPool) | `.../SoundEngine.kt` + `res/raw/*.wav` |
| Language layouts | `app/src/main/assets/layouts/*.json` |

### Carriage-bar animation

- White housing on top, black slot inside, black ribbed coil in the middle.
- Every key press dips the slot (with the coil) down and back up (`KeyboardView.drawTop`, change `dp(5.5f)` to change the dip).
- The coil scrolls a little as you type and snaps back fast on Enter.
- The red key at the left of the first row switches language.

### Add a new language

Make a JSON file and import it from the app settings. Example: `assets/layouts/01_en_us.json`.

- `layers.base` is required; `symbols` is optional. Each layer is a list of rows.
- Key: `label`, `shift` (what shift shows), `out` / `shift_out` (what gets typed, defaults to label), `w` (width), `accent` (red key).
- `kind`: `char` (default), `shift`, `del`, `enter`, `space`, `layer` (with `target`), `lang`, `gap` (empty space).

### Sounds

Synthesized with `tools/gen_sounds.py`. To use real typewriter recordings, drop small mono wav files with the same names (`key1/key2/key3/space/del/enter.wav`) into `res/raw/`.

---

## 🚀 My other apps

| App | What it does |
|---|---|
| [Teledruvw](https://github.com/sakiburrahman263967/teledruvw-) | Telegram-account Android drive app — groups &amp; Saved Messages as cloud-drive folders |
| [Movie House](https://github.com/sakiburrahman263967/MY_MOVIE_HOUSE) | Native Android streaming app — watch, download, offline library |
| [Magic Voice Writer](https://github.com/sakiburrahman263967/magic-voice) | Voice-to-text web app (Bangla / English / Banglish) — [live demo](https://magic-voice-tau.vercel.app/) |

---

## 👨‍💻 About me

<div align="center">
<img src="docs/name.svg" alt="Sakibur Rahman" width="520">
<br>
<a href="https://sakiburrahman-7.vercel.app/"><img src="https://img.shields.io/badge/Portfolio-0A3556?style=for-the-badge&logo=googlechrome&logoColor=white" alt="Portfolio"></a>
<a href="https://github.com/sakiburrahman263967"><img src="https://img.shields.io/badge/GitHub-181717?style=for-the-badge&logo=github&logoColor=white" alt="GitHub"></a>
<a href="https://www.facebook.com/profile.php?id=61575507776452"><img src="https://img.shields.io/badge/Facebook-1877F2?style=for-the-badge&logo=facebook&logoColor=white" alt="Facebook"></a>
<a href="https://www.instagram.com/sakibur.rahman.0007/"><img src="https://img.shields.io/badge/Instagram-E4405F?style=for-the-badge&logo=instagram&logoColor=white" alt="Instagram"></a>
</div>

---

<div align="center">

Made with ❤️ by **Sakibur Rahman**

</div>
