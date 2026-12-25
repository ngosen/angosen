#!/usr/bin/env python3
"""Builds app/src/main/assets/emoji/emoji.txt from Unicode's emoji-test.txt and CLDR's
Vietnamese annotations.

    tools/emoji-data.py emoji-test.txt vi.xml vi-derived.xml > app/src/main/assets/emoji/emoji.txt

emoji-test.txt: https://www.unicode.org/Public/emoji/latest/emoji-test.txt
vi.xml, vi-derived.xml: common/annotations/vi.xml and common/annotationsDerived/vi.xml of
https://github.com/unicode-org/cldr at a release tag.

Output, one line each, in emoji-test.txt's order:
    =<group>                          a group starts
    <emoji>\t<name>\t<word>|<word>    an emoji, its spoken name and its search words
Only fully-qualified emoji, without skin tones: the panel has no tone picker yet.
"""

import sys
import xml.etree.ElementTree as ET

# emoji-test.txt's groups, by the id the app knows them by. Component (bare skin tones and
# hair styles) is left out: they are parts of other emoji.
GROUPS = {
    "Smileys & Emotion": "smileys",
    "People & Body": "people",
    "Animals & Nature": "animals",
    "Food & Drink": "food",
    "Travel & Places": "travel",
    "Activities": "activities",
    "Objects": "objects",
    "Symbols": "symbols",
    "Flags": "flags",
}
TONES = range(0x1F3FB, 0x1F400)
VS16 = "️"


def annotations(paths):
    """Spoken name and search words by emoji, keyed without U+FE0F as CLDR writes them."""
    names, words = {}, {}
    for path in paths:
        for a in ET.parse(path).getroot().iter("annotation"):
            cp = a.get("cp").replace(VS16, "")
            text = (a.text or "").strip()
            if not text:
                continue
            if a.get("type") == "tts":
                names.setdefault(cp, text)
            else:
                words.setdefault(cp, [w.strip() for w in text.split("|") if w.strip()])
    return names, words


def main(test, *cldr):
    names, words = annotations(cldr)
    out = sys.stdout
    group = None
    for line in open(test, encoding="utf-8"):
        if line.startswith("# group:"):
            group = GROUPS.get(line.split(":", 1)[1].strip())
            if group:
                out.write(f"={group}\n")
            continue
        if group is None or line.startswith("#") or "; fully-qualified" not in line:
            continue
        points = [int(p, 16) for p in line.split(";", 1)[0].split()]
        if any(p in TONES for p in points):
            continue
        emoji = "".join(map(chr, points))
        key = emoji.replace(VS16, "")
        name = names.get(key, "")
        found = [w for w in words.get(key, []) if w != name]
        for text in [name, *found]:
            if "\t" in text or "|" in text or "\n" in text:
                raise SystemExit(f"separator in CLDR text for {emoji!r}")
        out.write(f"{emoji}\t{name}\t{'|'.join(found)}\n")


if __name__ == "__main__":
    if len(sys.argv) < 3:
        raise SystemExit(__doc__)
    main(*sys.argv[1:])
