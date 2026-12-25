"""Checks for the bench's word scoring: python3 -m unittest discover tools/tap-bench"""

import contextlib
import io
import os
import random
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import taps
from taps import compare, hit_words, offers, right_words, slipped_keys, tap_lines, telex, typable_runs, upper_bound


class Telex(unittest.TestCase):
    def test_tone_last(self):
        self.assertEqual(telex("người"), "nguowif")
        self.assertEqual(telex("muốn"), "muoons")
        self.assertEqual(telex("ăn"), "awn")

    def test_tone_after_its_vowel(self):
        self.assertEqual(telex("người", "vowel"), "nguowfi")
        self.assertEqual(telex("đường", "vowel"), "dduowfng")
        self.assertEqual(telex("muốn", "vowel"), "muoosn")
        self.assertEqual(telex("cá", "vowel"), "cas")
        self.assertEqual(telex("không", "vowel"), "khoong")

    def test_words_the_bench_cannot_type(self):
        self.assertIsNone(telex("fan"))
        self.assertIsNone(telex("ok?"))


class RightWords(unittest.TestCase):
    def test_all_right(self):
        self.assertEqual(right_words(["xin", "chào"], "xin chào"), {0, 1})

    def test_repeated_word_unchanged(self):
        # Each copy stays in place: a wrong middle word does not move the last one.
        self.assertEqual(right_words(["a", "b", "a"], "a x a"), {0, 2})

    def test_merge_only(self):
        self.assertEqual(right_words(["ăn", "cơm", "đi"], "ăncơm đi"), {2})

    def test_merge_and_split_in_one_sentence(self):
        # One merge and one split keep the count, yet only "đi" is in place.
        self.assertEqual(right_words(["ăn", "cơm", "đi", "chơi"], "ăncơm đi ch ơi"), {2})

    def test_split_fragment_is_not_credited(self):
        # The "đi" split off "điện" is not the first "đi", which merged into "đichơi".
        self.assertEqual(right_words(["đi", "chơi", "điện", "tử"], "đichơi đi ện tử"), {3})

    def test_split_does_not_cost_intact_words(self):
        # Only "ban" split; the words around it stay right.
        self.assertEqual(right_words(["an", "ban", "ba", "na"], "an ba n ba na"), {0, 2, 3})

    def test_tie_keeps_the_first_copy(self):
        # The same word kept in two runs must be credited to the same copy in both.
        self.assertEqual(right_words(["anh", "em", "anh"], "anh"), {0})
        self.assertEqual(right_words(["anh", "em", "anh"], "anh em"), {0, 1})


class TypableRuns(unittest.TestCase):
    def test_splits_at_untypable_words(self):
        words = ["tôi", "đang", "xem", "phim", "fan", "của", "anh", "ấy", "zalo", "nhé"]
        keys = [telex(w) for w in words]
        self.assertEqual(
            [w for w, _ in typable_runs(words, keys)],
            [["tôi", "đang", "xem", "phim"], ["của", "anh", "ấy"]],
        )

    def test_drops_runs_too_short(self):
        words = ["xin", "chào", "fan", "nhé"]
        self.assertEqual(typable_runs(words, [telex(w) for w in words]), [])


class Compare(unittest.TestCase):
    def run_compare(self, sentences, off, on, known, pairs="on", chosen=None):
        with tempfile.TemporaryDirectory() as d:
            d = Path(d)
            taps = "".join(f"s\t{s}\t{' '.join(telex(w) or w for w in s.split())}\n" for s in sentences)
            (d / "taps.tsv").write_text(taps, encoding="utf-8")
            for name, texts in (("off", off), ("on", on)):
                rows = "".join(f"{i}\traw{i}\t{chosen[i] if chosen else 'x'}\tx\t{t}\n" for i, t in enumerate(texts))
                (d / f"{name}.tsv").write_text("# header\n" + rows, encoding="utf-8")
            (d / "words").write_text("\n".join(known) + "\n", encoding="utf-8")
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                compare(d / "taps.tsv", d / "off.tsv", d / "on.tsv", d / "words", pairs)
            return out.getvalue()

    def test_counts_real_word_rescue_and_break(self):
        out = self.run_compare(
            ["tôi đang ăn", "cây đàn đẹp"],
            ["tôi đàn ăn", "cây đàn đẹp"],
            ["tôi đang ăn", "cây đang đẹp"],
            ["đàn", "đang"],
        )
        first = out.splitlines()[0]
        self.assertIn("real_slips 1", first)
        self.assertIn("rescued 1", first)
        self.assertIn("rescued_real 1", first)
        self.assertIn("broken 1", first)
        self.assertIn("- đàn→đang", out)

    def test_a_slip_into_no_word_is_not_real(self):
        out = self.run_compare(["tôi đang ăn"], ["tôi đanb ăn"], ["tôi đang ăn"], ["đang"])
        self.assertIn("real_slips 0", out)
        self.assertIn("rescued 1", out)

    def test_pairs_off_prints_counts_only(self):
        args = (["tôi đang ăn"], ["tôi đàn ăn"], ["tôi đang ăn"], ["đàn"])
        self.assertIn("đàn→đang", self.run_compare(*args))
        self.assertNotIn("đàn", self.run_compare(*args, pairs="off"))


    def test_every_way_to_lose_a_right_word_is_broken(self):
        # Another mark, another letter, a word lost and a word split: all count.
        before = ["mà thôi", "da trắng", "tôi ăn cơm", "bạn chơi xa"]
        after = ["mả thôi", "đa trắng", "tôi cơm", "bạn ch ơi xa"]
        out = self.run_compare(before, before, after, [])
        self.assertIn("broken 4", out.splitlines()[0])
        self.assertIn("broken 0", self.run_compare(before, before, before, []).splitlines()[0])

    def test_no_word_hit_gives_no_rate(self):
        # These runs hold no taps, so no word was hit.
        self.assertIn("of 0 words with every key hit: no rate", self.run_compare(["tôi ăn"], ["tôi ăn"], ["tôi ăn"], []))


    def test_counts_wrong_words_made_real_and_left_as_no_word(self):
        # "đanb" made into "đàn" (a real word, still wrong); "ăm" left as no word.
        out = self.run_compare(["tôi đang ăn"], ["tôi đanb ăm"], ["tôi đàn ăm"], ["đàn", "tôi"])
        first = out.splitlines()[0]
        self.assertIn("changed_wrong 1", first)
        self.assertIn("made_real 1", first)
        self.assertIn("nonwords_on 1", first)

    def test_counts_foreign_words_and_their_breaks(self):
        with mock.patch.object(taps, "FOREIGN", {"camera", "email"}):
            out = self.run_compare(["mở camera đi", "gửi email nhé"], ["mở camera đi", "gửi email nhé"], ["mở camera đi", "gửi emai nhé"], [])
        self.assertIn("foreign 2", out.splitlines()[0])
        self.assertIn("of 2 foreign words: broken 1", out)


    def test_splits_broken_words_by_class_and_counts_added_marks(self):
        with tempfile.TemporaryDirectory() as d:
            d = Path(d)
            (d / "chat-shorthand.tsv").write_text("ko\tkhông\n", encoding="utf-8")
            (d / "english-common.txt").write_text("it\nmark\n", encoding="utf-8")
            (d / "keep-words.txt").write_text("sdi\n", encoding="utf-8")
            sentences = ["ko đi", "tôi it đi", "mark sdi đi", "nhà tôi"]
            off = sentences
            on = ["không đi", "tôi ít đi", "make sdo đi", "ngà tôi"]
            with mock.patch.dict(os.environ, {"LISTS": str(d)}):
                out = self.run_compare(sentences, off, on, ["đi", "tôi", "nhà", "ngà", "ít"], chosen=["ko di", "tooi it ddi", "mark sdi ddi", "nhaf tooi"])
        self.assertIn("broken by class: vietnamese 1 english_marked 1 english_other 1 keep 1 no_list 0 shorthand 1", out)
        self.assertIn("of 6 right Vietnamese words: broken 1", out)
        # "it" came out "ít" from keys with no mark: marks added, a break.
        self.assertIn("marks added to keys typed with none: rescued 0 broken 1 made_wrong 0", out)


class Foreign(unittest.TestCase):
    def test_keeps_only_sentences_with_a_foreign_word_between_vietnamese_ones(self):
        lines = ["mở camera đi", "camera đẹp", "mở camera", "mở xyzzz camera đi", "tôi ăn cơm", "bật wifi lên nào"]
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "s.txt"
            path.write_text("\n".join(lines) + "\n", encoding="utf-8")
            with mock.patch.object(taps, "SENTENCES", path), mock.patch.object(taps, "FOREIGN", {"camera", "wifi"}):
                kept = taps.pool("tune") + taps.pool("eval")
        self.assertCountEqual([" ".join(w) for w, _ in kept], ["mở camera đi", "bật wifi lên nào"])
        # Typed as its letters, though Telex would read w as a mark.
        self.assertIn(["baatj", "wifi", "leen", "naof"], [k for _, k in kept])


class HitWords(unittest.TestCase):
    def hits(self, aims, raw, keys=("cho", "em")):
        return hit_words(list(keys), list(aims), raw)

    def test_a_word_is_hit_only_when_all_its_taps_are(self):
        self.assertEqual(self.hits("cho em ", "cho em "), {0, 1})
        self.assertEqual(self.hits("cho em ", "cgo em "), {1})

    def test_a_missed_space_costs_the_words_on_both_sides(self):
        self.assertEqual(self.hits("cho em ", "chobem "), set())

    def test_a_tap_left_out_added_or_swapped_is_no_hit(self):
        self.assertEqual(self.hits("co em ", "co em "), {1})
        self.assertEqual(self.hits("choo em ", "choo em "), {1})
        self.assertEqual(self.hits("hco em ", "hco em "), {1})
        # Two wrong taps that happen to spell the word are still wrong taps.
        self.assertEqual(self.hits("hco em ", "cho em "), {1})

    def test_a_group_of_several_words_hits_them_all(self):
        # u.s. is two words of the text but one group of keys.
        self.assertEqual(taps.words_hit(["u", "s", "team"], ["^u.^s.", "team"], {1}), {2})
        self.assertEqual(taps.words_hit(["u", "s", "team"], ["^u.^s.", "team"], {0}), {0, 1})

    def test_the_last_word_needs_no_space(self):
        self.assertEqual(self.hits("cho em", "cho em"), {0, 1})
        self.assertEqual(self.hits("cho em", "cho en"), {0})


class Retap(unittest.TestCase):
    def test_a_hand_written_file_keeps_its_own_taps(self):
        with tempfile.TemporaryDirectory() as d:
            source, out = Path(d, "in.tsv"), Path(d, "out.tsv")
            # An o too many, then Backspace, and no space at the end.
            source.write_text("s\twow\t^wow\n" + "".join(f"t\t{c}\t9\t9\n" for c in "^woo<w"), encoding="utf-8")
            with contextlib.redirect_stdout(io.StringIO()):
                taps.retap(source, 1, 0.0, out)
            self.assertEqual(taps.read_aims(out), [list("^woo<w")])
            self.assertIn("t\to\t0.0\t0.0", out.read_text(encoding="utf-8"))


class ExtraKeys(unittest.TestCase):
    def test_an_extra_tap_beside_a_key_lands_on_a_letter(self):
        with mock.patch.object(taps, "EXTRA", 1.0):
            for key, beside in (("m", -1), ("z", 1), ("p", -1), ("q", 1)):
                aims = {slipped_keys(key, random.Random(i))[1][1] for i in range(60)}
                self.assertEqual(aims, {0, beside})


class UpperBound(unittest.TestCase):
    def test_known_values(self):
        # Poisson tables: 3.00 for none seen, 6.30 for two, 10.51 for five.
        for count, bound in ((0, 2.996), (2, 6.296), (5, 10.513)):
            self.assertAlmostEqual(upper_bound(count), bound, places=2)

    def test_a_large_count_does_not_underflow(self):
        self.assertAlmostEqual(upper_bound(800), 848.1, places=1)


class Slips(unittest.TestCase):
    def typed(self, **shares):
        with mock.patch.multiple(taps, **({"MISS": 0.0, "EXTRA": 0.0, "SWAP": 0.0} | shares)):
            return "".join(c for c, _ in slipped_keys("^cho", random.Random(1)))

    def test_each_slip(self):
        self.assertEqual(self.typed(), "^cho")
        self.assertEqual(self.typed(MISS=1.0), "^")
        self.assertEqual(self.typed(SWAP=1.0), "^hco")
        self.assertEqual(self.typed(EXTRA=1.0), "^cchhoo")

    def test_shift_is_never_swapped(self):
        with mock.patch.object(taps, "SWAP", 1.0):
            self.assertEqual("".join(c for c, _ in slipped_keys("i^ph", random.Random(1))), "i^hp")

    def test_another_sigma_down_the_keyboard(self):
        with mock.patch.object(taps, "SIGMA_Y", 0.0):
            lines = tap_lines(["cho"], ["cho"], 22, random.Random(1), None)
        offsets = [line.split("\t")[2:] for line in lines[1:]]
        self.assertTrue(all(float(dx) and not float(dy) for dx, dy in offsets))


class Offers(unittest.TestCase):
    def run_offers(self, sentences, rows):
        with tempfile.TemporaryDirectory() as d:
            d = Path(d)
            taps = "".join(f"s\t{s}\t{' '.join(telex(w) or w for w in s.split())}\n" for s in sentences)
            (d / "taps.tsv").write_text(taps, encoding="utf-8")
            lines = "".join(f"{i}\t{was}\t{made}\t{field}\n" for i, was, made, field in rows)
            (d / "offers.tsv").write_text("# header\n" + lines, encoding="utf-8")
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                offers(d / "taps.tsv", d / "offers.tsv")
            return out.getvalue()

    def test_tells_right_wrong_other_and_unplaced_offers(self):
        out = self.run_offers(
            ["đang nghe nhạc", "cây đàn đẹp", "bàn gỗ lim", "tôi đi"],
            [
                (0, "đàn", "đang", "đàn nghe "),
                (1, "đàn", "đang", "cây đàn đẹp "),
                (2, "gõ", "gò", "bàn gõ lim "),
                (3, "đi", "đo", "tôiđi đi "),
            ],
        )
        self.assertIn("offers 4 right 1 wrong 1 other 1 unplaced 1", out)
        self.assertIn("+ đàn→đang", out)
        self.assertIn("- đàn→đang", out)


if __name__ == "__main__":
    unittest.main()
