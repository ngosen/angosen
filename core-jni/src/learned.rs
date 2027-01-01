//! What the settings page does with the learned words: list the new ones and forget one, keep the
//! user's own words, and write or take in a backup file in the format the Linux settings use, so
//! a file moves between a phone and a computer either way.

use ngosen_bamboo::typing::Store;
use serde_json::{Value, json};
use std::fs;
use std::io::{ErrorKind, Write};
use std::path::{Path, PathBuf};

/// What a backup file says it is, as the Linux settings write it.
pub const KIND: &str = "ngosen-learned";
const DICTIONARY_HEADER: &str = "timsen-personal 1";
const MINE_HEADER: &str = "ngosen-my-words 1";
const BIAN_KEYS_HEADER: &str = "ngosen-bian-keys 1";
/// The version of the backup file written, and the newest one read.
const VERSION: u64 = 1;
/// The largest count the core reads.
const MAX_COUNT: u64 = 1 << 40;
/// Where a run of typing started and ended, as timsen writes them.
const RUN_MARKS: [&str; 2] = ["<s>", "</s>"];
/// The longest phrase the user may add as one of their own words, as on Linux.
pub const MAX_PHRASE_WORDS: usize = 6;
/// The largest backup file read: a learned dictionary grows to a few megabytes at most, and the
/// whole text sits in memory twice while it is read.
pub const MAX_BACKUP_BYTES: usize = 32 << 20;

/// The user's own words beside the file learned into.
pub fn mine_path(learned: &Path) -> PathBuf {
    learned.with_file_name("my-words")
}

/// The words given back with Ctrl in BiAn beside the file learned into, as the core keeps them.
fn bian_keys_path(learned: &Path) -> PathBuf {
    learned.with_file_name({
        let mut name = learned.file_name().unwrap_or_default().to_os_string();
        name.push(".bian-keys");
        name
    })
}

/// The words of a file of those given back in BiAn; None when it is not one this version reads.
pub fn bian_words(text: &str) -> Option<Vec<String>> {
    let mut lines = text.lines();
    match lines.next() {
        None => Some(Vec::new()),
        Some(BIAN_KEYS_HEADER) => Some(lines.filter(|w| !w.is_empty()).map(str::to_string).collect()),
        Some(_) => None,
    }
}

/// How many runs of words a saved dictionary holds that hold a typed word: a run only of starts
/// and ends counts runs of typing, not anything typed.
pub fn phrases(dictionary: &str) -> usize {
    (dictionary.lines().skip(1))
        .filter(|line| {
            let fields: Vec<&str> = line.split('\t').collect();
            fields.len() >= 3
                && matches!(fields[0], "1" | "2" | "3")
                && fields[1].parse::<u64>().is_ok()
                && fields[2..].iter().any(|w| !RUN_MARKS.contains(w))
        })
        .count()
}

/// Whether the core would read `dictionary`: it refuses the whole file for one bad line, and
/// asking it takes an open store.
fn reads(dictionary: &str) -> bool {
    let mut lines = dictionary.lines();
    lines.next() == Some(DICTIONARY_HEADER)
        && lines.all(|line| {
            let mut fields = line.split('\t');
            let runs: Option<usize> = fields.next().and_then(|n| n.parse().ok());
            let count: Option<u64> = fields.next().and_then(|c| c.parse().ok());
            count.is_some_and(|c| c <= MAX_COUNT)
                && runs.is_some_and(|n| (1..=3).contains(&n) && n == fields.count())
        })
}

/// Whether `text` is a file of the user's own words, or blank.
fn is_mine(text: &str) -> bool {
    text.trim().is_empty() || text.lines().next().map(str::trim) == Some(MINE_HEADER)
}

/// The phrases of a file of the user's own words, spaces collapsed; none without its header.
pub fn mine_phrases(text: &str) -> Vec<String> {
    let mut lines = text.lines();
    if lines.next().map(str::trim) != Some(MINE_HEADER) {
        return Vec::new();
    }
    lines.map(normalized).filter(|p| !p.is_empty()).collect()
}

fn mine_text(phrases: &[String]) -> String {
    let mut text = format!("{MINE_HEADER}\n");
    for phrase in phrases {
        text += phrase;
        text.push('\n');
    }
    text
}

fn normalized(phrase: &str) -> String {
    phrase.split_whitespace().collect::<Vec<_>>().join(" ")
}

fn holds(phrases: &[String], phrase: &str) -> bool {
    let wanted = phrase.to_lowercase();
    phrases.iter().any(|p| p.to_lowercase() == wanted)
}

/// `other` added to `phrases`, skipping those held already whatever their case. No length limit,
/// as on Linux: a file from there may hold what it allowed.
pub fn merged(phrases: &[String], other: &[String]) -> Vec<String> {
    let mut out = phrases.to_vec();
    for phrase in other {
        if !holds(&out, phrase) {
            out.push(phrase.clone());
        }
    }
    out
}

/// The new words to list: the most learned first, leaving out words of the user's own, which
/// forgetting would bring back from their file.
pub fn listed(mut words: Vec<(String, u64)>, mine: &[String]) -> Vec<(String, u64)> {
    let own: Vec<String> = (mine.iter())
        .flat_map(|p| p.split(' ').map(str::to_lowercase).collect::<Vec<_>>())
        .collect();
    words.retain(|(w, _)| !own.contains(&w.to_lowercase()));
    words.sort_by(|(a, x), (b, y)| y.cmp(x).then_with(|| a.cmp(b)));
    words
}

/// Why a backup file was not taken in; nothing changed.
#[derive(Debug, PartialEq)]
pub enum BackupError {
    /// Not JSON, or nested too deep to read.
    Unreadable,
    /// JSON, but not a file of learned words: a settings backup, say.
    NotLearned,
    /// A file of learned words with nothing in it.
    Empty,
    /// Its fields are not what the Linux settings write.
    Damaged,
    /// Written by a newer version, in a way this one does not know.
    Newer,
}

/// What a backup file holds, checked as the Linux settings check it.
#[derive(Debug, PartialEq)]
pub struct Backup {
    pub dictionary: String,
    pub my_words: String,
    /// The words given back in BiAn; the Linux settings neither write nor read it.
    pub bian_keys: String,
}

impl Backup {
    pub fn parse(text: &str) -> Result<Backup, BackupError> {
        if text.len() > MAX_BACKUP_BYTES {
            return Err(BackupError::Unreadable);
        }
        let value: Value = serde_json::from_str(text).map_err(|_| BackupError::Unreadable)?;
        let Some(object) = value.as_object() else {
            return Err(BackupError::NotLearned);
        };
        if object
            .get("meta")
            .and_then(|m| m.get("kind"))
            .and_then(Value::as_str)
            != Some(KIND)
        {
            return Err(BackupError::NotLearned);
        }
        match object["meta"].get("version").map(Value::as_u64) {
            None | Some(Some(0..=VERSION)) => {}
            Some(Some(_)) => return Err(BackupError::Newer),
            Some(None) => return Err(BackupError::Damaged),
        }
        let field = |name: &str| match object.get(name) {
            None => Ok(String::new()),
            Some(Value::String(s)) => Ok(s.clone()),
            Some(_) => Err(BackupError::Damaged),
        };
        let backup = Backup {
            dictionary: field("dictionary")?,
            my_words: field("my_words")?,
            bian_keys: field("bian_keys")?,
        };
        let Some(bian) = bian_words(&backup.bian_keys) else {
            return Err(BackupError::Damaged);
        };
        if !(backup.dictionary.is_empty() || reads(&backup.dictionary)) || !is_mine(&backup.my_words)
        {
            return Err(BackupError::Damaged);
        }
        if phrases(&backup.dictionary) == 0
            && mine_phrases(&backup.my_words).is_empty()
            && bian.is_empty()
        {
            return Err(BackupError::Empty);
        }
        Ok(backup)
    }

    /// The file's text, indented as the Linux settings write it.
    pub fn to_json(&self) -> String {
        let mut value = json!({
            "dictionary": self.dictionary,
            "my_words": self.my_words,
            "meta": {"kind": KIND, "version": VERSION},
        });
        if !self.bian_keys.is_empty() {
            value["bian_keys"] = json!(self.bian_keys);
        }
        serde_json::to_string_pretty(&value).unwrap_or_default()
    }
}

fn read_or_empty(path: &Path) -> Result<String, String> {
    match fs::read_to_string(path) {
        Err(e) if e.kind() == ErrorKind::NotFound => Ok(String::new()),
        read => read.map_err(|e| e.to_string()),
    }
}

/// Writes `text` through a temporary file in the same folder, so a kill leaves the old file or
/// the new one, never half of it.
fn write_whole(path: &Path, text: &str) -> Result<(), String> {
    let mut name = std::ffi::OsString::from(".");
    name.push(path.file_name().unwrap_or_default());
    name.push(".tmp");
    let temporary = path.with_file_name(name);
    let write = || -> std::io::Result<()> {
        let mut file = fs::File::create(&temporary)?;
        file.write_all(text.as_bytes())?;
        file.sync_all()?;
        fs::rename(&temporary, path)
    };
    write().map_err(|e| {
        let _ = fs::remove_file(&temporary);
        e.to_string()
    })
}

/// The user's own words, in the order added. An error is not the same as none: whoever writes
/// them back would lose those it could not read.
pub fn my_words(learned: &Path) -> Result<Vec<String>, String> {
    let text = read_or_empty(&mine_path(learned))?;
    if !is_mine(&text) {
        return Err("not a file of the user's own words".into());
    }
    Ok(mine_phrases(&text))
}

/// What adding one of the user's own words did.
#[derive(Debug, PartialEq)]
pub enum Added {
    Added,
    /// Held already, whatever its case.
    There,
    /// Only spaces.
    Blank,
    /// More than [`MAX_PHRASE_WORDS`] words.
    TooLong,
}

/// Adds `phrase` to the user's own words and has the store learn it.
pub fn add_my_word(store: &Store, learned: &Path, phrase: &str) -> Result<Added, String> {
    let phrase = normalized(phrase);
    if phrase.is_empty() {
        return Ok(Added::Blank);
    }
    if phrase.split(' ').count() > MAX_PHRASE_WORDS {
        return Ok(Added::TooLong);
    }
    let mine = my_words(learned)?;
    if holds(&mine, &phrase) {
        return Ok(Added::There);
    }
    write_whole(&mine_path(learned), &mine_text(&merged(&mine, &[phrase])))?;
    store.load_mine()?;
    Ok(Added::Added)
}

/// Removes `phrase` from the user's own words and forgets its words the table lacks, unless
/// another of the user's own phrases holds them: the user asked for it to go, not to fade.
pub fn remove_my_word(store: &Store, learned: &Path, phrase: &str) -> Result<(), String> {
    let mine = my_words(learned)?;
    let wanted = phrase.to_lowercase();
    let left: Vec<String> = mine
        .into_iter()
        .filter(|p| p.to_lowercase() != wanted)
        .collect();
    write_whole(&mine_path(learned), &mine_text(&left))?;
    store.load_mine()?;
    let kept = left.join(" ").to_lowercase();
    let kept: Vec<&str> = kept.split(' ').collect();
    for word in phrase.split_whitespace() {
        if !kept.contains(&word.to_lowercase().as_str()) {
            store.forget_word(&word.to_lowercase())?;
        }
    }
    Ok(())
}

/// A backup of what was learned and the user's own words, saved first. Refused when the learned
/// words did not load: the store is empty then, and the file would back up nothing.
pub fn export(store: &Store, learned: &Path) -> Result<String, String> {
    if store.problem().is_some() {
        return Err("the learned words did not load".into());
    }
    store.save_and_wait()?;
    export_files(learned)
}

/// What [`export`] gives, from the files alone: for a backup made while no store is open. An error
/// when the core would not read them.
pub fn export_files(learned: &Path) -> Result<String, String> {
    let dictionary = read_or_empty(learned)?;
    if !dictionary.is_empty() && !reads(&dictionary) {
        return Err("not a file of learned words".into());
    }
    let mine = my_words(learned)?;
    // An error too: an automatic backup without them would replace a good one.
    let bian_keys = read_or_empty(&bian_keys_path(learned))?;
    let bian = bian_words(&bian_keys).ok_or("not a file of words given back")?;
    let backup = Backup {
        dictionary,
        my_words: if mine.is_empty() {
            String::new()
        } else {
            mine_text(&mine)
        },
        bian_keys: if bian.is_empty() { String::new() } else { bian_keys },
    };
    Ok(backup.to_json())
}

/// Why taking a backup in stopped.
#[derive(Debug, PartialEq)]
pub enum TakeInError {
    /// The file was not taken in; nothing changed.
    File(BackupError),
    /// The store could not take the words in; nothing changed.
    Words,
    /// The words were taken in, the user's own words or those given back in BiAn not.
    Mine,
}

/// Takes `backup` in: the learned words first, which change nothing when they fail, then the
/// user's own words added to theirs.
pub fn take_in(store: &Store, learned: &Path, backup: &Backup) -> Result<(), TakeInError> {
    let theirs = mine_phrases(&backup.my_words);
    let mine = if theirs.is_empty() {
        Vec::new()
    } else {
        my_words(learned).map_err(|_| TakeInError::Words)?
    };
    let mut changed = false;
    if phrases(&backup.dictionary) > 0 {
        store
            .take_in(&backup.dictionary)
            .map_err(|_| TakeInError::Words)?;
        changed = true;
    }
    take_in_bian(store, learned, backup)
        .map_err(|_| if changed { TakeInError::Mine } else { TakeInError::Words })?;
    let all = merged(&mine, &theirs);
    if all.len() == mine.len() {
        return Ok(());
    }
    write_whole(&mine_path(learned), &mine_text(&all)).map_err(|_| TakeInError::Mine)?;
    store.load_mine().map_err(|_| TakeInError::Mine)
}

/// Adds the words given back in BiAn to those here. The store takes them in from their file, as it
/// does what another process saved.
fn take_in_bian(store: &Store, learned: &Path, backup: &Backup) -> Result<(), String> {
    let theirs = bian_words(&backup.bian_keys).unwrap_or_default();
    if theirs.is_empty() {
        return Ok(());
    }
    store.save_and_wait()?;
    let path = bian_keys_path(learned);
    let mut words = bian_words(&read_or_empty(&path)?).ok_or("not a file of words given back")?;
    words.extend(theirs);
    words.sort();
    words.dedup();
    write_whole(&path, &format!("{BIAN_KEYS_HEADER}\n{}\n", words.join("\n")))?;
    store.reload()
}

#[cfg(test)]
mod tests {
    use super::*;

    const DICTIONARY: &str = "timsen-personal 1\n1\t5\tzorvek\n1\t3\t<s>\n2\t3\t<s>\tzorvek\n";

    fn file(dictionary: &str, my_words: &str) -> String {
        Backup {
            dictionary: dictionary.into(),
            my_words: my_words.into(),
            bian_keys: String::new(),
        }
        .to_json()
    }

    #[test]
    fn runs_only_of_starts_and_ends_are_not_phrases() {
        assert_eq!(phrases(DICTIONARY), 2);
        assert_eq!(phrases("timsen-personal 1\n"), 0);
        assert_eq!(phrases("timsen-personal 1\n1\tmany\tzorvek\n"), 0);
    }

    #[test]
    fn a_backup_reads_back_what_it_wrote() {
        let text = file(DICTIONARY, "ngosen-my-words 1\nNgó Sen\n");
        let back = Backup::parse(&text).unwrap();
        assert_eq!(back.dictionary, DICTIONARY);
        assert_eq!(back.my_words, "ngosen-my-words 1\nNgó Sen\n");
        assert!(text.contains("\"kind\": \"ngosen-learned\""));
    }

    #[test]
    fn a_backup_from_the_linux_settings_reads() {
        let linux = r#"{
  "dictionary": "timsen-personal 1\n1\t5\tzorvek\n",
  "my_words": "",
  "meta": {
    "kind": "ngosen-learned",
    "version": 1
  }
}"#;
        assert_eq!(
            Backup::parse(linux).unwrap().dictionary,
            "timsen-personal 1\n1\t5\tzorvek\n"
        );
    }

    #[test]
    fn files_that_are_not_backups_change_nothing() {
        assert_eq!(Backup::parse("not json"), Err(BackupError::Unreadable));
        let deep = "[".repeat(1000) + &"]".repeat(1000);
        assert_eq!(Backup::parse(&deep), Err(BackupError::Unreadable));
        let settings = r#"{"meta": {"version": 1, "timestamp": 1}, "learned": {}}"#;
        assert_eq!(Backup::parse(settings), Err(BackupError::NotLearned));
        let not_text = r#"{"dictionary": 5, "meta": {"kind": "ngosen-learned"}}"#;
        assert_eq!(Backup::parse(not_text), Err(BackupError::Damaged));
        assert_eq!(
            Backup::parse(&file("1\t5\tzorvek\n", "")),
            Err(BackupError::Damaged)
        );
        assert_eq!(Backup::parse(&file("", "")), Err(BackupError::Empty));
        assert_eq!(
            Backup::parse(&file("timsen-personal 1\n1\t3\t<s>\n", "")),
            Err(BackupError::Empty)
        );
    }

    #[test]
    fn a_file_from_a_newer_version_is_refused() {
        let with = |version: &str| {
            Backup::parse(&file(DICTIONARY, "").replace("\"version\": 1", version))
        };
        assert!(with("\"version\": 1").is_ok());
        assert!(with("\"other\": 1").is_ok(), "one without a version is old");
        assert_eq!(with("\"version\": 2"), Err(BackupError::Newer));
        assert_eq!(with("\"version\": \"1\""), Err(BackupError::Damaged));
    }

    #[test]
    fn own_words_without_their_header_are_damaged() {
        assert!(Backup::parse(&file(DICTIONARY, "zorvek\n")).is_err());
        assert!(Backup::parse(&file(DICTIONARY, "ngosen-my-words 1\n")).is_ok());
    }

    #[test]
    fn own_words_need_their_header_and_merge_whatever_their_case() {
        assert!(mine_phrases("zorvek\n").is_empty());
        let mine = mine_phrases("ngosen-my-words 1\n  Ngó   Sen \n\nzorvek\n");
        assert_eq!(mine, ["Ngó Sen", "zorvek"]);
        let other = ["ngó sen".to_string(), "Đà Lạt".to_string()];
        assert_eq!(merged(&mine, &other), ["Ngó Sen", "zorvek", "Đà Lạt"]);
    }

    #[test]
    fn listed_new_words_leave_out_own_words_and_put_the_most_learned_first() {
        let words = vec![
            ("a".into(), 2),
            ("zorvek".into(), 9),
            ("b".into(), 2),
            ("sen".into(), 7),
        ];
        let mine = ["Ngó Sen".to_string()];
        let shown: Vec<(String, u64)> =
            vec![("zorvek".into(), 9), ("a".into(), 2), ("b".into(), 2)];
        assert_eq!(listed(words, &mine), shown);
    }

    #[test]
    fn words_given_back_in_bian_are_kept_apart_and_checked() {
        let with = |keys: &str| {
            let backup = Backup { dictionary: String::new(), my_words: String::new(), bian_keys: keys.into() };
            Backup::parse(&backup.to_json())
        };
        assert_eq!(with("ngosen-bian-keys 1\nuesugi\n").unwrap().bian_keys, "ngosen-bian-keys 1\nuesugi\n");
        assert_eq!(with("ngosen-bian-keys 1\n"), Err(BackupError::Empty));
        assert_eq!(with("ngosen-bian-keys 2\nuesugi\n"), Err(BackupError::Damaged));
        assert!(!file(DICTIONARY, "").contains("bian_keys"));
    }

    mod with_store {
        use super::*;
        use ngosen_bamboo::typing::Store;

        struct Dir(PathBuf);

        impl Dir {
            fn new(name: &str) -> Dir {
                let dir = std::env::temp_dir()
                    .join(format!("ngosen-learned-{name}-{}", std::process::id()));
                let _ = fs::remove_dir_all(&dir);
                fs::create_dir_all(&dir).unwrap();
                Dir(dir)
            }

            fn learned(&self) -> PathBuf {
                self.0.join("learned")
            }
        }

        impl Drop for Dir {
            fn drop(&mut self) {
                let _ = fs::remove_dir_all(&self.0);
            }
        }

        fn open(dir: &Dir) -> Store {
            let table = crate::store::learning::table();
            let store = crate::store::open(table, &[], &dir.learned())
                .unwrap()
                .store()
                .clone();
            store.set_learning(true);
            store
        }

        fn new_words(store: &Store, dir: &Dir) -> Vec<String> {
            let words = listed(store.new_words(), &my_words(&dir.learned()).unwrap());
            words.into_iter().map(|(w, _)| w).collect()
        }

        #[test]
        fn own_words_are_added_once_and_removed_for_good() {
            let dir = Dir::new("own");
            let store = open(&dir);
            let learned = dir.learned();
            assert_eq!(
                add_my_word(&store, &learned, " Zorvek  quazzle "),
                Ok(Added::Added)
            );
            assert_eq!(
                add_my_word(&store, &learned, "zorvek QUAZZLE"),
                Ok(Added::There)
            );
            assert_eq!(add_my_word(&store, &learned, "  "), Ok(Added::Blank));
            assert_eq!(
                add_my_word(&store, &learned, "a b c d e f g"),
                Ok(Added::TooLong)
            );
            assert_eq!(my_words(&learned).unwrap(), ["Zorvek quazzle"]);
            assert!(
                new_words(&store, &dir).is_empty(),
                "own words are not listed as new"
            );
            remove_my_word(&store, &learned, "Zorvek quazzle").unwrap();
            assert!(my_words(&learned).unwrap().is_empty());
            assert!(store.new_words().is_empty(), "forgotten, not left to fade");
        }

        #[test]
        fn a_backup_adds_the_words_given_back_in_bian() {
            let (from, to) = (Dir::new("bian-from"), Dir::new("bian-to"));
            fs::write(bian_keys_path(&from.learned()), "ngosen-bian-keys 1\nkurosaki\nuesugi\n").unwrap();
            fs::write(bian_keys_path(&to.learned()), "ngosen-bian-keys 1\nsatoshi\nuesugi\n").unwrap();
            let text = export(&open(&from), &from.learned()).unwrap();
            let target = open(&to);
            take_in(&target, &to.learned(), &Backup::parse(&text).unwrap()).unwrap();
            // What the store writes next must hold them all: it read them.
            target.take_in(DICTIONARY).unwrap();
            target.save_and_wait().unwrap();
            let kept = || fs::read_to_string(bian_keys_path(&to.learned())).unwrap_or_default();
            assert_eq!(bian_words(&kept()).unwrap(), ["kurosaki", "satoshi", "uesugi"]);
            target.forget().unwrap();
            assert!(bian_words(&kept()).unwrap().is_empty());
            fs::write(bian_keys_path(&from.learned()), "something else\n").unwrap();
            assert!(export_files(&from.learned()).is_err(), "a backup without them is no backup");
        }

        #[test]
        fn a_backup_moves_what_was_learned_and_own_words_to_another_store() {
            let (from, to) = (Dir::new("from"), Dir::new("to"));
            let source = open(&from);
            source.take_in(DICTIONARY).unwrap();
            add_my_word(&source, &from.learned(), "quazzle").unwrap();
            let text = export(&source, &from.learned()).unwrap();
            let target = open(&to);
            add_my_word(&target, &to.learned(), "Ngó Sen").unwrap();
            take_in(&target, &to.learned(), &Backup::parse(&text).unwrap()).unwrap();
            assert_eq!(my_words(&to.learned()).unwrap(), ["Ngó Sen", "quazzle"]);
            assert_eq!(new_words(&target, &to), ["zorvek"]);
            // Taking the same file in again changes nothing.
            take_in(&target, &to.learned(), &Backup::parse(&text).unwrap()).unwrap();
            assert_eq!(my_words(&to.learned()).unwrap(), ["Ngó Sen", "quazzle"]);
        }

        /// Own words that cannot be read are not none: writing then would lose them.
        #[test]
        fn own_words_that_cannot_be_read_are_never_written_over() {
            let (from, dir) = (Dir::new("readable"), Dir::new("unreadable"));
            let source = open(&from);
            source.take_in(DICTIONARY).unwrap();
            add_my_word(&source, &from.learned(), "quazzle").unwrap();
            let backup = Backup::parse(&export(&source, &from.learned()).unwrap()).unwrap();
            let store = open(&dir);
            let learned = dir.learned();
            let damaged = b"ngosen-my-words 1\nNg\xff Sen\n";
            fs::write(mine_path(&learned), damaged).unwrap();
            assert!(add_my_word(&store, &learned, "quazzle").is_err());
            assert!(remove_my_word(&store, &learned, "quazzle").is_err());
            assert!(take_in(&store, &learned, &backup).is_err());
            assert!(store.new_words().is_empty(), "nothing went in");
            assert!(export(&store, &learned).is_err());
            assert_eq!(fs::read(mine_path(&learned)).unwrap(), damaged);
        }

        #[test]
        fn own_words_whose_header_is_lost_are_not_none() {
            let dir = Dir::new("headless");
            let store = open(&dir);
            fs::write(mine_path(&dir.learned()), "Ngó Sen\n").unwrap();
            assert!(export(&store, &dir.learned()).is_err());
            assert!(add_my_word(&store, &dir.learned(), "quazzle").is_err());
            fs::write(mine_path(&dir.learned()), "").unwrap();
            assert!(export(&store, &dir.learned()).is_ok());
        }

        /// The page asks before a store is open, so the bridge judges a dictionary by itself: as
        /// the core's own reader does.
        #[test]
        fn a_dictionary_is_judged_as_the_core_reads_it() {
            let dir = Dir::new("judged");
            let store = open(&dir);
            for (lines, good) in [
                ("1\t5\tzorvek\n", true),
                ("1\t5\tzorvek", true),
                ("1\t5\tzorvek\r\n", true),
                ("3\t1\t<s>\tzorvek\t</s>\n", true),
                ("1\t1\tnot a word\n", true),
                ("1\t1099511627776\tzorvek\n", true),
                ("1\t1099511627777\tzorvek\n", false),
                ("1\t5\tzorvek\n\n", false),
                ("2\t5\tzorvek\n", false),
                ("1\t5\tzorvek\tquazzle\n", false),
                ("4\t5\ta\tb\tc\td\n", false),
                ("0\t5\n", false),
                ("1\tmany\tzorvek\n", false),
                ("1\t-5\tzorvek\n", false),
                ("+1\t5\tzorvek\n", true),
                ("zorvek\n", false),
            ] {
                let text = format!("timsen-personal 1\n1\t1\tquazzle\n{lines}");
                assert_eq!(store.take_in(&text).is_ok(), good, "the core on {lines:?}");
                assert_eq!(Backup::parse(&file(&text, "")).is_ok(), good, "{lines:?}");
            }
        }

        #[test]
        fn a_store_whose_words_did_not_load_backs_up_nothing() {
            let dir = Dir::new("broken");
            fs::write(dir.learned(), "not a dictionary\n").unwrap();
            let store = open(&dir);
            assert!(export(&store, &dir.learned()).is_err());
        }
    }

    #[test]
    fn files_are_exported_without_a_store_unless_unreadable() {
        let dir = std::env::temp_dir().join(format!("export-files-{}", std::process::id()));
        fs::create_dir_all(&dir).unwrap();
        let learned = dir.join("learned");
        let empty = export_files(&learned).unwrap();
        assert_eq!(Backup::parse(&empty), Err(BackupError::Empty));
        fs::write(&learned, DICTIONARY).unwrap();
        fs::write(mine_path(&learned), "ngosen-my-words 1\nNgó Sen\n").unwrap();
        let backup = Backup::parse(&export_files(&learned).unwrap()).unwrap();
        assert_eq!(backup.dictionary, DICTIONARY);
        assert_eq!(mine_phrases(&backup.my_words), ["Ngó Sen"]);
        fs::write(&learned, "timsen-personal 1\nbroken\n").unwrap();
        assert!(export_files(&learned).is_err());
        fs::write(&learned, DICTIONARY).unwrap();
        fs::write(mine_path(&learned), "something else\n").unwrap();
        assert!(export_files(&learned).is_err());
        fs::remove_dir_all(&dir).unwrap();
    }
}
