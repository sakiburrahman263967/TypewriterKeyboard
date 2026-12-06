# Typewriter Keyboard (Kotlin + Rust)

গোল ক্রিম কিক্যাপ, লাল অ্যাকসেন্ট কী, ওপরে কালো ক্যারেজ বার, টাইপরাইটারের আওয়াজ।
Android ডার্ক মোডে অটো কালো থিম। English ও বাংলা বান্ডলড, নতুন ভাষা JSON দিয়ে যোগ করা যায়।

## কোথায় কী

| অংশ | ফাইল |
|---|---|
| Rust কোর (লেআউট, জিওমেট্রি, hit-test, shift/layer/ভাষা) | `rust/src/engine.rs` |
| JNI ব্রিজ | `rust/src/bridge.rs` |
| IME সার্ভিস (InputConnection) | `app/src/main/kotlin/com/example/twkb/TypewriterIME.kt` |
| ড্রয়িং + ক্যারেজ অ্যানিমেশন + টাচ | `.../KeyboardView.kt` |
| সাউন্ড (SoundPool) | `.../SoundEngine.kt` + `res/raw/*.wav` |
| ভাষা লেআউট | `app/src/main/assets/layouts/*.json` |

## বিল্ড

1. Android Studio (Hedgehog+), NDK 26 ইন্সটল করুন।
2. `rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android`
3. Android Studio-তে এই ফোল্ডার খুলে Run করুন। `cargoBuild` অটো চলবে (rust-android-gradle প্লাগিন)।
4. অ্যাপ খুলে "কিবোর্ড চালু করুন" → "কিবোর্ড বেছে নিন"।

Rust টেস্ট (ফোন ছাড়াই): `cd rust && cargo test`

## ক্যারেজ বারের অ্যানিমেশন

- ওপরে সাদা হাউজিং, ভেতরে কালো স্লট, মাঝে ধাতব কয়েল স্প্রিং, দুই মাথায় কালো গোল নব।
- প্রতিটা কী চাপলে স্লট (কয়েল ও নবসহ) একবার নিচে নেমে আবার ওপরে ওঠে (`KeyboardView.drawTop`, `dp(5.5f)` বদলালে নামার পরিমাণ বদলাবে)।
- টাইপ করলে কয়েল একটু একটু সরে, Enter দিলে দ্রুত ফিরে আসে।
- লাল কী প্রথম সারির বাঁ মাথায়, এটা ভাষা বদলের কী।

## নতুন ভাষা যোগ

JSON ফাইল বানিয়ে অ্যাপের সেটিংস থেকে ইমপোর্ট করুন। উদাহরণ: `assets/layouts/01_en_us.json`।

- `layers.base` লাগবেই; `symbols` ঐচ্ছিক। প্রতিটা layer = সারির তালিকা।
- কী: `label`, `shift` (শিফটে যা দেখাবে), `out`/`shift_out` (যা টাইপ হবে, না দিলে label), `w` (প্রস্থ), `accent` (লাল কী)।
- `kind`: `char` (ডিফল্ট), `shift`, `del`, `enter`, `space`, `layer` (`target` সহ), `lang`, `gap` (ফাঁকা জায়গা)।

## সাউন্ড

`tools/gen_sounds.py` দিয়ে সিনথেসাইজ করা। আসল টাইপরাইটারের রেকর্ডিং চাইলে `res/raw/` এ একই নামে
(`key1/key2/key3/space/del/enter.wav`) ছোট mono wav রেখে দিন।
