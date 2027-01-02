//! The suggestion box through the bridge, with the core's real word table.

use ngosen_android::store::{self, Buffer, SharedStore};
use ngosen_android::word::{Method, Word};
use ngosen_bamboo::typing::{LearningMode, Lists};
use std::path::{Path, PathBuf};
use std::process::Command;
use std::sync::OnceLock;

/// `data/` of the core checkout cargo fetched for the pinned commit, found as the build does.
fn core_data() -> PathBuf {
    let out = Command::new(env!("CARGO"))
        // Online, as the build's coreData task: `cargo test` fetches only the host's packages,
        // and offline metadata fails on the rest (seen in CI).
        .args(["metadata", "--locked", "--format-version", "1"])
        .current_dir(env!("CARGO_MANIFEST_DIR"))
        .output()
        .expect("cargo metadata runs");
    let json = String::from_utf8(out.stdout).unwrap();
    assert!(
        out.status.success(),
        "cargo metadata: {}",
        String::from_utf8_lossy(&out.stderr)
    );
    let end = json
        .find("/bamboo-rs/Cargo.toml\"")
        .expect("the core is a dependency");
    let start = json[..end].rfind('"').unwrap() + 1;
    Path::new(&json[start..end]).join("data")
}

fn store() -> &'static SharedStore {
    static STORE: OnceLock<SharedStore> = OnceLock::new();
    STORE.get_or_init(|| own_store("shared"))
}

/// A store that learns into a file of its own.
fn own_store(name: &str) -> SharedStore {
    static DATA: OnceLock<(Vec<u8>, Vec<u8>)> = OnceLock::new();
    let (bytes, names) = DATA.get_or_init(|| {
        let data = core_data();
        let read = |file| std::fs::read(data.join(file)).unwrap();
        (read("diacritics.timsen"), read("diacritics.names"))
    });
    let mut table = Buffer::with_capacity(bytes.len()).unwrap();
    table.grow(bytes.len()).unwrap().copy_from_slice(bytes);
    let dir = std::env::temp_dir().join(format!("ngosen-suggest-{}-{name}", std::process::id()));
    std::fs::create_dir_all(&dir).unwrap();
    store::open(table, names, &dir.join("learned")).expect("the shipped table opens")
}

fn lists() -> &'static Lists {
    static LISTS: OnceLock<Lists> = OnceLock::new();
    LISTS.get_or_init(|| Lists::new("", "ok\n"))
}

fn suggesting() -> Word {
    let mut w = Word::new(Method::Telex, lists());
    w.set_store(Some(store()));
    w.set_suggesting(true);
    w
}

/// The field after typing `keys`, as the keyboard writes it.
fn type_keys(w: &mut Word, field: &mut String, keys: &str) {
    for ch in keys.chars() {
        let before = w.preedit().len();
        let took = w.key(ch);
        field.truncate(field.len() - before);
        field.push_str(&w.take_commit());
        // Đoán dấu's change to the last word, applied as a keyboard would (once the commit is in,
        // before a key the engine left), so a test sees any change.
        if let Some((old, new)) = w.take_change() {
            assert!(field.ends_with(&old), "{field:?} ends with {old:?}");
            field.truncate(field.len() - old.len());
            field.push_str(&new);
        }
        if !took {
            field.push(ch);
        }
        field.push_str(w.preedit());
    }
}

#[test]
fn offers_words_for_the_word_being_typed() {
    let mut w = suggesting();
    let mut field = String::new();
    type_keys(&mut w, &mut field, "vie");
    let words = w.suggestions();
    assert!(!words.is_empty() && words.len() <= 6, "{words:?}");
    assert!(
        words.iter().all(|s| s.to_lowercase().starts_with('v')),
        "{words:?}"
    );
}

#[test]
fn a_whole_word_typed_plain_offers_its_marks_within_a_sentence() {
    let mut w = suggesting();
    // The option holds in the fields after the first too.
    for _ in 0..2 {
        let mut field = String::new();
        type_keys(&mut w, &mut field, "tooi khoong biet");
        let words = w.suggestions();
        assert_eq!(words.first().map(String::as_str), Some("biết"), "{words:?}");
        assert_eq!(field, "tôi không biet");
        w.new_field();
    }
}

#[test]
fn offers_nothing_without_the_box_or_without_a_store() {
    let mut off = Word::new(Method::Telex, lists());
    off.set_store(Some(store()));
    let mut field = String::new();
    type_keys(&mut off, &mut field, "vie");
    assert!(off.suggestions().is_empty());

    let mut bare = Word::new(Method::Telex, lists());
    bare.set_suggesting(true);
    type_keys(&mut bare, &mut field, "vie");
    assert!(bare.suggestions().is_empty());
}

#[test]
fn no_word_changes_while_suggesting() {
    // Đoán dấu with its default settings would give "nha" or "chua" marks; the keyboard asks it
    // to change nothing, so the field holds what was typed.
    let mut w = suggesting();
    let mut field = String::new();
    type_keys(&mut w, &mut field, "nha chua hoc ");
    assert_eq!(field, "nha chua hoc ");
}

#[test]
fn a_pick_replaces_the_word_and_adds_a_space_and_backspace_takes_it_back() {
    let mut w = suggesting();
    let mut field = String::new();
    type_keys(&mut w, &mut field, "vie");
    let words = w.suggestions();
    let first = words[0].clone();
    let before = w.preedit().len();
    assert!(w.pick(0));
    field.truncate(field.len() - before);
    field.push_str(&w.take_commit());
    assert_eq!(field, format!("{first} "));
    assert_eq!(w.preedit(), "");

    let shown = w
        .take_back_pick()
        .expect("Backspace right after a pick takes it back");
    assert!(field.ends_with(&shown));
    field.truncate(field.len() - shown.len());
    field.push_str(w.preedit());
    assert_eq!(field, "vie");
}

#[test]
fn a_pick_writes_the_word_as_offered_at_the_start_of_a_sentence() {
    // The capital typed first must not cost the pick its tone marks.
    for i in 0..3 {
        let mut w = suggesting();
        let mut field = String::new();
        type_keys(&mut w, &mut field, "Vie");
        let words = w.suggestions();
        let before = w.preedit().len();
        assert!(w.pick(i));
        field.truncate(field.len() - before);
        field.push_str(&w.take_commit());
        assert_eq!(field, format!("{} ", words[i]), "pick {i} of {words:?}");
    }
}

#[test]
fn a_closing_mark_right_after_a_pick_takes_the_space() {
    let mut w = suggesting();
    let mut field = String::new();
    type_keys(&mut w, &mut field, "vie");
    let first = w.suggestions()[0].clone();
    let before = w.preedit().len();
    assert!(w.pick(0));
    field.truncate(field.len() - before);
    field.push_str(&w.take_commit());
    assert!(w.close_pick('.'));
    let commit = w.take_commit();
    field.pop();
    field.push_str(if commit.is_empty() { "." } else { &commit });
    assert_eq!(field, format!("{first}."));
}

#[test]
fn a_pick_from_an_old_list_is_refused() {
    let mut w = suggesting();
    let mut field = String::new();
    type_keys(&mut w, &mut field, "vie");
    w.suggestions();
    type_keys(&mut w, &mut field, "t");
    assert!(!w.pick(0), "the list must be asked again after a key");
}

#[test]
fn next_words_follow_a_space() {
    let mut w = suggesting();
    let mut field = String::new();
    type_keys(&mut w, &mut field, "tooi ");
    assert!(!w.suggestions().is_empty(), "words likely after \"tôi\"");
}

#[test]
fn a_reset_ends_the_next_words() {
    // The keyboard resets at a sentence break (". " from two spaces) and before Enter.
    let mut w = suggesting();
    let mut field = String::new();
    type_keys(&mut w, &mut field, "tooi ");
    assert!(!w.suggestions().is_empty());
    w.reset();
    assert!(w.suggestions().is_empty());
}

#[test]
fn a_new_field_keeps_the_store_and_the_box() {
    let mut w = suggesting();
    w.new_field();
    let mut field = String::new();
    type_keys(&mut w, &mut field, "vie");
    assert!(!w.suggestions().is_empty());
}

/// Timing probe, not a check: `cargo test --release --test suggest -- --ignored --nocapture`.
#[test]
#[ignore]
fn time_suggestions_per_key() {
    use std::time::Instant;
    let text = "tooi ddang hocj tieengs vieetj owr truwowngf ddaij hocj vaf thuwowngf xuyeen \
                ddocj saachs bao moiws trong thuw vieenj cuar thanhf phoos ";
    let (mut after_letter, mut after_space) = (Vec::new(), Vec::new());
    let mut plain = Word::new(Method::Telex, lists());
    let (mut with, mut without) = (String::new(), String::new());
    let mut w = suggesting();
    for _ in 0..20 {
        for ch in text.chars() {
            type_keys(&mut w, &mut with, &ch.to_string());
            type_keys(&mut plain, &mut without, &ch.to_string());
            let t = Instant::now();
            let s = w.suggestions();
            let us = t.elapsed().as_micros();
            std::hint::black_box(s);
            if ch == ' ' {
                after_space.push(us)
            } else {
                after_letter.push(us)
            }
        }
    }
    assert_eq!(with, without, "suggesting changed the typed text");
    for (name, mut v) in [("letter", after_letter), ("space", after_space)] {
        v.sort();
        let p = |q: f64| v[((v.len() - 1) as f64 * q) as usize];
        let max = v[v.len() - 1];
        println!(
            "TIMING {name}: n={} p50={}us p95={}us max={max}us",
            v.len(),
            p(0.5),
            p(0.95)
        );
    }
    println!("TIMING text equal: {} chars", with.chars().count());
}

#[test]
fn offers_a_syllable_the_dictionary_lacks() {
    // The field keeps the keys of thẹc, a syllable the dictionary lacks; the box offers it.
    let mut w = suggesting();
    let mut field = String::new();
    type_keys(&mut w, &mut field, "thecj");
    assert_eq!(field, "thecj");
    assert_eq!(w.suggestions().first().map(String::as_str), Some("thẹc"));
}

#[test]
fn offers_a_lacking_syllable_shown_until_space() {
    // vự shows while typed, but Space puts back its keys: the box offers it first.
    let mut w = suggesting();
    let mut field = String::new();
    type_keys(&mut w, &mut field, "vuwj");
    assert_eq!(field, "vự");
    assert_eq!(w.suggestions().first().map(String::as_str), Some("vự"));
}

#[test]
fn a_swiped_word_stays_open_to_a_tone_key_and_backspace_drops_it() {
    let mut w = suggesting();
    assert!(w.put_swiped("Tôi", false), "a capital starts a swiped word");
    assert_eq!(w.preedit(), "Tôi");
    w.key('s');
    assert_eq!(w.preedit(), "Tối", "a tapped tone key changes the swiped word");
    w.key(' ');
    assert_eq!(w.take_commit(), "Tối ");
    assert!(w.put_swiped("ăn", false));
    assert_eq!(w.take_back_swipe().as_deref(), Some("ăn"));
    assert_eq!(w.preedit(), "");
}

#[test]
fn the_words_before_weigh_a_swipe() {
    let mut w = suggesting();
    let mut field = String::new();
    type_keys(&mut w, &mut field, "hom ");
    let ranks = w.rank_words(&["nay", "này"], false);
    assert!(ranks[0] > ranks[1], "hôm nay, not hôm này: {ranks:?}");
}

#[test]
fn offers_english_words_where_nothing_vietnamese_fits() {
    let offered = |w: &mut Word, keys: &str| {
        type_keys(w, &mut String::new(), keys);
        w.suggestions()
    };
    // The keys stopped composing, and the field shows them as typed.
    assert_eq!(offered(&mut suggesting(), "goog"), ["google"]);
    assert_eq!(offered(&mut suggesting(), "Meeti"), ["Meeting"]);
    // The word table lacks deadline.
    let mut w = suggesting();
    assert!(offered(&mut w, "deadl").contains(&"deadline".to_owned()));
    w.new_field();
    assert_eq!(offered(&mut w, "goog"), ["google"], "in the next field too");
    assert!(w.pick(0));
    assert_eq!(w.take_commit(), "google ");
}

/// Telex makes `hổn` of these keys; the core keeps the brand people search for.
#[test]
fn honor_is_typed_in_telex() {
    let words = |name: &str| {
        let path = Path::new(env!("CARGO_MANIFEST_DIR")).join("../app/src/main/assets/words");
        std::fs::read_to_string(path.join(name)).unwrap()
    };
    let lists = Lists::new(&words("english-common.txt"), &words("keep-words.txt"));
    for (keys, made) in [("honor ", "honor "), ("visa ", "visa "), ("thowr honor ", "thở hổn "), ("hoonr ", "hổn ")] {
        let mut w = Word::new(Method::Telex, &lists);
        w.set_store(Some(store()));
        let mut field = String::new();
        type_keys(&mut w, &mut field, keys);
        assert_eq!(field, made, "{keys}");
    }
}

#[test]
fn keys_of_an_english_word_and_a_syllable_offer_the_other_one() {
    for (prefers_english, keys, shown, other) in [
        (false, "is", "í", "is"),
        (true, "is", "is", "í"),
        (false, "now", "nơ", "now"),
        (true, "right now", "right now", "nơ"),
    ] {
        let mut w = suggesting();
        w.set_prefers_english(prefers_english);
        let mut field = String::new();
        type_keys(&mut w, &mut field, keys);
        assert_eq!(field, shown, "{keys}");
        assert_eq!(w.suggestions().first().map(String::as_str), Some(other), "{keys}");
        assert!(w.pick(0));
        assert_eq!(w.take_commit(), format!("{other} "));
    }
}

#[test]
fn preferring_english_stays_across_fields() {
    let mut w = suggesting();
    w.set_prefers_english(true);
    w.new_field();
    let mut field = String::new();
    type_keys(&mut w, &mut field, "is ");
    assert_eq!(field, "is ");
}

fn suggesting_bian() -> Word {
    let mut w = Word::new(Method::BiAn, lists());
    w.set_store(Some(store()));
    w.set_suggesting(true);
    w
}

/// `!` picks the first word offered, `<` is Backspace, anything else a key; the field starts over
/// before each when `starts_over`.
fn type_bian(w: &mut Word, field: &mut String, keys: &str, starts_over: bool) {
    let mut known = false;
    for ch in keys.chars() {
        if starts_over && known {
            w.reset();
            w.new_field();
            assert!(w.resume(), "{keys:?}");
        }
        if ch == '!' && w.suggestions().is_empty() || ch == '~' && w.other_reading().is_none() {
            continue;
        }
        known = true;
        if ch == '<' && w.preedit().is_empty() {
            let word = w.open_last();
            let gone = field.pop();
            if let Some(word) = word {
                assert!(gone.is_some_and(|c| !c.is_alphanumeric()), "{keys:?}: {gone:?}");
                assert!(field.ends_with(&word), "{keys:?}: {field:?} ends with {word:?}");
            } else {
                // The keyboard keeps nothing to go on with here either.
                w.reset();
                known = false;
            }
            continue;
        }
        if ch == '^' {
            // The change is the whole of it, the word now being typed included.
            if let Some((old, new)) = w.tap_as_typed() {
                assert!(field.ends_with(&old), "{keys:?}: {field:?} ends with {old:?}");
                field.truncate(field.len() - old.len());
                field.push_str(&new);
            }
            continue;
        }
        let before = w.preedit().len();
        let took = match ch {
            '!' => {
                let word = w.suggestions()[0].clone();
                assert!(w.pick_as(0, &word), "{keys:?}");
                true
            }
            '<' => w.backspace(),
            '~' => {
                if let Some((old, new)) = w.swap_reading() {
                    assert!(field.ends_with(&old), "{keys:?}: {field:?} ends with {old:?}");
                    field.truncate(field.len() - old.len());
                    field.push_str(&new);
                }
                true
            }
            _ => w.key(ch),
        };
        field.truncate(field.len() - before);
        field.push_str(&w.take_commit());
        if let Some((old, new)) = w.take_change() {
            assert!(field.ends_with(&old), "{keys:?}: {field:?} ends with {old:?}");
            field.truncate(field.len() - old.len());
            field.push_str(&new);
        }
        field.push_str(w.preedit());
        if !took {
            field.push(ch);
        }
    }
}

#[test]
fn bian_keeps_a_word_as_typed_after_ctrl() {
    for starts_over in [false, true] {
        for (keys, shown) in [
            ("^uesugi vvtj", "uesugi việt "),
            ("^test nam ", "test nam "),
            ("vvtj^test vvtj", "việt test việt "),
            ("^^vvtj", "việt "),
            ("^Test, vvtj", "Test, việt "),
            ("^tes<<s vvtj", "ts việt "),
            ("uesugi^", "uesugi"),
            ("uesugi^s nam ", "uesugis nam "),
            ("ues^ugi nam ", "uesugi nam "),
            ("nam ues^", "nam ues"),
            ("vvtjkurosaki^", "việt kurosaki"),
            ("cosvirus^ vvtj", "có virus việt "),
            // After an everyday word, whatever its keys spell, the tap is for the next one.
            ("max^qr nam ", "mã qr nam "),
            ("car^ok nam ", "cả ok nam "),
            ("max^^^", "max"),
            ("ldkjck^", "lệch ck"),
            ("ldkjck^^", "lệch cô"),
            ("vvtjuesugi^", "việt uesugi"),
            ("awfuesugi^s nam ", "chừ uesugis nam "),
            ("cosmifuesugi^", "có mì uesugi"),
            ("cosmifuesugi^^", "có mifuesugi"),
            ("cosmifuesugi^^^", "có mì tré ugi"),
            ("cosmifuesugi^^^^", "có mì tré trơi"),
            ("nam vv^", "nam vv"),
            ("mixed^s nam ", "mixeds nam "),
            ("mixed^^ nam ", "mixed nam "),
            ("nam vv^^t", "nam viêt"),
        ] {
            let mut w = suggesting_bian();
            let mut field = String::new();
            type_bian(&mut w, &mut field, keys, starts_over);
            assert_eq!(field, shown, "{keys:?} {starts_over}");
        }
    }
}

#[test]
fn bian_turns_ctrl_off_in_the_middle_of_a_word() {
    for starts_over in [false, true] {
        for (keys, shown) in [
            ("^bian^", "bian"),
            ("^bian^ vvtj", "bian việt "),
            ("^bian^vvtj", "bianviệt "),
            ("vvtj^bian^ vvtj", "việt bian việt "),
            ("^bian^^ca nam ", "bianca nam "),
            ("^bian^^^ vvtj", "bian việt "),
            ("^bian^, vvtj", "bian, việt "),
        ] {
            let mut w = suggesting_bian();
            let mut field = String::new();
            type_bian(&mut w, &mut field, keys, starts_over);
            assert_eq!(field, shown, "{keys:?} {starts_over}");
        }
    }
}

#[test]
fn bian_keeps_two_words_whose_keys_join_into_an_english_one() {
    for level in [2, 3] {
        for starts_over in [false, true] {
            for (keys, shown) in [
                ("draws ", "để chứ "),
                ("nam draws nam ", "nam để chứ nam "),
                ("draws~", "draws "),
                ("^draws nam ", "draws nam "),
                ("server ", "server "),
                ("virus ", "virus "),
            ] {
                let mut w = suggesting_bian();
                w.set_bian(level, false);
                let mut field = String::new();
                type_bian(&mut w, &mut field, keys, starts_over);
                assert_eq!(field, shown, "{level} {keys:?} {starts_over}");
            }
        }
    }
}

#[test]
fn bian_keeps_a_lone_letter_beside_a_sign() {
    for starts_over in [false, true] {
        for (keys, shown) in [
            ("C++ nam ", "C++ nam "),
            ("C# nam ", "C# nam "),
            ("R&D nam ", "R&D nam "),
            ("km/h nam ", "km/h nam "),
            ("c nam ", "con nam "),
        ] {
            let mut w = suggesting_bian();
            w.set_bian(2, false);
            let mut field = String::new();
            type_bian(&mut w, &mut field, keys, starts_over);
            assert_eq!(field, shown, "{keys:?} {starts_over}");
        }
    }
}

#[test]
fn bian_says_ctrl_is_off_after_a_tap_in_a_word() {
    let mut w = suggesting_bian();
    let mut field = String::new();
    let mut on = |keys: &str| {
        type_bian(&mut w, &mut field, keys, false);
        w.as_typed()
    };
    assert!(on("^bian"));
    assert!(!on("^"));
    assert!(on("^"));
    assert!(!on("^"));
    assert!(!on(" vv"));
}

#[test]
fn bian_says_while_a_word_is_kept_as_typed() {
    let mut w = suggesting_bian();
    let mut field = String::new();
    let mut on = |keys: &str| {
        type_bian(&mut w, &mut field, keys, false);
        (w.as_typed(), w.key_labels().is_none(), w.suggestions().is_empty())
    };
    assert!(!on("").0);
    assert_eq!(on("^"), (true, true, true));
    assert_eq!(on("tes"), (true, true, false));
    assert!(!on("t ").0);
    assert!(!on("^^").0);
    assert!(on("ues^").0);
}

#[test]
fn bian_offers_next_words_and_a_pick_is_as_typed() {
    let mut w = suggesting_bian();
    let mut field = String::new();
    type_bian(&mut w, &mut field, "vvtj", false);
    assert!(w.suggestions().contains(&"nam".to_owned()), "{:?}", w.suggestions());
    let first = w.suggestions()[0].clone();
    for (then, want) in [
        ("", format!("việt {first} ")),
        ("<", format!("việt {first}")),
        (",", format!("việt {first},")),
        (" ", format!("việt {first} ")),
        ("test ", format!("việt {first} test ")),
        ("vvtj", format!("việt {first} việt ")),
    ] {
        for starts_over in [false, true] {
            let mut w = suggesting_bian();
            let mut field = String::new();
            type_bian(&mut w, &mut field, &format!("vvtj!{then}"), starts_over);
            assert_eq!(field, want, "{then:?} {starts_over}");
        }
    }
}

#[test]
fn bian_offers_words_for_the_keys_typed_and_refuses_an_old_list() {
    let mut w = suggesting_bian();
    let mut field = String::new();
    type_bian(&mut w, &mut field, "vvtj", false);
    let next = w.suggestions()[0].clone();
    type_bian(&mut w, &mut field, "k", false);
    assert!(!w.pick_as(0, &next));
    assert_eq!(w.preedit(), "kh");
    assert_eq!(w.take_commit(), "");
    let words = w.suggestions();
    assert!(words.iter().all(|word| word.starts_with("kh")), "{words:?}");
    type_bian(&mut w, &mut field, "!", false);
    assert_eq!(field, format!("việt {} ", words[0]));
}

#[test]
fn bian_offers_english_after_ctrl_and_where_no_vietnamese_goes_on() {
    for (keys, want) in [
        ("vid!", "video "),
        ("Vid!", "Video "),
        ("^gam!", "game "),
        ("^vers!", "version "),
        ("vvtj^vers!", "việt version "),
        ("vvtj^vers!,", "việt version,"),
        ("vvtjvid!vvtj", "việt video việt "),
        ("vid!<", "video"),
        ("vid!<<", "vide"),
        ("vid!<s ", "videos "),
        ("vid!<io ", "videoio "),
    ] {
        for starts_over in [false, true] {
            let mut field = String::new();
            type_bian(&mut suggesting_bian(), &mut field, keys, starts_over);
            assert_eq!(field, want, "{keys:?} {starts_over}");
        }
    }
    let mut w = suggesting_bian();
    let mut field = String::new();
    type_bian(&mut w, &mut field, "ef", false);
    assert_eq!(w.other_reading(), None);
    // The bar shows the words the tone keys end here: gam, gám.
    let mut w = suggesting_bian();
    type_bian(&mut w, &mut String::new(), "gam", false);
    assert!(w.suggestions().is_empty());
}

#[test]
fn bian_opens_a_word_picked_with_shift() {
    let mut w = suggesting_bian();
    let mut field = String::new();
    type_bian(&mut w, &mut field, "vvtj", false);
    let i = w.suggestions().iter().position(|word| word == "nam").unwrap();
    assert!(!w.pick_as(i, "năm"));
    assert!(w.pick_as(i, "NAM"));
    assert_eq!(w.take_commit(), "NAM ");
    assert_eq!(w.open_last().as_deref(), Some("NAM"));
}

#[test]
fn bian_picks_among_keys_keep_the_field_in_step() {
    const KEYS: &[u8] = b"vtkgaeionmtdwsfrxjsfrxj   ,.<<<5TE^^!!!!!!!!!!";
    let mut seed = 11_u32;
    let mut random = || {
        seed = seed.wrapping_mul(1_103_515_245).wrapping_add(12345);
        (seed >> 16) as usize
    };
    for _ in 0..400 {
        let keys: String = (0..20).map(|_| KEYS[random() % KEYS.len()] as char).collect();
        let fields = [false, true].map(|starts_over| {
            let mut field = String::new();
            type_bian(&mut suggesting_bian(), &mut field, &keys, starts_over);
            field
        });
        assert_eq!(fields[0], fields[1], "{keys:?}");
    }
}

#[test]
fn bian_changes_a_word_to_the_other_language() {
    for (keys, want) in [
        ("ver~", "ver "),
        ("ver~~", "vẻ "),
        ("ver ~", "ver "),
        ("ios ~", "nhó "),
        ("ios ~,", "nhó,"),
        ("ios ~<", "nhó"),
        ("vvtjver~<", "việt ver"),
        ("ios,~", "nhó,"),
        ("ver~vvtj", "ver việt "),
        ("vvtj~", "việt "),
    ] {
        for starts_over in [false, true] {
            let mut field = String::new();
            type_bian(&mut suggesting_bian(), &mut field, keys, starts_over);
            assert_eq!(field, want, "{keys:?} {starts_over}");
        }
    }
}

#[test]
fn bian_changes_among_keys_keep_the_field_in_step() {
    const WORDS: &[&str] = &["ios", "ver", "ko", "test", "vvtj", "can", " ", " ", ",", "<", "<", "s", "5", "~", "~", "~", "~", "!"];
    let mut seed = 5_u32;
    let mut random = || {
        seed = seed.wrapping_mul(1_103_515_245).wrapping_add(12345);
        (seed >> 16) as usize
    };
    for _ in 0..300 {
        let keys: String = (0..10).map(|_| WORDS[random() % WORDS.len()]).collect();
        let fields = [false, true].map(|starts_over| {
            let mut field = String::new();
            type_bian(&mut suggesting_bian(), &mut field, &keys, starts_over);
            field
        });
        assert_eq!(fields[0], fields[1], "{keys:?}");
    }
}

/// How much more likely "mèo" is after "việt" for what was learned; 1 for nothing. Asked in Telex,
/// which shares the store.
fn learned_cat(store: &SharedStore) -> f64 {
    let mut w = Word::new(Method::Telex, lists());
    w.set_store(Some(store));
    type_keys(&mut w, &mut String::new(), "vieejt ");
    w.rank_words(&["mèo"], true)[0] / w.rank_words(&["mèo"], false)[0]
}

#[test]
fn bian_learns_the_words_left_in_a_field() {
    type Leave = fn(&mut Word);
    let next_key: Leave = |w| {
        w.reset();
        w.new_field();
        w.key('v');
    };
    let sent: Leave = |w| w.message_sent();
    let another_field: Leave = |w| {
        w.reset();
        w.drop_set_aside();
        w.new_field();
        w.message_sent();
    };
    let sent_after_reset: Leave = |w| {
        w.reset();
        w.message_sent();
    };
    let other_method: Leave = |w| {
        w.reset();
        w.set_method(Method::Telex);
    };
    let cases = [
        ("next key", "vvtjmeofk ", next_key, true),
        ("sent", "vvtjmeof", sent, true),
        ("sent after a reset", "vvtjmeof", sent_after_reset, true),
        ("other method", "vvtjmeofk ", other_method, true),
        ("another field", "vvtjmeofk ", another_field, true),
        ("last word, then another field", "vvtjmeof", another_field, false),
        // The last word may still be changed when the field is only left.
        ("last word", "vvtjmeof", next_key, false),
    ];
    for (at, (name, keys, leave, learns)) in cases.into_iter().enumerate() {
        for private in [false, true] {
            let store = own_store(&format!("bian-learns-{at}-{private}"));
            store.set_learning_mode(if private { LearningMode::Frozen } else { LearningMode::Learn });
            assert!((learned_cat(&store) - 1.0).abs() < 1e-9, "{name}: nothing learned yet");
            for _ in 0..3 {
                let mut w = Word::new(Method::BiAn, lists());
                w.set_store(Some(&store));
                type_bian(&mut w, &mut String::new(), keys, false);
                leave(&mut w);
            }
            let learned = learned_cat(&store) > 1.0 + 1e-9;
            assert_eq!(learned, learns && !private, "{name}, private: {private}");
        }
    }
}

/// The last word of a message counts: most are sent with nothing typed after it.
#[test]
fn bian_remembers_a_word_given_back_last_in_a_field() {
    for (at, (keys, sent)) in [("uesugi^ ", true), ("uesugi^", true), ("uesugi^ ", false)].into_iter().enumerate() {
        for private in [false, true] {
            let store = own_store(&format!("bian-given-back-{at}-{private}"));
            store.set_learning_mode(if private { LearningMode::Frozen } else { LearningMode::Learn });
            let typed = |keys: &str| {
                let mut w = Word::new(Method::BiAn, lists());
                w.set_store(Some(&store));
                let mut field = String::new();
                type_bian(&mut w, &mut field, keys, false);
                (w, field)
            };
            assert_eq!(typed("uesugi ").1, "tré trơi ", "not remembered yet");
            let (mut w, _) = typed(keys);
            if sent { w.message_sent() } else { w.new_field() }
            let want = if private { "tré trơi " } else { "uesugi " };
            assert_eq!(typed("uesugi ").1, want, "{keys:?}, sent: {sent}, private: {private}");
        }
    }
}

#[test]
fn bian_remembers_nothing_typed_before_a_forget() {
    let store = own_store("bian-given-back-forgotten");
    store.set_learning_mode(LearningMode::Learn);
    let mut w = Word::new(Method::BiAn, lists());
    w.set_store(Some(&store));
    let mut field = String::new();
    type_bian(&mut w, &mut field, "uesugi^", false);
    store.forget().unwrap();
    type_bian(&mut w, &mut field, "s nam ", false);
    assert_eq!(field, "uesugis nam ");
    let mut w = Word::new(Method::BiAn, lists());
    w.set_store(Some(&store));
    let mut next = String::new();
    type_bian(&mut w, &mut next, "uesugis ", false);
    assert_ne!(next, "uesugis ");
}

/// The keyboard turns learning back on as the next field starts, before the engine of the private
/// field is let go.
#[test]
fn bian_learns_nothing_of_a_private_field_from_the_next_one() {
    let leaves: [fn(&mut Word); 2] = [
        |w| {
            w.key('v');
        },
        |w| w.message_sent(),
    ];
    for (at, leave) in leaves.into_iter().enumerate() {
        let store = own_store(&format!("bian-private-{at}"));
        for _ in 0..3 {
            let mut w = Word::new(Method::BiAn, lists());
            w.set_store(Some(&store));
            store.set_learning_mode(LearningMode::Frozen);
            type_bian(&mut w, &mut String::new(), "vvtjmeofk ", false);
            w.reset();
            store.set_learning_mode(LearningMode::Learn);
            leave(&mut w);
        }
        assert!((learned_cat(&store) - 1.0).abs() < 1e-9, "{at}");
    }
}

#[test]
fn bian_types_abbreviations_with_d_stroke() {
    for (keys, want) in [("ddk ", "đk "), ("sddt ", "sđt "), ("DDK ", "ĐK "), ("ddk,", "đk,")] {
        for starts_over in [false, true] {
            let mut field = String::new();
            type_bian(&mut suggesting_bian(), &mut field, keys, starts_over);
            assert_eq!(field, want, "{keys:?} {starts_over}");
        }
    }
}

#[test]
fn bian_weighs_keys_by_the_sentence() {
    let ranked = |keys: &str, tried: &[char]| {
        let mut w = Word::new(Method::BiAn, lists());
        w.set_store(Some(store()));
        type_bian(&mut w, &mut String::new(), keys, false);
        w.rank_keys(tried, true)
    };
    // "nam" goes on from "việt" more often than "nem".
    let after = ranked("vvtjn", &['a', 'e']);
    assert!(after[0] > after[1] && after[1] > 0.0, "{after:?}");
}

#[test]
fn bian_labels_every_key_that_leads_to_a_word() {
    // "huống", "huế", "thủy", "xoong": vowels few words have after that first key.
    for (keys, next, word) in [("h", 'b', "hbgs"), ("h", 'm', "hms"), ("o", 'y', "oyr"), ("xoo", 'g', "xoog ")] {
        let mut w = Word::new(Method::BiAn, lists());
        type_bian(&mut w, &mut String::new(), keys, false);
        let labels = w.key_labels().unwrap();
        let listed = labels.split("\n\n").next().unwrap().lines().any(|line| line.starts_with(next));
        assert!(listed, "{next} after {keys}, for {word}: {labels}");
    }
    let mut field = String::new();
    type_bian(&mut Word::new(Method::BiAn, lists()), &mut field, "hbgs", false);
    assert_eq!(field, "huống ");
}

/// `cargo test --release --test suggest time_bian -- --ignored --nocapture`
#[test]
#[ignore = "timing"]
fn time_bian_first_letters() {
    let time = |w: &mut Word, key: char| {
        let start = std::time::Instant::now();
        w.key(key);
        w.suggestions();
        start.elapsed().as_secs_f64() * 1000.0
    };
    for field in 0..3 {
        let mut w = suggesting_bian();
        let times: Vec<String> = "ktvcn".chars().map(|key| {
            let first = time(&mut w, key);
            let start = std::time::Instant::now();
            w.rank_keys(&['a', 's', 'e', ' '], true);
            let rank = start.elapsed().as_secs_f64() * 1000.0;
            w.reset();
            w.new_field();
            format!("{key} {first:.1} rank {rank:.2}")
        }).collect();
        println!("field {field}, ms: {}", times.join(", "));
    }
}

/// How much more likely "nam" is after "việt" for what was learned; 1 for nothing.
fn learned_nam(store: &SharedStore) -> f64 {
    let mut w = Word::new(Method::Telex, lists());
    w.set_store(Some(store));
    type_keys(&mut w, &mut String::new(), "vieejt ");
    w.rank_words(&["nam"], true)[0] / w.rank_words(&["nam"], false)[0]
}

#[test]
fn bian_learns_a_last_word_sent_with_no_space() {
    let store = own_store("bian-last-word");
    store.set_learning_mode(LearningMode::Learn);
    for _ in 0..3 {
        let mut w = Word::new(Method::BiAn, lists());
        w.set_store(Some(&store));
        type_bian(&mut w, &mut String::new(), "vvtjnam", false);
        w.message_sent();
    }
    assert!(learned_nam(&store) > 1.0 + 1e-9);
}

#[test]
fn bian_goes_back_to_a_word_through_what_was_typed_after_it() {
    for (keys, want) in [
        ("mif nam<<<<<h", "minh"),
        ("mif nam<<<<<hf", "mình "),
        ("mif h<<<h", "minh"),
        ("vvtj mif nam<<<<<hf", "việt mình "),
        ("mif, nam<<<<", "mì,"),
        ("mif,<<h", "minh"),
    ] {
        for starts_over in [false, true] {
            let mut field = String::new();
            type_bian(&mut suggesting_bian(), &mut field, keys, starts_over);
            assert_eq!(field, want, "{keys:?} {starts_over}");
        }
    }
}

#[test]
fn bian_goes_on_after_a_tone_key_typed_too_early() {
    for (keys, want) in [
        ("mif<h", "minh"),
        ("mif<hf", "mình "),
        ("mif nam<<<<hf", "mình "),
        ("mif<j", "mị "),
        ("mif<", "mì"),
        ("mif<,", "mì,"),
        ("mi <hf", "mình "),
    ] {
        for starts_over in [false, true] {
            let mut field = String::new();
            type_bian(&mut suggesting_bian(), &mut field, keys, starts_over);
            assert_eq!(field, want, "{keys:?} {starts_over}");
        }
    }
    let mut w = suggesting_bian();
    type_bian(&mut w, &mut String::new(), "mif<", false);
    assert!(w.key_labels().unwrap().contains("h\tnh\n"));
    assert!(w.suggestions().iter().any(|word| word == "mình"), "{:?}", w.suggestions());
}
