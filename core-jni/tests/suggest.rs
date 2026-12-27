//! The suggestion box through the bridge, with the core's real word table.

use ngosen_android::store::{self, Buffer, SharedStore};
use ngosen_android::word::{Method, Word};
use ngosen_bamboo::typing::Lists;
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
    STORE.get_or_init(|| {
        let data = core_data();
        let bytes = std::fs::read(data.join("diacritics.timsen")).unwrap();
        let names = std::fs::read(data.join("diacritics.names")).unwrap();
        let mut table = Buffer::with_capacity(bytes.len()).unwrap();
        table.grow(bytes.len()).unwrap().copy_from_slice(&bytes);
        let dir = std::env::temp_dir().join(format!("ngosen-suggest-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        store::open(table, &names, &dir.join("learned")).expect("the shipped table opens")
    })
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
fn a_phrase_takes_the_third_place_once_its_first_word_is_typed() {
    let mut plain = suggesting();
    let mut w = suggesting();
    w.set_offering_phrases(true);
    // Kept in the fields after the first too.
    for _ in 0..2 {
        let (mut field, mut other) = (String::new(), String::new());
        type_keys(&mut w, &mut field, "con");
        type_keys(&mut plain, &mut other, "con");
        assert!(!w.suggestions().iter().any(|s| s == "công ty"));
        type_keys(&mut w, &mut field, "g");
        type_keys(&mut plain, &mut other, "g");
        let (with, without) = (w.suggestions(), plain.suggestions());
        assert_eq!(with[2], "công ty", "{with:?}");
        let words: Vec<_> = with.iter().filter(|s| *s != "công ty").collect();
        assert_eq!(words, without.iter().collect::<Vec<_>>());
        w.new_field();
        plain.new_field();
    }
}

#[test]
fn a_picked_phrase_is_written_whole_and_backspace_takes_it_back() {
    let mut w = suggesting();
    w.set_offering_phrases(true);
    let mut field = String::new();
    type_keys(&mut w, &mut field, "cong");
    let words = w.suggestions();
    let i = words.iter().position(|s| s == "công ty").unwrap();
    assert!(w.pick(i));
    assert_eq!(w.take_commit(), "công ty ");
    assert_eq!(w.take_back_pick().as_deref(), Some("công ty "));
    assert_eq!(w.preedit(), "cong");
}

#[test]
fn every_offer_beside_a_phrase_picks_itself() {
    let count = {
        let mut w = suggesting();
        w.set_offering_phrases(true);
        type_keys(&mut w, &mut String::new(), "cong");
        w.suggestions().len()
    };
    assert!(count >= 3);
    for i in 0..count {
        let mut w = suggesting();
        w.set_offering_phrases(true);
        type_keys(&mut w, &mut String::new(), "cong");
        let word = w.suggestions()[i].clone();
        assert!(w.pick(i));
        assert_eq!(w.take_commit(), format!("{word} "));
    }
}

#[test]
fn a_phrase_from_an_old_list_is_refused() {
    let mut w = suggesting();
    w.set_offering_phrases(true);
    let mut field = String::new();
    type_keys(&mut w, &mut field, "cong");
    assert_eq!(w.suggestions()[2], "công ty");
    type_keys(&mut w, &mut field, "o");
    assert_eq!(field, "công");
    assert!(!w.pick(2));
}

#[test]
fn asking_for_phrases_leaves_a_key_moved_across_a_space_to_backspace() {
    for keys in ["truowc s", "cais nafyl", "nguoif wddi ", "caf fee "] {
        let typed = |phrases: bool| {
            let mut w = suggesting();
            w.set_changing(true);
            w.set_moving_slipped_keys(true);
            w.set_moving_keys_at_once(true);
            w.set_offering_phrases(phrases);
            w.new_field();
            let mut field = String::new();
            for key in keys.chars() {
                type_keys(&mut w, &mut field, &key.to_string());
                w.suggestions();
            }
            (field, w.undo_space_slip())
        };
        assert_eq!(typed(true), typed(false), "{keys}");
    }
    let mut w = suggesting();
    w.set_changing(true);
    w.set_moving_slipped_keys(true);
    w.set_moving_keys_at_once(true);
    w.set_offering_phrases(true);
    w.new_field();
    type_keys(&mut w, &mut String::new(), "truowc s");
    w.suggestions();
    assert!(w.undo_space_slip().is_some());
}

#[test]
fn a_word_said_twice_is_no_phrase_to_offer() {
    for keys in ["he", "ha", "luoon", "daanf", "Luoon"] {
        let mut w = suggesting();
        w.set_offering_phrases(true);
        type_keys(&mut w, &mut String::new(), keys);
        let words = w.suggestions();
        let twice = |s: &String| s.to_lowercase().split_once(' ').is_some_and(|(a, b)| a == b);
        assert!(!words.iter().any(twice), "{words:?}");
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
