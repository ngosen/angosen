//! One text field's engine, as the keyboard drives it.
//!
//! The keyboard keeps its own copy of the word before the caret and rebuilds the engine
//! from the field only when the caret moved in a way it did not cause: reading from some
//! apps blocks.

use crate::store::SharedStore;
use ngosen_bamboo::typing::{BIAN, BianLevel, ChatShorthand, Fixing, Guessing, Key, Lists, Macros, Settings, Typing};

/// Longest trailing word [`Word::rebuild`] takes back from the field.
pub const MAX_WORD_CHARS: usize = 32;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Method {
    Telex,
    Vni,
    BiAn,
}

impl Method {
    pub fn from_id(id: i32) -> Method {
        match id {
            1 => Method::Vni,
            2 => Method::BiAn,
            _ => Method::Telex,
        }
    }

    fn name(self) -> &'static str {
        match self {
            Method::Telex => "Telex",
            Method::Vni => "VNI",
            Method::BiAn => BIAN,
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
    bian_level: BianLevel,
    bian_writes_y: bool,
    /// What the last BiAn key finished, told against the field as the keyboard keeps it.
    bian_commit: String,
    bian_change: Option<(String, String)>,
    /// Whether BiAn has typed since the engine was last fresh.
    bian_typed: bool,
    /// The engine [`Word::reset`] set aside in BiAn, for [`Word::resume`], and its `changes_seen`.
    set_aside: Option<(Box<Typing>, u64)>,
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

/// [`Word::set_guessing`]'s fixing levels, as the app passes them.
/// The keys at which the core fixes a word with stray keys (its `WORD_ENDS`).
const WORD_ENDS: &str = " .,;:!?)]}\"";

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

fn settings(method: Method) -> Settings {
    Settings {
        input_method: method.name().to_owned(),
        bian_offers_words: true,
        ..Settings::default()
    }
}

impl Word {
    pub fn new(method: Method, lists: &Lists) -> Word {
        let mut word = Word {
            method,
            prefers_english: false,
            lists: lists.clone(),
            typing: Typing::new(&settings(method), lists),
            counting_plain: true,
            store: None,
            shorthand: None,
            macros: None,
            suggesting: false,
            guessing: GUESSING,
            wide_fixing: false,
            slip_margin: None,
            slip_offer_margin: None,
            slip_choosing: false,
            fixing_misspellings: false,
            moving_slipped_keys: false,
            moving_keys_at_once: false,
            changes_seen: 0,
            bian_level: BianLevel::default(),
            bian_writes_y: false,
            bian_commit: String::new(),
            bian_change: None,
            bian_typed: false,
            set_aside: None,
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
        if std::mem::take(&mut self.bian_typed) {
            self.drop_set_aside();
        }
        self.reset();
        self.changes_seen = changes;
        self.typing = self.fresh();
    }

    fn fresh(&self) -> Typing {
        let mut typing = Typing::new(&self.settings(), &self.lists);
        self.set_up(&mut typing);
        typing
    }

    fn set_up(&self, typing: &mut Typing) {
        typing.set_guessing(self.guessing);
        typing.set_wide_fixing(self.wide_fixing);
        typing.set_slip_fixing(self.slip_margin);
        typing.set_slip_offering(self.slip_offer_margin);
        typing.set_slip_choosing(self.slip_choosing);
        typing.set_fixing_misspellings(self.fixing_misspellings);
        typing.set_moving_slipped_keys(self.moving_slipped_keys);
        typing.set_moving_keys_at_once(self.moving_keys_at_once);
        typing.set_store(self.store.as_deref());
        typing.set_shorthand(self.shorthand.as_ref());
        typing.set_macros(self.macros.as_ref());
        typing.set_suggesting(self.suggesting);
        typing.set_offering_english(true);
        typing.set_offering_marks(true);
        typing.set_correcting(self.corrects());
        typing.set_counting_plain_words(self.counting_plain);
    }

    /// Đoán dấu's store, shared by every field, once it has opened.
    pub fn set_store(&mut self, store: Option<&SharedStore>) {
        self.store = store.cloned();
        self.changes_seen = self.changes();
        self.set_aside = None;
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
        self.typing.suggestions()
    }

    /// Commits suggestion `i` of the last list and a Space in place of the word being typed;
    /// [`Word::take_commit`] then gives the text. False when there is no such suggestion.
    /// Not in BiAn, which has [`Word::pick_as`].
    pub fn pick(&mut self, i: usize) -> bool {
        !self.bian() && self.typing.pick(i)
    }

    /// [`Word::pick`] in BiAn, with the word as the field will show it: Shift may have given it
    /// capitals. False also when `text` is another word.
    pub fn pick_as(&mut self, i: usize, text: &str) -> bool {
        let spaced = self.typing.preedit().starts_with(' ');
        let picked = self.typing.pick_as(i, text);
        if picked {
            self.bian_types();
            self.settle_bian(spaced);
        }
        picked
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
        if self.bian() {
            return self.bian_change.take();
        }
        self.typing.take_change()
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
            self.drop_set_aside();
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
        if self.bian() {
            return self.bian_key(Key::Char(ch));
        }
        self.may_drop_stray_keys(ch);
        self.typing.key(Key::Char(ch))
    }

    /// What `ch` would make of the word being typed, leaving the engine and the store as they
    /// are; None when the engine would leave the key to the caller or end the word with it.
    pub fn peek(&self, ch: char) -> Option<String> {
        let p = self.typing.peek(Key::Char(ch));
        if self.bian() && p.took {
            // A key that ends the word shows it, too: the word is what a learner looks for.
            let text = if p.commit.is_empty() { p.preedit } else { p.commit };
            return Some(text.trim().to_owned()).filter(|word| ch.is_alphabetic() && !word.is_empty());
        }
        (p.took && p.commit.is_empty()).then_some(p.preedit)
    }

    /// What `ch` would make of `word`, a word of the field that need not be the one being typed,
    /// which stays as it is. None also when the engine would hold `word` differently.
    pub fn peek_in(&self, word: &str, ch: char) -> Option<String> {
        if self.bian() {
            return None;
        }
        let mut typing = Typing::new(&self.settings(), &self.lists);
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
        if near.is_empty() || ch == ' ' || self.bian() {
            return self.key(ch);
        }
        self.may_drop_stray_keys(ch);
        self.typing.key_tapped(Key::Char(ch), near)
    }

    pub fn backspace(&mut self) -> bool {
        if self.bian() {
            return self.bian_key(Key::Backspace);
        }
        self.typing.key(Key::Backspace)
    }

    pub fn enter(&mut self) -> bool {
        if self.bian() {
            return self.bian_key(Key::Enter);
        }
        // Not at Enter: it often sends the message at once, where a fix could not be taken back
        // (the keyboard leaves Đoán dấu's changes out there too), as Laban leaves Send alone.
        self.typing.key(Key::Enter)
    }

    pub fn preedit(&self) -> &str {
        let shown = self.typing.preedit();
        if self.bian() { shown.strip_prefix(' ').unwrap_or(shown) } else { shown }
    }

    pub fn take_commit(&mut self) -> String {
        if self.bian() {
            return std::mem::take(&mut self.bian_commit);
        }
        self.typing.take_commit()
    }

    pub fn take_dropped_word(&mut self) -> String {
        self.typing.take_dropped_word()
    }

    pub fn commit_word(&mut self) {
        if self.bian() {
            // As Enter does: a word cut short still becomes the word meant, or its keys.
            self.bian_key(Key::Enter);
            return;
        }
        self.typing.commit_word();
    }

    /// Forgets the word being typed. In BiAn [`Word::resume`] can take it back.
    pub fn reset(&mut self) {
        if std::mem::take(&mut self.bian_typed) {
            let typing = self.fresh();
            let typed = std::mem::replace(&mut self.typing, typing);
            self.set_aside = Some((Box::new(typed), self.changes_seen));
        } else {
            self.typing.reset();
        }
        self.bian_commit.clear();
        self.bian_change = None;
    }

    /// Goes on from before the last [`Word::reset`], the words before included: a field that starts
    /// over after each key would lose them. False when that was not BiAn or something was typed since.
    pub fn resume(&mut self) -> bool {
        match self.set_aside.take() {
            Some((mut typing, seen)) if self.bian() && seen == self.changes() => {
                self.set_up(&mut typing);
                self.typing = *typing;
                self.bian_typed = true;
                self.bian_commit.clear();
                self.bian_change = None;
                true
            }
            _ => false,
        }
    }

    fn bian_types(&mut self) {
        self.bian_typed = true;
        self.drop_set_aside();
    }

    /// Lets go of the engine set aside; the core learns the words left in it.
    pub fn drop_set_aside(&mut self) {
        if let Some((mut typing, _)) = self.set_aside.take() {
            typing.reset();
        }
    }

    fn settings(&self) -> Settings {
        Settings {
            prefers_english: self.prefers_english,
            bian_level: self.bian_level,
            bian_writes_y: self.bian_writes_y,
            ..settings(self.method)
        }
    }

    pub fn bian(&self) -> bool {
        self.method == Method::BiAn
    }

    /// The BiAn settings: which shorter ways are on (1 to 3; the fourth needs a `;` the letters
    /// page does not have), and whether lý is written with y. A change starts the field over.
    pub fn set_bian(&mut self, level: i32, writes_y: bool) {
        let level = match level {
            2 => BianLevel::Shortcuts,
            3 => BianLevel::CombinedKeys,
            _ => BianLevel::Full,
        };
        if level != self.bian_level || writes_y != self.bian_writes_y {
            self.bian_level = level;
            self.bian_writes_y = writes_y;
            if self.bian() {
                self.new_field();
                self.drop_set_aside();
            }
        }
    }

    fn bian_key(&mut self, key: Key) -> bool {
        self.bian_types();
        let spaced = self.typing.preedit().starts_with(' ');
        let took = self.typing.key(key);
        self.settle_bian(spaced);
        took
    }

    /// The core counts the Space after a word as part of the next one until a key settles it; the
    /// keyboard has it in the field already. Tells what the key finished as the field sees it, a
    /// Space to take back being a change. `spaced`: that Space was in the field before the key.
    fn settle_bian(&mut self, spaced: bool) {
        let mut commit = self.typing.take_commit();
        let mut change = self.typing.take_change();
        let next = self.typing.preedit().starts_with(' ');
        let mut opens = next;
        if spaced {
            if commit.starts_with(' ') {
                commit.remove(0);
            } else if commit.is_empty() && next {
                opens = false;
            } else {
                // A comma or the like goes where the Space was.
                let (old, new) = change.unwrap_or_else(|| (commit.clone(), commit.clone()));
                let before = old.strip_suffix(commit.as_str()).unwrap_or("");
                change = Some((format!("{before} {commit}"), new));
            }
        }
        if opens {
            commit.push(' ');
            if let Some((old, new)) = change.as_mut() {
                old.push(' ');
                new.push(' ');
            }
        }
        self.bian_commit = commit;
        self.bian_change = change;
    }

    /// For Backspace right after a BiAn word and one more character, its Space or a mark: opens the
    /// word to type on and returns it; the caller takes that character out of the field. None when
    /// there is no such word.
    pub fn open_last(&mut self) -> Option<String> {
        // A mark, or a Space once a word was typed after it and erased again, is part of the text.
        let after = match self.typing.preedit().as_ref() {
            " " => true,
            "" => self.typing.last_ended().is_none(),
            _ => false,
        };
        if !self.bian() || !after {
            return None;
        }
        self.bian_types();
        self.typing.key(Key::Backspace);
        let word = self.typing.last_ended()?;
        self.typing.reopen_committed(&word);
        // A Space a tone key showed before the word is in the field already.
        (self.typing.preedit() == word).then(|| word.trim_start().to_owned())
    }

    /// Whether another Space now changes the word before the caret (`k` Space Space for khỏi),
    /// so it is not the double-space period.
    pub fn space_changes_word(&self) -> bool {
        self.bian() && self.typing.preedit() == " " && {
            let p = self.typing.peek(Key::Char(' '));
            !p.commit.is_empty() && !p.preedit.is_empty()
        }
    }

    /// What the word a BiAn key just ended is in the other language (`ver` for `vẻ`), where its
    /// keys leave a doubt. None after the next key.
    pub fn other_reading(&self) -> Option<String> {
        self.typing.other_reading()
    }

    /// A shorter way the level has for the BiAn word just ended: the word, and the keys to press,
    /// Space included. None once the next word starts.
    pub fn shorter_way(&self) -> Option<(String, String)> {
        self.bian().then(|| self.typing.shorter_way())?.map(|way| (way.word, way.keys))
    }

    /// Changes that word to the other reading, or back: what the field ends with and what to put
    /// there. None when there is nothing to change.
    pub fn swap_reading(&mut self) -> Option<(String, String)> {
        let spaced = self.typing.preedit().starts_with(' ');
        if !self.typing.swap_reading() {
            return None;
        }
        self.bian_types();
        self.bian_commit.clear();
        self.bian_change = None;
        self.typing.take_commit();
        let (mut old, mut new) = self.typing.take_change()?;
        // The field has the Space the core counts as the next word's.
        if spaced {
            old.push(' ');
        }
        if self.typing.preedit().starts_with(' ') {
            new.push(' ');
        }
        Some((old, new))
    }

    /// Types the next word in Telex, for a name BiAn has no keys for; the word being typed ends.
    pub fn type_telex_word(&mut self) {
        if self.bian() {
            self.bian_types();
            let spaced = self.typing.preedit().starts_with(' ');
            self.typing.type_telex_word();
            self.settle_bian(spaced);
        }
    }

    /// Ctrl: keeps a word as typed, the one before the caret if it looks foreign, or else the
    /// next. What the field ends with and what to put there, the same when only the word being
    /// typed changes and None when that does not either; a second call takes the first back.
    pub fn tap_as_typed(&mut self) -> Option<(String, String)> {
        if !self.bian() {
            return None;
        }
        self.bian_types();
        self.bian_commit.clear();
        self.bian_change = None;
        let was = self.preedit().to_owned();
        let mut old = self.typing.preedit().to_owned();
        self.typing.tap_as_typed();
        let mut new = self.typing.take_commit();
        if let Some((from, to)) = self.typing.take_change() {
            // The change is of the text up to the end of what was just committed.
            if let Some(kept) = new.strip_suffix(from.as_str()) {
                new = format!("{kept}{to}");
            } else if let Some(before) = from.strip_suffix(new.as_str()) {
                old.insert_str(0, before);
                new = to;
            }
        }
        new += self.typing.preedit();
        (old != new || was != self.preedit()).then_some((old, new))
    }

    /// Whether the word is kept as typed, until it ends.
    pub fn as_typed(&self) -> bool {
        self.bian() && self.typing.as_typed()
    }

    /// For the key labels: a line for each key that goes on with the word, `key<TAB>sound`, an
    /// empty line, then one for each that ends it, `key<TAB>word`. None in another method and in
    /// a word typed in Telex.
    pub fn key_labels(&self) -> Option<String> {
        let hints = self.typing.key_hints()?;
        let mut lines = String::new();
        for next in &hints.next {
            lines += &format!("{}\t{}\n", next.key, next.sound);
        }
        lines.push('\n');
        for end in &hints.ends {
            // Space may give an English word its keys back, which the hint does not say.
            let spaced = (end.key == ' ').then(|| self.typing.peek(Key::Char(' ')).commit);
            let word = spaced.as_deref().map(str::trim).filter(|w| !w.is_empty());
            lines += &format!("{}\t{}\n", end.key, word.unwrap_or(&end.word));
        }
        Some(lines)
    }

    /// Makes the trailing word of `before`, text the app reports before the caret, the word
    /// being typed. Returns that word, or "" when there is none the engine could hold.
    pub fn rebuild<'a>(&mut self, before: &'a str) -> &'a str {
        let word = trailing_word(before).unwrap_or("");
        if self.bian() {
            // The text of a word does not tell its keys.
            self.reset();
            return "";
        }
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
        if self.bian() {
            let tried: Vec<Key> = keys.iter().map(|&c| Key::Char(c)).collect();
            let scores = self.typing.rank_keys(&tried, learned);
            if scores.iter().any(|&score| score > 0.0) {
                return scores;
            }
            // No word to weigh, as in a word reopened: the keys that lead to one count alike.
            let hints = self.typing.key_hints();
            let leads = |key: char| {
                let key = key.to_ascii_lowercase();
                hints.as_ref().is_some_and(|h| {
                    h.next.iter().any(|next| next.key == key) || h.ends.iter().any(|end| end.key == key)
                })
            };
            return keys.iter().map(|&key| f64::from(u8::from(leads(key)))).collect();
        }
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
        // The message was typed in the engine set aside, when the field started over since.
        if self.bian()
            && !self.bian_typed
            && let Some((typing, _)) = self.set_aside.take()
        {
            self.typing = *typing;
        }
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

    /// The field as the keyboard's `Composer` writes it in BiAn: `<` is Backspace, `^` the
    /// button for a word in Telex.
    fn bian_typed(level: i32, keys: &str) -> String {
        let text = bian_typed_in(level, keys, false);
        assert_eq!(bian_typed_in(level, keys, true), text, "{keys} in a field that starts over");
        text
    }

    /// With `starts_over` the field starts again before each key.
    fn bian_typed_in(level: i32, keys: &str, starts_over: bool) -> String {
        let mut w = Word::new(Method::BiAn, lists());
        w.set_bian(level, false);
        let mut field = String::new();
        let mut known = false;
        for c in keys.chars() {
            if starts_over && known {
                w.reset();
                w.new_field();
                assert!(w.resume());
            }
            known = true;
            let shown = w.preedit().to_owned();
            let mut left = false;
            match c {
                '<' if shown.is_empty() => {
                    let word = w.open_last();
                    let gone = field.pop();
                    match word {
                        Some(word) => {
                            assert!(gone.is_some_and(|c| !c.is_alphanumeric()), "{keys}: {gone:?}");
                            assert_eq!(w.preedit(), word, "{keys}");
                            assert!(field.ends_with(&word), "{keys}: {field:?} does not end with {word:?}");
                        }
                        None => {
                            w.reset();
                            known = false;
                        }
                    }
                    continue;
                }
                '<' => left = !w.backspace(),
                '^' => w.type_telex_word(),
                '\n' => left = !w.enter(),
                _ => left = !w.key(c),
            }
            let commit = w.take_commit();
            field.truncate(field.len() - shown.len());
            field += &commit;
            if let Some((old, new)) = w.take_change() {
                assert!(field.ends_with(&old), "{keys}: {field:?} does not end with {old:?}");
                field.truncate(field.len() - old.len());
                field += &new;
            }
            field += w.preedit();
            if left {
                field.push(c);
            }
        }
        field
    }

    #[test]
    fn bian_keeps_the_field_in_step() {
        for (keys, text) in [
            ("vvtjnam", "việt nam"),
            ("vvtjnam ", "việt nam "),
            ("vvtj,", "việt,"),
            ("vvtj, nam ", "việt, nam "),
            ("vvtj(", "việt ("),
            ("vvtj5", "việt 5"),
            // A Space out of habit after a tone key is the one already there.
            ("vvtj nam ", "việt nam "),
            ("vvtj<", "việt"),
            ("vvtj<<", "viêt"),
            ("vvtjn<<<s", "viết "),
            ("ba <<", "b"),
            // Back through more than one word, to type on from there.
            ("vvtjnam<<<<", "việt"),
            ("vvtjnam<<<<<j", "việt "),
            ("vvtjnaf nam <<<<<", "việt nà"),
            ("vvtjnaf nam <<<<< nam ", "việt nà nam "),
            ("vvtjnafnam <<<<<<<<<", "việt"),
            ("test ", "test "),
            ("yes,", "yes,"),
            ("cafe.", "cafe."),
            ("yes\n", "yes \n"),
            ("mkt ", "một "),
            ("vvtj^Kroong na", "việt Krông na"),
        ] {
            assert_eq!(bian_typed(1, keys), text, "{keys:?}");
        }
    }

    #[test]
    fn bian_has_o_with_marks_off_the_side() {
        for (keys, text) in [("kkg ", "không "), ("vgis", "với "), ("vvtj", "việt "), ("server ", "server ")] {
            assert_eq!(bian_typed(1, keys), text, "{keys:?}");
        }
        let mut w = Word::new(Method::BiAn, lists());
        w.set_bian(1, false);
        w.key('t');
        let labels = w.key_labels().unwrap();
        assert!(labels.contains("k\tô\n") && labels.contains("g\tơ\n"), "{labels}");
    }

    #[test]
    fn bian_keeps_english_words() {
        for (keys, text) in [
            ("ios ", "ios "),
            ("virus ", "virus "),
            ("server,", "server,"),
            ("vvtj ios ", "việt ios "),
            ("iPhone ", "iPhone "),
            // More often Vietnamese, but not right after an English word.
            ("ver ", "vẻ "),
            ("server ver ", "server ver "),
            ("vvtj ver ", "việt vẻ "),
            // In no list.
            ("kurosaki ", "kurosaki "),
            // Shown before the Space that ends them.
            ("mixed", "mixed"),
            ("vvtj mixed", "việt mixed"),
            ("vvtjmixed", "việt mixed"),
            ("vvtj, virus nam ", "việt, virus nam "),
            ("mixed<<", "mix"),
            ("vvtjmixed<<<<<<", "việt"),
        ] {
            assert_eq!(bian_typed(1, keys), text, "{keys:?}");
        }
    }

    #[test]
    fn bian_shows_english_early_in_step_with_the_field() {
        let words = ["vvtj", "nam", "mixed", "virus", "server", "naf", "ios", "kurosaki", "test", "dashboard"];
        let between = [" ", "", ", ", "<", "<<", "<<<<", " <<"];
        let mut seed = 11u32;
        let mut pick = |n: usize| {
            seed = seed.wrapping_mul(1_103_515_245).wrapping_add(12345);
            (seed >> 16) as usize % n
        };
        for level in 1..=3 {
            for _ in 0..1500 {
                let mut typed = String::new();
                for _ in 0..5 {
                    typed += words[pick(words.len())];
                    typed += between[pick(between.len())];
                }
                bian_typed(level, &typed);
            }
        }
    }

    #[test]
    fn bian_changes_only_what_the_field_shows() {
        let keys = b"vjsfnaetkl g,.cho xr<<<";
        let mut seed = 7u32;
        for level in 1..=3 {
            for _ in 0..1500 {
                let mut typed = String::new();
                for _ in 0..12 {
                    seed = seed.wrapping_mul(1_103_515_245).wrapping_add(12345);
                    typed.push(char::from(keys[(seed >> 16) as usize % keys.len()]));
                }
                // The helper checks each change against the field.
                bian_typed(level, &typed);
            }
        }
    }

    #[test]
    fn bian_levels_add_shorter_ways() {
        assert_eq!(bian_typed(1, "k "), "k ");
        assert_eq!(bian_typed(2, "k "), "không ");
        assert_eq!(bian_typed(2, "k  "), "khỏi ");
        assert_eq!(bian_typed(2, "ks,"), "khách,");
        assert_eq!(bian_typed(3, "kkw"), "khống ");
        assert_eq!(bian_typed(2, "kkw"), "kkw");
    }

    #[test]
    fn bian_goes_on_where_it_was_set_aside() {
        for telex in [false, true] {
            let mut w = Word::new(Method::BiAn, lists());
            if telex {
                w.type_telex_word();
            }
            for c in if telex { "Kroo" } else { "Vvt" }.chars() {
                w.key(c);
                w.reset();
                w.new_field();
                assert_eq!(w.preedit(), "");
                assert!(w.resume());
            }
            assert_eq!(w.preedit(), if telex { "Krô" } else { "Viêt" });
        }
        let mut w = Word::new(Method::BiAn, lists());
        w.key('v');
        w.reset();
        w.key('n');
        assert!(!w.resume(), "typed since");
        w.new_field();
        assert!(!w.resume(), "another field");
        w.key('v');
        w.reset();
        w.set_method(Method::Telex);
        w.set_method(Method::BiAn);
        assert!(!w.resume(), "another method");
    }

    #[test]
    fn bian_tells_the_keys_that_lead_to_a_word() {
        let mut w = Word::new(Method::BiAn, lists());
        w.key('v');
        w.key('v');
        assert_eq!(w.rank_keys(&['t', 's', 'q', ' '], true), [1.0, 1.0, 0.0, 0.0]);
        w.key('t');
        assert_eq!(w.key_labels().as_deref(), Some("\ns\tviết\nj\tviệt\n"));
        let mut english = Word::new(Method::BiAn, lists());
        // Never a Vietnamese word where Space leaves the English one.
        for (keys, spaced) in [("team", None), ("men", Some("men")), ("nam", Some("nam"))] {
            english.reset();
            keys.chars().for_each(|c| {
                english.key(c);
            });
            let labels = english.key_labels().unwrap();
            let space = labels.lines().find_map(|line| line.strip_prefix(" \t"));
            assert_eq!(space, spaced, "{keys}: {labels}");
        }
        assert_eq!(w.peek('j').as_deref(), Some("việt"));
        assert_eq!(w.peek(','), None);
        w.type_telex_word();
        assert_eq!(w.key_labels(), None);
        assert_eq!(Word::new(Method::Telex, lists()).key_labels(), None);
    }

    #[test]
    fn bian_second_space_is_a_word_or_the_period() {
        let mut w = Word::new(Method::BiAn, lists());
        w.set_bian(2, false);
        w.key('k');
        w.key(' ');
        assert!(w.space_changes_word());
        w.reset();
        w.key('b');
        w.key('a');
        w.key(' ');
        assert!(!w.space_changes_word());
    }

    #[test]
    fn bian_ends_a_word_before_other_text() {
        let mut w = Word::new(Method::BiAn, lists());
        for c in "mkt".chars() {
            w.key(c);
        }
        w.commit_word();
        assert_eq!(w.take_commit(), "một");
        assert_eq!(w.preedit(), "");
    }
}

/// The change count [`Word::typed_words_for_swipes`] gives with its empty list, which no store
/// change count reaches.
const UNLEARNED: u64 = u64::MAX;
