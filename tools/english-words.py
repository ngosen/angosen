#!/usr/bin/env python3
"""Builds app/src/main/assets/words/english-offers.txt: the English words the suggestion strip
offers in English mode, the most used first, each with the words that most often follow it.

    tools/english-words.py CORE WIKIPEDIA.parquet... SISTER.xml... > english-offers.txt

CORE: a checkout of ngosen/ngosen at the commit core-jni/Cargo.toml pins; its misc/count-english.py
names the Wikipedia parts and sister projects to pass, and turns their pages into text. All of it is
CC BY-SA 4.0. Needs pyarrow and some 10 GB of memory.

Output, one line each: <word>\\t<next word> <next word> ...
Spelling comes from english-common.txt, since pages count typos too. A word keeps its capitals
only where pages nearly always write them, so "park" and "march" stay in lower case.
"""

import heapq
import importlib.util
import mmap
import multiprocessing
import os
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path

SPELLED = Path(__file__).resolve().parent.parent / "app/src/main/assets/words/english-common.txt"
WORDS = 20000
FOLLOWERS = 10
# Uses for each million words read.
MIN_PAIR = 0.4
# The sister projects write as people talk, an encyclopedia does not: they get this share of the vote.
EVERYDAY = 0.8
CAPITAL_SHARE = 0.85
WORKERS = 20
# A quarter of Wikipedia is enough to rank this many words; the sister projects are read whole.
WIKIPEDIA_STEP = 4
# One page about `ideograph` says little of how often people write it.
MOST_IN_PAGE = 3
# Pairs a part saw this few times are dropped, or they would fill the memory.
RARE_PAIR = 1

SENTENCE = re.compile(r"[.!?\n]+|[^\w\s'’,;:\"()-]+")
WORD = re.compile(r"[A-Za-z]+(?:['’][A-Za-z]+)*")
# What wikis put on every page, which no one types that often.
BOILERPLATE = re.compile(
    r"^[ \t=]*(?:references|external links|see also|notes|further reading|bibliography|sources|footnotes|citations)[ \t=]*$",
    re.I | re.M,
)
REDIRECT = re.compile(r"\s*#\s*redirect", re.I)
CONTRACTION = re.compile(r"(.+)(?:n't|'(?:s|m|d|ll|re|ve))")

# In everyday use but missing from english-common.txt.
ADDED = set(
    """apr aug bios carbs corp costco cyber dec dept detox duvet est eu feb fri hubby jul kudos lego los meetup mic
    mr mrs ms nope non oct pepsi pilates pm rio sep sony thu tue whisk yep yum
    a i ain't acknowledgement ageing ai airbnb aluminium amongst anyways api atm bbc bbq blockchain cd cds ceo
    chatgpt cheque cosy covid cv dvd dvds ebay ebook ebooks ecommerce enquiries enquiry esports facelift faq faqs
    fbi fibre fifa fulfil gif github gmail gps haha hd hdmi hiv huawei ibm icloud ikea infographic ip ipad iphone
    iphones ipod iq itunes jewellery jpg judgement kfc lcd learnt lenovo lifecycle linkedin lol macbook macos maths
    minecraft mould mri nasa nba nfl nfc o'clock offseason ok omg onsite onwards paypal pc pcs pdf phd photoshop
    pinterest playstation powerpoint practise programme programmes reddit roadmap saigon seo shopify signup sms
    spotify ssd storey suv tiktok timeframe tripadvisor tv tvs tyre tyres uk unsubscribe url usa usb vip vpn
    whatsapp whisky wifi wordpress xbox youtube zalo""".split()
)
# Everyday words these pages use too little to make the list on their own.
ALWAYS_OFFERED = set(
    """adjustable aftermarket airfare allergy analytics apartment appraisal attendees avocado babysitter backyard baking
    biodegradable biscuit bitcoin blackberry blogger bloggers blogging bluetooth bonuses bracelet bracelets broker
    brokers calendars calories cardio carpool cashback charger checkout chores cinnamon clickable comfy condo
    congratulations cookie cookies cooler coupon coupons cozy creamy crochet cupcake cupcakes customization
    customize customized deadlines deliveries dentist discounted dishwasher donate downloads dumpster earrings embed
    expire fingerprint flooring freelancer freezer fries fridge gamer gaming giveaway gluten grocery groceries
    gym haircut hairstyle handbag handmade headphones headset healthier heater heaters hilarious homemade homeowners
    hoodie hotspot invitations invoice jeans kindle ketchup kindergarten landlord laptop laptops lender lenders
    livestream locksmith lucrative makeup mattress messaging microwave mileage motherboard moisturizer nails
    notification notifications nvidia onboarding oregano outpatient parenting password passwords pastry payday
    payroll peanut pesticide pics plumber plumbing podcast podcasts pokemon prenatal prepaid printable
    printer realtor recap redeem refund refundable rehab reminder renovation resume ridiculously roommate scooter
    screenshot screenshots selfie selfies shampoo skincare smartphone smartphones smartwatch smoothie smoothies
    sneakers snack snacks sponsoring sprinkle squat squats stainless startup startups sticky stressful subscribe
    subscription sunscreen sweater tablespoon tablespoons takeaway tasty taxpayers teaspoon thankfully thermostat toddler
    trendy trucking turnaround unboxing upload username vegan vet vitamins vlog voucher wardrobe warranty waterproof
    webcam webinar weekday wellness workout workouts yoga yogurt""".split()
)
# The dictionary's two-letter words are mostly abbreviations, of no use on the strip; so are those
# without a vowel, save these.
SHORT = set("am an as at be by do go he hi if in is it me mr ms my no of oh on or pm so to up us we eu".split())
NO_VOWEL = set("mrs hmm km kg".split())
# Never offered, though typed as any other word: rude words, foreign ones and names of stories.
NOT_OFFERED = set(
    """beavis das dei der des dit doth dumbledore geoshape hangul hath hermione hogwarts ich ideograph jalan kalki
    mal mus nicht notre oblast pinyin por ser sie snape squidward tis trainz una voldemort von wat weasley wikibook
    wikibooks wikivoyage wir zarbon
    anal ass asses asshole assholes bastard bastards bitch bitches blowjob boobs bullshit cock cocks coon crap
    crappy cum cumming cunt damn damned dick dicks dildo dyke erotic escort escorts fag faggot fetish fuck
    fucked fucker fuckin fucking fucks gook hentai horny masturbating masturbation milf motherfucker motherfuckers motherfucking naked nigga nigger nude
    orgasm orgasms orgy penis piss pissed porn porno pornographic pornography pussy retard retarded shit shitty slut
    sluts spic tit tits tranny vagina vaginal viagra whore whores xx xxx""".split()
)
# Mostly written with a capital, but everyday words without one.
LOWER_CASE = set("avengers eagles fig hornets jaguar march mink mustang ravens thrones tigers trojans viking".split())
# British spelling to the American one the dictionary has.
BRITISH = [("our", "or"), ("tre", "ter"), ("is", "iz"), ("ys", "yz"), ("ll", "l"), ("ogue", "og"), ("ence", "ense")]


def core_counting(core):
    spec = importlib.util.spec_from_file_location("count_english", Path(core) / "misc/count-english.py")
    module = importlib.util.module_from_spec(spec)
    sys.modules["count_english"] = module
    spec.loader.exec_module(module)
    return module


def texts(job):
    import count_english as core

    if len(job) == 2:
        import pyarrow.parquet as pq

        f = pq.ParquetFile(job[0])
        for g in job[1]:
            for text in f.read_row_group(g, columns=["text"])["text"].to_pylist():
                yield BOILERPLATE.sub("", text)
        return
    path, start, end = job
    with open(path, "rb") as f, mmap.mmap(f.fileno(), 0, access=mmap.ACCESS_READ) as data:
        # A page belongs to the part it starts in, even when its tag runs into the next one.
        end += len(b"<page>") - 1
        at = data.find(b"<page>", start, end)
        while at != -1:
            close = data.find(b"</page>", at)
            if text := core.PAGE_TEXT.search(data[at:close].decode()):
                if not REDIRECT.match(text[1]):
                    yield core.plain_text(BOILERPLATE.sub("", text[1]))
            at = data.find(b"<page>", close, end)


def sentences(text):
    for s in SENTENCE.split(text):
        words = [w.replace("’", "'") for w in WORD.findall(s)]
        if words:
            yield words


def count(job):
    seen, cased, pairs = Counter(), Counter(), Counter()
    for text in texts(job):
        uses = Counter()
        for words in sentences(text):
            low = [w.lower() for w in words]
            uses.update(low)
            pairs.update(zip(low, low[1:]))
            # Capitals mean nothing at the start of a sentence or in a title.
            long = [w for w in words if len(w) > 3]
            if 2 * sum(w[0].isupper() for w in long) <= len(long):
                cased.update(words[1:])
        seen.update({w: min(n, MOST_IN_PAGE) for w, n in uses.items()})
    known = {w for w in seen if spelled(w, DICTIONARY)}
    pairs = Counter({p: n for p, n in pairs.items() if n > RARE_PAIR and p[0] in known and p[1] in known})
    return len(job) == 3, seen, cased, pairs


def count_all(core, files):
    """Uses, capitals and pairs, for the encyclopedia and for the sister projects."""
    core = core_counting(core)
    jobs = [job for path in files for job in core.jobs_for(path)[:: WIKIPEDIA_STEP if path.endswith(".parquet") else 1]]
    counts = [(Counter(), Counter(), Counter()) for _ in range(2)]
    with multiprocessing.get_context("fork").Pool(WORKERS, maxtasksperchild=4) as pool:
        for everyday, *parts in pool.imap_unordered(count, jobs):
            for whole, part in zip(counts[everyday], parts):
                whole.update(part)
    return counts


def per_million(counts, which):
    """The two sources weighed together, whatever their sizes."""
    totals = [sum(c[0].values()) or 1 for c in counts]
    shares = [(1 - EVERYDAY) * 1e6 / totals[0], EVERYDAY * 1e6 / totals[1]]
    mixed = defaultdict(float)
    for c, share in zip(counts, shares):
        for item, n in c[which].items():
            mixed[item] += n * share
    return mixed


def table(counts):
    seen, cased, pairs = (per_million(counts, i) for i in range(3))
    ranked = sorted(seen, key=lambda w: (-seen[w], w))
    if os.environ.get("REVIEW"):
        review(ranked, seen, DICTIONARY)
    always = {w for w in ranked if w in ADDED or w in ALWAYS_OFFERED}
    others = [w for w in ranked if w not in NOT_OFFERED and spelled(w, DICTIONARY)]
    chosen = set([w for w in others if w not in always][: WORDS - len(always)]).union(always)
    words = [w for w in ranked if w in chosen]
    forms = defaultdict(list)
    for form, n in cased.items():
        forms[form.lower()].append((n, form))
    shown = {}
    for w in words:
        total = sum(n for n, _ in forms[w])
        lower = sum(n for n, form in forms[w] if form == w)
        shown[w] = max(forms[w])[1] if total and lower <= (1 - CAPITAL_SHARE) * total and w not in LOWER_CASE else w
    after = defaultdict(list)
    for (a, b), n in pairs.items():
        if n >= MIN_PAIR and a in shown and b in shown:
            after[a].append((-n, b))
    for w in words:
        yield shown[w], [b for _, b in heapq.nsmallest(FOLLOWERS, after[w])]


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


def review(ranked, seen, dictionary):
    """What the choices above keep and drop, to choose ADDED and NOT_OFFERED by eye."""
    missing = [w for w in ranked[:26000] if not spelled(w, dictionary)]
    print("missing:", " ".join(missing[:900]), file=sys.stderr)
    top = [w for w in ranked if spelled(w, dictionary)][:WORDS]
    print("short:", " ".join(w for w in top if len(w) < 4), file=sys.stderr)
    print("british:", " ".join(w for w in top if w not in dictionary and "'" not in w), file=sys.stderr)


DICTIONARY = set(SPELLED.read_text().split())


def main():
    core, *files = sys.argv[1:]
    for word, after in table(count_all(core, files)):
        print(word, " ".join(after), sep="\t")


if __name__ == "__main__":
    main()
