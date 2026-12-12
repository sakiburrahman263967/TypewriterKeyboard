# What's new (this update)

## Voice: why it was "olto palto" and what changed
- **Cloud voice was calling the wrong endpoint.** `gemini-3.5-transcribe` is an Interactions-API model;
  the old code posted to `:generateContent`. Now it uses `/v1beta/interactions`, with an automatic
  `generateContent` fallback. The old default text model `gemini-4-hydrogen` does not exist; the default is now
  `gemini-3.5-flash-lite`. Both model names are editable in Settings, and there is a **Test Gemini Connection** button.
  The API key is sent as the `x-goog-api-key` header (not in the URL).
- **Wrong words:** the phone recognizer now returns 5 hypotheses and the Rust scorer picks the best one
  (script match, known Bangla/Banglish words, your vocabulary, recognizer confidence).
- **Sentences cut in half:** silence wait is now 1.4 s by default and adjustable (0.7 - 4 s).
- **Normal sentences were swallowed as commands** ("send the file...", "clear the cache..."). Single-word commands
  now only work when they are the whole utterance.
- Spoken punctuation: say *comma, full stop, question mark, new line, দাঁড়ি, কমা ...*
- Stutter/duplicate removal ("I I think", "ami ami jabo"), better self-correction ("kal na na porshu").
- `তাহলে` is no longer deleted as a filler. Soft fillers (mane, asole...) are optional.
- Optional AI double-check of every sentence (Gemini key), hands-free dictation (long-press the mic), offline preference.

## Auto-correct in every language (English, Bangla, Banglish)
Spacing, capital letters, typos, commas, and the closing `।` / `.` / `?` (question detection for
English and Bangla). Runs softly after a typing pause and fully before Enter / Send. Backspace right after a
correction restores what you typed. Not applied in password / e-mail / URL / number fields.

## Banglish keyboard (new layout `Banglish`)
Type Roman letters, get Bangla while you type (Avro-style phonetic engine + ~300-word dictionary), with up
to 4 candidates above the keys. The keyboard remembers which spelling you pick.

## New UI
Toolbar with labelled buttons: Voice, Fix text, mode chip (Auto-fix / Clean / Polish / To English / To Bangla),
Clipboard, Emoji, Edit, Keys. While recording: big red **Stop**, live level and live text, **Cancel**.

## Keyboard features
Key height 70-140 %, one-handed mode (left/right), number row on/off, typewriter bar on/off, key preview,
long-press accents & punctuation, space-bar cursor swipe, word suggestions (6000 English words),
double-space full stop, smart punctuation, auto capitals, emoji panel, clipboard history, edit panel
(cursor, select, copy/cut/paste, UPPER/lower/Title, convert to Bangla/Roman, delete word, clear all),
light / dark / system theme.

## Checks run
Rust: 45 tests pass. Kotlin: compiles against Android API 33 stubs with 0 errors. Not run on a real device.

---

# Update 2

- **Black strip under the keyboard:** the navigation-bar area now takes the keyboard colour (light and dark).
- **English / Banglish mix-up (1): language key.** It used to show the *next* layout ("BL" while you were on
  English). It now shows the layout you are on, and the space bar shows its full name
  (English / বাংলা / Banglish). In Settings you can choose which languages the key cycles through
  (e.g. only English + Banglish).
- **English / Banglish mix-up (2): voice detection.** Short words such as `e, er, ar, na, rat, ache, sob`
  made English sentences look like Banglish and turned them into Bangla letters. Detection now counts only
  clearly Bangla words, treats particles as weak hints and real English words as English evidence.
- **Wrong word not removed after auto-correct / suggestion:** stale "composing" events from some apps could
  orphan a half-typed Banglish word, so the suggestion was added next to the wrong word. These events are
  ignored now, and every replacement is one atomic edit (finish composing, delete, insert). Auto-correct also
  never runs while you are dictating.
- **Bangla voice:** Gemini is used for Bangla / Banglish dictation by default when a key is set
  (switch: "Use Gemini for Bangla Voice"); auto mode lets the model switch Bangla/English per sentence;
  Android 14+ phone recognizer switches languages too. New Bangla clean-up joins split suffixes
  ("বই টা" -> "বইটা"), fixes spaces before "।" and a few common spelling variants.
- Checks: Rust 49 tests pass; Kotlin compiles against Android API 33 stubs (0 errors). Not run on a device.
