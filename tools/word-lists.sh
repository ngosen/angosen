#!/usr/bin/env bash
# Copies the core's English and keep-as-typed word lists into the app's assets, from the core
# commit core-jni/Cargo.toml pins, so the lists always match the engine that reads them.
#   tools/word-lists.sh          update the assets
#   tools/word-lists.sh --check  fail if the assets differ from the pinned commit (tools/check.sh)
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
rev=$(sed -n 's/^ngosen-bamboo = .*rev = "\([0-9a-f]\{40\}\)".*/\1/p' "$root/core-jni/Cargo.toml")
if [ -z "$rev" ]; then
    echo "no ngosen-bamboo rev in core-jni/Cargo.toml" >&2
    exit 1
fi
dest="$root/app/src/main/assets/words"
files="english-common.txt english-common.txt.license keep-words.txt keep-words.txt.license"

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
for f in $files; do
    curl -fsSL --retry 3 -o "$tmp/$f" "https://raw.githubusercontent.com/ngosen/ngosen/$rev/data/$f"
done
# The core publishes our words under the GPL; in this app they are under NOTICE.md, as
# ourTerms in app/build.gradle.kts does for the rest.
sed -i -e 's/GNU General Public License, version 3 or later/PolyForm Noncommercial License 1.0.0/' \
    -e 's/(GPL-3.0-or-later)/(PolyForm Noncommercial License 1.0.0)/' \
    -e 's#LICENSES/GPL-3.0-or-later.txt#LICENSE#' \
    -e '/^SPDX-License-Identifier:/s/GPL-3.0-or-later/PolyForm-Noncommercial-1.0.0/' "$tmp"/*.license
if grep -l "GPL\|General Public" "$tmp"/*.license; then
    echo "these notices still name the GPL" >&2
    exit 1
fi

if [ "${1:-}" = "--check" ]; then
    for f in $files; do
        if ! cmp -s "$tmp/$f" "$dest/$f"; then
            echo "app/src/main/assets/words/$f differs from ngosen $rev; run tools/word-lists.sh" >&2
            exit 1
        fi
    done
    echo "word lists match ngosen $rev"
    exit 0
fi

mkdir -p "$dest"
for f in $files; do
    cp "$tmp/$f" "$dest/$f"
done
echo "word lists updated from ngosen $rev"
