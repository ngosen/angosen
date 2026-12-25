#!/usr/bin/env python3
"""Sloppy-tap bench: draws touch offsets for Telex sentences, then scores what was typed.

  taps.py prepare SET N SEED SIGMA_PX OUT.tsv [BIAS_DY_PX [SLIP_PX [TONE_AT]]]
      SET is tune or eval: alternate sentences of sentences.txt, so the set used to tune the
      key chooser is never the one its gates are measured on. Offsets are Gaussian, the same
      sigma in x and y, in pixels of a keyboard 1080 px wide (108 px per letter key).
      BIAS_DY_PX moves every letter tap down. SLIP_PX moves the letters right above the space
      bar (x c v b n) down and the space bar's taps up, toward each other. TONE_AT is end
      (default: the tone key ends the word) or vowel (typed right after the vowel that carries
      it, before any letter after: `muoosn`, `dduowfng`).
  taps.py retap SOURCE.tsv SEED SIGMA_PX OUT.tsv [BIAS_DY_PX]
      New offsets for the sentences and keys of a tap file, also one written by hand for words
      `prepare` cannot type (names, English).
  taps.py score TAPS.tsv RUN.tsv
      RUN.tsv is written by TapBench (app/src/test). The baseline is the same keyboard typing
      the key under the finger, what it would type with no key correction. Rescued = baseline
      word wrong, output right. Broken = baseline word right, output wrong. Words compare
      lower-cased, in place; a merged or split word counts as wrong.
  taps.py compare TAPS.tsv OFF.run.tsv ON.run.tsv WORDS [PAIRS]
      Two runs of the same taps that differ in one switch (TAG names them apart in run.sh), word
      by word on the field's text: rescued = wrong with the switch off, right with it on; broken =
      right off, wrong on. A wrong word typed as another word of WORDS (one syllable a line: the
      core's data/dictionaries/vietnamese.cm.dict) is a real-word slip. PAIRS (default on) lists
      the words changed; off prints counts only. The last line counts only the words whose every
      tap hit its own key, so nothing in them was mistyped: cleared = wrong with the switch off,
      right with it on; broken the other way, with the 95% upper bound (Poisson) of its rate.
      Of the words wrong both ways, changed_wrong were changed and made_real of those went from
      no word to a real one (made_real_meant_known: the word meant is in WORDS); nonwords_on counts
      the wrong words of ON that are no word of WORDS. LISTS=DIR (the core's data/) splits the broken
      words by class: shorthand (chat-shorthand.tsv, expanded on purpose), english_marked (an
      english-common.txt word given marks), vietnamese (in WORDS: the class the 1 per 10k gate
      reads), english_other, keep (keep-words.txt), no_list (names, typos of the text) and unplaced.
      "marks added" counts the words of ON whose chosen keys carry no mark yet came out marked.
  taps.py offers TAPS.tsv OFFERS.tsv [PAIRS]
      OFFERS.tsv is written by TapBench with OFFER=<margin>: each fix offered for the word before
      the last, with the field as it then was. Right = the fix is the word meant there and the
      word was not; wrong = the word was the one meant, so taking the fix would break it; other =
      neither; unplaced = the field's words no longer line up with the sentence's.

SENTENCES=FILE reads sentences from FILE instead of sentences.txt, one a line. CUT=on keeps the
runs of three or more typable words of a sentence that has a word the bench cannot type, as
sentences of their own, instead of dropping the whole sentence. BIAS_DX_PX=N moves every letter
tap N px right (left when negative), a habit across as BIAS_DY_PX is one down. SIGMA_Y_PX=N draws
the offsets down the keyboard with another sigma than those across. MISS, EXTRA and SWAP are
the shares (0 to 1) of letter taps left out, tapped one time too many (the same key again or the
one beside it) and swapped with the next of the word. CAPS=on taps Shift before every word.
FOREIGN=FILE (one word a line: English words that are no Vietnamese syllable, such as the core's
data/english-common.txt less its Vietnamese dictionary) types the words of FILE as their own
letters, as a user types English in a Vietnamese field, also those with f, j, w or z, and keeps
only the sentences with such a word between two Vietnamese ones: the set that measures what
fixing costs English typed among Vietnamese. compare then counts those words apart.

The outputs copy the text of their inputs. Text a person wrote (chat logs, forums, subtitles) is
for measuring on this machine only: keep it, the tap files and the runs out of the repository and
anything public, and share counts, not sentences.
"""

import os
import random
import re
import sys
import unicodedata as ud
from collections import Counter
from math import exp, lgamma, log
from pathlib import Path

SENTENCES = Path(os.environ.get("SENTENCES") or Path(__file__).with_name("sentences.txt"))
CUT = os.environ.get("CUT") == "on"
BIAS_DX = float(os.environ.get("BIAS_DX_PX") or 0)
SIGMA_Y = float(os.environ["SIGMA_Y_PX"]) if os.environ.get("SIGMA_Y_PX") else None
MISS, EXTRA, SWAP = (float(os.environ.get(name) or 0) for name in ("MISS", "EXTRA", "SWAP"))
CAPS = os.environ.get("CAPS") == "on"
FOREIGN = set(Path(os.environ["FOREIGN"]).read_text(encoding="utf-8").split()) if os.environ.get("FOREIGN") else None
# The width of a letter key, in the pixels of the offsets.
KEY_PX = 108
# The shortest run of typable words CUT keeps: shorter ones leave the words too little context.
CUT_MIN = 3
TONES = {"́": "s", "̀": "f", "̉": "r", "̃": "x", "̣": "j"}
LETTERS = {"ă": "aw", "â": "aa", "ê": "ee", "ô": "oo", "ơ": "ow", "ư": "uw", "đ": "dd"}
VIET = re.compile(r"^[a-zăâêôơưđ]+$")


def nfc(s):
    return ud.normalize("NFC", s)


def telex(word, tone_at="end"):
    """Telex with marks on letters as typed and ươ as `uow`. The tone key ends the word, or with
    tone_at="vowel" follows the vowel that carries it."""
    tone, at, base = "", 0, []
    for letter in nfc(word):
        parts = ud.normalize("NFD", letter)
        marks = [c for c in parts if c in TONES]
        if marks:
            tone, at = TONES[marks[0]], len(base) + 1
        base.append(nfc("".join(c for c in parts if c not in TONES)))
    plain = "".join(base)
    # f, j, w, z would read as tone or mark keys inside a word.
    if not VIET.match(plain) or re.search(r"[fjwz]", plain):
        return None
    keys = [LETTERS.get(c, c) for c in base]
    for i in range(len(base) - 1):
        if base[i] == "ư" and base[i + 1] == "ơ":
            keys[i] = "u"
    if tone_at == "end":
        at = len(keys)
    elif tone_at != "vowel":
        raise ValueError(tone_at)
    return "".join(keys[:at]) + tone + "".join(keys[at:])


def words_of(sentence):
    return [w for w in re.split(r"[^\w]+", nfc(sentence.lower())) if w]


def pool(which, tone_at="end"):
    usable = []
    for line in SENTENCES.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        words = words_of(line)
        keys = [telex(w, tone_at) for w in words]
        if FOREIGN is not None:
            if sandwiched(words, keys):
                usable.append((words, [w if foreign(w) else k for k, w in zip(keys, words)]))
            continue
        if words and all(keys):
            usable.append((words, keys))
        elif CUT:
            usable += typable_runs(words, keys)
    return usable[{"tune": 0, "eval": 1}[which] :: 2]


def foreign(word):
    """Whether FOREIGN types [word] as its own letters: in the list and plain letters."""
    return FOREIGN is not None and word in FOREIGN and re.fullmatch(r"[a-z]+", word) is not None


def sandwiched(words, keys):
    """Whether every word is typable, Telex or FOREIGN, and one FOREIGN word sits between two Telex ones."""
    kinds = ["e" if foreign(w) else "v" if k else None for w, k in zip(words, keys)]
    return None not in kinds and any(kinds[i - 1 : i + 2] == ["v", "e", "v"] for i in range(1, len(kinds) - 1))


def typable_runs(words, keys):
    """The runs of at least CUT_MIN words that all have keys, split at the words that have none."""
    runs, start = [], 0
    for i in range(len(words) + 1):
        if i == len(words) or keys[i] is None:
            if i - start >= CUT_MIN:
                runs.append((words[start:i], keys[start:i]))
            start = i + 1
    return runs


# The letters whose keys sit right above the space bar on the letters page.
ABOVE_SPACE = set("xcvbn")


def settings():
    """What the environment changed, for the first line of a tap file."""
    out = " cut=on" if CUT else ""
    if BIAS_DX:
        out += f" bias_dx_px={BIAS_DX}"
    if SIGMA_Y is not None:
        out += f" sigma_y_px={SIGMA_Y}"
    for name, share in (("miss", MISS), ("extra", EXTRA), ("swap", SWAP)):
        if share:
            out += f" {name}={share}"
    return out + (" caps=on" if CAPS else "")


def beside(key):
    """Which sides of a letter's key have another letter: 0 is the key itself."""
    for row in ("qwertyuiop", "asdfghjkl", "zxcvbnm"):
        if key in row:
            return [side for side in (-1, 1) if 0 <= row.index(key) + side < len(row)]
    return [0]


def slipped_keys(keys, slips):
    """The keys of one word as tapped, each with how far beside it the finger aims, in keys. Only
    letters are left out, doubled or swapped."""
    taps = [(c, 0) for c in keys]
    i = 0
    while i + 1 < len(taps):
        if taps[i][0].isalpha() and taps[i + 1][0].isalpha() and slips.random() < SWAP:
            taps[i], taps[i + 1] = taps[i + 1], taps[i]
            i += 1
        i += 1
    out = []
    for c, aim in taps:
        if not c.isalpha():
            out.append((c, aim))
            continue
        if slips.random() >= MISS:
            out.append((c, aim))
        if slips.random() < EXTRA:
            out.append((c, slips.choice([0, 0, *beside(c)])))
    return out


def tap_lines(words, keys, sigma, noise, slips, bias=0.0, slip=0.0, aims=None):
    """The lines of one sentence: its words and keys, then a line for each tap. `aims` are the keys
    to tap when they are not just those of each word with a space after it."""
    if CAPS:
        keys = ["^" + k.removeprefix("^") for k in keys]
    lines = ["s\t" + " ".join(words) + "\t" + " ".join(keys)]
    sigma_y = sigma if SIGMA_Y is None else SIGMA_Y
    if aims is None:
        groups = [[*k, " "] for k in keys]
    else:
        groups = [list(g) for g in re.findall(r"[^ ]* |[^ ]+", "".join(aims))]
        if CAPS:
            groups = [g if g[0] in "^ " else ["^", *g] for g in groups]
    for group in groups:
        # Drawn only when asked for, so files without slips stay as they were.
        taps = slipped_keys(group, slips) if MISS or EXTRA or SWAP else [(c, 0) for c in group]
        for c, aim in taps:
            # A habit, not noise: the finger lands `bias` px low on letters only.
            lift = bias if c != " " else 0.0
            # The thumb's slips between the bottom letters and the space bar.
            lift += slip if c in ABOVE_SPACE else -slip if c == " " else 0.0
            across = aim * KEY_PX + (BIAS_DX if c != " " else 0.0)
            dx = round((noise.gauss(0, sigma) if sigma else 0.0) + across, 1)
            dy = round((noise.gauss(0, sigma_y) if sigma_y else 0.0) + lift, 1)
            lines.append(f"t\t{c}\t{dx}\t{dy}")
    return lines


def prepare(which, n, seed, sigma, out, bias=0.0, slip=0.0, tone_at="end"):
    usable = pool(which, tone_at)
    picked = random.Random(seed).sample(usable, min(n, len(usable)))
    head = f"# set={which} n={len(picked)} of {len(usable)} seed={seed} sigma_px={sigma} bias_dy_px={bias}"
    if slip:
        head += f" slip_px={slip}"
    if tone_at != "end":
        head += f" tone_at={tone_at}"
    write_taps(out, head, picked, seed, sigma, bias, slip)
    print(f"{which}: {len(picked)} of {len(usable)} sentences, ", end="")
    print_size(out)


def retap(source, seed, sigma, out, bias=0.0):
    head = f"# retap of {Path(source).name} seed={seed} sigma_px={sigma} bias_dy_px={bias}"
    # Its own taps, which may hold more than the keys of its words: a letter taken back.
    write_taps(out, head, read_taps(source), seed, sigma, bias, aims=read_aims(source))
    print_size(out)


def write_taps(out, head, sentences, seed, sigma, bias=0.0, slip=0.0, aims=None):
    noise = random.Random(seed * 1000 + int(sigma * 10))
    slips = random.Random(f"slips {seed}")
    lines = [head + settings()]
    for i, (words, keys) in enumerate(sentences):
        # A file of sentences alone has no taps of its own.
        lines += tap_lines(words, keys, sigma, noise, slips, bias, slip, aims[i] or None if aims else None)
    Path(out).write_text("\n".join(lines) + "\n", encoding="utf-8")


def print_size(path):
    words = sum(len(w) for w, _ in read_taps(path))
    print(f"{words} words, {sum(map(len, read_aims(path)))} taps")


def read_taps(path):
    sentences = []
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        if line.startswith("s\t"):
            _, words, keys = line.split("\t")
            # As the output is read: a hand-written file may hold another form of the same letters.
            sentences.append((words_of(words), keys.split(" ")))
    return sentences


def read_aims(path):
    """For each sentence, the key each tap was meant for."""
    sentences = []
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        if line.startswith("s\t"):
            sentences.append([])
        elif line.startswith("t\t"):
            sentences[-1].append(line.split("\t")[1])
    return sentences


def hit_words(keys, aims, raw):
    """Which words were tapped with no slip: every tap on the key it was meant for, none missing,
    extra or out of order, and the space before the word hit too."""
    hits, start, before = set(), 0, True
    # The last word may end with the sentence instead of a space.
    ends = [i for i, aim in enumerate(aims) if aim == " "] + [len(aims)]
    for word, end in enumerate(ends[: len(keys)]):
        aimed = "".join(aims[start : end + 1])
        if before and aimed.rstrip(" ") == keys[word] and raw[start : end + 1] == aimed:
            hits.add(word)
        before, start = raw[end : end + 1] == " ", end + 1
    return hits


def words_hit(words, keys, hits):
    """The places in `words` of the key groups in `hits`: one group may type several (u.s.)."""
    places, at = [], 0
    for k in keys:
        many = len(words_of(k))
        places.append(range(at, at + many))
        at += many
    if at != len(words):
        sys.exit(f"keys {' '.join(keys)} type {at} words, not the {len(words)} of {' '.join(words)}")
    return {word for group in hits for word in places[group]}


def upper_bound(count):
    """The 95% upper bound of a Poisson count: the rate at which `count` or fewer is 5% likely."""

    def at_most(rate):
        # By logarithms: exp(-rate) alone is 0 for a large rate.
        return sum(exp(k * log(rate) - rate - lgamma(k + 1)) for k in range(count + 1))

    low, high = count + 1e-9, count + 10 * (count + 1) ** 0.5
    for _ in range(60):
        mid = (low + high) / 2
        low, high = (mid, high) if at_most(mid) > 0.05 else (low, mid)
    return high


def right_words(words, text):
    """Which of `words` the text holds, in place; a merged or split word counts as wrong."""
    out = words_of(text)
    # Word edits, with a merge of two words and a split of one each a single edit: the fewest
    # edits, then the most words in place, then matches nearest to word for word, so a repeated
    # word keeps the copy at its own place. A merge or split costs only the words it touches. A
    # word typed wrong into exactly the next one ("ba ca" as "ca ta") still looks shifted, and
    # copies of a repeated word can be credited apart in two runs whose outputs differ around them.
    n, m = len(words), len(out)
    best = [[(0, 0, 0)] * (m + 1) for _ in range(n + 1)]
    step = [[(0, 0, False)] * (m + 1) for _ in range(n + 1)]
    for i in range(n + 1):
        for j in range(m + 1):
            if not i and not j:
                continue
            options = []
            if i and j:
                same = words[i - 1] == out[j - 1]
                c, s, d = best[i - 1][j - 1]
                options.append(((c + (not same), s - same, d + abs(i - j) * same), (1, 1, same)))
            if i:
                c, s, d = best[i - 1][j]
                options.append(((c + 1, s, d), (1, 0, False)))
            if j:
                c, s, d = best[i][j - 1]
                options.append(((c + 1, s, d), (0, 1, False)))
            if i >= 2 and j and words[i - 2] + words[i - 1] == out[j - 1]:
                c, s, d = best[i - 2][j - 1]
                options.append(((c + 1, s, d), (2, 1, False)))
            if i and j >= 2 and out[j - 2] + out[j - 1] == words[i - 1]:
                c, s, d = best[i - 1][j - 2]
                options.append(((c + 1, s, d), (1, 2, False)))
            best[i][j], step[i][j] = min(options, key=lambda o: o[0])
    ok = set()
    i, j = n, m
    while i or j:
        di, dj, same = step[i][j]
        if same:
            ok.add(i - 1)
        i, j = i - di, j - dj
    return ok


def score(taps_path, run_path):
    sentences = read_taps(taps_path)
    runs = {}
    for line in Path(run_path).read_text(encoding="utf-8").splitlines():
        if line.startswith("#") or not line:
            continue
        i, _raw, _chosen, base, got = line.split("\t")
        runs[int(i)] = (base, got)
    if len(runs) != len(sentences):
        sys.exit(f"{run_path} has {len(runs)} sentences, {taps_path} has {len(sentences)}")
    total = right = base_right = rescued = broken = 0
    examples = {"rescued": [], "broken": [], "missed": []}
    for i, (words, _keys) in enumerate(sentences):
        base, got = runs[i]
        b_ok, o_ok = right_words(words, base), right_words(words, got)
        for wi, w in enumerate(words):
            total += 1
            right += wi in o_ok
            base_right += wi in b_ok
            if wi in o_ok and wi not in b_ok:
                rescued += 1
                examples["rescued"].append(w)
            if wi in b_ok and wi not in o_ok:
                broken += 1
                examples["broken"].append(w)
            if wi not in o_ok and wi not in b_ok:
                examples["missed"].append(w)
    wrong = total - base_right
    print(f"words {total}: right {right}, baseline right {base_right}")
    print(
        f"rescued {rescued} of {wrong} baseline-wrong ({100 * rescued / max(1, wrong):.1f}%), broken {broken}"
    )
    for kind, items in examples.items():
        if items:
            print(f"  {kind}: " + ", ".join(items[:12]))


def read_run(path):
    runs = {}
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        if line.startswith("#") or not line:
            continue
        i, raw, _chosen, _base, got = line.split("\t")
        runs[int(i)] = (raw, got)
    return runs


def read_chosen(path):
    """The keys the keyboard chose, by sentence, one group a word."""
    chosen = {}
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        if line.startswith("#") or not line:
            continue
        i, _raw, keys, _base, _got = line.split("\t")
        chosen[int(i)] = keys.split()
    return chosen


def bare(word):
    """[word] without its marks: the letters typed with no mark keys."""
    parts = ud.normalize("NFD", word.replace("đ", "d"))
    return "".join(c for c in parts if not ud.combining(c))


def lists():
    """The core's lists that tell broken words apart, from LISTS (its data folder); empty without."""
    root = os.environ.get("LISTS")
    if not root:
        return set(), set(), set()
    root = Path(root)
    words = lambda name: set(root.joinpath(name).read_text(encoding="utf-8").split())
    short = {
        line.split("\t")[0]
        for line in root.joinpath("chat-shorthand.tsv").read_text(encoding="utf-8").splitlines()
        if line.strip() and not line.startswith("#")
    }
    return short, words("english-common.txt"), words("keep-words.txt")


def broken_class(word, made, known, short, english, keep):
    """Why a right word counts as broken: the gates read only some classes."""
    if word in short:
        return "shorthand"
    if made is None:
        return "unplaced"
    if word in english and bare(made) == word:
        return "english_marked"
    if word in known:
        return "vietnamese"
    if word in english:
        return "english_other"
    if word in keep:
        return "keep"
    return "no_list"


def placed(words, text):
    """The word of `text` at each place of `words` when the counts match, else None at each."""
    out = words_of(text)
    return out if len(out) == len(words) else [None] * len(words)


def compare(taps_path, off_path, on_path, words_path, pairs="on"):
    sentences = read_taps(taps_path)
    off, on = read_run(off_path), read_run(on_path)
    if not len(off) == len(on) == len(sentences):
        sys.exit(f"{off_path}, {on_path} and {taps_path} have {len(off)}, {len(on)}, {len(sentences)} sentences")
    known = set(Path(words_path).read_text(encoding="utf-8").split())
    n = dict.fromkeys(["words", "right_off", "wrong_off", "real_slips", "rescued", "rescued_real", "broken", "changed_wrong", "made_real", "made_real_meant_known", "nonwords_on", "unplaced", "foreign", "foreign_broken"], 0)
    short, english, keep = lists()
    classes = Counter()
    right_known = 0
    # What adding marks to keys typed with none did in ON: rescued, broken, wrong made another wrong.
    marks = Counter()
    chosen = read_chosen(on_path)
    changed = Counter()
    aims = read_aims(taps_path)
    hits = cleared = hit_broken = 0
    for i, (words, keys) in enumerate(sentences):
        (raw_off, text_off), (raw_on, text_on) = off[i], on[i]
        if raw_off != raw_on:
            sys.exit(f"sentence {i}: the two runs pressed different keys; were they typed from the same taps?")
        ok_off, ok_on = right_words(words, text_off), right_words(words, text_on)
        at_off, at_on = placed(words, text_off), placed(words, text_on)
        hit = words_hit(words, keys, hit_words(keys, aims[i], raw_off))
        hits += len(hit)
        cleared += len(hit & ok_on - ok_off)
        hit_broken += len(hit & ok_off - ok_on)
        keys_on = chosen[i] if len(chosen[i]) == len(words) else [None] * len(words)
        for wi, w in enumerate(words):
            n["words"] += 1
            right_known += wi in ok_off and w in known
            k, made = keys_on[wi], at_on[wi]
            if k and made and made != k and bare(made) == k:
                if wi in ok_on and wi not in ok_off:
                    marks["rescued"] += 1
                elif wi in ok_off and wi not in ok_on:
                    marks["broken"] += 1
                elif wi not in ok_on and at_off[wi] == k:
                    marks["made_wrong"] += 1
            # Typed as its own letters (FOREIGN): what fixing must leave alone.
            if foreign(w):
                n["foreign"] += 1
                n["foreign_broken"] += wi in ok_off and wi not in ok_on
            real = wi not in ok_off and at_off[wi] in known
            if wi in ok_off:
                n["right_off"] += 1
            else:
                n["wrong_off"] += 1
                n["real_slips"] += real
                n["unplaced"] += at_off[wi] is None
            if wi in ok_on and wi not in ok_off:
                n["rescued"] += 1
                n["rescued_real"] += real
                changed[f"+ {at_off[wi]}→{w}"] += 1
            elif wi in ok_off and wi not in ok_on:
                n["broken"] += 1
                classes[broken_class(w, at_on[wi], known, short, english, keep)] += 1
                changed[f"- {w}→{at_on[wi]}"] += 1
            elif wi not in ok_off and at_off[wi] != at_on[wi]:
                n["changed_wrong"] += 1
                # A wrong word that was no word, made a real one: harder to notice than before.
                made_real = at_off[wi] not in known and at_on[wi] in known
                n["made_real"] += made_real
                n["made_real_meant_known"] += made_real and w in known
                changed[f"~ {w}: {at_off[wi]}→{at_on[wi]}"] += 1
            if wi not in ok_on and at_on[wi] is not None and at_on[wi] not in known:
                n["nonwords_on"] += 1
    print(" ".join(f"{k} {v}" for k, v in n.items()))
    per = 10000 * n["broken"] / max(1, n["right_off"])
    print(f"broken per 10k right words {per:.2f}; rescued {n['rescued']} vs broken {n['broken']}")
    if classes:
        print("broken by class: " + " ".join(f"{c} {classes[c]}" for c in ("vietnamese", "english_marked", "english_other", "keep", "no_list", "shorthand", "unplaced")))
        vn = classes["vietnamese"]
        rate, bound = (10000 * x / max(1, right_known) for x in (vn, upper_bound(vn)))
        print(f"of {right_known} right Vietnamese words: broken {vn} ({rate:.2f} per 10k, at most {bound:.2f})")
    print("marks added to keys typed with none: " + " ".join(f"{k} {marks[k]}" for k in ("rescued", "broken", "made_wrong")))
    if n["foreign"]:
        rate, bound = (10000 * x / n["foreign"] for x in (n["foreign_broken"], upper_bound(n["foreign_broken"])))
        print(f"of {n['foreign']} foreign words: broken {n['foreign_broken']} ({rate:.2f} per 10k, at most {bound:.2f})")
    if hits:
        rate, bound = (10000 * x / hits for x in (hit_broken, upper_bound(hit_broken)))
        print(f"of {hits} words with every key hit: cleared {cleared}, broken {hit_broken} ({rate:.2f} per 10k, at most {bound:.2f})")
    else:
        print("of 0 words with every key hit: no rate")
    if pairs == "on":
        for pair, count in changed.most_common(40):
            print(f"  {count}\t{pair}")


def offers(taps_path, offers_path, pairs="on"):
    sentences = read_taps(taps_path)
    n = dict.fromkeys(["offers", "right", "wrong", "other", "unplaced"], 0)
    seen = Counter()
    for line in Path(offers_path).read_text(encoding="utf-8").splitlines():
        if line.startswith("#"):
            continue
        i, was, made, field = line.split("\t")
        words = sentences[int(i)][0]
        shown = words_of(field)
        at = len(shown) - 2
        n["offers"] += 1
        was, made = nfc(was.lower()), nfc(made.lower())
        if at < 0 or at >= len(words) or shown[at] != was:
            n["unplaced"] += 1
            continue
        kind = "right" if made == words[at] and was != words[at] else "wrong" if was == words[at] else "other"
        n[kind] += 1
        seen[f"{'+' if kind == 'right' else '-' if kind == 'wrong' else '~'} {was}→{made}"] += 1
    print(" ".join(f"{k} {v}" for k, v in n.items()))
    if pairs == "on":
        for pair, count in seen.most_common(40):
            print(f"  {count}\t{pair}")


if __name__ == "__main__":
    cmd = sys.argv[1]
    if cmd == "prepare":
        prepare(
            sys.argv[2],
            int(sys.argv[3]),
            int(sys.argv[4]),
            float(sys.argv[5]),
            sys.argv[6],
            float(sys.argv[7]) if len(sys.argv) > 7 else 0.0,
            float(sys.argv[8]) if len(sys.argv) > 8 else 0.0,
            sys.argv[9] if len(sys.argv) > 9 else "end",
        )
    elif cmd == "retap":
        retap(sys.argv[2], int(sys.argv[3]), float(sys.argv[4]), sys.argv[5], float(sys.argv[6]) if len(sys.argv) > 6 else 0.0)
    elif cmd == "score":
        score(sys.argv[2], sys.argv[3])
    elif cmd == "compare":
        compare(*sys.argv[2:7])
    elif cmd == "offers":
        offers(*sys.argv[2:5])
    else:
        sys.exit(__doc__)
