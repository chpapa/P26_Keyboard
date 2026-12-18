# Changelog

## Unreleased

- In 速成, Space now picks the first candidate once four letters or more are composing, so a run like `hiof` becomes Chinese with Space. Shorter runs, and letters whose first candidate is just the letters as typed (most English words), are committed with a space as before; a pick ending in English is followed by a space. Enter still commits the letters as typed.
- In 速成, an English word comes before a close Chinese reading of the same letters when it is in the English list and has three letters or more (`hire` before 我嚟), or when you have typed it as English before (`ok` before 做). Picking the Chinese reading once puts it first again for those letters.
- With sentence auto-capitalise on, the capital shows in 速成 as soon as the first letter is typed, instead of appearing only when the letters are committed. Candidates are still read from the letters as typed.
- Add a Titan 2 Elite mode, chosen under Settings → Device and guessed from the phone model. The bar is only the candidate row, with no button row. Sym opens the symbol panel (two pages), Fn opens the emoji pane, and pressing the same key again closes it. Hardware Shift, held or tapped once, makes the next letter a capital in every profile, and the right Shift works like the left. Alt + a key, held or tapped once, types the symbol printed on the key.
- Remove the paging arrows from the candidate row in both modes, so more candidates fit. Z + P turns to the next page and the new Z + Backspace to the previous one, both wrapping, in 速成, Wubi, Japanese and Korean.
- Fix the bar not appearing when an app focuses its text box by itself, as Telegram does when you come back to a chat, until the box was tapped again. Android turns down such requests while a hardware keyboard is attached; the keyboard now accepts them for any text box. If an app never asks at all, the bar appears with the first key typed (Android 9 and later).
- Add Swipe sensitivity under Keyboard swipe, Reduced, and make the keyboard surface more sensitive by default. Highest, the new default, counts a slide from 100 ms after a key and from its first arrow, so a short slide works but so does a brush. High counts from 150 ms after a key and from the second arrow. Normal is the old behaviour: 250 ms and the second arrow.
- Add an emoji pane. The emoji key takes the place of the mode label in the button row; the mode (五 / 速 / EN) is now a small mark in that key's corner, and a long press on the key opens the input method picker. The pane has ten emoji in a row and scrolls up and down. Its first tab is the recently used emoji (the last 40) and is shown first; until one has been used, the first group is shown. The other tabs are the nine Unicode groups. Emoji that the device font cannot draw are left out, and skin tone variants are not listed. The hardware keys type as usual while the pane is open; a slide down on the keyboard surface or the down arrow closes it.
- Keyboard swipe, Reduced: a slide now moves the cursor as far as the keyboard reports, instead of one step less. The first arrow of a slide is held back and counts once a second one follows, so a lone brush still does nothing.
- A slide down on the keyboard surface opens or closes the symbol panel, once per slide, as `@123` does; it also works while composing. Up, left and right still move the cursor; X + K still moves it down.
- A slide left on the keyboard surface deletes a word, once per slide: the selection if there is one, one character of Chinese or Japanese, or the letters composing. X + J still moves the cursor left.
- Select text with Shift and a slide: hold the on-screen Shift, or turn it on, and slide left, right or up on the keyboard surface. A one-tap Shift used this way does not make the next letter a capital.

## 2.1 - 2026-12-11

- Add the 繁體中文（香港）profile: 速成 (Quick) and English typed in one run. Letters compose in the text field; Space and Enter commit them as English; Chinese is committed by picking a candidate by touch or with Z + Q…O. Z + P shows the next page. Backspace straight after a pick restores the letters.
- Cover Big5 and HKSCS-2016 with Cangjie 3 or Cangjie 5 codes, a 100,000-word list and a sentence decoder. The data is compiled at build time from the sources listed in `THIRD_PARTY.md`.
- Learn from picks, with a switch and a "clear learned data" action. Learned data stays in no-backup storage. Password, URL, email and number fields type letters directly and learn nothing.
- Add optional auto-space between Chinese and English and full-width punctuation after Chinese, both off by default.
- In the 速成 profile a letter appears as soon as its key goes down and turns into a capital in place once held for the long-press time, instead of appearing on release. Z and X still appear on release; other profiles are unchanged.
- Sentence auto-capitalise now also treats `。！？` as the end of a sentence.
- Add a "Keyboard swipe" setting for slides on the P26's touch-sensitive keyboard, which arrive as arrow keys. The default, Reduced, ignores them while typing and ignores a graze; "As the device does" keeps the old behaviour and "Off" ignores them always. This applies in every profile.
- Replace the single strip with a Passport-style bar: an always-visible button row (Shift, mode label, `, ' : ! ? .`, `@123`) and a candidate row above it that appears once something is composing or there are candidates or a hint, and stays until another text box gets the input. Tapping the mode label still opens the input method picker; a long press on `,` switches mode like Z + Space.
- Add an on-screen Shift: one tap makes the next letter an English capital, a double tap locks capitals. It applies in every profile.
- The punctuation keys always type plain ASCII, after committing what is composing.
- Add a two-page symbol panel behind `@123`. While it is open, each hardware letter key types the symbol shown on its key; Space, Enter and Backspace work as usual. The down arrow closes it.
- Fix Enter closing the keyboard in multi-line message boxes such as Telegram and WhatsApp. Enter now reaches those boxes as a key, so the app breaks the line or sends as it is set to.
- Load the Wubi dictionary only when a profile uses it.
- Other profiles are unchanged. The key rules moved from the service into a tested `InputSession`.
- Bump the P26 build to 2.1 (version code 19).

## 2.0.1 - 2026-11-28

- Use P26_Keyboard as the launcher, input method, settings and dictionary export name.
- Reorganize the README in Simplified Chinese, English, Japanese and Korean.
- Bump the P26 build to 2.0.1 (version code 18).

## 2.0 - 2026-11-28

- Group settings into cards with light and dark palettes and a fixed language picker.
- Localize settings and dictionary management into Simplified Chinese, English, Japanese and Korean.
- Add offline romaji-to-kana conversion and 2-set Hangul composition with editable starter dictionaries.
- Add independent import, export, editing and reload for English word lists, next-word pairs, Japanese and Korean dictionaries.
- Bump the P26 build to 2.0 (version code 17).

## 1.2 - 2026-11-26

- Show manually selectable English candidates in ordinary search fields that request no dictionary suggestions.
- Keep automatic changes disabled in those fields. Dedicated password, URL and email-address fields continue to suppress English candidates.
- Bump the P26 build to 1.2 (version code 16).

## 1.1 - 2026-11-24

- Add offline English completion, spelling suggestions and next-word predictions.
- Add independent switches for English suggestions, spacing after a picked candidate, double-space period, sentence capitalization, next-word predictions and spacebar autocorrection. English suggestions are enabled by default.
- Bump the P26 build to 1.1 (version code 15).

## 1.0 - 2026-11-22

- Add System, Light and Dark appearance options for Settings, the dictionary editor and the candidate strip.
- Ship the mobile-optimized Minimal dictionary as the default for new installs. Upgrades preserve each Android user's active dictionary.
- Bump the Wubi-only build to 1.0 (version code 14).

## 0.3.8 - 2026-11-21

- Add a multiline text field and a masked password field near the top of Settings for testing the current input method without editing Z-layer mappings. Test fields do not persist text or participate in autofill.
- Bump the Wubi-only build to 0.3.8 (version code 13).

## 0.3.7 - 2026-11-21

- Measure candidate labels using the same text style, hint spans and padding used to draw them. Narrow symbols now fit without reserving the width of a Chinese character.
- Recalculate paging when the candidate area changes width and preserve the page when the input and lookup results stay the same.
- Bump the Wubi-only build to 0.3.7 (version code 12).

## 0.3.6 - 2026-11-21

- On Android 16 and newer, request hiding Android's IME navigation strip so the system globe is clear of the candidate next-page arrow.
- When Android requests a replacement switcher, reuse the left mode label to open the system input-method picker without drawing a globe.
- Bump the Wubi-only build to 0.3.6 (version code 11).

## 0.3.5 - 2026-11-20

- Add 565 missing code/candidate pairs across 23 codes to the bundled Minimal dictionary using the user-provided Huaer Wubi symbol export. Keep the existing matches first and preserve each new symbol's original code.
- Include Greek, mathematical, Cyrillic, kana, punctuation, currencies and other literal symbols. Exclude Huaer-specific executable macros.
- Bump the Wubi-only build to 0.3.5 (version code 10).

## 0.3.4 - 2026-11-20

- Make all 25 Z-layer letter chords editable in Settings. Outputs are saved locally, support single-line Unicode text, and appear in the live Z-layer hint.
- Add per-key and whole-layer resets. Keep the default layout, Z+Space, Z+Enter, and Z+Backspace behavior.
- Bump the Wubi-only build to 0.3.4 (version code 9).

## 0.3.3 - 2026-11-16

### Changed

- Replace the generic launcher icon with a distinct aubergine four-keycap icon for the Wubi-only release line.
- Keep the 0.3.2 input engine, settings, dictionary behavior, and key state machines unchanged.
- Application version increased to 0.3.3 (`versionCode` 8 so it can replace the archived 0.4.1 test build).

### Validation

- Confirm the source changes outside version metadata are limited to launcher icon resources and manifest icon references.

## 0.3.2 - 2026-11-16

### Fixed

- Remove the five-candidate lookup truncation that prevented paging and hid later `zzts` / `zzxx` symbols.
- Keep every exact-code candidate and allow the width-based pager to receive the complete result list.
- Remove two user-identified personal entries from the bundled Minimal dictionary.

### Changed

- Fill prefix suggestions up to 20 candidates while leaving exact candidates uncapped.
- Tighten candidate spacing slightly so more choices fit on the square screen without reducing row height.
- Application version increased to 0.3.2 (`versionCode` 5).

### Validation

- Verified all nine exact candidates for `zzts` and `zzxx` reach the width-based pager; the bundled dictionary's largest special-symbol group has nine candidates.
- Clean build, Android Lint, and 30 unit tests passed.

## 0.3.1 - 2026-11-14

### Added

- Show the next Wubi key beside each prefix candidate without committing the hint letter.

### Changed

- Limit each lookup to five candidates and reduce candidate spacing so all five fit more often.
- Application version increased to 0.3.1 (`versionCode` 4).

## 0.3.0 - 2026-11-14

### Fixed

- Always show the active Wubi code beside Chinese candidates.
- Fill the candidate list from longer codes sharing the typed prefix, while keeping exact matches first and removing duplicates.

### Changed

- Application version increased to 0.3.0 (`versionCode` 3).

## 0.2.0 - 2026-09-17

### Added

- Guarded X editing layer: A/C/V for select all, copy, and paste.
- X+J/L/K/I cursor movement with physical key repeat.
- Adjustable ordinary-letter, Z, and X timing controls plus an X-layer enable switch.
- X-layer candidate-strip hint and state-machine regression tests.

### Changed

- Application version increased to 0.2.0 (`versionCode` 2).
- Input timing is captured at key-down so settings cannot change an active press.

### Validation

- X layer requires an empty Wubi buffer and the configured pre-hold interval.
- Original Z number/symbol mappings remain unchanged, including Z+X → `(`.
- Clean build, Android Lint, and 24 unit tests passed; 0.2.0 installed on the connected Android 11 Q30 test device.

## 0.1.0 - 2026-09-16

### Added

- Offline physical-keyboard Wubi86 IME with Wubi and English modes.
- Original Z number/symbol layer, candidate paging, and single-dictionary management.
- Optional Minimal test dictionary and paged dictionary editor.

### Validation

- Gradle build, Android Lint, and unit tests passed.
- Android 11 Passport/Q30-class device completed basic installation and input smoke testing.
