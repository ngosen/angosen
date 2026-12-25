//! Where the core panicked, kept for the error report the keyboard builds on its next start.
//! Only the place is written: a panic message can quote the text being typed.

use std::panic::Location;
use std::path::PathBuf;
use std::sync::OnceLock;
use std::sync::mpsc;
use std::time::Duration;

static FILE: OnceLock<PathBuf> = OnceLock::new();

/// Sends every later panic's place to `path`; only the first call counts. The release build
/// aborts right after the hook, so the place is written there and then.
pub fn install(path: PathBuf) {
    if FILE.set(path).is_err() {
        return;
    }
    // Replaces the default hook, which would print the message.
    std::panic::set_hook(Box::new(|info| {
        if let (Some(path), Some(at)) = (FILE.get(), info.location()) {
            write_for_at_most(path.clone(), place(at), WAIT);
        }
    }));
}

/// A stalled disk must not keep a crashed keyboard from being restarted: the write gets this
/// long, then the process goes on to abort whether or not it finished.
const WAIT: Duration = Duration::from_millis(300);

fn write_for_at_most(path: PathBuf, text: String, wait: Duration) {
    let (done, finished) = mpsc::channel();
    let writer = std::thread::Builder::new().spawn(move || {
        let _ = std::fs::write(path, text);
        let _ = done.send(());
    });
    if writer.is_ok() {
        let _ = finished.recv_timeout(wait);
    }
}

fn place(at: &Location) -> String {
    format!("{}:{}", at.file(), at.line())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_panic_leaves_its_place_and_not_its_message() {
        let path = std::env::temp_dir().join(format!("ngosen-panic-{}", std::process::id()));
        let _ = std::fs::remove_file(&path);
        install(path.clone());
        let line = line!() + 1;
        let caught = std::panic::catch_unwind(|| panic!("mật khẩu {}", 1234));
        assert!(caught.is_err());
        let written = std::fs::read_to_string(&path).unwrap();
        let _ = std::fs::remove_file(&path);
        assert!(written.ends_with(&format!("crash.rs:{line}")), "{written}");
        assert!(!written.contains("1234") && !written.contains("mật"), "{written}");
    }
}
