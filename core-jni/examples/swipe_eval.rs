//! Scores the swipe decoder on exported practice strokes: for each first try, whether the marked
//! word comes out first, with the sentence's true earlier words as context.
//!
//! cargo run --release --example swipe_eval -- STROKES LABELS DATA_DIR (tune|held) [key=value ...]
//!
//! DATA_DIR is the core's `data/` (word table and syllable list). `tune` takes sentences 1, 3, …
//! (counted from 1), `held` the even ones. Strokes named in LABELS are left out. A key=value sets
//! a decoder parameter (as named in `Params`), or `context` for the weight of the word ranking
//! in place of `swipe::CONTEXT`.
//! Prints one line per word and a summary. Nothing typed by anyone is read: only the strokes file.

use ngosen_android::store::{self, Buffer};
use ngosen_android::swipe::{self, Decoder, Keys, Lexicon, Params, fold};
use ngosen_android::word::{Method, Word};
use ngosen_bamboo::typing::Lists;
use serde_json::Value;
use std::collections::{BTreeMap, HashSet};
use std::path::Path;
use std::time::Instant;

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let [strokes, labels, data, set, rest @ ..] = &args[..] else {
        panic!("usage: STROKES LABELS DATA_DIR (tune|held) [key=value ...]");
    };
    let held = match set.as_str() {
        "tune" => false,
        "held" => true,
        _ => panic!("set is tune or held"),
    };
    let mut params = Params::default();
    // None: the weight the keyboard uses (swipe::CONTEXT).
    let mut context: Option<f64> = None;
    for kv in rest {
        let (k, v) = kv.split_once('=').expect("key=value");
        let f: f32 = v.parse().expect("a number");
        match k {
            "context" => context = Some(f as f64),
            _ => set_param(&mut params, k, f),
        }
    }

    let data = Path::new(data);
    let lists = Lists::new("", "");
    let mut word = Word::new(Method::Telex, &lists);
    let bytes = std::fs::read(data.join("diacritics.timsen")).unwrap();
    let names = std::fs::read(data.join("diacritics.names")).unwrap();
    let mut table = Buffer::with_capacity(bytes.len()).unwrap();
    table.grow(bytes.len()).unwrap().copy_from_slice(&bytes);
    let dir = Path::new("/dev/shm").join(format!("swipe-eval-{}", std::process::id()));
    std::fs::create_dir_all(&dir).unwrap();
    let shared = store::open(table, &names, &dir.join("learned")).expect("the table opens");
    word.set_store(Some(&shared));
    word.set_changing(true);
    word.set_guessing(true, 1);

    let dictionaries = data.join("dictionaries");
    let list = std::fs::read_to_string(dictionaries.join("vietnamese.cm.dict")).unwrap();
    // The app leaves out the ends of syllables (`ược`) when it is built. Older cores name none.
    let sources =
        std::fs::read_to_string(dictionaries.join("vietnamese.cm.sources.tsv")).unwrap_or_default();
    let ends: HashSet<&str> = (sources.lines())
        .filter_map(|l| l.split_once('\t'))
        .filter(|(_, why)| why.starts_with("end of "))
        .map(|(w, _)| w)
        .collect();
    let list: Vec<&str> = list.lines().filter(|l| !ends.contains(l.trim())).collect();
    let syllables = swipe::syllables_of(&list.join("\n"));
    // EXTRA=a.txt,b.txt adds plain a–z words of two letters or more seen at least MIN_COUNT times
    // in the table (default 1), as the keyboard may for words typed unmarked.
    let mut syllables = syllables;
    if let Ok(extra) = std::env::var("EXTRA") {
        let min: f64 = std::env::var("MIN_COUNT").ok().and_then(|v| v.parse().ok()).unwrap_or(1.0);
        let known: HashSet<String> = syllables.iter().cloned().collect();
        let mut more: Vec<String> = Vec::new();
        for f in extra.split(',') {
            for l in std::fs::read_to_string(data.join(f)).unwrap().lines() {
                let w = l.trim().to_lowercase();
                if w.len() >= 2 && w.bytes().all(|c| c.is_ascii_lowercase()) && !known.contains(&w) {
                    more.push(w);
                }
            }
        }
        more.sort();
        more.dedup();
        let refs: Vec<&str> = more.iter().map(String::as_str).collect();
        let counts = word.word_counts(&refs);
        let kept: Vec<String> = (more.iter().zip(&counts)).filter(|(_, c)| **c >= min).map(|(w, _)| w.clone()).collect();
        eprintln!("extra words kept {} of {}; google kept: {}", kept.len(), more.len(), kept.iter().any(|w| w == "google"));
        syllables.extend(kept);
    }
    let refs: Vec<&str> = syllables.iter().map(String::as_str).collect();
    let counts = word.word_counts(&refs);

    let lines: Vec<Value> = std::fs::read_to_string(strokes)
        .unwrap()
        .lines()
        .filter(|l| !l.trim().is_empty())
        // A write cut short leaves half a line; the strokes after it still count.
        .filter_map(|l| serde_json::from_str(l).map_err(|_| eprintln!("skipped a line that does not parse")).ok())
        .collect();
    let page = lines
        .iter()
        .find(|x| x["kind"] == "page")
        .expect("a page line");
    let page_keys = page["keys"].as_object().unwrap();
    let width = page_keys.values().next().unwrap()[2].as_f64().unwrap() as f32;
    let mut keys = Keys::new(width);
    for (k, v) in page_keys {
        let c = k.chars().next().unwrap();
        keys.place(
            c,
            v[0].as_f64().unwrap() as f32,
            v[1].as_f64().unwrap() as f32,
        );
    }
    let lexicon = Lexicon::new(refs.iter().copied().zip(counts.iter().copied()));
    let decoder = Decoder::new(lexicon, keys, params.clone());

    let labels: Value = serde_json::from_str(&std::fs::read_to_string(labels).unwrap()).unwrap();
    let mut skip: HashSet<(u64, String)> = HashSet::new();
    for group in labels.as_object().unwrap().values() {
        for x in group.as_array().into_iter().flatten() {
            skip.insert((
                x["sentence"].as_u64().unwrap() - 1,
                x["word"].as_str().unwrap().to_string(),
            ));
        }
    }

    // sentence -> index -> (word, first-try points)
    let mut sentences: BTreeMap<u64, BTreeMap<u64, Entry>> =
        BTreeMap::new();
    // Strokes drawn after the layout changed (a turned phone) would be scored on the wrong keys.
    let mut on_first_page = true;
    let mut other_layout = 0;
    for x in &lines {
        let kind = x["kind"].as_str().unwrap_or("");
        if kind == "page" {
            on_first_page = x["keys"] == page["keys"];
            continue;
        }
        if kind != "stroke" && kind != "tap" {
            continue;
        }
        if !on_first_page {
            other_layout += 1;
            continue;
        }
        let (s, i) = (
            x["sentence"].as_u64().unwrap(),
            x["index"].as_u64().unwrap(),
        );
        let w = x["word"].as_str().unwrap().to_lowercase();
        let entry = sentences
            .entry(s)
            .or_default()
            .entry(i)
            .or_insert((w, None));
        if kind == "stroke" && entry.1.is_none() && x["try"].as_u64() == Some(1) {
            let pts = x["points"].as_array().unwrap();
            entry.1 = Some(
                pts.iter()
                    .map(|p| {
                        let p = p.as_array().unwrap();
                        [
                            p[0].as_f64().unwrap() as f32,
                            p[1].as_f64().unwrap() as f32,
                            p[2].as_f64().unwrap() as f32,
                        ]
                    })
                    .collect(),
            );
        }
    }

    let (mut n, mut first, mut form_first, mut top3) = (0, 0, 0, 0);
    let mut slowest = 0.0f64;
    let mut total_ms = 0.0f64;
    for (&s, words) in &sentences {
        if (s % 2 == 1) != held {
            continue;
        }
        word.new_field();
        for (&i, (truth, points)) in words {
            if let Some(points) = points
                .as_ref()
                .filter(|_| !skip.contains(&(s, truth.clone())))
            {
                let started = Instant::now();
                let found = decoder.decode(points);
                let words = swipe::words(decoder.lexicon(), &found);
                let names: Vec<&str> = words.iter().map(|w| w.0).collect();
                let ranks = word.rank_words(&names, false);
                let scored: Vec<(f64, &str)> = match context {
                    Some(context) => {
                        let mut s: Vec<(f64, &str)> = (words.iter().zip(&ranks))
                            .map(|(&(w, geo), &r)| (geo as f64 + context * (r + 1e-9).ln(), w))
                            .collect();
                        s.sort_by(|a, b| b.0.total_cmp(&a.0));
                        s
                    }
                    None => (swipe::order(&words, &ranks).into_iter())
                        .map(|(i, s)| (s, words[i].0))
                        .collect(),
                };
                let ms = started.elapsed().as_secs_f64() * 1000.0;
                total_ms += ms;
                slowest = slowest.max(ms);
                n += 1;
                let got = scored.first().map(|x| x.1).unwrap_or("");
                let ok = got == truth;
                first += ok as u32;
                let form_ok = fold(got) == fold(truth);
                form_first += form_ok as u32;
                top3 += scored.iter().take(3).any(|x| x.1 == truth) as u32;
                let shown: Vec<String> = scored
                    .iter()
                    .take(4)
                    .map(|x| format!("{}:{:.1}", x.1, x.0))
                    .collect();
                println!(
                    "{} s{} w{} {} -> {} [{}]",
                    if ok {
                        "ok  "
                    } else if form_ok {
                        "MARK"
                    } else {
                        "MISS"
                    },
                    s + 1,
                    i,
                    truth,
                    got,
                    shown.join(" ")
                );
            }
            // The true word becomes context, as the swiper would have fixed it before going on.
            if !word.put_swiped(truth, false) {
                for ch in truth.chars() {
                    word.key(ch);
                }
            }
            word.key(' ');
            word.take_commit();
            word.take_change();
        }
    }
    if other_layout > 0 {
        eprintln!("left out {other_layout} strokes and taps drawn on another layout");
    }
    let pct = |k: u32| 100.0 * k as f64 / n.max(1) as f64;
    println!(
        "set {} words {n}: marked first {first} ({:.1}%), form first {form_first} ({:.1}%), marked top 3 {top3} ({:.1}%); mean {:.2} ms, slowest {:.2} ms",
        set,
        pct(first),
        pct(form_first),
        pct(top3),
        total_ms / n.max(1) as f64,
        slowest
    );
    let _ = std::fs::remove_dir_all(&dir);
}

/// A word of a sentence and the points of its first swipe, if it was swiped.
type Entry = (String, Option<Vec<[f32; 3]>>);

fn set_param(p: &mut Params, k: &str, v: f32) {
    match k {
        "points" => p.points = v as usize,
        "sigma_shape" => p.sigma_shape = v,
        "sigma_place" => p.sigma_place = v,
        "prior" => p.prior = v,
        "tunnel" => p.tunnel = v,
        "end_weight" => p.end_weight = v,
        "end_span" => p.end_span = v,
        "filter_radius" => p.filter_radius = v,
        "length_weight" => p.length_weight = v,
        "pool" => p.pool = v as usize,
        "rescore_points" => p.rescore_points = v as usize,
        "align_weight" => p.align_weight = v,
        "corner_weight" => p.corner_weight = v,
        "corner_degrees" => p.corner_degrees = v,
        "rescore_tunnel" => p.rescore_tunnel = v,
        "adapt_threshold" => p.adapt_threshold = v,
        "adapt_max" => p.adapt_max = v,
        "speed_weight" => p.speed_weight = v,
        "speed_ref" => p.speed_ref = v,
        "dwell_weight" => p.dwell_weight = v,
        "dwell_ratio" => p.dwell_ratio = v,
        "overshoot" => p.overshoot = v,
        "tail_slow" => p.tail_slow = v,
        "tail_fast" => p.tail_fast = v,
        _ => panic!("no parameter {k}"),
    }
}
