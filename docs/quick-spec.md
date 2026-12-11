# Hong Kong 速成 (Quick) + English profile — behaviour spec

Spec version: **1.2.0** (app version 2.1). 1.2.0: letters show on key-down and turn capital while held.
This spec covers the 繁體中文（香港）profile only. Wubi, English, Japanese and Korean keep the rules in `PassportWubi86_Codex_Handoff.md`. The design record is `docs/research/05-implementation-plan.md`.

## 1. Model

- Letters compose **inline in the text field** as typed, with their case. The candidate row shows candidates only, numbered 1–9 per page.
- **Chinese is committed only by picking a candidate.** Space and Enter never convert.
- Candidates mix readings of the whole run with readings of its first part. Picking one that covers only the first part commits it and keeps the remaining letters composing.
- The hardware keys are A–Z, Space, Enter and Backspace. Everything else is touch.

## 2. Keys

`raw` is the letters being composed.

| Input | `raw` empty | `raw` not empty |
|---|---|---|
| Letter, short press | starts composing | appended |
| Letter, long press | starts composing; the letter turns capital in place once held for the long-press time | as for `raw` empty; the capital can only be read as English |
| Space | a space | commits `raw` as typed, then a space |
| Enter | the editor's Enter or action | commits `raw` as typed; no editor action |
| Backspace | undoes the last pick if it was the very last action, else deletes in the field | undoes the last pick if it was the very last action, else drops the last letter |
| Touch a candidate | — | commits it; letters it does not cover stay composing |
| Z + Q…O | types the key's Z output (digits 1–9 by default) | picks candidate 1–9 of the visible page, by key position even if the key's Z output was customised |
| Z + P | types the key's Z output (`0`) | next candidate page; wraps to the first |
| Z + another key | types its Z output | commits `raw`, then types it |
| Z + Space | switches 速 ⇄ EN | commits `raw`, then switches |
| Z + Enter | newline | commits `raw`, then newline |
| Z + Backspace | as Backspace | as Backspace |
| X layer | as in the handoff spec | not available: `x` is a letter |

Details:
- **Letter timing.** While letters compose inline, A–Y appear in lower case on key-down and the candidates update at once. If the key is still down when the long-press time (setting, 450 ms by default) passes, the letter turns capital in place and the candidates update again. The release adds nothing. If another key goes down first, the held letter keeps the case it shows, or becomes a capital if it was held past the long-press time. A cancelled key-up takes the letter away again; auto-repeat adds nothing. A pick, or the composition ending, while the key is held leaves the letter as it is; the release then adds nothing and does not count as an action, so Backspace can still undo the pick. Z appears on release, because Z + a key is the symbol layer; so does X, because at an empty `raw` it may become the X layer. Fields that do not compose, and English mode, type letters on release as before.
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
| Reduced (default) | Swallowed while anything is composing, while a hardware key is held, and for 250 ms after a key press or release. Otherwise the first arrow of a slide is swallowed and the rest reach the app. A slide ends after 250 ms without an arrow |
| As the device does | Every arrow reaches the app. In this profile it then ends the composition like any other key the keyboard does not handle |
| Off | Every arrow from the surface is swallowed |

Arrow keys from any other device, and the X layer's own arrows, are not affected.

## 4. Candidates

Order, with duplicates removed:
1. Readings of the whole run from the decoder.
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
| Sentence auto-capitalise (English card) | off | Applies to letters committed by Space, Enter or a symbol, and to a picked candidate that starts with English, when they are all lower case and start a sentence: start of text, new line, after `. ! ?` and a space, or straight after `。！？`. Typed capitals are never changed |

## 6. Learning

- Learned only from an explicit pick, and from letters committed with Space or Enter (two letters or more).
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
