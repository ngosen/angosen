//! JNI bridge between the Android keyboard and the shared Ngó Sen typing core.
//!
//! The Kotlin side is `io.github.ngosen.android.Core`. A word handle is a boxed [`Word`], a
//! lists handle a boxed [`Lists`] and a store handle a boxed [`SharedStore`], all owned by the
//! keyboard service. Words are used from its main thread only; lists and the store are built
//! on a background thread and then handed over.

pub mod crash;
pub mod learned;
pub mod store;
pub mod word;
/// The swipe decoder, which the core holds for every touch keyboard.
pub use ngosen_bamboo::swipe;

use jni_sys::{
    JNIEnv, jboolean, jbyteArray, jclass, jdouble, jdoubleArray, jfloatArray, jint, jintArray, jlong,
    jstring,
};
use ngosen_bamboo::typing::{ChatShorthand, LearningMode, Lists};
use std::sync::OnceLock;
use store::SharedStore;
use word::{Method, Word};

/// # Safety
/// `h` must come from `create` and not yet be passed to `destroy`.
unsafe fn word<'a>(h: jlong) -> &'a mut Word {
    unsafe { &mut *(h as *mut Word) }
}

unsafe fn to_java(env: *mut JNIEnv, s: &str) -> jstring {
    let units: Vec<u16> = s.encode_utf16().collect();
    unsafe { ((**env).v1_1.NewString)(env, units.as_ptr(), units.len() as i32) }
}

unsafe fn from_java(env: *mut JNIEnv, s: jstring) -> String {
    if s.is_null() {
        return String::new();
    }
    unsafe {
        let len = ((**env).v1_1.GetStringLength)(env, s);
        let mut buf = vec![0u16; len.max(0) as usize];
        ((**env).v1_2.GetStringRegion)(env, s, 0, len, buf.as_mut_ptr());
        String::from_utf16_lossy(&buf)
    }
}

/// The bytes of a Java byte array; empty for null.
unsafe fn bytes_from_java(env: *mut JNIEnv, bytes: jbyteArray) -> Vec<u8> {
    if bytes.is_null() {
        return Vec::new();
    }
    unsafe {
        let len = ((**env).v1_1.GetArrayLength)(env, bytes);
        let mut buf = vec![0u8; len.max(0) as usize];
        ((**env).v1_1.GetByteArrayRegion)(env, bytes, 0, len, buf.as_mut_ptr().cast());
        buf
    }
}

/// The bytes of a Java byte array, empty for null; None when there is no memory for them, so
/// opening the store can fail cleanly instead of aborting.
unsafe fn try_bytes_from_java(env: *mut JNIEnv, bytes: jbyteArray) -> Option<Vec<u8>> {
    if bytes.is_null() {
        return Some(Vec::new());
    }
    unsafe {
        let len = ((**env).v1_1.GetArrayLength)(env, bytes);
        let mut buf = Vec::new();
        buf.try_reserve_exact(len.max(0) as usize).ok()?;
        buf.resize(len.max(0) as usize, 0);
        ((**env).v1_1.GetByteArrayRegion)(env, bytes, 0, len, buf.as_mut_ptr().cast());
        Some(buf)
    }
}

/// UTF-8 text from a Java byte array, which carries a word list without a UTF-16 copy.
unsafe fn utf8_from_java(env: *mut JNIEnv, bytes: jbyteArray) -> String {
    let buf = unsafe { bytes_from_java(env, bytes) };
    String::from_utf8(buf).unwrap_or_else(|e| String::from_utf8_lossy(e.as_bytes()).into_owned())
}

/// Where a later panic writes its place for the error report; empty keeps none.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `path` is a Java string or null.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setCrashFile(
    env: *mut JNIEnv,
    _c: jclass,
    path: jstring,
) {
    let path = unsafe { from_java(env, path) };
    if !path.is_empty() {
        crash::install(path.into());
    }
}

/// Builds the word lists engines share; `english` and `keep` are UTF-8, one word per line.
///
/// # Safety
/// `env` is the calling thread's JNI environment; the arrays are Java byte arrays or null.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_lists(
    env: *mut JNIEnv,
    _c: jclass,
    english: jbyteArray,
    keep: jbyteArray,
) -> jlong {
    let english = unsafe { utf8_from_java(env, english) };
    let keep = unsafe { utf8_from_java(env, keep) };
    Box::into_raw(Box::new(Lists::new(&english, &keep))) as jlong
}

/// # Safety
/// `h` comes from `lists` and is not used again. Engines made from it keep their own copy.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_freeLists(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) {
    if h != 0 {
        drop(unsafe { Box::from_raw(h as *mut Lists) });
    }
}

/// A buffer for the table with room for `len` bytes; 0 when there is no memory for it.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_ngosen_android_Core_newBuffer(
    _env: *mut JNIEnv,
    _c: jclass,
    len: jint,
) -> jlong {
    match store::Buffer::with_capacity(len.max(0) as usize) {
        Some(buffer) => Box::into_raw(Box::new(buffer)) as jlong,
        None => 0,
    }
}

/// Appends the first `n` bytes of `chunk`; false when there is no memory for them.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `chunk` is a Java byte array or null and `h`
/// comes from `newBuffer` and is not yet passed to `openStore` or `freeBuffer`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_bufferAppend(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    chunk: jbyteArray,
    n: jint,
) -> jboolean {
    if chunk.is_null() {
        return false;
    }
    let buffer = unsafe { &mut *(h as *mut store::Buffer) };
    // Copied straight into the buffer: a temporary chunk would be one more allocation that
    // aborts when memory runs out.
    let len = unsafe { ((**env).v1_1.GetArrayLength)(env, chunk) };
    let n = n.clamp(0, len.max(0));
    let Some(room) = buffer.grow(n as usize) else {
        return false;
    };
    unsafe { ((**env).v1_1.GetByteArrayRegion)(env, chunk, 0, n, room.as_mut_ptr().cast()) };
    true
}

/// # Safety
/// `h` comes from `newBuffer` and is not used again.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_freeBuffer(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) {
    if h != 0 {
        drop(unsafe { Box::from_raw(h as *mut store::Buffer) });
    }
}

/// Opens Đoán dấu's store from the table in `buffer`, which it takes and frees, with `extras`,
/// the names list, and `path`, the file in a directory that exists where learned words are
/// kept. 0 when it does not open.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `buffer` comes from `newBuffer` and is not
/// used again; `extras` is a Java byte array or null and `path` a Java string or null.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_openStore(
    env: *mut JNIEnv,
    _c: jclass,
    buffer: jlong,
    extras: jbyteArray,
    path: jstring,
) -> jlong {
    if buffer == 0 {
        return 0;
    }
    let table = unsafe { Box::from_raw(buffer as *mut store::Buffer) };
    let Some(extras) = (unsafe { try_bytes_from_java(env, extras) }) else {
        return 0;
    };
    let path = unsafe { from_java(env, path) };
    match store::open(*table, &extras, std::path::Path::new(&path)) {
        Some(store) => Box::into_raw(Box::new(store)) as jlong,
        None => 0,
    }
}

/// Why the learned words did not load, so they are kept apart and not saved over; null when
/// they did. Says nothing of what was typed.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `h` is 0 or comes from `openStore` and is not
/// freed.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_storeProblem(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    if h == 0 {
        return std::ptr::null_mut();
    }
    match unsafe { &*(h as *const SharedStore) }.problem() {
        Some(problem) => unsafe { to_java(env, &problem) },
        None => std::ptr::null_mut(),
    }
}

/// How every field sharing the store learns: 2 learns, 1 learns nothing and keeps what was counted
/// (a field that must not teach the store), anything else is off and drops those counts (the
/// user's switch). Call it only when the wanted mode changes.
///
/// # Safety
/// `h` comes from `openStore` and is not freed.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_storeSetLearning(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    mode: jint,
) {
    let mode = match mode {
        2 => LearningMode::Learn,
        1 => LearningMode::Frozen,
        _ => LearningMode::Off,
    };
    unsafe { &*(h as *const SharedStore) }.set_learning_mode(mode);
}

/// How many times a word Đoán dấu changed must be put back as typed before it stays so: 1 to 3,
/// as the settings offer; anything else is taken as the nearest of those.
///
/// # Safety
/// `h` must be a live handle from `openStore`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_storeSetKeptAfter(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    times: jint,
) {
    unsafe { &*(h as *const SharedStore) }.set_kept_after(times.clamp(1, 3) as u8);
}

/// Saves what was learned and returns once it is written; false when some of it was not. Blocks
/// on the disk: never on the main thread. The core's error is dropped, as it may name the file.
///
/// # Safety
/// `h` comes from `openStore` and is not freed.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_storeSaveAndWait(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jboolean {
    unsafe { &*(h as *const SharedStore) }
        .save_and_wait()
        .is_ok()
}

/// Forgets everything learned, in memory and on the disk, unreadable copies included; false when
/// some of it could not be removed. Blocks on the disk: never on the main thread.
///
/// # Safety
/// `h` comes from `openStore` and is not freed.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_storeForget(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jboolean {
    unsafe { &*(h as *const SharedStore) }.forget().is_ok()
}

/// The store behind a handle from `openStore` that is not freed.
unsafe fn store<'a>(h: jlong) -> &'a SharedStore {
    unsafe { &*(h as *const SharedStore) }
}

/// Rows of tab-separated fields, one per line, for the settings page to split.
fn rows<'a>(rows: impl Iterator<Item = [&'a str; 2]>) -> String {
    rows.map(|[a, b]| format!("{a}\t{b}\n")).collect()
}

/// The learned words the table lacks, `word\tcount` a line, the most learned first, without the
/// user's own words. Blocks on the disk: never on the main thread.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `h` comes from `openStore` and is not freed.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_storeNewWords(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    let s = unsafe { store(h) };
    let words = learned::listed(s.new_words(), &learned::my_words(s.learned()).unwrap_or_default());
    let counts: Vec<String> = words.iter().map(|(_, c)| c.to_string()).collect();
    let text = rows(
        words
            .iter()
            .zip(&counts)
            .map(|((w, _), c)| [w.as_str(), c.as_str()]),
    );
    unsafe { to_java(env, &text) }
}

/// Forgets a learned word the table lacks and the runs holding it: 1 when it was learned, 0 when
/// not, -1 when it could not be written. Blocks on the disk.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `h` comes from `openStore` and is not freed;
/// `word` is a Java string.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_storeForgetWord(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    word: jstring,
) -> jint {
    let word = unsafe { from_java(env, word) };
    match unsafe { store(h) }.forget_word(&word) {
        Ok(true) => 1,
        Ok(false) => 0,
        Err(_) => -1,
    }
}

/// The corrections learned, `typed\tbecomes` a line.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `h` comes from `openStore` and is not freed.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_storeCorrections(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    let list = unsafe { store(h) }.corrections();
    let text = rows(list.iter().map(|(t, m)| [t.as_str(), m.as_str()]));
    unsafe { to_java(env, &text) }
}

/// Stops correcting `typed`; false when the files could not be written. Blocks on the disk.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `h` comes from `openStore` and is not freed;
/// `typed` is a Java string.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_storeDropCorrection(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    typed: jstring,
) -> jboolean {
    let typed = unsafe { from_java(env, typed) };
    unsafe { store(h) }.drop_correction(&typed).is_ok() as jboolean
}

/// The user's own words, a phrase a line, in the order added.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `h` comes from `openStore` and is not freed.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_storeMyWords(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    let text: String = (learned::my_words(unsafe { store(h) }.learned())
        .unwrap_or_default()
        .iter())
        .map(|p| format!("{p}\n"))
        .collect();
    unsafe { to_java(env, &text) }
}

/// Adds one of the user's own words: 0 added, 1 held already, 2 blank, 3 too many words, -1 not
/// written. Blocks on the disk.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `h` comes from `openStore` and is not freed;
/// `phrase` is a Java string.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_storeAddMyWord(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    phrase: jstring,
) -> jint {
    let phrase = unsafe { from_java(env, phrase) };
    let s = unsafe { store(h) };
    match learned::add_my_word(s, s.learned(), &phrase) {
        Ok(learned::Added::Added) => 0,
        Ok(learned::Added::There) => 1,
        Ok(learned::Added::Blank) => 2,
        Ok(learned::Added::TooLong) => 3,
        Err(_) => -1,
    }
}

/// Removes one of the user's own words and forgets it; false when not written. Blocks on the disk.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `h` comes from `openStore` and is not freed;
/// `phrase` is a Java string.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_storeRemoveMyWord(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    phrase: jstring,
) -> jboolean {
    let phrase = unsafe { from_java(env, phrase) };
    let s = unsafe { store(h) };
    learned::remove_my_word(s, s.learned(), &phrase).is_ok() as jboolean
}

/// A backup file of what was learned and the user's own words, saved first; null when it could
/// not be made, as when the learned words did not load. Blocks on the disk.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `h` comes from `openStore` and is not freed.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_storeExport(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    let s = unsafe { store(h) };
    match learned::export(s, s.learned()) {
        Ok(text) => unsafe { to_java(env, &text) },
        Err(_) => std::ptr::null_mut(),
    }
}

/// As `storeExport`, from the files at `path` with no store open; null when they cannot be read.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `path` is a Java string.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_exportFiles(
    env: *mut JNIEnv,
    _c: jclass,
    path: jstring,
) -> jstring {
    let path = unsafe { from_java(env, path) };
    match learned::export_files(std::path::Path::new(&path)) {
        Ok(text) => unsafe { to_java(env, &text) },
        Err(_) => std::ptr::null_mut(),
    }
}

fn backup_error(e: &learned::BackupError) -> jint {
    match e {
        learned::BackupError::Unreadable => 1,
        learned::BackupError::NotLearned => 2,
        learned::BackupError::Empty => 3,
        learned::BackupError::Damaged => 4,
        learned::BackupError::Newer => 7,
    }
}

/// What a backup file holds, read without a store, for the page to ask before taking it in:
/// `[0, phrases, own words]`, or `[error]` with 1 unreadable, 2 not learned words, 3 empty,
/// 4 damaged, 7 from a newer version.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `text` is a Java string.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_inspectBackup(
    env: *mut JNIEnv,
    _c: jclass,
    text: jstring,
) -> jintArray {
    let text = unsafe { from_java(env, text) };
    let out: Vec<jint> = match learned::Backup::parse(&text) {
        Ok(b) => vec![
            0,
            learned::phrases(&b.dictionary) as jint,
            learned::mine_phrases(&b.my_words).len() as jint,
        ],
        Err(e) => vec![backup_error(&e)],
    };
    unsafe {
        let array = ((**env).v1_1.NewIntArray)(env, out.len() as i32);
        ((**env).v1_1.SetIntArrayRegion)(env, array, 0, out.len() as i32, out.as_ptr());
        array
    }
}

/// Takes a backup file in: 0 done; 1 to 4 and 7 as `inspectBackup`, nothing changed; 5 the store could
/// not take the words in, nothing changed; 6 the words went in, the user's own words not.
/// Blocks on the disk.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `h` comes from `openStore` and is not freed;
/// `text` is a Java string.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_storeTakeIn(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    text: jstring,
) -> jint {
    let text = unsafe { from_java(env, text) };
    let backup = match learned::Backup::parse(&text) {
        Ok(b) => b,
        Err(e) => return backup_error(&e),
    };
    let s = unsafe { store(h) };
    match learned::take_in(s, s.learned(), &backup) {
        Ok(()) => 0,
        Err(learned::TakeInError::File(e)) => backup_error(&e),
        Err(learned::TakeInError::Words) => 5,
        Err(learned::TakeInError::Mine) => 6,
    }
}

/// Forgets what was learned into `path` with no store open on it, keeping the user's own words;
/// false when some of it was left. Blocks on the disk.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `path` is a Java string.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_forgetFiles(
    env: *mut JNIEnv,
    _c: jclass,
    path: jstring,
) -> jboolean {
    let path = unsafe { from_java(env, path) };
    ngosen_bamboo::typing::Store::forget_files(&path).is_ok() as jboolean
}

/// # Safety
/// `h` comes from `openStore` and is not used again.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_freeStore(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) {
    if h != 0 {
        drop(unsafe { Box::from_raw(h as *mut SharedStore) });
    }
}

/// Makes an engine without the word lists, which load later through `setLists`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_ngosen_android_Core_create(
    _env: *mut JNIEnv,
    _c: jclass,
    method: jint,
) -> jlong {
    // Even without them, the built-in spelling list takes a moment to build: once per process,
    // since the keyboard service is made again on every switch back to it.
    static NO_LISTS: OnceLock<Lists> = OnceLock::new();
    let lists = NO_LISTS.get_or_init(|| Lists::new("", ""));
    Box::into_raw(Box::new(Word::new(Method::from_id(method), lists))) as jlong
}

/// # Safety
/// See [`word`]; `lists` comes from `lists` and is not yet freed.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setLists(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    lists: jlong,
) {
    let lists = unsafe { &*(lists as *const Lists) };
    unsafe { word(h) }.set_lists(lists);
}

/// Gives the engine Đoán dấu's store; 0 takes it away. The engine keeps its own reference, so
/// the store handle may be freed afterwards.
///
/// # Safety
/// See [`word`]; `store` is 0 or comes from `openStore` and is not yet freed.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setStore(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    store: jlong,
) {
    let store = (store != 0).then(|| unsafe { &*(store as *const SharedStore) });
    unsafe { word(h) }.set_store(store);
}

/// Opens the chat abbreviations the core ships, keeping those the user keeps as typed in the
/// file at `path`. Never 0; the keyboard keeps it for the life of the process.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `path` is a Java string or null.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_openShorthand(
    env: *mut JNIEnv,
    _c: jclass,
    path: jstring,
) -> jlong {
    let path = unsafe { from_java(env, path) };
    let shorthand = ChatShorthand::open(Some(std::path::Path::new(&path)));
    Box::into_raw(Box::new(shorthand)) as jlong
}

/// Expands the chat abbreviations of `shorthand` from now on; 0 stops it. See
/// `Word::set_shorthand`.
///
/// # Safety
/// See [`word`]; `shorthand` is 0 or comes from `openShorthand` and is not freed.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setShorthand(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    shorthand: jlong,
) {
    let shorthand = (shorthand != 0).then(|| unsafe { &*(shorthand as *const ChatShorthand) });
    unsafe { word(h) }.set_shorthand(shorthand);
}

/// # Safety
/// See [`word`].
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setSuggesting(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    on: jboolean,
) {
    unsafe { word(h) }.set_suggesting(on);
}

/// The user's own shortcuts, one `key<TAB>text` a line; empty stops them. See
/// `Word::set_macros`.
///
/// # Safety
/// See [`word`]; `pairs` is a Java string or null.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setMacros(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    pairs: jstring,
) {
    let pairs = unsafe { from_java(env, pairs) };
    unsafe { word(h) }.set_macros(&pairs);
}

/// Every chat abbreviation, a line each: key, text and 1 when the user keeps it as typed, else
/// 0, joined by tabs.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `shorthand` comes from `openShorthand`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_shorthandList(
    env: *mut JNIEnv,
    _c: jclass,
    shorthand: jlong,
) -> jstring {
    let shorthand = unsafe { &*(shorthand as *const ChatShorthand) };
    let lines: Vec<String> = shorthand
        .list()
        .into_iter()
        .map(|(key, text, kept)| format!("{key}\t{text}\t{}", u8::from(kept)))
        .collect();
    unsafe { to_java(env, &lines.join("\n")) }
}

/// Keeps `key` as typed from now on or, with `expand`, lets it expand again. False when the file
/// could not take it; the change still holds in memory.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `shorthand` comes from `openShorthand`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setShorthandExpands(
    env: *mut JNIEnv,
    _c: jclass,
    shorthand: jlong,
    key: jstring,
    expand: jboolean,
) -> jboolean {
    let shorthand = unsafe { &*(shorthand as *const ChatShorthand) };
    let key = unsafe { from_java(env, key) };
    let done = if expand {
        shorthand.expand_again(&key)
    } else {
        shorthand.keep_as_typed(&key)
    };
    done.is_ok()
}

/// The suggestions, one per line, best first; "" for none. A suggestion holds no line break.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_suggestions(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    let words = unsafe { word(h) }.suggestions();
    unsafe { to_java(env, &words.join("\n")) }
}

/// # Safety
/// See [`word`].
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_pick(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    i: jint,
) -> jboolean {
    i >= 0 && unsafe { word(h) }.pick(i as usize)
}

/// See `Word::pick_as`.
///
/// # Safety
/// See [`word`]; `text` is a string of `env`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_pickAs(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    i: jint,
    text: jstring,
) -> jboolean {
    let text = unsafe { from_java(env, text) };
    i >= 0 && unsafe { word(h) }.pick_as(i as usize, &text)
}

/// # Safety
/// See [`word`].
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_closePick(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    code_point: jint,
) -> jboolean {
    let w = unsafe { word(h) };
    char::from_u32(code_point as u32).is_some_and(|c| w.close_pick(c))
}

/// What the field shows from the picked word to the caret; null when there is no pick to take
/// back.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_takeBackPick(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    match unsafe { word(h) }.take_back_pick() {
        Some(shown) => unsafe { to_java(env, &shown) },
        None => std::ptr::null_mut(),
    }
}

/// What the key `code_point` would make of the word being typed, typing nothing; null when the
/// engine would leave the key or end the word.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_peek(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    code_point: jint,
) -> jstring {
    let w = unsafe { word(h) };
    match char::from_u32(code_point as u32).and_then(|c| w.peek(c)) {
        Some(word) => unsafe { to_java(env, &word) },
        None => std::ptr::null_mut(),
    }
}

/// # Safety
/// As for `preedit`; `word_text` is a Java string or null.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_peekIn(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    word_text: jstring,
    code_point: jint,
) -> jstring {
    let text = unsafe { from_java(env, word_text) };
    let w = unsafe { word(h) };
    match char::from_u32(code_point as u32).and_then(|c| w.peek_in(&text, c)) {
        Some(word) => unsafe { to_java(env, &word) },
        None => std::ptr::null_mut(),
    }
}

/// # Safety
/// `h` comes from `create` and is not used again.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_destroy(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) {
    if h != 0 {
        drop(unsafe { Box::from_raw(h as *mut Word) });
    }
}

/// # Safety
/// See [`word`].
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setMethod(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    method: jint,
) {
    unsafe { word(h) }.set_method(Method::from_id(method));
}

/// See `Word::set_bian`.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setBian(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    level: jint,
    writes_y: jboolean,
) {
    unsafe { word(h) }.set_bian(level, writes_y);
}

/// See `Word::open_last`; null for none.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_openLast(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    match unsafe { word(h) }.open_last() {
        Some(text) => unsafe { to_java(env, &text) },
        None => std::ptr::null_mut(),
    }
}

/// See `Word::space_changes_word`.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_spaceChangesWord(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jboolean {
    unsafe { word(h) }.space_changes_word()
}

/// See `Word::type_telex_word`.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_typeTelexWord(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) {
    unsafe { word(h) }.type_telex_word();
}

/// See `Word::tap_as_typed`; the old and new text joined by U+001F, or null.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_tapAsTyped(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    match unsafe { word(h) }.tap_as_typed() {
        Some((old, new)) => unsafe { to_java(env, &format!("{old}\u{1f}{new}")) },
        None => std::ptr::null_mut(),
    }
}

/// See `Word::shorter_way`; the word and its keys joined by U+001F, or null.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_shorterWay(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    match unsafe { word(h) }.shorter_way() {
        Some((word, keys)) => unsafe { to_java(env, &format!("{word}\u{1f}{keys}")) },
        None => std::ptr::null_mut(),
    }
}

/// See `Word::as_typed`.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_asTyped(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jboolean {
    unsafe { word(h) }.as_typed().into()
}

/// See `Word::resume`.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_resume(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jboolean {
    unsafe { word(h) }.resume().into()
}

/// See `Word::key_labels`; null where the keys are plain letters.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_keyLabels(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    match unsafe { word(h) }.key_labels() {
        Some(text) => unsafe { to_java(env, &text) },
        None => std::ptr::null_mut(),
    }
}

/// See `Word::set_prefers_english`.
///
/// # Safety
/// See [`word`].
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setPrefersEnglish(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    on: jboolean,
) {
    unsafe { word(h) }.set_prefers_english(on);
}

/// # Safety
/// See [`word`].
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_newField(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) {
    unsafe { word(h) }.new_field();
}

/// Types a character; false means the engine left it to the caller. A code point that is
/// no character is left too.
///
/// # Safety
/// See [`word`].
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_key(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    code_point: jint,
) -> jboolean {
    let w = unsafe { word(h) };
    char::from_u32(code_point as u32).is_some_and(|c| w.key(c))
}

/// [`Java_io_github_ngosen_android_Core_key`] for a tap: `near` holds the other letters the
/// finger may have meant and `odds`, of the same length, how likely each is against this one.
/// Null or mismatched lists type the key with no touch.
///
/// # Safety
/// As for `preedit`; `near` is a Java string or null, `odds` a Java double array or null.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_keyTapped(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    code_point: jint,
    near: jstring,
    odds: jdoubleArray,
) -> jboolean {
    let letters: Vec<char> = unsafe { from_java(env, near) }.chars().collect();
    let mut weights = Vec::new();
    if !odds.is_null() {
        unsafe {
            let len = ((**env).v1_1.GetArrayLength)(env, odds).max(0) as usize;
            weights = vec![0.0; len];
            ((**env).v1_1.GetDoubleArrayRegion)(env, odds, 0, len as i32, weights.as_mut_ptr());
        }
    }
    // No touch rather than a wrong one: the lists come from one call and must match.
    let touch: Vec<(char, f64)> = if letters.len() == weights.len() {
        letters.into_iter().zip(weights).filter(|(_, o)| o.is_finite()).collect()
    } else {
        Vec::new()
    };
    let w = unsafe { word(h) };
    char::from_u32(code_point as u32).is_some_and(|c| w.key_tapped(c, &touch))
}

/// # Safety
/// See [`word`].
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setChanging(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    on: jboolean,
) {
    unsafe { word(h) }.set_changing(on);
}

/// # Safety
/// See [`word`].
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setGuessing(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    adds_marks: jboolean,
    fixing: jint,
) {
    unsafe { word(h) }.set_guessing(adds_marks, fixing);
}

/// Turns wide fixing on or off; see `Word::set_wide_fixing`.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setWideFixing(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    on: jboolean,
) {
    unsafe { word(h) }.set_wide_fixing(on);
}

/// See `Word::set_fixing_misspellings`.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setFixingMisspellings(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    on: jboolean,
) {
    unsafe { word(h) }.set_fixing_misspellings(on);
}

/// See `Word::note_text_before`.
///
/// # Safety
/// As for `preedit`; `text` is a Java string or null.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_noteTextBefore(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    text: jstring,
) {
    let text = unsafe { from_java(env, text) };
    unsafe { word(h) }.note_text_before(&text);
}

/// Sets the margin for fixing a known word a near touch typed; NaN for none. See
/// `Word::set_slip_fixing`.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setSlipFixing(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    margin: jdouble,
) {
    unsafe { word(h) }.set_slip_fixing((!margin.is_nan()).then_some(margin));
}

/// Sets the margin by which the next word offers to fix a word slip fixing left as typed; NaN
/// for none. See `Word::set_slip_offering`.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setSlipOffering(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    margin: jdouble,
) {
    unsafe { word(h) }.set_slip_offering((!margin.is_nan()).then_some(margin));
}

/// Right after the key that committed a word, the fix it offers for the word before it, as the
/// field's text from that word to the caret and the text with the fix, joined by U+001F; null
/// for none.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_slipOffer(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    match unsafe { word(h) }.slip_offer() {
        Some((old, new)) => unsafe { to_java(env, &format!("{old}\u{1f}{new}")) },
        None => std::ptr::null_mut(),
    }
}

/// Makes the fix `slipOffer` returned, for a tap on it; returns the same pair, or null.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_takeSlipOffer(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    match unsafe { word(h) }.take_slip_offer() {
        Some((old, new)) => unsafe { to_java(env, &format!("{old}\u{1f}{new}")) },
        None => std::ptr::null_mut(),
    }
}

/// See `Word::drop_set_aside`.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_letGo(_env: *mut JNIEnv, _c: jclass, h: jlong) {
    unsafe { word(h) }.drop_set_aside();
}

/// See `Word::other_reading`; null for none.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_otherReading(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    match unsafe { word(h) }.other_reading() {
        Some(word) => unsafe { to_java(env, &word) },
        None => std::ptr::null_mut(),
    }
}

/// See `Word::swap_reading`; the pair as `slipOffer` gives one, or null.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_swapReading(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    match unsafe { word(h) }.swap_reading() {
        Some((old, new)) => unsafe { to_java(env, &format!("{old}\u{1f}{new}")) },
        None => std::ptr::null_mut(),
    }
}

/// Sets whether a word fixing leaves as typed, too close to call, offers the words it may be.
/// See `Word::set_slip_choosing`.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setSlipChoosing(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    on: jboolean,
) {
    unsafe { word(h) }.set_slip_choosing(on);
}

/// Right after the key that committed such a word, the words it may be, best first: each as the
/// field's text from that word to the caret and the text with that word, joined by U+001F, and
/// the pairs joined by U+001E; null for none.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_slipChoices(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    let choices = unsafe { word(h) }.slip_choices();
    if choices.is_empty() {
        return std::ptr::null_mut();
    }
    let joined: Vec<String> = choices.iter().map(|(old, new)| format!("{old}\u{1f}{new}")).collect();
    unsafe { to_java(env, &joined.join("\u{1e}")) }
}

/// Makes choice `i` of `slipChoices`, for a tap on it; returns that pair, or null.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_takeSlipChoice(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    i: jint,
) -> jstring {
    match usize::try_from(i).ok().and_then(|i| unsafe { word(h) }.take_slip_choice(i)) {
        Some((old, new)) => unsafe { to_java(env, &format!("{old}\u{1f}{new}")) },
        None => std::ptr::null_mut(),
    }
}

/// What Đoán dấu changed since the last call, as `old` and `new` joined by U+001F, which no
/// typed text holds; null for no change.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_takeChange(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    match unsafe { word(h) }.take_change() {
        Some((old, new)) => unsafe { to_java(env, &format!("{old}\u{1f}{new}")) },
        None => std::ptr::null_mut(),
    }
}

/// Sets whether a key typed on the wrong side of a Space moves back to its word. See
/// `Word::set_moving_slipped_keys`.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setMovingSlippedKeys(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    on: jboolean,
) {
    unsafe { word(h) }.set_moving_slipped_keys(on);
}

/// Sets whether such a key goes back at once. See `Word::set_moving_keys_at_once`.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setMovingKeysAtOnce(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    on: jboolean,
) {
    unsafe { word(h) }.set_moving_keys_at_once(on);
}

/// For Backspace right after keys moved across a Space: the old and new text joined by U+001F,
/// or null.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_undoSpaceSlip(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    match unsafe { word(h) }.undo_space_slip() {
        Some((old, new)) => unsafe { to_java(env, &format!("{old}\u{1f}{new}")) },
        None => std::ptr::null_mut(),
    }
}

/// The last change from `takeChange` was not applied. See `Word::edit_dropped`.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_editDropped(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) {
    unsafe { word(h) }.edit_dropped();
}

/// What the field shows from a word Đoán dấu changed to the caret, for Backspace right after;
/// null when there is none to take back.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_undoFix(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    match unsafe { word(h) }.undo_fix() {
        Some(shown) => unsafe { to_java(env, &shown) },
        None => std::ptr::null_mut(),
    }
}

/// # Safety
/// See [`word`].
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_backspace(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jboolean {
    unsafe { word(h) }.backspace()
}

/// # Safety
/// See [`word`].
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_enter(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jboolean {
    unsafe { word(h) }.enter()
}

/// # Safety
/// `env` is the calling thread's JNI environment; see [`word`] for `h`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_preedit(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    let out = unsafe { word(h) }.preedit();
    unsafe { to_java(env, out) }
}

/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_takeCommit(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    let out = unsafe { word(h) }.take_commit();
    unsafe { to_java(env, &out) }
}

/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_takeDroppedWord(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    let out = unsafe { word(h) }.take_dropped_word();
    unsafe { to_java(env, &out) }
}

/// # Safety
/// See [`word`].
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_commitWord(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) {
    unsafe { word(h) }.commit_word();
}

/// # Safety
/// See [`word`].
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_reset(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) {
    unsafe { word(h) }.reset();
}

/// See [`Word::set_counting_plain_words`].
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_setCountingPlainWords(
    _env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    on: jboolean,
) {
    unsafe { word(h) }.set_counting_plain_words(on);
}

/// See [`Word::message_sent`].
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_messageSent(_env: *mut JNIEnv, _c: jclass, h: jlong) {
    unsafe { word(h) }.message_sent();
}

/// Rebuilds the engine from text the app reports before the caret; returns the word taken.
///
/// # Safety
/// As for `preedit`; `before` is a Java string or null.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_rebuild(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    before: jstring,
) -> jstring {
    let text = unsafe { from_java(env, before) };
    let taken = unsafe { word(h) }.rebuild(&text);
    unsafe { to_java(env, taken) }
}

/// # Safety
/// As for `preedit`; `word` is a Java string or null.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_reopen(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    word_text: jstring,
) {
    let text = unsafe { from_java(env, word_text) };
    unsafe { word(h) }.reopen(&text);
}

/// For each character of `keys`, how likely it is next (see [`Word::rank_keys`]). Null with a
/// Java exception pending (`OutOfMemoryError`) when the string or the answer cannot be had.
///
/// # Safety
/// As for `preedit`; `keys` is a Java string or null.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_rankKeys(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    keys: jstring,
    learned: jboolean,
) -> jdoubleArray {
    let keys: Vec<char> = unsafe { from_java(env, keys) }.chars().collect();
    // No further JNI call may follow a pending exception.
    if unsafe { ((**env).v1_2.ExceptionCheck)(env) } {
        return std::ptr::null_mut();
    }
    let scores = unsafe { word(h) }.rank_keys(&keys, learned);
    unsafe {
        let out = ((**env).v1_1.NewDoubleArray)(env, scores.len() as i32);
        if !out.is_null() {
            ((**env).v1_1.SetDoubleArrayRegion)(env, out, 0, scores.len() as i32, scores.as_ptr());
        }
        out
    }
}

/// The swipe vocabulary from `syllables`, UTF-8, one syllable a line. Never 0; free it with
/// `swipeFree`.
///
/// # Safety
/// `env` is the calling thread's JNI environment; `syllables` is a Java byte array or null.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_swipeOpen(
    env: *mut JNIEnv,
    _c: jclass,
    syllables: jbyteArray,
    extra: jbyteArray,
) -> jlong {
    let text = unsafe { utf8_from_java(env, syllables) };
    let extra = unsafe { utf8_from_java(env, extra) };
    Box::into_raw(Box::new(swipe::Swiper::new(&text, &extra))) as jlong
}

/// # Safety
/// `s` comes from `swipeOpen` and is not used again.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_swipeFree(_env: *mut JNIEnv, _c: jclass, s: jlong) {
    if s != 0 {
        drop(unsafe { Box::from_raw(s as *mut swipe::Swiper) });
    }
}

/// The floats of a Java float array; empty for null.
unsafe fn floats_from_java(env: *mut JNIEnv, floats: jfloatArray) -> Vec<f32> {
    if floats.is_null() {
        return Vec::new();
    }
    unsafe {
        let len = ((**env).v1_1.GetArrayLength)(env, floats);
        let mut buf = vec![0f32; len.max(0) as usize];
        ((**env).v1_1.GetFloatArrayRegion)(env, floats, 0, len, buf.as_mut_ptr());
        buf
    }
}

/// The words a swipe may mean, best first, one a line; "" for none. `keys` holds x and y of the
/// letter keys a to z (NaN where there is none), then the key width; `path` x, y and ms of each
/// point. The words before the caret weigh them: call it after the Space before the word.
///
/// # Safety
/// `s` comes from `swipeOpen`, `h` as for `preedit`; the arrays are Java float arrays or null.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_swipeWords(
    env: *mut JNIEnv,
    _c: jclass,
    s: jlong,
    h: jlong,
    keys: jfloatArray,
    path: jfloatArray,
    learned: jboolean,
) -> jstring {
    let k = unsafe { floats_from_java(env, keys) };
    let p = unsafe { floats_from_java(env, path) };
    let words = if k.len() == 53 {
        let mut placed = swipe::Keys::new(k[52]);
        for (i, c) in ('a'..='z').enumerate() {
            placed.place(c, k[2 * i], k[2 * i + 1]);
        }
        let points: Vec<[f32; 3]> = p.chunks_exact(3).map(|q| [q[0], q[1], q[2]]).collect();
        let w = unsafe { word(h) };
        let swiper = unsafe { &mut *(s as *mut swipe::Swiper) };
        // Words typed by hand only where learned words weigh: not in a field that asks for none.
        swiper.words(placed, &points, SWIPE_WORDS, |all| w.word_counts(all), |some| w.rank_words(some, learned), |seen| {
            w.typed_words_for_swipes(seen, learned)
        })
    } else {
        Vec::new()
    };
    unsafe { to_java(env, &words.join("\n")) }
}

/// How many words a swipe offers: the first is written, the rest go to the suggestion strip.
const SWIPE_WORDS: usize = 6;

/// See [`Word::put_swiped`].
///
/// # Safety
/// As for `preedit`; `text` is a Java string or null.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_putSwiped(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
    text: jstring,
    chosen: jboolean,
) -> jboolean {
    let text = unsafe { from_java(env, text) };
    unsafe { word(h) }.put_swiped(&text, chosen)
}

/// What the swiped word showed, now dropped; null when there is no swipe to take back.
///
/// # Safety
/// As for `preedit`.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_io_github_ngosen_android_Core_takeBackSwipe(
    env: *mut JNIEnv,
    _c: jclass,
    h: jlong,
) -> jstring {
    match unsafe { word(h) }.take_back_swipe() {
        Some(shown) => unsafe { to_java(env, &shown) },
        None => std::ptr::null_mut(),
    }
}
