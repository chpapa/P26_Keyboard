# Hong Kong 速成 (Quick) + English profile — behaviour spec

Spec version: **1.4.0** (app version 2.1). 1.4.0: Space picks the first candidate from four letters; known English words rank first; auto-capitalise shows while composing. 1.3.0: the on-screen button row, Shift and the symbol panel (section 8). 1.2.0: letters show on key-down and turn capital while held.
This spec covers the 繁體中文（香港）profile only. Wubi, English, Japanese and Korean keep the rules in `PassportWubi86_Codex_Handoff.md`. The design record is `docs/research/05-implementation-plan.md`.

## 1. Model

- Letters compose **inline in the text field** as typed, with their case. The candidate row shows candidates only, numbered 1–9 per page. It appears when letters start composing or there is a candidate or a hint to show, and then stays until another text box gets the input.
- **Chinese is committed by picking a candidate**, by touch, with Z + Q…O, or with Space for the first one once four letters or more are composing. Enter never converts.
- Candidates mix readings of the whole run with readings of its first part. Picking one that covers only the first part commits it and keeps the remaining letters composing.
- The hardware keys are A–Z, Space, Enter and Backspace. Everything else is touch: the button row and the symbol panel of section 8.

## 2. Keys

`raw` is the letters being composed.

| Input | `raw` empty | `raw` not empty |
|---|---|---|
| Letter, short press | starts composing | appended |
| Letter, long press | starts composing; the letter turns capital in place once held for the long-press time | as for `raw` empty; the capital can only be read as English |
| Space | a space | with 4 letters or more, picks the first candidate; letters it does not cover stay composing. If it ends in a Latin letter and covers all of `raw`, a space follows. With fewer than 4 letters, no candidate, or a first candidate that is `raw` exactly as typed, commits `raw`, then a space |
| Enter | the editor's Enter or action | commits `raw` as typed; no editor action |
| Backspace | undoes the last pick if it was the very last action, else deletes in the field | undoes the last pick if it was the very last action, else drops the last letter |
| Touch a candidate | — | commits it; letters it does not cover stay composing |
| Z + Q…O | types the key's Z output (digits 1–9 by default) | picks candidate 1–9 of the visible page, by key position even if the key's Z output was customised |
| Z + P | types the key's Z output (`0`) | next candidate page; wraps to the first. Also in Wubi, Japanese and Korean while letters with candidates are composing; not for English suggestions |
| Z + another key | types its Z output | commits `raw`, then types it |
| Z + Space | switches 速 ⇄ EN | commits `raw`, then switches |
| Z + Enter | newline | commits `raw`, then newline |
| Z + Backspace | as Backspace | previous candidate page while candidates show, wrapping to the last; otherwise as Backspace. Also in Wubi, Japanese and Korean |
| X layer | as in the handoff spec | not available: `x` is a letter |

Details:
- **Letter timing.** While letters compose inline, A–Y appear in lower case on key-down and the candidates update at once. If the key is still down when the long-press time (setting, 450 ms by default) passes, the letter turns capital in place and the candidates update again. The release adds nothing. If another key goes down first, the held letter keeps the case it shows, or becomes a capital if it was held past the long-press time. A cancelled key-up takes the letter away again; auto-repeat adds nothing. A pick, or the composition ending, while the key is held leaves the letter as it is; the release then adds nothing and does not count as an action, so Backspace can still undo the pick. Z appears on release, because Z + a key is the symbol layer; so does X, because at an empty `raw` it may become the X layer. Fields that do not compose, and English mode, type letters on release as before.
- **Space and Undo.** Backspace straight after Space undoes the pick as after a touch. After a pick that also added a space, Backspace deletes that space instead.
- Z + Q…O with candidates showing but none at that position does nothing. With no candidates at all (for example while the data is loading), the chord commits `raw` and types the digit.
- **Undo** is valid only for the action straight after a pick. Backspace then removes the committed text and restores the letters, including the letters still composing after a prefix pick. If the text before the cursor is no longer what was committed, Backspace is an ordinary Backspace.
- English mode (after Z + Space) is the English mode of the other profiles, unchanged.
- At most the first 48 letters of a run are decoded. Longer runs keep composing and keep offering readings of their first part.

## 3. Composition and the editor

- Focus loss, a profile change, or a key the keyboard does not handle leaves the letters in the field as plain text.
- Moving the cursor away from the end of the composing text ends the composition the same way.
- Selection reports from the app can arrive late. A report is treated as the keyboard's own edit when it matches, in order, a position the keyboard put the cursor at.

| Field | Composing and candidates | Learning |
|---|---|---|
| Password (text or number) | off: letters are typed directly | off |
| URL, email address, number, phone, date | off | off |
| `IME_FLAG_NO_PERSONALIZED_LEARNING` or `TYPE_TEXT_FLAG_NO_SUGGESTIONS` | on | off (learned data is still read) |
| Ordinary text | on | on, if the setting is on |

### Slides on the keyboard surface

The P26 sends a slide on its touch-sensitive keyboard as arrow keys from a separate input device (`touch_kbd`). The "Keyboard swipe" setting applies in every profile:

| Value | Rule |
|---|---|
| Reduced (default) | Ignored while anything is composing, while a hardware key is held, and for 250 ms after a key press or release; such an arrow also starts the slide over. Otherwise the first arrow of a slide is held back: a lone arrow does nothing, and once a second arrow in the same direction comes, both move the cursor, then each further arrow. The keyboard sends these arrows to the app itself. A slide ends after 250 ms without an arrow or at an arrow in another direction |
| As the device does | Every arrow reaches the app. In this profile it then ends the composition like any other key the keyboard does not handle |
| Off | Every arrow from the surface is swallowed |

A slide **down** never moves the cursor: it opens the symbol panel, or closes it if open, once per slide, like the `@123` key. It does this while letters are composing too, and settles them first as `@123` does. It follows the setting: in Reduced it needs two arrows and is ignored right after a key; in "As the device does" its first arrow toggles the panel; Off ignores it. X + K still moves the cursor down.

A slide **left** never moves the cursor: it deletes, once per slide. While letters are composing it drops them, as if never typed. Otherwise it deletes the selection if there is one, or else the spaces before the cursor and one word: a run of letters and digits (with ' ’ _ inside it). Chinese and Japanese have no spaces between words, so there, as for punctuation, a line break or an emoji, it deletes one character. At most 64 characters go at a time. It follows the setting like the slide down. X + J still moves the cursor left, and Shift + slide left selects.

**Shift + slide selects text.** While a finger stays on the on-screen Shift, or while Shift is on (one tap or locked), a slide left, right or up extends the selection instead of moving the cursor: the keyboard sends a Shift key-down, the arrow with Shift in its meta state, then a Shift key-up, as a hardware keyboard does. Ordinary Android text fields (Telegram) select only after the Shift key-down; web editors (Obsidian) read the arrow's meta state. It follows the setting like a plain slide (in "As the device does" every arrow counts, Off ignores it) and is ignored while letters are composing. Lifting Shift after it selected text leaves Shift as it was. A one-tap Shift that selected text stays on for more selecting, and the next letter is typed over the selection without being made a capital; a locked Shift stays locked.

Arrow keys from any other device, and the X layer's own arrows, are not affected.

## 4. Candidates

Order, with duplicates removed:
1. Readings of the whole run from the decoder. A reading that is one known English word comes first when it is close to the best: a shipped word of three letters or more at no more than the best cost, or any word the user committed as English before (by Space, Enter or a pick) within 4 nats of the best. Two-letter shipped words are not favoured: they are mostly the codes of common characters (`he` 後, `do` 來). A reading that only repeats the letters as typed and is not a known word ranks a little lower than its cost says, as Enter commits it anyway.
2. Readings of shorter first parts, longest first, and dictionary words that start the run.
3. An English word at the start of the run.
4. Every character of the first two-letter code, then of the first one-letter code. This paged tail makes every character reachable.

If the user picked a text for exactly the same letters before, that text comes first. Candidates the device font cannot draw are left out.

## 5. Settings

| Setting | Default | Rule |
|---|---|---|
| Code version | Cangjie 3 | Cangjie 3 or Cangjie 5 codes for the 速成 table |
| Add a space between Chinese and English | off | A space between a Han character and a Latin letter or digit at a commit and inside a mixed candidate, unless one is there |
| Full-width punctuation after Chinese | off | Default Z outputs `, . ? ! : ; ( )` become `，。？！：；（）` when the character before the cursor is Han or full-width punctuation. Customised Z outputs are never changed |
| Learn from my picks | on | Section 6. Off also stops reading learned data |
| Clear learned data | — | Deletes everything learned, after a confirmation |
| Sentence auto-capitalise (English card) | off | The capital shows on the first letter as soon as it is typed, while the letters compose; candidates are still read from the letters as typed, so Chinese stays reachable. Applies to letters committed by Space, Enter or a symbol, and to a picked candidate that starts with English, when they are all lower case and start a sentence: start of text, new line, after `. ! ?` and a space, or straight after `。！？`. Typed capitals are never changed |

## 6. Learning

- Learned only from a pick (by touch, Z + Q…O or Space), and from letters committed as typed with Space or Enter (two letters or more).
- A pick is applied once Backspace can no longer undo it.
- Stored: (letters, text) counts and (previous text, text) counts, each with a day stamp. No sentences, no app names, no times.
- Counts halve every 90 days (letters → text) and 45 days (pairs). At most 20,000 and 40,000 rows are kept.
- Only corrections are learned: a pick teaches something where it differs from the reading the decoder itself ranked first. Picking what was already first changes nothing, so ordinary typing does not tilt other sentences.
- Evidence counts mostly in its context (after the same previous word) and only slightly elsewhere.
- A pick that covers all the letters being composed, and was not the decoder's first reading, is shown first the next time exactly those letters are typed. A pick of only the first part of a longer run does not do this.
- An English word that is not in the shipped list is offered from its second use, with the capitals it was typed with.
- The data is a SQLite file in the app's no-backup storage: it is not included in Android backup or device transfer.

## 7. Data

`quick.bin` is compiled at build time by `:dictgen` from the text files in `data/quick/`. Sources and licences are in `data/quick/NOTICE.md`, shipped as `assets/QuickData-NOTICE.txt`.

## 8. Button row, Shift, symbol panel and emoji pane

The candidate row has no paging arrows: the candidates fill it, and Z + P / Z + Backspace turn the pages.

These rules apply in every profile, on the P26 (see §9 for the Titan 2 Elite). The view, top to bottom: the candidate row (from the first time there is something to show until another text box gets the input), the symbol panel or the emoji pane (only while open, never both) and the button row (always): Shift, the emoji key, `, ' : ! ? .` and `@123`.

| Touch | Rule |
|---|---|
| Emoji key | Opens the emoji pane and closes the symbol panel; nothing is committed. While the pane is open the key shows a down arrow and closes it. Its corner shows the mode label (五 / 速 / EN) |
| Long press on the emoji key | Opens the system input method picker, when the system asks the keyboard to show its own switcher |
| An emoji | Typed as a punctuation key is: what is composing is committed, then the emoji. It moves to the front of the recent tab the next time the pane opens |
| `, ' : ! ? .` | Commits what is composing as a Z-layer symbol does (`raw` as typed in 速成; the first candidate of the visible page in Wubi; the reading in Japanese and Korean), then the character. Always the plain ASCII character: never full-width, and no auto-space |
| Long press on `,` | The same as Z + Space |
| Shift | One tap: the next letter is a capital, then Shift is off. A second tap within 300 ms: capitals are locked until Shift is tapped again |
| `@123` | Commits what is composing as above, closes the emoji pane, then opens the symbol panel on page 1. While the panel is open the key shows a down arrow and closes the panel; it does not hide the keyboard |
| Page toggle | Switches between the two pages of the panel |
| A panel key | Types its symbol. The panel's Space key is the same as the hardware Space |

- **Shift.** A shifted letter is treated exactly as a letter made capital by a long press: in 速成 it composes as a capital and can only be read as English; in Wubi it commits what is composing and types the capital; in English it types the capital. With previews on, the letter is shown as a capital on key-down. A one-shot Shift is used up by one letter, including Z and X, and dropped when the field is left; a lock stays. Z-layer symbols and panel symbols neither change with Shift nor use it up.
- **Panel and hardware keys.** While the panel is open, a hardware letter types the symbol shown on its key on the current page, exactly as touching it would. The Z layer, the X layer and long press do not apply: Z is `*` (page 1) or `¥` (page 2). Auto-repeat types nothing more. Key-down and key-up are both consumed. Space, Enter and Backspace keep their meaning. A letter key already down when the panel opens is settled first: in 速成 the letter it shows is committed with `raw`; elsewhere a letter that only appears on release is dropped.
- The panel stays open until its key is tapped again. It closes, back on page 1, when input in the field finishes or the keyboard view is hidden.
- **Undo.** A punctuation key or a panel symbol is an action: Backspace after it no longer undoes a pick.
- Panel symbols are typed as shown: never full-width and no auto-space.

Page 1:

| Q `0` | W `1` | E `2` | R `3` | T `(` | Y `)` | U `_` | I `-` | O `+` | P `=` |
|---|---|---|---|---|---|---|---|---|---|
| A `#` | S `4` | D `5` | F `6` | G `/` | H `:` | J `;` | K `'` | L `"` | page |
| Z `*` | X `7` | C `8` | V `9` | Space | B `@` | N `&` | M `$` | | page |

Page 2:

| Q `~` | W `` ` `` | E `[` | R `]` | T `{` | Y `}` | U `<` | I `>` | O `^` | P `%` |
|---|---|---|---|---|---|---|---|---|---|
| A `_` | S `÷` | D `±` | F `•` | G `\` | H `\|` | J `¤` | K `«` | L `»` | page |
| Z `¥` | X `€` | C `£` | V `$` | Space | B `¡` | N `¿` | M `.` | | page |

## 9. Titan 2 Elite mode

Settings → Device chooses P26 or Titan 2 Elite. The first time it is read it is guessed from the phone model (`Titan_2` → Titan) and saved; it is never shown on the keyboard. Key events are recorded in `docs/device-keymap.md`.

- **No button row.** The bar is only the candidate row, plus the symbol panel or emoji pane while open. There is no mode label; Z + Space still switches modes.
- **Sym** opens the symbol panel, committing what is composing as `@123` does, and closes it again. **Fn** (scan 251, a vendor key code) opens the emoji pane in place of the panel, and closes it again. Their key-down and key-up are consumed; with no text box they go to the system. Shift + Sym cannot be used: the system swallows Sym while Shift is held.
- **The panel has two pages**, no letter page. Hardware letters type its symbols as on the P26.
- **Shift.** Held, it makes letters capitals, exactly as a long press does (in 速成 a capital can only be read as English). Tapped and released with no key in between, it makes only the next letter a capital; a second tap cancels it. The right Shift reaches Android as Ctrl; the keyboard treats it as Shift and consumes it, so apps never see a Ctrl shortcut.
- **Alt.** Held, or tapped once before the key, Alt + a key types the symbol printed on it (from the device's key map, e.g. Alt + A → `*`), after committing what is composing, also while the panel is open. A tapped Alt applies to the next key only. Keys with no Alt symbol behave as usual.
- **The P26 surface rules are off**: the Titan's keyboard surface sends nothing to the keyboard.
