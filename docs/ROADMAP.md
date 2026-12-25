# Roadmap

1. **Telex on par with the keyboards users already have.** Shared Rust typing core through
   JNI, an on-screen keyboard, tap-error correction (a tap that lands on a neighbouring key
   still gives the intended letter), and the suggestion bar from Tim Sen. Measured against
   the most used Vietnamese keyboard on the same phone before release.
2. **BiAn as a second mode.** Keys relabel themselves for the part of the syllable being
   typed (onset, rime, final), so the table does not have to be memorised.
3. **Context-aware mistap correction for BiAn.** With about 3.7 taps per word, a slip to a
   neighbouring key yields another real word about three times as often as in Telex
   (18 % vs 6 % of slips), so validity checks alone cannot catch it. Release BiAn only
   once context brings its silent-error rate down to Telex level.
