//! Timing probe in a process of its own, so the core's shared index is not built yet.
//! `cargo test --release --test first_use -- --ignored --nocapture`

use ngosen_android::store::{self, Buffer};
use ngosen_android::word::{Method, Word};
use ngosen_bamboo::typing::Lists;
use std::path::{Path, PathBuf};
use std::process::Command;
use std::time::Instant;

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

#[test]
#[ignore]
fn time_first_use_of_the_box() {
    let data = core_data();
    let bytes = std::fs::read(data.join("diacritics.timsen")).unwrap();
    let names = std::fs::read(data.join("diacritics.names")).unwrap();
    let mut table = Buffer::with_capacity(bytes.len()).unwrap();
    table.grow(bytes.len()).unwrap().copy_from_slice(&bytes);
    let dir = std::env::temp_dir().join(format!("ngosen-first-use-{}", std::process::id()));
    std::fs::create_dir_all(&dir).unwrap();

    let t = Instant::now();
    let opened = store::open(table, &names, &dir.join("learned")).expect("opens");
    println!("TIMING store::open {} ms", t.elapsed().as_millis());

    let lists = Lists::new("", "ok\n");
    for round in 1..=2 {
        let mut w = Word::new(Method::Telex, &lists);
        let t = Instant::now();
        w.set_store(Some(&opened));
        w.set_suggesting(true);
        println!(
            "TIMING field {round}: set_store + set_suggesting {} us",
            t.elapsed().as_micros()
        );
    }
    std::fs::remove_dir_all(&dir).unwrap();
}
