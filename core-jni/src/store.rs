//! Đoán dấu's word table and what it learns, shared by every field.

use ngosen_bamboo::typing::{LearningMode, Lists, Settings, Store, Typing};
use std::ops::Deref;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::sync::atomic::{AtomicU64, Ordering};

/// The table's bytes, filled a chunk at a time so the keyboard never holds a second 12 MB copy
/// on the Java side. Every allocation is fallible: on a phone short of memory the keyboard goes
/// on without Đoán dấu instead of aborting, which it would on a failed infallible allocation.
pub struct Buffer(Vec<u8>);

impl Buffer {
    /// None when `len` bytes cannot be had. `len` is only a hint: [`Buffer::grow`] goes past it.
    pub fn with_capacity(len: usize) -> Option<Buffer> {
        let mut bytes = Vec::new();
        bytes.try_reserve_exact(len).ok()?;
        Some(Buffer(bytes))
    }

    /// Room for `n` more bytes at the end, zeroed, to copy a chunk into without another
    /// allocation; None, leaving the buffer as it was, when there is no memory for it.
    pub fn grow(&mut self, n: usize) -> Option<&mut [u8]> {
        self.0.try_reserve(n).ok()?;
        let len = self.0.len();
        self.0.resize(len + n, 0);
        Some(&mut self.0[len..])
    }
}

/// The core's store as the bridge hands it out, with a count of the changes after which a
/// field's open sentence must not be learned: learning switched, or everything forgotten. The
/// core drops such a sentence itself, but the word still being typed, committed when the field
/// is left, would start a new one; [`crate::word::Word`] checks the count first.
#[derive(Clone)]
pub struct SharedStore {
    store: Store,
    changes: Arc<AtomicU64>,
    learned: PathBuf,
}

impl SharedStore {
    pub fn store(&self) -> &Store {
        &self.store
    }

    /// The file learned into; the user's own words are beside it.
    pub fn learned(&self) -> &Path {
        &self.learned
    }

    /// Changes made so far; compare two readings.
    pub fn changes(&self) -> u64 {
        self.changes.load(Ordering::SeqCst)
    }

    pub fn set_learning(&self, on: bool) {
        self.set_learning_mode(if on { LearningMode::Learn } else { LearningMode::Off });
    }

    /// [`LearningMode::Off`] only for the user's learning switch: it drops what every field
    /// counted toward keeping a word. A field that must not teach the store is
    /// [`LearningMode::Frozen`].
    pub fn set_learning_mode(&self, mode: LearningMode) {
        self.changes.fetch_add(1, Ordering::SeqCst);
        self.store.set_learning_mode(mode);
    }

    /// Counted before it starts, so a field left while it runs does not commit its word.
    pub fn forget(&self) -> Result<(), String> {
        self.changes.fetch_add(1, Ordering::SeqCst);
        let forgot = self.store.forget();
        // A forget that failed may have cleared memory before putting the user's own words back.
        if forgot.is_err() {
            let _ = self.store.load_mine();
        }
        forgot
    }
}

impl Deref for SharedStore {
    type Target = Store;

    fn deref(&self) -> &Store {
        &self.store
    }
}

/// Opens the shipped `table` with the `extras` list and the learned words kept in `path`.
/// None when the table does not load or `path` is a directory; the keyboard then types
/// without Đoán dấu rather than failing.
pub fn open(table: Buffer, extras: &[u8], path: &Path) -> Option<SharedStore> {
    let store = Store::open(table.0, extras, path).ok()?;
    // The core builds its completion index, shared by every field, the first time a field turns
    // the suggestion box on. Built here, on the loader's thread, the main thread never waits.
    let lists = Lists::new("", "");
    let mut warm = Typing::new(&Settings::default(), &lists);
    warm.set_store(Some(&store));
    warm.set_suggesting(true);
    // The user's own words are pinned in memory only, so each process reads them again; nothing
    // is written when they are learned already.
    let _ = store.load_mine();
    Some(SharedStore {
        store,
        changes: Arc::new(AtomicU64::new(0)),
        learned: path.to_path_buf(),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_dir(name: &str) -> std::path::PathBuf {
        let dir = std::env::temp_dir().join(format!("ngosen-{name}-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn a_table_that_does_not_load_gives_none() {
        let dir = temp_dir("store");
        let mut table = Buffer::with_capacity(4).unwrap();
        table.grow(11).unwrap().copy_from_slice(b"not a table");
        assert!(open(table, b"", &dir.join("learned")).is_none());
        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn a_directory_for_the_learned_file_gives_none() {
        let dir = temp_dir("store-dir");
        // Fails on the path before the table is read, so any bytes do.
        assert!(open(Buffer::with_capacity(0).unwrap(), b"", &dir).is_none());
        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn grows_past_the_hint_and_refuses_what_cannot_be_had() {
        let mut table = Buffer::with_capacity(2).unwrap();
        table.grow(3).unwrap().copy_from_slice(b"abc");
        table.grow(2).unwrap().copy_from_slice(b"de");
        assert_eq!(table.0, b"abcde");
        assert!(table.grow(usize::MAX).is_none());
        assert_eq!(table.0, b"abcde");
        assert!(Buffer::with_capacity(usize::MAX).is_none());
    }
}

/// Learning through the bridge, on the shipped table: what the keyboard relies on.
#[cfg(test)]
pub(crate) mod learning {
    use super::*;
    use crate::word::{FIXING_CAUTIOUS, FIXING_OFF, Method, Word};
    use std::path::PathBuf;

    /// The shipped table, from the core checkout cargo fetched; found through `cargo metadata`,
    /// since cargo runs the test.
    pub(crate) fn table() -> Buffer {
        let cargo = std::env::var("CARGO").expect("run by cargo");
        let out = std::process::Command::new(cargo)
            .args(["metadata", "--format-version", "1", "--locked"])
            .current_dir(env!("CARGO_MANIFEST_DIR"))
            .output()
            .unwrap();
        let json = String::from_utf8_lossy(&out.stdout);
        let Some(manifest) = json
            .split('"')
            .find(|s| s.ends_with("/bamboo-rs/Cargo.toml"))
        else {
            panic!(
                "core not found by cargo metadata ({}): {}",
                out.status,
                String::from_utf8_lossy(&out.stderr)
            );
        };
        let data = PathBuf::from(manifest)
            .parent()
            .unwrap()
            .join("../data/diacritics.timsen");
        let bytes = std::fs::read(data).unwrap();
        let mut table = Buffer::with_capacity(bytes.len()).unwrap();
        table.grow(bytes.len()).unwrap().copy_from_slice(&bytes);
        table
    }

    struct Dir(PathBuf);

    impl Dir {
        fn new(name: &str) -> Dir {
            let dir =
                std::env::temp_dir().join(format!("ngosen-learn-{name}-{}", std::process::id()));
            let _ = std::fs::remove_dir_all(&dir);
            std::fs::create_dir_all(&dir).unwrap();
            Dir(dir)
        }

        fn learned(&self) -> PathBuf {
            self.0.join("learned")
        }

        /// What every file the store keeps holds, as text.
        fn kept(&self) -> String {
            let mut all = String::new();
            for entry in std::fs::read_dir(&self.0).unwrap() {
                all += &std::fs::read_to_string(entry.unwrap().path()).unwrap_or_default();
            }
            all
        }
    }

    impl Drop for Dir {
        fn drop(&mut self) {
            let _ = std::fs::remove_dir_all(&self.0);
        }
    }

    /// Types `keys` into a new field, as the keyboard does, and returns the suggestions then.
    fn type_in(store: &SharedStore, keys: &str) -> Vec<String> {
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(store));
        w.set_suggesting(true);
        for c in keys.chars() {
            w.key(c);
            w.take_commit();
        }
        w.suggestions()
    }

    /// Types the sentence that makes `bàn` come first after `toi`, which it never does on the
    /// table alone, often enough to be learned and offered.
    fn teach(store: &SharedStore) {
        for _ in 0..3 {
            type_in(store, "toi bafn banhs mif. ");
        }
    }

    fn offers_ban(store: &SharedStore) -> bool {
        type_in(store, "toi ").contains(&"bàn".to_owned())
    }

    /// Types `keys` into a new field with words allowed to change, and returns the field.
    fn fixed_in(store: &SharedStore, wide: bool, method: Method, keys: &str) -> String {
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(store));
        w.set_changing(true);
        w.set_wide_fixing(wide);
        // A new field and a method change keep the switch.
        w.new_field();
        w.set_method(Method::Vni);
        w.set_method(method);
        let mut field = String::new();
        for c in keys.chars() {
            let took = w.key(c);
            field += &w.take_commit();
            if !took {
                field.push(c);
            }
            if let Some((old, new)) = w.take_change() {
                field.truncate(field.len() - old.len());
                field += &new;
            }
        }
        field + w.preedit()
    }

    #[test]
    fn wide_fixing_fixes_a_syllable_one_key_off_only_when_on() {
        let dir = Dir::new("wide");
        let store = open(table(), b"", &dir.learned()).unwrap();
        assert_eq!(fixed_in(&store, false, Method::Telex, "lhoong "), "lhoong ");
        assert_eq!(fixed_in(&store, true, Method::Telex, "lhoong "), "không ");
    }

    #[test]
    fn slip_fixing_fixes_a_known_word_a_near_touch_typed_and_stays_across_fields() {
        let dir = Dir::new("slip");
        let store = open(table(), b"", &dir.learned()).unwrap();
        let typed = |margin| {
            let mut w = Word::new(Method::Telex, &Lists::new("", ""));
            w.set_store(Some(&store));
            w.set_changing(true);
            w.set_slip_fixing(margin);
            w.new_field();
            let mut field = String::new();
            for (i, c) in "tooi ddanf ".chars().enumerate() {
                // The f touched at the very edge of g.
                if i == 9 {
                    w.key_tapped(c, &[('g', 0.95)]);
                } else {
                    w.key(c);
                }
                field += &w.take_commit();
                if let Some((old, new)) = w.take_change() {
                    field.truncate(field.len() - old.len());
                    field += &new;
                }
            }
            field
        };
        assert_eq!(typed(None), "tôi đàn ");
        assert_eq!(typed(Some(4.0)), "tôi đang ");
    }

    #[test]
    fn the_next_word_offers_the_fix_of_a_slip_and_stays_on_across_fields() {
        let dir = Dir::new("slip-offer");
        let store = open(table(), b"", &dir.learned()).unwrap();
        let offered = |offering| {
            let mut w = Word::new(Method::Telex, &Lists::new("", ""));
            w.set_store(Some(&store));
            w.set_changing(true);
            w.set_slip_fixing(Some(4.0));
            w.set_slip_offering(offering);
            w.new_field();
            let mut offers = Vec::new();
            for (i, c) in "ddanf nghe ".chars().enumerate() {
                // The f touched at the very edge of g.
                if i == 4 {
                    w.key_tapped(c, &[('g', 0.95)]);
                } else {
                    w.key(c);
                }
                w.take_commit();
                w.take_change();
                offers.extend(w.slip_offer());
            }
            let taken = w.take_slip_offer();
            (offers, taken)
        };
        assert_eq!(offered(None), (vec![], None));
        let offer = ("đàn nghe ".to_string(), "đang nghe ".to_string());
        assert_eq!(offered(Some(-100.0)), (vec![offer.clone()], Some(offer)));
    }

    #[test]
    fn a_key_typed_after_the_space_moves_back_and_stays_on_across_fields() {
        let dir = Dir::new("space-slip");
        let store = open(table(), b"", &dir.learned()).unwrap();
        let typed = |moving| {
            let mut w = Word::new(Method::Telex, &Lists::new("", ""));
            w.set_store(Some(&store));
            w.set_changing(true);
            w.set_moving_slipped_keys(moving);
            w.new_field();
            let mut field = String::new();
            for c in "nguoif wddi ".chars() {
                w.key(c);
                field += &w.take_commit();
                if let Some((old, new)) = w.take_change() {
                    field.truncate(field.len() - old.len());
                    field += &new;
                }
            }
            let undo = w.undo_space_slip();
            (field, undo)
        };
        assert_eq!(typed(false), ("nguoif wddi ".to_string(), None));
        let undo = ("người đi ".to_string(), "nguoif wddi ".to_string());
        assert_eq!(typed(true), ("người đi ".to_string(), Some(undo)));
    }

    #[test]
    fn a_tone_key_after_the_space_goes_back_at_once_across_fields() {
        let dir = Dir::new("space-slip-now");
        let store = open(table(), b"", &dir.learned()).unwrap();
        let typed = |at_once| {
            let mut w = Word::new(Method::Telex, &Lists::new("", ""));
            w.set_store(Some(&store));
            w.set_changing(true);
            w.set_moving_slipped_keys(true);
            w.set_moving_keys_at_once(at_once);
            w.new_field();
            let mut field = String::new();
            for c in "truowc s".chars() {
                w.key(c);
                field += &w.take_commit();
                if let Some((old, new)) = w.take_change() {
                    field.truncate(field.len() - old.len());
                    field += &new;
                }
            }
            (field, w.preedit().to_string())
        };
        assert_eq!(typed(false), ("truowc ".to_string(), "s".to_string()));
        assert_eq!(typed(true), ("trước ".to_string(), String::new()));
    }

    #[test]
    fn the_first_word_of_a_field_gets_marks() {
        let dir = Dir::new("first-word");
        let store = open(table(), b"", &dir.learned()).unwrap();
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(&store));
        w.set_changing(true);
        w.set_guessing(true, 1);
        w.new_field();
        let mut field = String::new();
        for c in "Khong biet ".chars() {
            w.key(c);
            field += &w.take_commit();
            if let Some((old, new)) = w.take_change() {
                field.truncate(field.len() - old.len());
                field += &new;
            }
        }
        assert_eq!(field, "Không biết ");
    }

    #[test]
    fn learned_words_are_offered_and_come_back_after_reopening() {
        let dir = Dir::new("reopen");
        let store = open(table(), b"", &dir.learned()).unwrap();
        assert!(!offers_ban(&store));
        store.set_learning(true);
        teach(&store);
        assert_eq!(type_in(&store, "toi ")[0], "bàn");
        assert!(store.save_and_wait().is_ok());
        drop(store);
        let store = open(table(), b"", &dir.learned()).unwrap();
        assert!(store.problem().is_none());
        assert_eq!(type_in(&store, "toi ")[0], "bàn");
    }

    #[test]
    fn learning_off_learns_nothing() {
        let dir = Dir::new("off");
        let store = open(table(), b"", &dir.learned()).unwrap();
        // Off from the start, and turned off again after being on.
        teach(&store);
        store.set_learning(true);
        store.set_learning(false);
        teach(&store);
        assert!(!offers_ban(&store));
        assert!(store.save_and_wait().is_ok());
        assert!(!dir.kept().contains("bàn"));
    }

    #[test]
    fn forgetting_clears_memory_and_disk() {
        let dir = Dir::new("forget");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        teach(&store);
        assert!(store.save_and_wait().is_ok());
        assert!(dir.kept().contains("bàn"));
        assert!(store.forget().is_ok());
        assert!(!offers_ban(&store));
        for word in ["bàn", "bánh", "mì", "toi"] {
            assert!(!dir.kept().contains(word), "{word} kept");
        }
        drop(store);
        let store = open(table(), b"", &dir.learned()).unwrap();
        assert!(!offers_ban(&store));
    }

    #[test]
    fn forgetting_while_a_save_runs_leaves_nothing() {
        let dir = Dir::new("forget-saving");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        teach(&store);
        assert!(store.save());
        assert!(store.forget().is_ok());
        assert!(!dir.kept().contains("bàn"));
        assert!(!offers_ban(&store));
    }

    /// On a phone a message mostly ends with the app's Send button, not a full stop: the field
    /// is left mid-sentence, and what was typed there must still be learned.
    #[test]
    fn a_field_left_mid_sentence_is_learned() {
        let dir = Dir::new("left");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(&store));
        for _ in 0..3 {
            for c in "toi bafn banhs mif".chars() {
                w.key(c);
                w.take_commit();
            }
            w.new_field();
        }
        assert!(offers_ban(&store));
    }

    /// Types `sentences`, each in a field of its own, and lists the words typed by hand learned.
    fn typed_words_after(store: &SharedStore, counting: bool, sentences: &[&str]) -> Vec<String> {
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(store));
        w.set_changing(true);
        w.set_counting_plain_words(counting);
        for s in sentences {
            commits(&mut w, s);
            w.new_field();
        }
        let (_, words) = w.typed_words_since(None).unwrap();
        words.into_iter().map(|(w, _)| w).collect()
    }

    #[test]
    fn a_word_typed_by_hand_twice_is_listed_for_swipes_and_the_list_says_when_it_changed() {
        let dir = Dir::new("typed");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(&store));
        let (seen, none) = w.typed_words_since(None).unwrap();
        assert!(none.is_empty());
        assert!(w.typed_words_since(Some(seen)).is_none());
        let s = "tooi dungf vscode nhes. ";
        assert_eq!(typed_words_after(&store, true, &[s, s, "xong. "]), ["vscode"]);
        assert!(w.typed_words_since(Some(seen)).is_some());
    }

    /// Every switch of apps passes a field of no type, which may not learn: a word seen once
    /// before it must still count when it comes again after.
    #[test]
    fn a_field_that_may_not_learn_between_sightings_keeps_the_first() {
        let dir = Dir::new("typed-frozen");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(&store));
        w.set_changing(true);
        for s in ["ddi awn quans phuongnam nhes ", "ddi awn quans phuongnam nhes ", "xong "] {
            store.set_learning_mode(LearningMode::Learn);
            w.new_field();
            commits(&mut w, s);
            w.new_field();
            store.set_learning_mode(LearningMode::Frozen);
            w.new_field();
        }
        store.set_learning_mode(LearningMode::Learn);
        w.new_field();
        let (_, words) = w.typed_words_since(None).unwrap();
        assert_eq!(words, [("phuongnam".to_string(), 1)]);
    }

    #[test]
    fn a_field_that_counts_no_plain_words_teaches_none() {
        let dir = Dir::new("typed-off");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        let s = "tooi dungf vscode nhes. ";
        assert!(typed_words_after(&store, false, &[s, s, s, "xong. "]).is_empty());
    }

    #[test]
    fn the_last_word_of_a_sent_message_is_learned() {
        let dir = Dir::new("typed-sent");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(&store));
        w.set_changing(true);
        for _ in 0..2 {
            // As the keyboard does: the app empties the field with the word still being typed.
            commits(&mut w, "tooi dungf vscode");
            w.message_sent();
        }
        commits(&mut w, "xong. ");
        let (_, words) = w.typed_words_since(None).unwrap();
        assert_eq!(words, [("vscode".to_string(), 1)]);
    }

    /// A field where learned words do not weigh (a private one, learning off) swipes none of
    /// the words typed by hand; the list comes back in the next field that learns.
    #[test]
    fn typed_words_for_swipes_are_none_where_learned_words_do_not_weigh() {
        let dir = Dir::new("typed-unlearned");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(&store));
        w.set_changing(true);
        for s in ["tooi dungf vscode nhes ", "tooi dungf vscode nhes ", "xong. "] {
            commits(&mut w, s);
            w.new_field();
        }
        let (seen, words) = w.typed_words_for_swipes(None, true).unwrap();
        assert_eq!(words.len(), 1);
        let (hidden, none) = w.typed_words_for_swipes(Some(seen), false).unwrap();
        assert!(none.is_empty());
        assert!(w.typed_words_for_swipes(Some(hidden), false).is_none());
        let (_, back) = w.typed_words_for_swipes(Some(hidden), true).unwrap();
        assert_eq!(back, words);
    }

    /// The keyboard turns learning back on as the next field starts, before the sentence left
    /// in a private field ends: that sentence must still learn nothing.
    #[test]
    fn a_private_field_left_mid_sentence_learns_nothing() {
        // Frozen is what the keyboard gives a private field; Off is the user's switch.
        for (name, mode) in [("private-frozen", LearningMode::Frozen), ("private-off", LearningMode::Off)] {
            let dir = Dir::new(name);
            let store = open(table(), b"", &dir.learned()).unwrap();
            let mut w = Word::new(Method::Telex, &Lists::new("", ""));
            w.set_store(Some(&store));
            for _ in 0..3 {
                store.set_learning_mode(mode);
                for c in "toi bafn banhs mif".chars() {
                    w.key(c);
                    w.take_commit();
                }
                store.set_learning(true);
                w.new_field();
            }
            assert!(!offers_ban(&store), "{name}");
            assert!(store.save_and_wait().is_ok());
            for word in ["bàn", "bánh", "mì"] {
                assert!(!dir.kept().contains(word), "{name}: {word} kept: {}", dir.kept());
            }
        }
    }

    /// The keyboard ends the field's sentence when it hides and again as the next field
    /// starts: fields with nothing typed must add nothing.
    #[test]
    fn fields_with_nothing_typed_learn_nothing() {
        let dir = Dir::new("empty");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(&store));
        for _ in 0..5 {
            w.new_field();
        }
        assert!(store.save_and_wait().is_ok());
        assert!(!dir.kept().contains("</s>"), "{}", dir.kept());
    }

    /// The word still being typed when the field is left is in the field already, often the
    /// last word of a message: it is learned with the rest.
    #[test]
    fn a_field_left_mid_sentence_learns_its_last_word() {
        let dir = Dir::new("last");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(&store));
        for c in "toi bafn banhs mif".chars() {
            w.key(c);
            w.take_commit();
        }
        w.new_field();
        assert!(store.save_and_wait().is_ok());
        assert!(dir.kept().contains("bánh\tmì"), "{}", dir.kept());
    }

    /// What was typed before a forget stays forgotten, even when the field is left only after.
    #[test]
    fn forgetting_with_a_word_open_keeps_it_out() {
        let dir = Dir::new("forget-open");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        teach(&store);
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(&store));
        for c in "toi bafn banhs mif".chars() {
            w.key(c);
            w.take_commit();
        }
        assert!(store.forget().is_ok());
        w.new_field();
        assert!(store.save_and_wait().is_ok());
        for word in ["bàn", "bánh", "mì"] {
            assert!(!dir.kept().contains(word), "{word} kept: {}", dir.kept());
        }
    }

    /// The word open during a forget, finished by a full stop afterwards: the core leaves a
    /// word begun before the forget out of learning.
    #[test]
    fn forgetting_then_a_full_stop_keeps_the_open_word_out() {
        let dir = Dir::new("forget-stop");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(&store));
        for c in "toi bafn banhs mif".chars() {
            w.key(c);
            w.take_commit();
        }
        assert!(store.forget().is_ok());
        for c in ". ".chars() {
            w.key(c);
            w.take_commit();
        }
        assert!(store.save_and_wait().is_ok());
        for word in ["bàn", "bánh", "mì"] {
            assert!(!dir.kept().contains(word), "{word} kept: {}", dir.kept());
        }
    }

    /// Types `keys` and returns what they committed, as the keyboard writes it.
    fn commits(w: &mut Word, keys: &str) -> String {
        let mut out = String::new();
        for c in keys.chars() {
            w.key(c);
            out += &w.take_commit();
        }
        out
    }

    /// `typo` and Space, then Backspace right after, as the composer does it where words may
    /// change: the Space goes and the word is reopened, then erased and `meant` typed over it.
    fn type_over(w: &mut Word, typo: &str, meant: &str) {
        commits(w, &format!("{typo} "));
        w.reopen(typo);
        for _ in typo.chars() {
            w.backspace();
        }
        commits(w, &format!("{meant} "));
    }

    #[test]
    fn a_word_typed_over_twice_is_corrected_where_words_may_change() {
        let dir = Dir::new("corrections");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(&store));
        w.set_changing(true);
        type_over(&mut w, "ohim", "phims");
        assert_eq!(commits(&mut w, "ohim "), "ohim ", "once is not enough");
        type_over(&mut w, "ohim", "phims");
        assert_eq!(commits(&mut w, "ohim "), "phím ");
    }

    #[test]
    fn with_fixing_off_a_word_typed_over_is_not_corrected() {
        let dir = Dir::new("corrections-fixing-off");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(&store));
        w.set_changing(true);
        type_over(&mut w, "ohim", "phims");
        type_over(&mut w, "ohim", "phims");
        // Adding marks stays on: learned corrections are typo fixes, so they go with fixing.
        w.set_guessing(true, FIXING_OFF);
        assert_eq!(commits(&mut w, "ohim "), "ohim ");
        w.set_guessing(true, FIXING_CAUTIOUS);
        assert_eq!(commits(&mut w, "ohim "), "phím ");
    }

    #[test]
    fn a_new_field_keeps_correcting() {
        let dir = Dir::new("corrections-new-field");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(&store));
        w.set_changing(true);
        // Lists loading late, or a method change, make a new engine for the same field.
        w.new_field();
        type_over(&mut w, "ohim", "phims");
        type_over(&mut w, "ohim", "phims");
        assert_eq!(commits(&mut w, "ohim "), "phím ");
    }

    #[test]
    fn with_changes_off_nothing_is_corrected() {
        let dir = Dir::new("corrections-off");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(Some(&store));
        for _ in 0..3 {
            type_over(&mut w, "ohim", "phims");
        }
        assert_eq!(commits(&mut w, "ohim "), "ohim ");
    }

    /// A field at `keys`, typed as the keyboard types, on `store` when given.
    fn field_at(store: Option<&SharedStore>, keys: &str) -> Word {
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        w.set_store(store);
        for c in keys.chars() {
            w.key(c);
            w.take_commit();
        }
        w
    }

    #[test]
    fn ranking_without_a_store_is_all_zero() {
        assert_eq!(
            field_at(None, "toi vie").rank_keys(&['t', 'q', ' '], true),
            [0.0; 3]
        );
    }

    #[test]
    fn ranking_weighs_the_words_a_key_grows() {
        let dir = Dir::new("rank");
        let store = open(table(), b"", &dir.learned()).unwrap();
        let scores = field_at(Some(&store), "toi vie").rank_keys(&['t', 'q', ' '], true);
        assert!(scores[0] > 0.0, "{scores:?}");
        // No word grows from "vieq"; Space scores "vie" as a whole word, far below "việt".
        assert_eq!(scores[1], 0.0, "{scores:?}");
        assert!(scores[2] > 0.0 && scores[2] < scores[0] / 100.0, "{scores:?}");
    }

    #[test]
    fn ranking_without_learned_words_uses_the_table_only() {
        let fresh = Dir::new("rank-fresh");
        let untaught = open(table(), b"", &fresh.learned()).unwrap();
        let dir = Dir::new("rank-taught");
        let taught = open(table(), b"", &dir.learned()).unwrap();
        taught.set_learning(true);
        teach(&taught);
        let keys = ['a', 'e'];
        let table_only = field_at(Some(&untaught), "toi b").rank_keys(&keys, true);
        let mut at = field_at(Some(&taught), "toi b");
        assert_eq!(at.rank_keys(&keys, false), table_only);
        assert_ne!(at.rank_keys(&keys, true), table_only);
    }

    /// Space drops a stray last key here (`đượcd` commits `được`), so ranking scores the word
    /// it would commit, and ranking leaves that drop to the real Space.
    #[test]
    fn ranking_space_scores_the_word_space_commits() {
        let dir = Dir::new("rank-tail");
        let store = open(table(), b"", &dir.learned()).unwrap();
        // Any keep list turns on dropping a stray key at Space.
        let mut w = Word::new(Method::Telex, &Lists::new("", "ok\n"));
        w.set_store(Some(&store));
        for c in "toi dduowcjd".chars() {
            w.key(c);
            w.take_commit();
        }
        let scores = w.rank_keys(&['n', ' '], true);
        assert!(scores[1] > 0.0, "{scores:?}");
        w.key(' ');
        assert_eq!(w.take_commit(), "được ");
    }

    #[test]
    fn ranking_space_scores_a_misspelling_as_fixed_with_typo_fixing_off() {
        let dir = Dir::new("rank-misspelt");
        let store = open(table(), b"", &dir.learned()).unwrap();
        let mut w = Word::new(Method::Telex, &Lists::new("", "ok\n"));
        w.set_store(Some(&store));
        w.set_guessing(false, crate::word::FIXING_OFF);
        let mut score = |on: bool| {
            w.set_fixing_misspellings(on);
            for c in "vieetj nhuwngr".chars() {
                w.key(c);
                w.take_commit();
            }
            let scores = w.rank_keys(&[' '], true);
            w.reset();
            scores[0]
        };
        assert_eq!(score(false), 0.0);
        assert!(score(true) > 0.0);
    }

    /// A word open during a forget, cut at Space and brought back by Backspace as the composer
    /// does, keeps the start it had: finishing it does not learn it.
    #[test]
    fn forgetting_then_reopening_a_dropped_word_keeps_it_out() {
        let dir = Dir::new("forget-reopen");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        // Any keep list turns on dropping a stray key at Space.
        let mut w = Word::new(Method::Telex, &Lists::new("", "ok\n"));
        w.set_store(Some(&store));
        for c in "toi dduowcjd".chars() {
            w.key(c);
            w.take_commit();
        }
        assert!(store.forget().is_ok());
        w.key(' ');
        assert_eq!(w.take_commit(), "được ");
        let dropped = w.take_dropped_word();
        assert_eq!(dropped, "đượcd");
        w.reopen(&dropped);
        assert!(w.backspace());
        assert_eq!(w.preedit(), "được");
        for c in ". ".chars() {
            w.key(c);
            w.take_commit();
        }
        assert!(store.save_and_wait().is_ok());
        assert!(!dir.kept().contains("được"), "được kept: {}", dir.kept());
    }

    /// The field as the keyboard writes it, each key with the letters its touch was near: a
    /// commit takes the preedit's place and a change is applied right after it.
    fn tapped(w: &mut Word, keys: &[(char, &[(char, f64)])]) -> String {
        let mut field = String::new();
        for &(ch, near) in keys {
            let took = w.key_tapped(ch, near);
            field.push_str(&w.take_commit());
            if let Some((old, new)) = w.take_change() {
                assert!(field.ends_with(&old), "{field:?} ends with {old:?}");
                field.truncate(field.len() - old.len());
                field.push_str(&new);
            }
            if !took {
                field.push(ch);
            }
        }
        field + w.preedit()
    }

    /// `anh dfons em nhes. `, the f touched next to d (`near`), for đón.
    fn dfons(near: &[(char, f64)]) -> Vec<(char, &[(char, f64)])> {
        "anh dfons em nhes. ".chars().map(|c| (c, if c == 'f' { near } else { &[][..] })).collect()
    }

    #[test]
    fn a_word_slipped_one_key_is_fixed_only_with_changes_on_and_the_touch_near() {
        let dir = Dir::new("tap-fix");
        let store = open(table(), b"", &dir.learned()).unwrap();
        let lists = Lists::new("", "ok\n");
        let fresh = |changing: bool| {
            let mut w = Word::new(Method::Telex, &lists);
            w.set_store(Some(&store));
            w.set_changing(changing);
            w
        };
        let near = [('d', 0.9)];
        assert_eq!(tapped(&mut fresh(false), &dfons(&near)), "anh dfons em nhé. ");
        assert_eq!(tapped(&mut fresh(true), &dfons(&[])), "anh dfons em nhé. ");
        assert_eq!(tapped(&mut fresh(true), &dfons(&near)), "anh đón em nhé. ");
    }

    #[test]
    fn marks_are_added_only_when_the_user_asks_for_them() {
        let dir = Dir::new("adds-marks");
        let store = open(table(), b"", &dir.learned()).unwrap();
        let keys = |s: &str| s.chars().map(|c| (c, &[][..])).collect::<Vec<(char, &[(char, f64)])>>();
        let mut w = Word::new(Method::Telex, &Lists::new("", "ok\n"));
        w.set_store(Some(&store));
        w.set_changing(true);
        assert_eq!(tapped(&mut w, &keys("toi chat ")), "toi chat ", "off as the keyboard starts");
        w.set_guessing(true, FIXING_CAUTIOUS);
        w.new_field();
        assert_eq!(tapped(&mut w, &keys("toi chat ")), "toi chất ");
    }

    #[test]
    fn a_slip_is_fixed_unless_fixing_is_off() {
        let dir = Dir::new("fixing-off");
        let store = open(table(), b"", &dir.learned()).unwrap();
        let lists = Lists::new("", "ok\n");
        let fresh = |adds_marks: bool, fixing: i32| {
            let mut w = Word::new(Method::Telex, &lists);
            w.set_store(Some(&store));
            w.set_guessing(adds_marks, fixing);
            w.set_changing(true);
            w
        };
        let near = [('d', 0.9)];
        assert_eq!(tapped(&mut fresh(false, FIXING_CAUTIOUS), &dfons(&near)), "anh đón em nhé. ");
        assert_eq!(tapped(&mut fresh(false, FIXING_OFF), &dfons(&near)), "anh dfons em nhé. ");
        // Both off: Space changes no word at all.
        assert_eq!(tapped(&mut fresh(false, FIXING_OFF), &dfons(&[])), "anh dfons em nhé. ");
        assert_eq!(tapped(&mut fresh(true, FIXING_OFF), &dfons(&near)), "anh dfons em nhé. ");
    }

    #[test]
    fn a_slip_only_one_word_may_be_is_made_as_the_keyboard_chooses() {
        let dir = Dir::new("only-choice");
        let store = open(table(), b"", &dir.learned()).unwrap();
        let lists = Lists::new("", "ok\n");
        let keys = |s: &str| s.chars().map(|c| (c, &[][..])).collect::<Vec<(char, &[(char, f64)])>>();
        let fresh = |choosing: bool| {
            let mut w = Word::new(Method::Telex, &lists);
            w.set_store(Some(&store));
            w.set_changing(true);
            w.set_wide_fixing(true);
            w.set_slip_choosing(choosing);
            w
        };
        // e typed for the r beside it: chửi is the only word the keys may be.
        assert_eq!(tapped(&mut fresh(false), &keys("j chuwie ")), "j chuwie ");
        assert_eq!(tapped(&mut fresh(true), &keys("j chuwie ")), "j chửi ");
        // gòi is written so in chats and is in the spelling list: left alone.
        assert_eq!(tapped(&mut fresh(true), &keys("goif ")), "gòi ");
    }

    #[test]
    fn backspace_right_after_a_fix_takes_the_word_as_typed_back() {
        let dir = Dir::new("tap-undo");
        let store = open(table(), b"", &dir.learned()).unwrap();
        let mut w = Word::new(Method::Telex, &Lists::new("", "ok\n"));
        w.set_store(Some(&store));
        w.set_changing(true);
        let keys = dfons(&[('d', 0.9)]);
        assert_eq!(tapped(&mut w, &keys[..10]), "anh đón ");
        assert_eq!(w.undo_fix().as_deref(), Some("đón "));
        assert_eq!(w.preedit(), "dfons");
    }

    /// A private field between two take-backs of one fix: the count toward keeping the word as
    /// typed survives it, as it would any other field.
    #[test]
    fn a_private_field_keeps_a_take_back_count() {
        let dir = Dir::new("kept-private");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        store.set_kept_after(2);
        let mut w = Word::new(Method::Telex, &Lists::new("", "ok\n"));
        w.set_store(Some(&store));
        w.set_guessing(true, FIXING_CAUTIOUS);
        w.set_changing(true);
        let keys = |s: &str| s.chars().map(|c| (c, &[][..])).collect::<Vec<(char, &[(char, f64)])>>();
        let mut take_back = |w: &mut Word| {
            assert_eq!(tapped(w, &keys("toi chat ")), "toi chất ");
            assert!(w.undo_fix().is_some());
            tapped(w, &keys(" . "));
            w.new_field();
        };
        take_back(&mut w);
        // A password field opens and closes.
        store.set_learning_mode(LearningMode::Frozen);
        store.set_learning_mode(LearningMode::Learn);
        take_back(&mut w);
        assert_eq!(tapped(&mut w, &keys("toi chat ")), "toi chat ");
    }

    #[test]
    fn with_kept_after_one_a_single_take_back_keeps_the_word() {
        let dir = Dir::new("kept-once");
        let store = open(table(), b"", &dir.learned()).unwrap();
        store.set_learning(true);
        store.set_kept_after(1);
        let mut w = Word::new(Method::Telex, &Lists::new("", "ok\n"));
        w.set_store(Some(&store));
        w.set_guessing(true, FIXING_CAUTIOUS);
        w.set_changing(true);
        let keys = |s: &str| s.chars().map(|c| (c, &[][..])).collect::<Vec<(char, &[(char, f64)])>>();
        assert_eq!(tapped(&mut w, &keys("toi chat ")), "toi chất ");
        assert!(w.undo_fix().is_some());
        tapped(&mut w, &keys(" . "));
        w.new_field();
        assert_eq!(tapped(&mut w, &keys("toi chat ")), "toi chat ");
    }
}
