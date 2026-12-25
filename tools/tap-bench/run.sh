#!/usr/bin/env bash
# Runs the sloppy-tap bench on this machine and scores it: the keyboard's key chooser and
# composer (app/src/test/.../TapBench.kt) with the core built for the host.
#   tools/tap-bench/taps.py prepare eval 50 7 22 /tmp/s22.tsv
#   tools/tap-bench/run.sh OUT_DIR /tmp/s22.tsv [more.tsv...]
# NGOSEN_CARGO picks the cargo to build with (default: cargo from PATH). HABITS is what the finger
# habits learn: fixed (default: the user fixes every wrong word), all (never fixed) or off.
# WORDS=off weighs the keys by distance and habits alone, without the core's word scores.
# Both sides type as the app does with its default settings (TypingSetup); each switch below
# changes one part, for comparing: FIXES=off (no word changes), WIDE=off, MARKS=off,
# CHOOSING=off, MOVING=off, LIFT=off, CAPS=off, SHORTHAND=off, FIXING=cautious|medium|strong,
# SLIP=<margin>|off and OFFER=<margin>|off. Offers go to NAME.offers.tsv, slip choices to
# NAME.choices.tsv.
# ENGLISH=<file> and KEEP=<file> replace the core's English and keep lists (an empty file for
# none), to measure what each list costs; by default both come from the core measured.
# TEACH=<taps.tsv> types its sentences right with learning on, then freezes what the store learned,
# before the runs: what learning a user's own words buys, apart from the finger habits.
# LEARN=<taps.tsv,...> types those files first as practice, then the given ones with the habits
# learned and frozen (named NAME-tested). HABITS=real or labels act like a user in practice:
# FIX_RATE (default 1) of the slips fixed at once, FALSE_FIX_RATE (default 0) of the right letters
# off their core changed; FIX_SEED (default 1) seeds those draws. See TapBench.
# Tuning: FLOOR and CORE override KeyChooser's floor and word core; TAG is added to the output
# names.
set -euo pipefail

if [ $# -lt 2 ]; then
    sed -n '2,10p' "$0" >&2
    exit 2
fi
root=$(cd "$(dirname "$0")/../.." && pwd)
bench="$root/tools/tap-bench"
out=$(realpath -m "$1")
shift
taps=()
for t in "$@"; do taps+=("$(realpath "$t")"); done
# Each file's results are named after it without .tsv, as below and in TapBench: two files of
# one name would overwrite each other.
names=()
for t in "${taps[@]}"; do
    # The shell would lose a trailing newline of the name that the bench keeps.
    if [ "$(basename "$t")" = .tsv ] || [[ $t == *$'\n'* ]]; then
        echo "tap file names need a name before .tsv and no new line" >&2
        exit 2
    fi
    names+=("$(basename "$t" .tsv)")
done
if [ "$(printf '%s\n' "${names[@]}" | sort | uniq -d)" ]; then
    echo "tap files need different names" >&2
    exit 2
fi
cargo=${NGOSEN_CARGO:-cargo}
habits=${HABITS:-fixed}
words=${WORDS:-on}
case "$words" in
on) suffix= ;;
off) suffix=-nowords ;;
*)
    echo "WORDS is on or off" >&2
    exit 2
    ;;
esac

"$cargo" build --locked --release --manifest-path "$root/core-jni/Cargo.toml"
# The core's data/ from the checkout cargo fetched for the pinned commit, as the app build finds it.
core=$("$cargo" metadata --locked --format-version 1 --manifest-path "$root/core-jni/Cargo.toml" |
    python3 -c 'import json, sys; print(next(p["manifest_path"] for p in json.load(sys.stdin)["packages"] if p["name"] == "ngosen-bamboo"))')
data=$(dirname "$core")/../data
english=$(realpath "${ENGLISH:-$data/english-common.txt}")
keep=$(realpath "${KEEP:-$data/keep-words.txt}")

mkdir -p "$out"
list=$(IFS=,; echo "${taps[*]}")
learn=()
if [ -n "${LEARN:-}" ]; then
    IFS=, read -ra practice <<<"$LEARN"
    for t in "${practice[@]}"; do learn+=("$(realpath "$t")"); done
fi
learnList=$(IFS=,; echo "${learn[*]}")
teach=
if [ -n "${TEACH:-}" ]; then
    if [ ! -r "$TEACH" ]; then
        echo "TEACH: cannot read $TEACH" >&2
        exit 2
    fi
    teach=$(realpath "$TEACH")
fi
tested=${LEARN:+-tested}
# Practice files share the habits but write their own counts: their names must differ too.
pnames=()
for t in "${learn[@]}"; do
    if [ "$(basename "$t")" = .tsv ] || [[ $t == *$'\n'* ]]; then
        echo "tap file names need a name before .tsv and no new line" >&2
        exit 2
    fi
    pnames+=("$(basename "$t" .tsv)")
done
if [ ${#pnames[@]} -gt 0 ] && [ "$(printf '%s\n' "${pnames[@]}" | sort | uniq -d)" ]; then
    echo "practice files need different names" >&2
    exit 2
fi

"$root/gradlew" -p "$root" :app:testDebugUnitTest --tests '*TapBench' --rerun \
    "-Pngosen.bench.lib=$root/core-jni/target/release" \
    "-Pngosen.bench.taps=$list" \
    "-Pngosen.bench.out=$out" \
    "-Pngosen.bench.habits=$habits" \
    "-Pngosen.bench.words=$words" \
    ${FIXES:+"-Pngosen.bench.fixes=$FIXES"} \
    ${LIFT:+"-Pngosen.bench.lift=$LIFT"} \
    ${MARKS:+"-Pngosen.bench.marks=$MARKS"} \
    ${CHOOSING:+"-Pngosen.bench.choosing=$CHOOSING"} \
    ${MOVING:+"-Pngosen.bench.moving=$MOVING"} \
    ${CAPS:+"-Pngosen.bench.caps=$CAPS"} \
    ${SHORTHAND:+"-Pngosen.bench.shorthand=$SHORTHAND"} \
    ${FLOOR:+"-Pngosen.bench.floor=$FLOOR"} \
    ${CORE:+"-Pngosen.bench.core=$CORE"} \
    ${TAG:+"-Pngosen.bench.tag=$TAG"} \
    ${SLIP:+"-Pngosen.bench.slip=$SLIP"} \
    ${WIDE:+"-Pngosen.bench.wide=$WIDE"} \
    ${FIXING:+"-Pngosen.bench.fixing=$FIXING"} \
    ${OFFER:+"-Pngosen.bench.offer=$OFFER"} \
    ${learnList:+"-Pngosen.bench.learn=$learnList"} \
    ${teach:+"-Pngosen.bench.teach=$teach"} \
    ${FIX_RATE:+"-Pngosen.bench.fixRate=$FIX_RATE"} \
    ${FALSE_FIX_RATE:+"-Pngosen.bench.falseFixRate=$FALSE_FIX_RATE"} \
    ${FIX_SEED:+"-Pngosen.bench.fixSeed=$FIX_SEED"} \
    "-Pngosen.bench.table=$data/diacritics.timsen" \
    "-Pngosen.bench.names=$data/diacritics.names" \
    "-Pngosen.bench.english=$english" \
    "-Pngosen.bench.keep=$keep"

for t in "${taps[@]}"; do
    name=$(basename "$t" .tsv)-$habits$suffix$tested${TAG:+-$TAG}
    {
        head -1 "$t"
        python3 "$bench/taps.py" score "$t" "$out/$name.run.tsv"
        cat "$out/$name.keys.txt"
    } | tee "$out/$name.score.txt"
done
for t in "${learn[@]}"; do
    name=$(basename "$t" .tsv)-$habits$suffix-practice${TAG:+-$TAG}
    cat "$out/$name.fixes.txt" "$out/$name.keys.txt" >"$out/$name.score.txt"
done
