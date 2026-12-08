use vellum_core::engine::Engine;

fn load(e: &mut Engine, name: &str) -> usize {
    let p = format!(
        "{}/../app/src/main/assets/layouts/{}",
        env!("CARGO_MANIFEST_DIR"),
        name
    );
    let json = std::fs::read_to_string(&p).unwrap_or_else(|_| panic!("missing {p}"));
    e.add_layout(&json).unwrap_or_else(|err| panic!("{name}: {err}"))
}

#[test]
fn bundled_layouts_parse_and_behave() {
    let mut e = Engine::new();
    assert_eq!(load(&mut e, "01_en_us.json"), 0);
    assert_eq!(load(&mut e, "02_bn_bijoy.json"), 1);
    e.resize(1080.0, 800.0, 150.0, 20.0);

    // English: digits carry a small shifted symbol, letters don't
    let subs = e.sub_labels();
    assert!(subs.iter().any(|s| s == "!"));
    let labels = e.labels();
    let q_idx = labels.iter().position(|l| l == "q").unwrap();
    assert_eq!(subs[q_idx], "");

    // every non-gap key is reachable
    let labels = e.labels();
    assert!(labels.iter().any(|l| l == "q"));
    let q = labels.iter().position(|l| l == "q").unwrap() as i32;
    assert_eq!(e.press(q, 0), "T:q");

    // Switch to Bengali and type a consonant + a combining sign
    let lang = e.kinds().iter().position(|k| k & 0xFF == 6).unwrap() as i32;
    assert_eq!(e.press(lang, 0), "LANG");
    assert_eq!(e.layout_name(), "বাংলা");
    let labels = e.labels();
    let ka = labels.iter().position(|l| l == "ক").unwrap() as i32;
    assert_eq!(e.press(ka, 0), "T:ক");
    let aa = labels.iter().position(|l| l == "\u{25CC}\u{09BE}").unwrap() as i32;
    assert_eq!(e.press(aa, 0), "T:\u{09BE}"); // dotted circle is display only

    // Symbols layer round trip
    let sym = e.kinds().iter().position(|k| k & 0xFF == 5).unwrap() as i32;
    assert_eq!(e.press(sym, 0), "LAYER");
    assert!(e.labels().iter().any(|l| l == "@"));
}

#[test]
fn every_key_is_hit_testable() {
    let mut e = Engine::new();
    load(&mut e, "01_en_us.json");
    let rects = e.resize(1080.0, 800.0, 150.0, 20.0);
    let kinds = e.kinds();
    for (i, k) in kinds.iter().enumerate() {
        if k & 0xFF == 7 {
            continue;
        }
        let (x, y, w, h) = (rects[i * 4], rects[i * 4 + 1], rects[i * 4 + 2], rects[i * 4 + 3]);
        assert_eq!(e.hit_test(x + w / 2.0, y + h / 2.0), i as i32);
    }
}

#[test]
fn banglish_layout_is_phonetic_with_hints_and_number_row_can_hide() {
    let mut e = Engine::new();
    load(&mut e, "01_en_us.json");
    load(&mut e, "02_bn_bijoy.json");
    assert_eq!(load(&mut e, "03_banglish.json"), 2);
    e.set_layout(2);
    assert!(e.layout_is_phonetic());
    assert_eq!(e.layout_id(), "bn_banglish");
    e.resize(1080.0, 800.0, 100.0, 20.0);
    let labels = e.labels();
    let k = labels.iter().position(|l| l == "k").unwrap();
    assert_eq!(e.sub_labels()[k], "ক");
    let with_row = labels.len();
    assert!(labels.iter().any(|l| l == "1"));
    e.set_show_number_row(false);
    let labels = e.labels();
    assert!(labels.len() < with_row);
    assert!(!labels.iter().any(|l| l == "1"));
    e.set_show_number_row(true);
    assert_eq!(e.labels().len(), with_row);
}
