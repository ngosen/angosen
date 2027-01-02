# Changelog

## Unreleased

- BiAn, a third typing method beside Telex and VNI: one key each for the first consonant, the vowels and the last
  consonant, then a tone key or Space (`vvtj` for `việt`). The keys show what they type at each step and the bar shows
  the words the next key can end; tap one to type it.
- BiAn has a settings page: three levels, from full codes to one key for a last consonant and its tone, `lý` or `lí`,
  and the labels on the keys.
- BiAn keeps English words and names as typed once Space or a mark ends them: `ios`, `server`, `kurosaki`. Longer ones
  show at their last letter, as `mixed`. `ver` is `vẻ`, more common, unless an English word comes before: `server ver`.
- BiAn has a Ctrl key beside `?123` in place of the comma and the full stop. Tap it and the next word stays as
  typed; tapped right after a word, it gives that word its keys back. Another tap turns it off, in the
  middle of a word too, and leaves what was typed. Hold it for a comma, sliding right for the full
  stop, `?` and `!`; sliding up or right at once writes the comma or the full stop without the wait.
- After an everyday BiAn word, Ctrl is for the next word: `mã`, Ctrl, `qr` gives `mã qr`. A word given its keys back
  with Ctrl is remembered and stays as typed the next time. Forgetting what was learned forgets these too, and a backup
  with the learned words holds them.
- In BiAn a lone letter beside a sign stays a letter: `C++`, `C#`, `R&D`, `km/h`.
- On a tablet held sideways BiAn's Ctrl is in the left corner, as on a computer, and `?123` on the right only.
- BiAn has ô on `k` and ơ on `g`, away from the side of the screen.
- BiAn offers the words likely to come next after each word, and words for its first two keys.
- In BiAn the bar offers English words after Ctrl, and from the third key on where the keys end no Vietnamese word: `vid`
  brings `video`.
- After a word whose BiAn keys are both English and Vietnamese (`ver` and `vẻ`), a button changes it to the other one.
- Words typed in BiAn are learned as in Telex, under the same setting.
- In BiAn, a touch on the edge of a key goes to the key that fits the sentence better.
- BiAn has no swipe typing or typo fixing yet. Telex stays the default.
- The tool that switches the typing method goes back to the one used before: from BiAn to Telex and back, for names
  BiAn has no keys for.
- In BiAn chat abbreviations give way to Vietnamese words: `ko` and a Space is `kho`. `ok`, `kkk` and `ddk` stay.

## 0.9.6 - 2027-01-02

- Swipe typing and suggestions work in the address bar of Via and of other browsers that declare it as plain text with a
  Go key. Nothing typed there is learned.
- On a tablet held sideways the digits and marks in the corners of the keys are larger.

## 0.9.5 - 2027-01-01

- After copying a message with an account, card or phone number, the bar and "Bảng nhớ tạm" have buttons for its
  first numbers, to paste one without the rest. A field for digits is offered the numbers of the last copy again,
  even after typing elsewhere, until one is pasted.
- "Sửa chữ gõ sai" in the settings is called "Sửa lỗi trượt phím" now: it fixes slipped keys, not spelling.

## 0.9.4 - 2026-12-27

- The English word lists are our own now, built from Moby Words and the English Wikipedia and its sister projects
  instead of SCOWL and FineWeb. English mode offers slightly different words.
- `didn't`, `isn't`, `there's` and `off` stay as typed in Vietnamese mode.
- In Telex, `is`, `of` and 14 other English words that share keys with a Vietnamese word give the Vietnamese one
  first, `í` and `ò`, except after an English word or a name (`he is`, `Windows is`); the other one is in the strip.
  "Ưu tiên từ tiếng Anh trùng phím" among the fixing settings brings the English word back first; off by default,
  for those who update too. `now` gives `nơ` whatever the setting says.
- The floating keyboard always takes swipes: "Gõ vuốt trên bàn phím nổi" is gone from the settings.
- The key sounds are chosen from tiles, four in a row, instead of a list of eight lines.
- "Chữ V Ngó Sen" among the appearance settings: turned off, the V key shows a plain letter.
- Text copied while Android had stopped the keyboard to save memory is offered for pasting and kept as well.
- A touch outside the keyboard closes the grid of tools and brings the keys back.

## 0.9.3 - 2026-12-26

- Three key sounds of our own, "Đầm", "Đanh" and "Đệm": short knocks with more body than the recorded keyboards.
- Keys landing at the same moment make one key sound instead of a doubled, louder one.
- The key sounds that come with the app are softer: the loudest is about what 45% was. A volume already
  chosen keeps its loudness, up to that, and the sets sound about equally loud.
- They can sound while the phone is on silent, at the media volume: "Vẫn kêu khi máy tắt chuông", off by default.
- Two switches in the tool grid, "Tiếng phím" and "Rung", turn key sounds and vibration on and off while typing.
- The tool grid leaves out the tools already in the bar above it.

## 0.9.2 - 2026-12-25

- With automatic marks off, a whole word typed without marks now offers its marks anywhere in a sentence, not
  only at its start: "biet" offers "biết".
- Swipe typing works in a browser's address bar, for searches. A web address there is left alone.

## 0.9.1 - 2026-12-25

- Swipe typing is no longer labelled experimental; it stays off by default.
- The keyboard learns where your fingers land separately when held sideways, and on tablets and
  unfolded phones.
- On a tablet held sideways the keys are taller, fill the width and are arranged like an iPad's,
  with Tab, Caps Lock and Shift on both sides. They no longer start split; the tool grid splits them.
  Letters no longer pop up over a touched key there.
- The floating keyboard is smaller, within reach of one thumb, and swipe typing is on there from
  the start; a switch of its own turns it off.
- Over split keys the suggestions stand above the halves, the best one on both sides, and whole keys on a
  tablet show five in the middle.
- Pinch two fingers on the keys for the floating keyboard and spread them to dock it. On wide screens
  spreading splits the keys and pinching joins them. "Khi chạm phím" has a switch.
- "Phóng to chữ khi chạm" moved from the appearance page to "Khi chạm phím".
- Key height is set separately for upright and sideways. The sizes for either way can be set
  without turning the phone, with a small picture of the keys that way.
- A word fixed as a typo no longer teaches the keyboard where its keys are touched.
- "Quên thói quen chạm" makes the keyboard forget where your fingers land.
- A backup file now carries where your fingers land. Version 0.9.0 cannot open files saved by
  this version. The copy Android keeps does not carry it.

## 0.9.0 - 2026-12-25

First public release.

- Telex and VNI input, with a number row in VNI.
- Word suggestions, typo correction, and optional automatic diacritics.
- Built-in and custom typing shortcuts.
- Learns words you type and lets you add your own words.
- File backup and restore for settings, shortcuts, custom themes, and optionally learned words.
- One-handed, floating, and split keyboard layouts.
- Clipboard history and emoji search in Vietnamese.
- Light and dark modes, ceramic glaze themes, and custom photo backgrounds.
- Swipe typing, off by default.
