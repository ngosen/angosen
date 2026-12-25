#!/usr/bin/env python3
"""Builds app/src/main/assets/words/english-offers.txt: the English words the suggestion strip
offers in English mode, the most used first, each with the words that most often follow it.

    tools/english-words.py CORPUS.parquet HELD-OUT.txt > app/src/main/assets/words/english-offers.txt

CORPUS.parquet: sample/10BT/000_00000.parquet of https://huggingface.co/datasets/HuggingFaceFW/fineweb
at 9bb295ddab0e05d785b879661af7260fed5140fc
(sha256 6b552ea48424648dc86d00df276f93fdfc55e9ad342ce3e4affc23a3a370792b). Needs pyarrow and some
10 GB of memory. HELD-OUT.txt gets pages the counts leave out, one a line, to measure the list on.

Output, one line each: <word>\\t<next word> <next word> ...
Spelling comes from english-common.txt, since web pages count typos too. A word keeps its capitals
only where pages nearly always write them, so "park" and "march" stay in lower case.
"""

import heapq
import multiprocessing
import os
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path

import pyarrow.parquet as pq

SPELLED = Path(__file__).resolve().parent.parent / "app/src/main/assets/words/english-common.txt"
WORDS = 20000
FOLLOWERS = 10
MIN_PAIR = 50
# A quarter of the file, 130 million words: enough to rank this many.
GROUP_STEP = 4
CAPITAL_SHARE = 0.85
# Fixed, not the number of processors: each part drops the pairs it saw once.
PARTS = 32

SENTENCE = re.compile(r"[.!?\n]+|[^\w\s'’,;:\"()-]+")
WORD = re.compile(r"[A-Za-z]+(?:['’][A-Za-z]+)*")
CONTRACTION = re.compile(r"(.+)(?:n't|'(?:s|m|d|ll|re|ve))")

# In everyday use but missing from the American dictionary.
ADDED = set(
    """a i ain't acknowledgement ageing ai airbnb aluminium amongst anyways api atm bbc bbq blockchain cd cds ceo
    chatgpt cheque cosy covid cv dvd dvds ebay ebook ebooks ecommerce enquiries enquiry esports facelift faq faqs
    fbi fibre fifa fulfil gif github gmail gps haha hd hdmi hiv huawei ibm icloud ikea infographic ip ipad iphone
    iphones ipod iq itunes jewellery jpg judgement kfc lcd learnt lenovo lifecycle linkedin lol macbook macos maths
    minecraft mould mri nasa nba nfl nfc o'clock offseason ok omg onsite onwards paypal pc pcs pdf phd photoshop
    pinterest playstation powerpoint practise programme programmes reddit roadmap saigon seo shopify signup sms
    spotify ssd storey suv tiktok timeframe tripadvisor tv tvs tyre tyres uk unsubscribe url usa usb vip vpn
    whatsapp whisky wifi wordpress xbox youtube zalo""".split()
)
# The dictionary's two-letter words are mostly abbreviations, of no use on the strip; so are those
# without a vowel, save these.
SHORT = set("am an as at be by do go he hi if in is it me mr ms my no of oh on or pm so to up us we eu".split())
NO_VOWEL = set("mrs hmm km kg".split())
# Never offered, though typed as any other word.
NOT_OFFERED = set(
    """anal ass asses asshole assholes bastard bastards bitch bitches blowjob boobs bullshit cock cocks coon crap
    crappy cum cumming cunt damn damned dick dicks dildo dyke erotic escort escorts fag faggot fetish fuck
    fucked fucker fuckin fucking fucks gook hentai horny masturbating masturbation milf naked nigga nigger nude
    orgasm orgasms orgy penis piss pissed porn porno pornographic pornography pussy retard retarded shit shitty slut
    sluts spic tit tits tranny vagina vaginal viagra whore whores xx xxx""".split()
)
# Mostly written with a capital, but everyday words without one.
LOWER_CASE = set("avengers eagles fig hornets jaguar march mink mustang ravens thrones tigers trojans viking".split())
# British spelling to the American one the dictionary has.
BRITISH = [("our", "or"), ("tre", "ter"), ("is", "iz"), ("ys", "yz"), ("ll", "l"), ("ogue", "og"), ("ence", "ense")]


def held_out(group, row):
    return (group * 1000 + row) % 50 == 7


def sentences(text):
    for s in SENTENCE.split(text):
        words = [w.replace("’", "'") for w in WORD.findall(s)]
        if words:
            yield words


def count(job):
    path, groups = job
    f = pq.ParquetFile(path)
    seen, cased, pairs, kept = Counter(), Counter(), Counter(), []
    for g in groups:
        for row, text in enumerate(f.read_row_group(g, columns=["text"])["text"].to_pylist()):
            if held_out(g, row):
                kept.append((g, row, " ".join(text[:4000].splitlines())))
                continue
            for words in sentences(text):
                low = [w.lower() for w in words]
                seen.update(low)
                pairs.update(zip(low, low[1:]))
                # Capitals mean nothing at the start of a sentence or in a title.
                long = [w for w in words if len(w) > 3]
                if 2 * sum(w[0].isupper() for w in long) <= len(long):
                    cased.update(words[1:])
    return seen, cased, Counter({p: n for p, n in pairs.items() if n > 1}), kept


def spelled(word, dictionary):
    if word in ADDED:
        return True
    if word in dictionary:
        return word in SHORT if len(word) < 3 else word in NO_VOWEL or any(c in "aeiouy" for c in word)
    short = CONTRACTION.fullmatch(word)
    if short:
        return short[1] == "i" or short[1] in dictionary or word in ("can't", "won't")
    if len(word) < 5:
        return False
    return any(b in word and word.replace(b, a, 1) in dictionary for b, a in BRITISH)


def main():
    corpus, out = sys.argv[1:3]
    groups = range(0, pq.ParquetFile(corpus).num_row_groups, GROUP_STEP)
    seen, cased, pairs, kept = Counter(), Counter(), Counter(), []
    with multiprocessing.get_context("fork").Pool(min(PARTS, os.cpu_count())) as pool:
        for s, c, p, k in pool.imap_unordered(count, [(corpus, groups[i::PARTS]) for i in range(PARTS)]):
            seen.update(s)
            cased.update(c)
            pairs.update(p)
            kept += k
    Path(out).write_text("".join(t + "\n" for _, _, t in sorted(kept)))

    dictionary = set(SPELLED.read_text().split())
    ranked = sorted(seen, key=lambda w: (-seen[w], w))
    if os.environ.get("REVIEW"):
        review(ranked, seen, dictionary)
    words = [w for w in ranked if spelled(w, dictionary) and w not in NOT_OFFERED][:WORDS]
    forms = defaultdict(list)
    for form, n in cased.items():
        forms[form.lower()].append((n, form))
    shown = {}
    for w in words:
        total = sum(n for n, _ in forms[w])
        lower = sum(n for n, form in forms[w] if form == w)
        shown[w] = max(forms[w])[1] \
            if total and lower <= (1 - CAPITAL_SHARE) * total and w not in LOWER_CASE else w
    after = defaultdict(list)
    for (a, b), n in pairs.items():
        if n >= MIN_PAIR and a in shown and b in shown:
            after[a].append((-n, b))
    for w in words:
        print(shown[w], " ".join(b for _, b in heapq.nsmallest(FOLLOWERS, after[w])), sep="\t")


def review(ranked, seen, dictionary):
    """What the choices above keep and drop, to choose ADDED and NOT_OFFERED by eye."""
    missing = [w for w in ranked[:26000] if not spelled(w, dictionary)]
    print("missing:", " ".join(missing[:900]), file=sys.stderr)
    top = [w for w in ranked if spelled(w, dictionary)][:WORDS]
    print("short:", " ".join(w for w in top if len(w) < 4), file=sys.stderr)
    print("british:", " ".join(w for w in top if w not in dictionary and "'" not in w), file=sys.stderr)


if __name__ == "__main__":
    main()
