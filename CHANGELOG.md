# Changelog

## Unreleased

- Space and punctuation go through the shared typing core, which keeps typing from one word to
  the next: a stray key typed after a word is dropped at Space (`dduowcjd` gives "được"), and
  Backspace right after brings the word back as it was. Enter puts a tone typed after the final
  consonant onto the vowel.

- Project scaffold: an input method that can be enabled and selected, a setup screen,
  and CI that lints and builds a debug APK.
