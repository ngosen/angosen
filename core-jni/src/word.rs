//! One text field's engine, as the keyboard drives it.
//!
//! The keyboard keeps its own copy of the word before the caret and rebuilds the engine
//! from the field only when the caret moved in a way it did not cause: reading from some
//! apps blocks.

use crate::store::SharedStore;
use ngosen_bamboo::swipe::fold;
use ngosen_bamboo::typing::{ChatShorthand, Fixing, Guessing, Key, Lists, Macros, Settings, Typing};

/// Longest trailing word [`Word::rebuild`] takes back from the field.
pub const MAX_WORD_CHARS: usize = 32;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Method {
    Telex,
    Vni,
}

impl Method {
    pub fn from_id(id: i32) -> Method {
        if id == 1 { Method::Vni } else { Method::Telex }
    }

    fn settings(self, prefers_english: bool) -> Settings {
        let name = match self {
            Method::Telex => "Telex",
            Method::Vni => "VNI",
        };
        Settings {
            input_method: name.to_owned(),
            prefers_english,
            ..Settings::default()
        }
    }
}

pub struct Word {
    method: Method,
    prefers_english: bool,
    lists: Lists,
    typing: Typing,
    store: Option<SharedStore>,
    /// The chat abbreviations Space expands (`đc` to `được`), or None for none.
    shorthand: Option<ChatShorthand>,
    macros: Option<Macros>,
    suggesting: bool,
    offering_phrases: bool,
    /// The phrase in the last list, which the core's list of words lacks.
    phrase: Option<Offered>,
    /// Whether the last key changed the text before it, which Backspace may take back.
    changed: bool,
    guessing: Guessing,
    /// Fixes a syllable nothing knows up to three keys off, as phone keyboards do (Telex only).
    wide_fixing: bool,
    slip_margin: Option<f64>,
    slip_offer_margin: Option<f64>,
    slip_choosing: bool,
    fixing_misspellings: bool,
    moving_slipped_keys: bool,
    moving_keys_at_once: bool,
    /// The store's change count when this field started.
    changes_seen: u64,
    /// Whether words typed plain, without marks, count toward being learned in this field.
    counting_plain: bool,
}

/// Đoán dấu as the keyboard starts: it changes no word until [`Word::set_changing`], it only
/// learns and offers suggestions. Once words may change, it fixes mistyped syllables cautiously
/// and adds no marks, the settings' defaults, until [`Word::set_guessing`].
const GUESSING: Guessing = Guessing {
    changes_nothing: true,
    plain_words_meant: true,
    // The field shows the first word's marks at once and Backspace takes them back, so a guess
    // with nothing before it beats leaving "Khong" as typed.
    first_word_marked: true,
    next_words_always: true,
    space_settles: true,
    adds_marks: false,
    fixing: Fixing::Cautious,
};

/// The keys at which the core fixes a word with stray keys (its `WORD_ENDS`).
const WORD_ENDS: &str = " .,;:!?)]}\"";

/// A phrase offered: its place in the list, and the word being typed then.
struct Offered {
    at: usize,
    phrase: String,
    typed: String,
}

/// The place a phrase takes in the list: the last of a phone's three.
const PHRASE_AT: usize = 2;

/// [`Word::set_guessing`]'s fixing levels, as the app passes them.
pub const FIXING_OFF: i32 = 0;
pub const FIXING_CAUTIOUS: i32 = 1;
pub const FIXING_MEDIUM: i32 = 2;
pub const FIXING_STRONG: i32 = 3;

fn fixing(level: i32) -> Fixing {
    match level {
        FIXING_OFF => Fixing::Off,
        FIXING_MEDIUM => Fixing::Medium,
        FIXING_STRONG => Fixing::Strong,
        _ => Fixing::Cautious,
    }
}

impl Word {
    pub fn new(method: Method, lists: &Lists) -> Word {
        let mut word = Word {
            method,
            prefers_english: false,
            lists: lists.clone(),
            typing: Typing::new(&method.settings(false), lists),
            counting_plain: true,
            store: None,
            shorthand: None,
            macros: None,
            suggesting: false,
            offering_phrases: false,
            phrase: None,
            changed: false,
            guessing: GUESSING,
            wide_fixing: false,
            slip_margin: None,
            slip_offer_margin: None,
            slip_choosing: false,
            fixing_misspellings: false,
            moving_slipped_keys: false,
            moving_keys_at_once: false,
            changes_seen: 0,
        };
        word.typing.set_guessing(GUESSING);
        word.typing.set_offering_english(true);
        word.typing.set_offering_marks(true);
        word
    }

    /// A new engine, as for a new field: nothing typed before carries over. The store and the
    /// suggestion box stay.
    pub fn new_field(&mut self) {
        // Ends the sentence of the field left, so it is learned: on a phone a message mostly
        // ends with the app's Send button rather than a full stop. The word being typed is in
        // the field already, so it counts too, unless learning was switched or everything
        // forgotten since the field started: the core drops that sentence, and committing the
        // word now would start a new one, learned under the new setting.
        let changes = self.changes();
        if changes == self.changes_seen {
            self.typing.commit_word();
            self.typing.take_commit();
        }
        self.typing.reset();
        self.changes_seen = changes;
        self.typing = Typing::new(&self.method.settings(self.prefers_english), &self.lists);
        self.typing.set_guessing(self.guessing);
        self.typing.set_wide_fixing(self.wide_fixing);
        self.typing.set_slip_fixing(self.slip_margin);
        self.typing.set_slip_offering(self.slip_offer_margin);
        self.typing.set_slip_choosing(self.slip_choosing);
        self.typing.set_fixing_misspellings(self.fixing_misspellings);
        self.typing.set_moving_slipped_keys(self.moving_slipped_keys);
        self.typing.set_moving_keys_at_once(self.moving_keys_at_once);
        self.typing.set_store(self.store.as_deref());
        self.typing.set_shorthand(self.shorthand.as_ref());
        self.typing.set_macros(self.macros.as_ref());
        self.typing.set_suggesting(self.suggesting);
        self.typing.set_offering_english(true);
        self.typing.set_offering_marks(true);
        self.typing.set_correcting(self.corrects());
        self.typing.set_counting_plain_words(self.counting_plain);
    }

    /// Đoán dấu's store, shared by every field, once it has opened.
    pub fn set_store(&mut self, store: Option<&SharedStore>) {
        self.store = store.cloned();
        self.changes_seen = self.changes();
        self.typing.set_store(store.map(SharedStore::store));
    }

    /// Expands the chat abbreviations of `shorthand` at Space and punctuation from now on, in this
    /// field and the next; None stops it. Backspace right after one gives back what was typed,
    /// as after Space dropped stray keys.
    pub fn set_shorthand(&mut self, shorthand: Option<&ChatShorthand>) {
        self.shorthand = shorthand.cloned();
        self.typing.set_shorthand(shorthand);
    }

    /// Expands the user's own shortcuts, one `key<TAB>text` a line, from now on, in this field and
    /// the next; none stops them. A shortcut wins over a chat abbreviation with the same key. A
    /// key typed with capitals sets the case of the text, as the Linux addon does by default.
    pub fn set_macros(&mut self, pairs: &str) {
        let pairs: Vec<(&str, &str)> = pairs
            .lines()
            .filter_map(|line| line.split_once('\t'))
            .filter(|(key, text)| !key.is_empty() && !text.is_empty())
            .collect();
        self.macros = (!pairs.is_empty()).then(|| Macros::new(pairs, true));
        self.typing.set_macros(self.macros.as_ref());
    }

    fn changes(&self) -> u64 {
        self.store.as_ref().map_or(0, SharedStore::changes)
    }

    /// Turns the suggestion box on or off for this field; it offers nothing without a store.
    pub fn set_suggesting(&mut self, on: bool) {
        self.suggesting = on;
        self.typing.set_suggesting(on);
    }

    /// Up to six words for the word being typed, best first, or after a Space the words likely
    /// to come next. English words fill the box where nothing else fits. Ask again after every key: [`Word::pick`] refuses an older list.
    pub fn suggestions(&mut self) -> Vec<String> {
        self.phrase = None;
        // Switching the core's phrases on forgets what Backspace may take back.
        let phrase = if self.offering_phrases && !self.changed { self.phrase_begun() } else { None };
        let mut list = self.typing.suggestions();
        if let Some(phrase) = phrase.filter(|p| !list.contains(p)) {
            let at = list.len().min(PHRASE_AT);
            list.insert(at, phrase.clone());
            self.phrase = Some(Offered { at, phrase, typed: self.preedit().to_string() });
        }
        list
    }

    /// The likeliest phrase of two words whose first is typed in all its letters.
    fn phrase_begun(&mut self) -> Option<String> {
        let typed = fold(&self.typing.preedit().to_lowercase()).filter(|t| t.len() > 1)?;
        let list = self.listed_with_phrases();
        self.typing.set_phrase_words(0);
        list.into_iter().find(|w| {
            let low = w.to_lowercase();
            // Not a word said twice (`he he`): it is mostly wanted once.
            low.split_once(' ')
                .is_some_and(|(first, next)| first != next && fold(first).as_ref() == Some(&typed))
        })
    }

    /// The core's list with phrases, which take rows from words in it.
    fn listed_with_phrases(&mut self) -> Vec<String> {
        self.typing.set_phrase_words(2);
        self.typing.suggestions()
    }

    /// Whether a phrase of two words takes the third place in the list once the letters of its
    /// first word are typed (`cong` → công ty): shown sooner it is mostly wrong. Kept across fields.
    pub fn set_offering_phrases(&mut self, on: bool) {
        self.offering_phrases = on;
    }

    /// Commits suggestion `i` of the last list and a Space in place of the word being typed;
    /// [`Word::take_commit`] then gives the text. False when there is no such suggestion.
    pub fn pick(&mut self, i: usize) -> bool {
        match self.phrase.take() {
            Some(o) if i == o.at => {
                if o.typed != self.preedit() {
                    return false;
                }
                let list = self.listed_with_phrases();
                let picked = (list.iter().position(|w| *w == o.phrase)).is_some_and(|i| self.typing.pick(i));
                self.typing.set_phrase_words(0);
                picked
            }
            Some(o) if i > o.at => self.typing.pick(i - 1),
            _ => self.typing.pick(i),
        }
    }

    /// A closing mark right after a pick, taking the place of the Space it added; then
    /// [`Word::take_commit`] gives the replacement, or nothing for the mark as typed. False on
    /// any other key.
    pub fn close_pick(&mut self, ch: char) -> bool {
        self.typing.close_pick(Key::Char(ch))
    }

    /// Lets Đoán dấu change a word once it ends (marks it guessed, a slip it fixed), for this
    /// field and the ones after; off, it only learns and offers suggestions.
    pub fn set_changing(&mut self, on: bool) {
        self.guessing.changes_nothing = !on;
        self.typing.set_guessing(self.guessing);
        // Words the user typed over twice are corrected where words may change, and learned
        // only while the store learns.
        self.typing.set_correcting(self.corrects());
    }

    /// The user's settings: whether Đoán dấu adds marks to words typed without them, and how
    /// boldly it fixes mistyped syllables ([`FIXING_OFF`] to [`FIXING_STRONG`]). They act only
    /// where [`Word::set_changing`] lets words change; the app turns that off when both are off.
    pub fn set_guessing(&mut self, adds_marks: bool, level: i32) {
        self.guessing.adds_marks = adds_marks;
        self.guessing.fixing = fixing(level);
        self.typing.set_guessing(self.guessing);
        self.typing.set_correcting(self.corrects());
    }

    /// Wide fixing, for this field and the ones after; it acts only where words may change with
    /// fixing on and a store open. From the word being typed on.
    pub fn set_wide_fixing(&mut self, on: bool) {
        self.wide_fixing = on;
        self.typing.set_wide_fixing(on);
    }

    /// The margin a known word is fixed by to the word a touch at the very edge of another key
    /// would have typed, or None for no such fix; for this field and the ones after.
    pub fn set_slip_fixing(&mut self, margin: Option<f64>) {
        self.slip_margin = margin;
        self.typing.set_slip_fixing(margin);
    }

    /// The margin by which the next word offers to fix a word slip fixing left as typed, or None
    /// for no offer; kept across fields.
    pub fn set_slip_offering(&mut self, margin: Option<f64>) {
        self.slip_offer_margin = margin;
        self.typing.set_slip_offering(margin);
    }

    /// Right after the key that committed a word: what the field shows from the word before it
    /// to the caret, and what it would show with the fix that word offers. None otherwise.
    pub fn slip_offer(&self) -> Option<(String, String)> {
        self.typing.slip_offer()
    }

    /// A tap on the offer: makes the fix and returns what `slip_offer` returned.
    pub fn take_slip_offer(&mut self) -> Option<(String, String)> {
        self.typing.take_slip_offer()
    }

    /// Whether a word fixing leaves as typed, too close to call, offers the words it may be;
    /// kept across fields.
    pub fn set_slip_choosing(&mut self, on: bool) {
        self.slip_choosing = on;
        self.typing.set_slip_choosing(on);
    }

    /// Whether a common misspelling of hỏi and ngã (`chổ`) becomes the word meant once the word
    /// ends, whatever `set_guessing` says; kept across fields. Off where words may not change.
    pub fn set_fixing_misspellings(&mut self, on: bool) {
        self.fixing_misspellings = on;
        self.typing.set_fixing_misspellings(on);
    }

    /// Before a key: `text` is what the field shows before that word, so that
    /// a name inside a sentence keeps its own spelling.
    pub fn note_text_before(&mut self, text: &str) {
        self.typing.note_text_before(text);
    }

    /// Right after the key that committed such a word: for each word it may be, best first, what
    /// the field shows from the word to the caret and what it would show instead.
    pub fn slip_choices(&self) -> Vec<(String, String)> {
        self.typing.slip_choices()
    }

    /// A tap on choice `i`: makes it and returns what `slip_choices` gave for it.
    pub fn take_slip_choice(&mut self, i: usize) -> Option<(String, String)> {
        self.typing.take_slip_choice(i)
    }

    /// Typo fixing is on: stray keys drop at Space and words typed over are corrected, which
    /// are fixes too.
    fn fixes(&self) -> bool {
        self.guessing.fixing != Fixing::Off
    }

    /// Words the user typed over twice are corrected: where words may change, with fixing on.
    fn corrects(&self) -> bool {
        !self.guessing.changes_nothing && self.fixes()
    }

    /// What Đoán dấu changed in the field since the last call, as `(old, new)`: once the commit
    /// is in, the field ends with `old` and should end with `new`. None with changes off.
    pub fn take_change(&mut self) -> Option<(String, String)> {
        let change = self.typing.take_change();
        self.changed |= change.is_some();
        change
    }

    /// Whether a key typed on the wrong side of a Space moves back to its word once the next word
    /// ends; kept across fields.
    pub fn set_moving_slipped_keys(&mut self, on: bool) {
        self.moving_slipped_keys = on;
        self.typing.set_moving_slipped_keys(on);
    }

    /// With `set_moving_slipped_keys`, whether a tone key, `w` or a final consonant right after
    /// a Space goes back at once; kept across fields.
    pub fn set_moving_keys_at_once(&mut self, on: bool) {
        self.moving_keys_at_once = on;
        self.typing.set_moving_keys_at_once(on);
    }

    /// Backspace right after keys moved across a Space: what the field shows and what to show
    /// instead, with the preedit after it.
    pub fn undo_space_slip(&mut self) -> Option<(String, String)> {
        self.typing.undo_space_slip()
    }

    /// The last change from `take_change` was not applied: the core must not count it as made.
    pub fn edit_dropped(&mut self) {
        self.typing.edit_dropped();
    }

    /// Backspace right after the key that committed a word Đoán dấu changed: what the field
    /// shows from that word to the caret, which the word as typed, now the preedit, replaces.
    /// None on any later key.
    pub fn undo_fix(&mut self) -> Option<String> {
        self.typing.undo_fix()
    }

    /// Backspace right after a pick: what the field shows from the picked word to the caret,
    /// which the word typed before the pick, now the preedit, replaces. None on any later key.
    pub fn take_back_pick(&mut self) -> Option<String> {
        self.typing.take_back_pick()
    }

    /// Lists that finished loading after the engine was made. A word being typed keeps the
    /// old ones until the next field.
    pub fn set_lists(&mut self, lists: &Lists) {
        self.lists = lists.clone();
        if self.typing.preedit().is_empty() {
            self.new_field();
        }
    }

    pub fn set_method(&mut self, method: Method) {
        if method != self.method {
            self.method = method;
            self.new_field();
        }
    }

    /// Whether keys that spell both an English word and a syllable (`is` and í) stay English
    /// where nothing before them tells; a change starts a new field.
    pub fn set_prefers_english(&mut self, on: bool) {
        if on != self.prefers_english {
            self.prefers_english = on;
            self.new_field();
        }
    }

    /// Types a character. False means the engine left it to the caller.
    pub fn key(&mut self, ch: char) -> bool {
        self.changed = false;
        self.may_drop_stray_keys(ch);
        self.typing.key(Key::Char(ch))
    }

    /// What `ch` would make of the word being typed, leaving the engine and the store as they
    /// are; None when the engine would leave the key to the caller or end the word with it.
    pub fn peek(&self, ch: char) -> Option<String> {
        let p = self.typing.peek(Key::Char(ch));
        (p.took && p.commit.is_empty()).then_some(p.preedit)
    }

    /// What `ch` would make of `word`, a word of the field that need not be the one being typed,
    /// which stays as it is. None also when the engine would hold `word` differently.
    pub fn peek_in(&self, word: &str, ch: char) -> Option<String> {
        let mut typing = Typing::new(&self.method.settings(self.prefers_english), &self.lists);
        typing.set_guessing(self.guessing);
        typing.rebuild(word);
        if typing.preedit() != word {
            return None;
        }
        let p = typing.peek(Key::Char(ch));
        (p.took && p.commit.is_empty()).then_some(p.preedit)
    }

    /// The keyboard can always replace the word it wrote, so a key that ends the word may drop
    /// its stray keys, as Laban fixes at every separator, unless the user turned typo fixing off.
    /// The engine resets this after each key.
    fn may_drop_stray_keys(&mut self, ch: char) {
        if WORD_ENDS.contains(ch) {
            let may = self.may_replace_word(ch);
            self.typing.set_drop_kept_tail(may);
        }
    }

    fn may_replace_word(&mut self, ch: char) -> bool {
        self.fixes() || self.fixing_misspellings && self.fixes_misspelling(ch)
    }

    /// With typo fixing off, the flag that lets a misspelling be fixed must not drop stray keys
    /// or split words too: allowed only where fixing misspellings is what makes the difference.
    fn fixes_misspelling(&mut self, ch: char) -> bool {
        if self.typing.preedit().is_empty() {
            return false;
        }
        self.typing.set_drop_kept_tail(true);
        let fixed = self.typing.peek(Key::Char(ch)).commit;
        self.typing.set_fixing_misspellings(false);
        let plain = self.typing.peek(Key::Char(ch)).commit;
        self.typing.set_fixing_misspellings(true);
        self.typing.set_drop_kept_tail(false);
        fixed != plain
    }

    /// [`Word::key`] for a tap: `near` are the other letters the finger may have meant, each
    /// with how likely it is against `ch` (0..=1), for fixing a slip once the word ends.
    pub fn key_tapped(&mut self, ch: char, near: &[(char, f64)]) -> bool {
        if near.is_empty() || ch == ' ' {
            return self.key(ch);
        }
        self.changed = false;
        self.may_drop_stray_keys(ch);
        self.typing.key_tapped(Key::Char(ch), near)
    }

    pub fn backspace(&mut self) -> bool {
        self.changed = false;
        self.typing.key(Key::Backspace)
    }

    pub fn enter(&mut self) -> bool {
        // Not at Enter: it often sends the message at once, where a fix could not be taken back
        // (the keyboard leaves Đoán dấu's changes out there too), as Laban leaves Send alone.
        self.typing.key(Key::Enter)
    }

    pub fn preedit(&self) -> &str {
        self.typing.preedit()
    }

    pub fn take_commit(&mut self) -> String {
        self.typing.take_commit()
    }

    pub fn take_dropped_word(&mut self) -> String {
        self.typing.take_dropped_word()
    }

    pub fn commit_word(&mut self) {
        self.typing.commit_word();
    }

    pub fn reset(&mut self) {
        self.typing.reset();
    }

    /// Makes the trailing word of `before`, text the app reports before the caret, the word
    /// being typed. Returns that word, or "" when there is none the engine could hold.
    pub fn rebuild<'a>(&mut self, before: &'a str) -> &'a str {
        let word = trailing_word(before).unwrap_or("");
        if word.is_empty() {
            self.typing.reset();
        } else {
            self.typing.rebuild(word);
        }
        word
    }

    /// For each of `keys`, how likely it is next, by the words it would grow after the words
    /// before; only scores of one call compare, and a key that grows no word scores 0. Nothing
    /// is typed. `learned` false counts the table only, for a field that asks not to be learned
    /// from; all 0 without a store.
    pub fn rank_keys(&mut self, keys: &[char], learned: bool) -> Vec<f64> {
        let keys: Vec<Key> = keys.iter().map(|&c| Key::Char(c)).collect();
        // Space is tried as `key` types it, dropping stray keys; the engine clears that flag
        // after every key, so it is off again once ranking is done.
        let space = keys.contains(&Key::Char(' ')) && self.may_replace_word(' ');
        if space {
            self.typing.set_drop_kept_tail(true);
        }
        let scores = self.typing.rank_keys(&keys, learned);
        if space {
            self.typing.set_drop_kept_tail(false);
        }
        scores
    }

    /// How likely each of `words` is right after the words before, for weighing what a swipe
    /// means; only scores of one call compare. Call it with nothing being typed, after the Space
    /// before the word. `learned` false counts the table only.
    pub fn rank_words(&self, words: &[&str], learned: bool) -> Vec<f64> {
        self.typing.rank_words(words, learned)
    }

    /// How often each of `words` occurs in the table: the swipe vocabulary's prior.
    pub fn word_counts(&self, words: &[&str]) -> Vec<f64> {
        self.typing.word_counts(words)
    }

    /// Whether words typed plain count toward being learned here: not where a word may be an
    /// address, a user name or a code (see `FieldKind.countsTypedWords`).
    pub fn set_counting_plain_words(&mut self, on: bool) {
        self.counting_plain = on;
        self.typing.set_counting_plain_words(on);
    }

    /// For the app's Send button, which took the text with the word being typed: the message
    /// ended, so its last word counts as typed (a plain reset would not count it).
    pub fn message_sent(&mut self) {
        // Its text is already gone from the field, so a fix Đoán dấu makes now is never seen.
        self.typing.commit_word();
        self.typing.take_commit();
        if self.typing.take_change().is_some() {
            self.typing.edit_dropped();
        }
        self.typing.message_sent();
    }

    /// The words typed by hand the store learned, with how often, when they changed since
    /// `seen` (`Store::typed_words_generation`); None when unchanged or with no store.
    pub fn typed_words_since(&self, seen: Option<u64>) -> Option<(u64, Vec<(String, u64)>)> {
        let store = self.store.as_ref()?;
        let now = store.typed_words_generation();
        (seen != Some(now)).then(|| (now, store.typed_words()))
    }

    /// [`Self::typed_words_since`] for swipes: an empty list where learned words do not weigh
    /// (`learned` false), told once, then the store's list again where they do.
    pub fn typed_words_for_swipes(&self, seen: Option<u64>, learned: bool) -> Option<(u64, Vec<(String, u64)>)> {
        if learned {
            self.typed_words_since(seen)
        } else {
            (seen != Some(UNLEARNED)).then(|| (UNLEARNED, Vec::new()))
        }
    }

    /// Makes `word`, swiped, the word being typed; `chosen` when the user picked it in place of
    /// the word swiped. False, doing nothing, when the engine cannot hold it now.
    pub fn put_swiped(&mut self, word: &str, chosen: bool) -> bool {
        self.typing.put_swiped(word, chosen)
    }

    /// For Backspace right after a swipe: drops the swiped word and returns what it showed.
    pub fn take_back_swipe(&mut self) -> Option<String> {
        self.typing.take_back_swipe()
    }

    /// Takes back `word`, the word the last commit ended with, to type on.
    pub fn reopen(&mut self, word: &str) {
        self.typing.reopen_committed(word);
    }
}

/// The trailing run of letters in `text`, or `None` when it is longer than the engine
/// can hold.
pub fn trailing_word(text: &str) -> Option<&str> {
    let mut start = text.len();
    for (count, (i, c)) in text.char_indices().rev().enumerate() {
        if !c.is_alphabetic() {
            break;
        }
        if count + 1 > MAX_WORD_CHARS {
            return None;
        }
        start = i;
    }
    Some(&text[start..])
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::OnceLock;

    /// Small stand-ins for the lists the app loads from its assets. Any keep list turns on
    /// dropping stray keys at Space; the English list keeps words that would otherwise be cut.
    fn lists() -> &'static Lists {
        static LISTS: OnceLock<Lists> = OnceLock::new();
        LISTS.get_or_init(|| Lists::new("afraid\n", "ok\n"))
    }

    /// The field as the keyboard writes it: each commit takes the preedit's place, and a key
    /// the engine leaves goes in as typed.
    fn typed(method: Method, keys: &str) -> String {
        let mut w = Word::new(method, lists());
        let mut field = String::new();
        for ch in keys.chars() {
            let took = w.key(ch);
            field.push_str(&w.take_commit());
            if !took {
                field.push(ch);
            }
        }
        field + w.preedit()
    }

    #[test]
    fn peek_shows_what_a_key_would_make_and_types_nothing() {
        let mut w = Word::new(Method::Telex, lists());
        for ch in "vieet".chars() {
            w.key(ch);
        }
        assert_eq!(w.peek('j').as_deref(), Some("việt"));
        assert_eq!(w.peek('s').as_deref(), Some("viết"));
        assert_eq!(w.preedit(), "viêt");
        assert_eq!(w.peek(' '), None);
        w.key('j');
        assert_eq!(w.preedit(), "việt");
    }

    #[test]
    fn peek_in_reads_a_word_of_its_own() {
        let mut w = Word::new(Method::Telex, lists());
        w.key('m');
        w.key('u');
        assert_eq!(w.peek_in("muốn", 'f').as_deref(), Some("muồn"));
        assert_eq!(w.peek_in("việt", 's').as_deref(), Some("viết"));
        assert_eq!(w.peek_in("café", 's'), None);
        assert_eq!(w.preedit(), "mu");
        let v = Word::new(Method::Vni, lists());
        assert_eq!(v.peek_in("muốn", '2').as_deref(), Some("muồn"));
    }

    #[test]
    fn telex_types_vietnamese() {
        assert_eq!(typed(Method::Telex, "vieejt"), "việt");
        assert_eq!(typed(Method::Telex, "dduwowngf"), "đường");
        assert_eq!(typed(Method::Telex, "Vieejt"), "Việt");
    }

    #[test]
    fn vni_types_vietnamese() {
        assert_eq!(typed(Method::Vni, "vie65t"), "việt");
    }

    #[test]
    fn space_and_punctuation_finish_the_word_through_the_engine() {
        let mut w = Word::new(Method::Telex, lists());
        for ch in "chaof".chars() {
            w.key(ch);
        }
        w.key(' ');
        assert_eq!(w.take_commit(), "chào ");
        assert_eq!(w.preedit(), "");
        assert_eq!(typed(Method::Telex, "xin chaof, banj."), "xin chào, bạn.");
    }

    #[test]
    fn english_words_from_the_list_are_not_cut_at_space() {
        // With the keep list alone, Space would cut this to "ẩ ".
        assert_eq!(typed(Method::Telex, "afraid "), "afraid ");
        assert_eq!(typed(Method::Telex, "issue "), "issue ");
    }

    #[test]
    fn space_drops_a_stray_key_and_keeps_the_word_to_bring_back() {
        let mut w = Word::new(Method::Telex, lists());
        for ch in "dduowcjd".chars() {
            w.key(ch);
        }
        w.key(' ');
        assert_eq!(w.take_commit(), "được ");
        assert_eq!(w.take_dropped_word(), "đượcd");
        w.reopen("đượcd");
        assert_eq!(w.preedit(), "đượcd");
    }

    #[test]
    fn punctuation_drops_a_stray_key_as_space_does() {
        for end in [',', '.', '?', '!', ';', ':', ')', '"'] {
            let field = typed(Method::Telex, &format!("dduowcjd{end}"));
            assert_eq!(field, format!("được{end}"), "{end:?}");
        }
    }

    #[test]
    fn enter_keeps_a_stray_key() {
        let mut w = Word::new(Method::Telex, lists());
        for ch in "dduowcjd".chars() {
            w.key(ch);
        }
        assert!(!w.enter());
        assert_eq!(w.take_commit(), "đượcd");
    }

    #[test]
    fn a_tapped_mark_drops_a_stray_key_too() {
        let mut w = Word::new(Method::Telex, lists());
        for ch in "dduowcjd".chars() {
            w.key(ch);
        }
        w.key_tapped(',', &[('.', 0.2)]);
        assert_eq!(w.take_commit(), "được,");
    }

    #[test]
    fn with_fixing_off_space_keeps_a_stray_key() {
        let mut w = Word::new(Method::Telex, lists());
        w.set_guessing(true, FIXING_OFF);
        for ch in "dduowcjd".chars() {
            w.key(ch);
        }
        w.key(' ');
        assert_eq!(w.take_commit(), "đượcd ");
        assert_eq!(w.take_dropped_word(), "");
    }

    fn fixing_misspellings(level: i32) -> Word {
        let mut w = Word::new(Method::Telex, lists());
        w.set_guessing(false, level);
        w.set_fixing_misspellings(true);
        w
    }

    #[test]
    fn a_misspelling_is_fixed_as_its_word_ends_and_comes_back_once() {
        for level in [FIXING_OFF, FIXING_STRONG] {
            let mut w = fixing_misspellings(level);
            assert_eq!(typed_on(&mut w, "looir "), "lỗi ", "{level}");
            assert_eq!(w.take_dropped_word(), "lổi");
            w.reopen("lổi");
            assert_eq!(typed_on(&mut w, " "), "lổi ");
            // Kept for the next field too.
            w.new_field();
            assert_eq!(typed_on(&mut w, "choor, "), "chỗ, ");
        }
    }

    #[test]
    fn a_misspelling_stays_with_the_setting_off() {
        let mut w = fixing_misspellings(FIXING_STRONG);
        w.set_fixing_misspellings(false);
        assert_eq!(typed_on(&mut w, "looir "), "looir ");
    }

    #[test]
    fn fixing_misspellings_alone_keeps_stray_keys() {
        let mut w = fixing_misspellings(FIXING_OFF);
        assert_eq!(typed_on(&mut w, "dduowcjd "), "đượcd ");
    }

    #[test]
    fn ranking_space_lets_no_later_key_drop_stray_keys() {
        let mut w = fixing_misspellings(FIXING_OFF);
        typed_on(&mut w, "dduowcjd");
        w.rank_keys(&[' '], true);
        assert!(!w.enter());
        assert_eq!(w.take_commit(), "đượcd");
    }

    #[test]
    fn a_name_inside_a_sentence_is_not_fixed() {
        for (before, made) in [("anh ", "Vur "), ("", "Vũ "), ("Xong. ", "Vũ ")] {
            let mut w = fixing_misspellings(FIXING_OFF);
            for ch in "Vur".chars() {
                w.key(ch);
            }
            w.note_text_before(before);
            assert_eq!(typed_on(&mut w, " "), made, "{before:?}");
        }
    }

    #[test]
    fn enter_applies_a_late_tone_and_leaves_the_key() {
        let mut w = Word::new(Method::Telex, lists());
        for ch in "peks".chars() {
            w.key(ch);
        }
        assert!(!w.enter());
        assert_eq!(w.take_commit(), "pék");
    }

    #[test]
    fn backspace_keeps_the_rest_editable() {
        let mut w = Word::new(Method::Telex, lists());
        for ch in "vieejt".chars() {
            w.key(ch);
        }
        assert!(w.backspace());
        assert_eq!(w.preedit(), "việ");
        w.key('t');
        w.key('s');
        assert_eq!(w.preedit(), "viết");
    }

    /// A tone undone with Shift held is still undone after Backspace. With `ish` starting an
    /// English word (`ishmael` is in the shipped list) the core once brought the s back.
    #[test]
    fn backspace_after_a_tone_undone_in_capitals_leaves_no_tone_key() {
        static ENGLISH: OnceLock<Lists> = OnceLock::new();
        let lists = ENGLISH.get_or_init(|| Lists::new("ishmael\n", "ok\n"));
        for keys in ["iss", "isS"] {
            let mut w = Word::new(Method::Telex, lists);
            for ch in keys.chars() {
                w.key(ch);
            }
            assert!(w.backspace());
            w.key('h');
            assert_eq!(w.preedit(), "ih", "{keys}");
        }
    }

    #[test]
    fn rebuild_picks_up_the_word_before_the_caret() {
        let mut w = Word::new(Method::Telex, lists());
        assert_eq!(w.rebuild("xin chào vie"), "vie");
        w.key('e');
        w.key('j');
        assert_eq!(w.preedit(), "việ");
        assert_eq!(w.rebuild("xin chào "), "");
        assert_eq!(w.preedit(), "");
    }

    #[test]
    fn a_word_too_long_for_the_engine_is_not_taken_back() {
        let mut w = Word::new(Method::Telex, lists());
        assert_eq!(w.rebuild(&"x".repeat(MAX_WORD_CHARS + 1)), "");
        assert_eq!(
            trailing_word(&"x".repeat(MAX_WORD_CHARS)).map(str::len),
            Some(MAX_WORD_CHARS)
        );
    }

    #[test]
    fn lists_loaded_later_apply_once_no_word_is_open() {
        let mut w = Word::new(Method::Telex, &Lists::new("", ""));
        for ch in "vie".chars() {
            w.key(ch);
        }
        w.set_lists(lists());
        assert_eq!(w.preedit(), "vie");
        w.key(' ');
        w.take_commit();
        w.set_lists(lists());
        assert_eq!(typed_on(&mut w, "dduowcjd "), "được ");
    }

    #[test]
    fn chat_abbreviations_expand_once_set_and_come_back_as_typed() {
        let shorthand = ChatShorthand::open(None);
        let mut w = Word::new(Method::Telex, lists());
        assert_eq!(typed_on(&mut w, "ddc "), "đc ");
        w.set_shorthand(Some(&shorthand));
        assert_eq!(typed_on(&mut w, "ddc "), "được ");
        assert_eq!(w.take_dropped_word(), "đc");
        w.reopen("đc");
        assert_eq!(w.preedit(), "đc");
        // A new field keeps them; None stops them.
        w.new_field();
        assert_eq!(typed_on(&mut w, "ko "), "không ");
        w.set_shorthand(None);
        w.new_field();
        assert_eq!(typed_on(&mut w, "ko "), "ko ");
    }

    #[test]
    fn own_shortcuts_expand_and_win_over_an_abbreviation() {
        let shorthand = ChatShorthand::open(None);
        let mut w = Word::new(Method::Telex, lists());
        w.set_shorthand(Some(&shorthand));
        w.set_macros("ko\tkhông có\nvn\tViệt Nam\nbad line\n");
        assert_eq!(typed_on(&mut w, "vn "), "Việt Nam ");
        assert_eq!(typed_on(&mut w, "ko "), "không có ");
        // A new field keeps them; none stops them and the abbreviation is back.
        w.new_field();
        assert_eq!(typed_on(&mut w, "Vn "), "Việt Nam ");
        w.set_macros("");
        w.new_field();
        assert_eq!(typed_on(&mut w, "ko "), "không ");
        assert_eq!(typed_on(&mut w, "vn "), "vn ");
    }

    fn typed_on(w: &mut Word, keys: &str) -> String {
        let mut field = String::new();
        for ch in keys.chars() {
            let took = w.key(ch);
            field.push_str(&w.take_commit());
            if !took {
                field.push(ch);
            }
        }
        field + w.preedit()
    }

    #[test]
    fn switching_method_starts_a_new_word() {
        let mut w = Word::new(Method::Telex, lists());
        w.key('a');
        w.set_method(Method::Vni);
        assert_eq!(w.preedit(), "");
        assert_eq!(Method::from_id(1), Method::Vni);
        assert_eq!(Method::from_id(0), Method::Telex);
    }
}

/// The change count [`Word::typed_words_for_swipes`] gives with its empty list, which no store
/// change count reaches.
const UNLEARNED: u64 = u64::MAX;
