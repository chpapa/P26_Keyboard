# 01 — Codebase integration map for the Quick (速成) / Traditional Chinese (HK) profile

Status: phase-1 research, read-only. Nothing in `app/` was changed.
Scope: where a continuous-Quick + mixed-English + learning profile plugs into the current code, what is missing, what conflicts, and provisional refactors. Everything under "Proposals" is provisional until the data, algorithm and interaction-design research is merged.

All paths are relative to `app/src/main/java/com/passport/wubi86/` unless they start with `app/` or `docs/`. Line numbers refer to commit `5fbf95b`.

---

## 0. Findings that shape the plan

1. **There is no engine abstraction.** `WubiEngine` is one concrete class with a `Mode` enum (`WUBI/ENGLISH/JAPANESE/KOREAN`) and `when (mode)` branches. Adding Quick means either another branch or introducing the interface first.
2. **The composition model is "one flat lowercase string -> one flat candidate list".** Nothing represents segments, a sentence-level conversion, a cursor inside the composition, or literal spaces/punctuation/uppercase inside the buffer.
3. **The composition is never shown in the editor.** No `setComposingText` call exists anywhere; the raw code is shown only in the candidate strip. `EditorBridge.commit` is `commitText` only (`EditorBridge.kt:14`).
4. **English is not a composing mode at all.** In `Mode.ENGLISH` each letter is committed immediately; suggestions, autocorrect and next-word work by reading the editor text around the cursor and replacing it in place. That is the opposite model from what `ofvdrf hello!` needs, where English letters must stay in the IME buffer until the decoder decides what they are.
5. **Candidates can only be chosen by touch.** Space takes the first item of the visible page; there is no key for paging, moving a highlight, or picking item N. For heavily colliding Quick codes on a physical-keyboard device this is the biggest interaction gap.
6. **All dictionary work is on the main thread, as text, at service start.** Fine for 277 KB of Wubi; not fine for a Quick table + phrase lexicon + language model.
7. **The project has zero runtime dependencies** (no AndroidX, no coroutines; `app/build.gradle.kts:38-40`, `gradle.properties:2`). A learning DB must use framework `android.database.sqlite` or a hand-rolled file unless the user accepts adding dependencies.
8. **`WubiImeService` holds most of the behaviour and has no tests.** Space, Enter, pick, capitalization and render orchestration live in the service (`WubiImeService.kt:223-361`), which JVM unit tests cannot reach.

---

## 1. Current architecture

### 1.1 Input profiles and language switching

| Concern | Where | Notes |
|---|---|---|
| Profile enum | `InputProfile.kt:7-20` | `CHINESE("zh-CN")`, `ENGLISH("en")`, `JAPANESE("ja")`, `KOREAN("ko")`. Each carries `tag`, `nativeName`, `mainMode: WubiEngine.Mode`, `dictionaries: List<DictionaryKind>`. |
| Profile = UI locale | `InputProfile.kt:22-26`, `SettingsActivity.kt:36-38`, `DictionaryEditorActivity.kt:24-26` | One setting drives both the input language and the UI language via `createConfigurationContext`. |
| Persistence | `InputPreferences.kt:9-14`, key `input_profile` (`:111`) | Stored as the tag string; unknown tag falls back to `CHINESE`. |
| Picker | `SettingsActivity.kt:126-134`, `:144-158` | Globe button in the header -> `AlertDialog` over `InputProfile.entries`, then `recreate()`. |
| Service reaction | `WubiImeService.kt:63-71` | On `KEY_PROFILE` change: cancel key state, clear English context, `engine.setMode(profile.mainMode)`, re-render. |
| Initial mode | `WubiImeService.kt:86-89` | `setMode(profile.mainMode)` at `onCreate`. Mode is not persisted across service restarts. |
| Z+Space toggle | `KeyInterpreter.kt:66` -> `Action.ToggleMode` -> `WubiImeService.kt:265-268` -> `InputProfile.nextMode` (`InputProfile.kt:28-29`) | Toggles `mainMode <-> ENGLISH`. Finishes the buffer first (`commitFinishedBuffer`). |
| Dead-ish code | `WubiEngine.kt:70` `toggleMode()` | Hard-codes WUBI<->ENGLISH; used only by `WubiEngineTest.kt:37,40`. |
| System subtype | `app/src/main/res/xml/method.xml:5-8` | A single `zh_CN` keyboard subtype. Profiles are internal, not IME subtypes. |
| Mode label | `WubiEngine.kt:9-10` | `五 / EN / あ / 한`, drawn in the 44 dp mode cell (`CandidateStripView.kt:95`). |

Exhaustive `when` sites that must learn about a new profile or mode: `SettingsActivity.kt:93-98` (guide string), `SettingsActivity.kt:137-142` (summary string), `WubiEngine.kt:85-89` (`reading`), `WubiEngine.kt:96-108` (`refreshCandidates`), `WubiImeService.kt:87` (mode -> dictionary kind, currently "Japanese else Korean"), `DictionaryKind.kt:12-15` and `:30-35`.

### 1.2 Key handling

`WubiImeService.onKeyDown/onKeyUp` (`WubiImeService.kt:181-221`) -> `KeyMapper.logicalKey` (`KeyMapper.kt:7-10`, currently identity) -> `KeyInterpreter` -> `List<Action>` -> `applyActions` (`WubiImeService.kt:223-278`).

`KeyInterpreter` (`KeyInterpreter.kt`) is a pure, well-tested state machine. It knows nothing about modes or engines; its only coupling to composition is the `compositionEmpty: Boolean` argument.

- Actions: `Letter(char, uppercase)`, `FnCharacter(text)`, `XCommand`, `ArmXHint`, `XHint`, `Space`, `Enter`, `Backspace`, `ToggleMode`, `LiteralNewline`, `FnHint` (`:13-25`).
- **Letters resolve on key-up, not key-down.** A–Y go to `pendingLetter` on down (`:124-128`) and emit `Letter(char, held >= longPressMs)` on up (`:188-193`). Rollover: the next key-down settles the previous letter as short (`:61`, `:216-221`).
- **Long-press capitals**: default 450 ms, range 300–800 (`InputPreferences.kt:101,105-106`). Z alone: 1000 ms (`:102`).
- **Z symbol layer**: Z down -> `PENDING` and shows the hint (`:104-112`). Any second key while Z is held -> `ACTIVE`: Space = `ToggleMode`, Enter = `LiteralNewline`, Del = `Backspace`, otherwise the mapped string (`:63-78`). Z alone on release emits letter `z`/`Z` (`:170-177`). Map: `FnMap.kt:6-16` (Q–P = 1–0, A–L and X–M = ASCII symbols). Outputs are user-customisable up to 16 code points per key (`FnMap.kt:18,27-29`, `InputPreferences.kt:65-76`), stored globally, not per profile (`InputPreferences.kt:84`).
- **X edit layer**: X down -> `PENDING` (`:114-122`). A second key enters the layer only if the layer is enabled AND `compositionEmpty` AND X has been held >= `xFnHoldMs` (250 ms default, 150–500) AND the key is one of A/C/V/J/L/K/I (`:87-102`, map `FnMap.kt:34-43`). Otherwise X is settled as a short `x` and the second key is processed normally. X alone on release emits `x`/`X` using the ordinary long-press threshold (`:179-186`). Direction keys auto-repeat (`:55`, `:211-214`).
- Space/Enter/Del outside the layers map to `Space/Enter/Backspace`; only Backspace repeats (`:130-141`, `:56`).
- **Anything else is not consumed** (`:142`): digits, physical punctuation, Shift/Alt/Sym, DPAD. `event.isShiftPressed` is read only to make Korean doubled consonants (`WubiImeService.kt:194,234`).
- The X hint text is a hard-coded Simplified Chinese constant, not a string resource (`FnMap.kt:45`).

`docs/device-keymap.md` still lists every physical key as "待测" (untested): no recorded evidence of which non-letter keys the P26 keyboard actually has or sends.

### 1.3 Engines

**`WubiEngine`** (`WubiEngine.kt`)
- Constructor takes two lambdas: `lookup: (String) -> List<WubiCandidate>` and `languageLookup: (Mode, String) -> List<String>` (`:3-6`).
- State: `mode`, `buffer: String`, `candidates: List<WubiCandidate>` (`:21-26`); snapshot `State(mode, buffer, candidates)` (`:15-19,28`).
- `letter(char, uppercase)` (`:32-37`): ENGLISH returns the character to commit; every other mode appends the lowercased char to `buffer` (Korean keeps case) and refreshes.
- `space(visiblePageFirst)` (`:52-61`): empty buffer -> `" "`; Korean -> reading + space; Japanese -> first candidate or kana; Wubi -> first candidate of the visible page, or **no-op when there are no candidates**.
- `rawBufferAndClear()` (`:39-42`): Enter path, commits the raw code.
- `finishBuffer(visiblePageFirst)` (`:44-50`): "end the composition" used before Fn characters, capitals, toggle and newline: first visible candidate, else raw buffer.
- `backspaceComposition()` (`:63-68`): drop the last letter.
- `refreshCandidates()` (`:91-109`): Wubi = `lookup(buffer)`; English = empty; Japanese/Korean = whole-reading dictionary lookup plus the reading itself.

**Wubi lookup** = `ParsedDictionary.candidates(code)` (`DictionaryParser.kt:12-35`): exact matches in file order, then up to 20 prefix completions (`PREFIX_RESULT_LIMIT`, `:38`) found by a **linear scan and sort of every entry on each keystroke** (`:23-25`), each tagged with `nextKey`, the next code letter, which the strip renders as a small hint (`CandidateStripView.kt:176-183`). No frequency data; order is file order.

**`PhoneticInput.kt`**: `Romaji.hiragana/katakana` (`:3-81`) and `Hangul.compose` (`:83-155`) are pure transliteration functions. Japanese conversion is whole-buffer dictionary lookup (`WubiEngine.kt:99-103`); there is no segmentation anywhere in the codebase.

**`EnglishDictionary`** (`EnglishDictionary.kt`)
- Built from the word list in frequency order: `rank: Map<String, Int>` and `byPrefix` grouped by the first two letters (`:6-7`). **Counts are not available**; the notice file says they were stripped (`app/src/main/assets/EnglishWords-NOTICE.txt`), so only rank order exists.
- `suggest(typed)` (`:9-24`): completions + adjacent swaps + one-edit corrections, max 6, case-matched.
- `autoCorrection(typed)` (`:26-37`): conservative; length 3–18, only when the word is unknown, has no completions, and exactly one swap/one-edit fix ranks under 10,000.
- `EnglishWord.atCursor` (`:92-101`) and `EnglishCursor` (`:109-127`): word-at-cursor extraction from editor text, `previousWord()`, `startsSentence()` (`:118-123`), `canStartQuickPeriod()`.
- Next-word: `EnglishNextWords.txt` is a tab-separated `prev -> up to 3 followers` map, loaded through `DictionaryKind.NEXT_WORD`; looked up in `WubiImeService.kt:349,354`.

**How English features are wired** (`WubiImeService.kt`)
- Gate: `usesEnglishTextFeatures(automatic)` = `hasTextInput && engine.mode == ENGLISH && editor.allowsEnglishTextFeatures(automatic)` (`:289-290`). **Every English feature is inert outside `Mode.ENGLISH`.**
- `render()` (`:339-361`) reads the editor (`editor.englishCursor()`), computes suggestions or next-word predictions, and substitutes them for the engine candidates in English mode.
- `pressSpace` (`:292-317`): quick-period (double space within 350 ms) and autocorrect-on-space (`replaceEnglishWord`), else `engine.space(...)`.
- `pickCandidate` (`:319-337`): English = replace the word at the cursor in the editor; other modes = `commit(candidate)` + clear composition.
- Auto-capitalize (`:229-230`): only in English mode, only when `EnglishCursor.startsSentence()` is true.

### 1.4 Candidate UI

- `CandidateStripView` (`CandidateStripView.kt`): one horizontal row, min height 48 dp: `[mode 44dp][‹ 40dp][scroll: buffer + candidates][› 40dp]` (`:49-57`).
- `update(state: WubiEngine.State)` (`:94-102`) is the only data entry point; it is typed to `WubiEngine.State` and `WubiCandidate(text, nextKey)` (`DictionaryParser.kt:3-6`).
- The raw buffer is a bold accent-coloured `TextView` placed before the candidates (`:33-40`, `:150-152`). Its measured width is **subtracted from the space available to candidates** (`:123-124`).
- `CandidatePager` (`CandidatePager.kt:16-42`): greedy width-based pagination; exposes `currentFirst` (`:12`), which the service uses as "what Space selects" (`WubiImeService.kt:281,298`).
- Selection callback is `(String) -> Unit` (`:45,66,156`): **only the text is passed**, with no index, segment or candidate identity.
- No highlight, no focus index, no keyboard paging. `‹ ›` are touch buttons (`:58-59`).
- Fn/X hints replace the row content while shown (`:139-149`).
- The mode cell opens the system IME picker when the system asks for a custom switcher (`WubiImeService.kt:137-147`, `CandidateStripView.kt:87-92`).

### 1.5 Commit path

`EditorBridge` (`EditorBridge.kt`): `commit` = `commitText(text, 1)` (`:14`); `allowsEnglishTextFeatures` (`:16-30`) rejects non-text classes, URI/email/password variations, and (for automatic features) `TYPE_TEXT_FLAG_NO_SUGGESTIONS`; `englishCursor` via `getSurroundingText` on API 31+ else before/after-cursor calls (`:32-48`); `replaceEnglishWord` / `replaceSpaceWithPeriod` via `replaceText` on API 34+ else select-and-commit in a batch edit (`:50-80`); `normalEnter` honours the editor action (`:98-105`); `normalBackspace` (`:107-113`); `performXCommand` (`:115-123`).

Service lifecycle: `onStartInput` and `onFinishInput` **clear the composition without committing it** (`WubiImeService.kt:109-120`, `:149-158`). `onUpdateSelection` re-renders in English mode and drops a phonetic composition if the cursor moved (`:165-179`); a Wubi composition is unaffected because it does not live in the editor.

### 1.6 Dictionaries

| Piece | Where | Behaviour |
|---|---|---|
| Kinds | `DictionaryKind.kt:5-10` | `WUBI, ENGLISH, NEXT_WORD, JAPANESE, KOREAN`: each = private file name, bundled asset, title string, format string. |
| Parsing | `DictionaryParser.kt:44-76` (Wubi), `DictionaryKind.kt:17-45` (others) | Text only. Wubi: `code,cand1,cand2`, code must match `[a-z]+`, special case `code,,` = ASCII comma. Any bad line fails the whole file with a line number. Wubi error messages are hard-coded Simplified Chinese (`DictionaryParser.kt:56,58,63`; also `DictionaryRepository.kt:59,70,87`). |
| In-memory form | `ParsedDictionary` (`DictionaryParser.kt:8-11`) | `LinkedHashMap<String, List<String>>` **plus the whole source text kept as a `String`**. |
| Repository | `DictionaryRepository.kt` | First run copies the asset into `filesDir` (`:23-32`); after that the private file is authoritative and **an APK upgrade never refreshes it**. `AtomicFile` writes (`:92-103`), strict UTF-8 decode (`:80-90`), import/export via SAF URIs (`:56-71`), change counter in the `dictionary_state` SharedPreferences (`:16-17,38,105-107`). |
| Service loading | `WubiImeService.kt:82-83` | Wubi dictionary is read, decoded and parsed **synchronously in `onCreate` on the main thread**. Other kinds load lazily on first use, also on the main thread (`:30-37`); `EnglishDictionary` is built on the first render that needs it (`:39-47`). |
| Hot reload | `WubiImeService.kt:363-371` | Each key-down compares the change counter and reloads if it moved. |
| Editor | `DictionaryEditorActivity.kt`, `PagedTextBuffer.kt` | Plain-text editor, 250 lines per page (`PagedTextBuffer.kt:5`); save re-validates the whole text. |
| Settings entry | `SettingsActivity.kt:85-89`, `:308-340` | One button per kind in `profile.dictionaries`; dialog with import / export / edit / reload. |

Bundled assets (`app/src/main/assets/`): `Minimal.txt` 277 KB, 23,656 code lines, about 25k candidates, codes of 1–5 letters, sourced from rime-wubi and rime-essay (LGPL-3.0) plus an Apache-2.0 character list (header lines 4–6); `EnglishWords.txt` 250 KB, 30,000 words; `EnglishNextWords.txt` 50 KB, 2,477 contexts; `Japanese.txt` and `Korean.txt` are starter lists of a few dozen lines; `EnglishWords-NOTICE.txt` documents the SymSpell origin.

### 1.7 Settings UI and preferences

- `SettingsActivity.kt` builds the whole screen in code (no XML layouts): cards for profile/theme (`:66-71`), test fields (`:72-76`), system (`:77-84`), dictionaries (`:85-89`), English (`:176-185`), keys (`:187-202`), reference (`:92-103`). Helpers `toggle` (`:374-382`), `timing` (`:204-225`), `card` (`:384-392`), `action` (`:399-409`).
- **The English card is shown for every profile** and its six switches are global: suggestions (default on), space after picked candidate, quick period, **sentence auto-capitalize (already exists, default off)**, next word, autocorrect (`InputPreferences.kt:23-45`).
- The password test field sets `IME_FLAG_NO_PERSONALIZED_LEARNING` (`SettingsActivity.kt:240`); that is the only mention of the flag in the codebase, and the IME itself never reads it.
- Storage today: two SharedPreferences files (`input_preferences`, `dictionary_state`) and text files in `filesDir`. No database.
- `app/src/main/AndroidManifest.xml:5` has `android:allowBackup="true"` with no backup rules, and no permissions are declared.

### 1.8 Localization

- `values/` is the default and is **Simplified Chinese** (`app/src/main/res/values/strings.xml`); `values-en`, `values-ja`, `values-ko` translate all 79 translatable strings. There is no Traditional Chinese resource directory.
- Per-profile strings: `profile_summary_*` (`:10-13`), `guide_*` (`:69-72`), `dict_*` and `dict_*_format` (`:45-54`).
- Not localized: `XFnMap.HINT` (`FnMap.kt:45`), parser/repository error messages (see 1.6), `InputProfile.nativeName` (intentionally native).
- READMEs exist in four languages (`README.md`, `docs/README.{en,ja,ko}.md`).

### 1.9 Tests

JVM unit tests only (`app/src/test/java/com/passport/wubi86/`), JUnit 4, `unitTests.isReturnDefaultValues = true` (`app/build.gradle.kts:35`). No instrumentation tests.

| File | Covers |
|---|---|
| `KeyInterpreterTest.kt` (14 tests) | Z/X timing, rollover, reverse release, repeat, config snapshot |
| `DictionaryParserTest.kt` (8) | Wubi format, prefix fill, limits; reads the bundled asset from `src/main/assets` |
| `EnglishDictionaryTest.kt` (4) | suggest, autocorrect, cursor contexts (includes English beside Chinese) |
| `LanguageInputTest.kt` (4) | Romaji, Hangul, engine commit rules for ja/ko, dictionary formats |
| `WubiEngineTest.kt` (3) | no four-code limit, Space uses the visible first, English passthrough |
| `CandidatePagerTest.kt` (4), `PagedTextBufferTest.kt` (2), `FnMapTest.kt` (3), `EditorBridgeTest.kt` (3) | pagination, editor paging, frozen maps, input-type gating |

Untested: everything in `WubiImeService` (action application, Space/Enter/pick semantics, render), `CandidateStripView`, `DictionaryRepository`, `SettingsActivity`.

---

## 2. Where a Quick/Traditional profile plugs in

### 2.1 Mechanical plug-in points (small, unavoidable)

| Change | File:line |
|---|---|
| New profile entry, e.g. `CHINESE_HK("zh-HK", "繁體中文（香港）", Mode.QUICK, [...])` | `InputProfile.kt:13-20` |
| New mode + label (e.g. `速`) | `WubiEngine.kt:9-13` |
| New dictionary kinds (Quick table; user phrases) | `DictionaryKind.kt:5-10`, parse branch `:12-15` |
| Profile summary + guide branches | `SettingsActivity.kt:93-98`, `:137-142` |
| New strings in 4 existing locales + a new `values-zh-rHK/` | `app/src/main/res/values*/strings.xml` |
| Fix mode -> kind mapping that assumes "Japanese else Korean" | `WubiImeService.kt:87` |
| New settings (mixed-mode capitalization, learning on/off, clear learned data) | `InputPreferences.kt`, `SettingsActivity.kt:176-185` |
| README x4, CHANGELOG, handoff spec version bump (the handoff requires a spec bump for rule changes: `docs/PassportWubi86_Codex_Handoff.md` section 15) | docs |

Locale resolution: `InputProfile.localized` uses `Locale.forLanguageTag(tag)`. With tag `zh-HK`, a `values-zh-rHK` directory matches; any missing string falls back to `values/`, which is Simplified Chinese, so the zh-HK translation must be complete.

### 2.2 Abstractions that exist vs. are missing

| Need | Exists today | Gap |
|---|---|---|
| Engine interface | No. `WubiEngine` + `Mode` enum + lambdas | Need an interface or a second engine class the service can swap by mode |
| Composition with segments | No. `buffer: String`, lowercase letters only (`WubiEngine.kt:34`) | Need segments (code span -> chosen text, alternatives, kind = Chinese/English/literal), and a place for spaces, punctuation and capitals inside the composition |
| Sentence conversion + per-segment alternatives in the strip | No. Flat `List<WubiCandidate>`, callback passes only a `String` (`CandidateStripView.kt:66,156`) | Need a richer strip model: a preview of the whole conversion, a focused segment, alternatives for it, and pick-by-identity |
| Preedit in the editor | No. Never calls `setComposingText` | Decide strip-only vs inline composing text (see 4.3) |
| Keyboard candidate selection | No. Touch only; Space = first of page | Need at least a "next alternative / pick N / move segment" key path |
| Frequency / weights | No. File order (Wubi), rank order without counts (English) | A decoder needs weights for characters, phrases and English words |
| Background / binary loading | No. Main-thread text parse; no executor in the app | Needed for any large lexicon or LM |
| Persistent learned data | No DB, no learning | Need storage + privacy gating |
| Privacy gating for learning | Partly. `EditorBridge.allowsEnglishTextFeatures` (`EditorBridge.kt:16-30`) knows password/URI/email variations | Does not read `IME_FLAG_NO_PERSONALIZED_LEARNING`; not applied to non-English modes at all |
| Testable input controller | No. Logic sits in `WubiImeService` | Extract so mixed-mode Space/Enter/pick rules can be unit-tested |
| Reusable as-is | `KeyInterpreter`, `KeyMapper`, `FnMap`, `CandidatePager`, `EditorBridge`, `DictionaryRepository` (for small user-editable text files), `EnglishDictionary` rank map (as an English lexicon), `PagedTextBuffer`, settings helpers | |

### 2.3 Direct answers to the three questions

- **Is there an engine interface?** No. The service owns exactly one `WubiEngine` (`WubiImeService.kt:19,86-89`) and special-cases `Mode.ENGLISH` and `isPhonetic` in at least eight places (`:172-173`, `:195-207`, `:229-242`, `:289-290`, `:321`, `:360`).
- **Does the composing buffer assume one code -> one candidate?** Yes. The whole buffer is one lookup key; picking any candidate commits it and clears the entire composition (`WubiImeService.kt:333-334`); `finishBuffer` commits one string for the whole buffer (`WubiEngine.kt:44-50`). The Wubi lookup also adds prefix completions with a `nextKey` hint, which assumes the buffer is a prefix of a single code. Typing `ofvdrf` today would be looked up as one six-letter code.
- **Can the strip show a sentence conversion plus per-segment alternatives?** Not as written. It renders `buffer` then a flat candidate list. The row and pager are reusable, but the data model (`WubiEngine.State`), the string-only callback, and the lack of any focused-segment or highlight concept all need to change. Width is also a constraint: the raw buffer eats candidate space (`CandidateStripView.kt:123-124`), so a 20-letter continuous buffer plus a sentence preview will not fit beside alternatives without a different layout policy.

---

## 3. Conflicts and risks specific to Quick + continuous + mixed English

### 3.1 `x` is a Quick letter and X is the edit layer
- Mid-composition there is no conflict: the layer requires `compositionEmpty` (`KeyInterpreter.kt:89`), and a non-empty buffer makes X an ordinary letter.
- Consequence for continuous input: **the X layer (select all / copy / paste / cursor keys) is unavailable for the entire time a sentence is being composed**, which is now much longer than a 1–4 letter Wubi code. Cursor movement inside the composition (to fix a segment) has no key path today; X+J/L would be the natural one, but that inverts the current "empty buffer only" rule and reintroduces the x-prefix ambiguity the 250 ms guard was designed to remove.
- At the start of a composition (empty buffer), `x` followed by one of A/C/V/J/L/K/I after a >= 250 ms hold triggers an edit command instead of a code. That risk exists today for Wubi and is accepted there. Whether it is worse for Quick depends on how many common characters have Quick codes `xa/xc/xv/xj/xl/xk/xi`; the data research should count them the way the handoff did for Wubi (section 5.2).
- English words inside the stream containing `x` (`next`, `text`, `fix`) are safe for the same reason once the buffer is non-empty, but `x`-initial English words typed at buffer start share the risk above.

### 3.2 `z`
- Z alone emits `z` only on release, and only if no other key was pressed while it was down (`KeyInterpreter.kt:170-177`). Fast rollover from `z` into the next letter turns that letter into a Z-layer symbol (`:63-78`). English words with `z` in a fast stream (`size`, `zoom`, `pizza`) are already fragile in English mode today; in a continuous mixed stream the damage is larger because **an accidental Z-layer symbol first commits the whole composition** (`WubiImeService.kt:244-247`).
- Standard Quick does not use Z as a radical for ordinary characters, so `z` is free as a prefix inside the Quick profile (punctuation codes, as the Wubi table does with `zm -> 。`, or a wildcard). Whether to use it is a design decision; the table research should confirm what the chosen Quick table does with `z`/`x`-prefixed codes.
- Z-layer outputs are global, not per profile (`InputPreferences.kt:65-84`). Default outputs are ASCII (`FnMap.kt:6-16`). A Hong Kong user will want full-width `，。？！「」` while in the Quick profile; today that would mean overwriting the shared map and losing ASCII punctuation in the English profile.

### 3.3 Space
- Today: Space = commit the first candidate of the visible page; **no-op** if there are no candidates (`WubiEngine.kt:58`); literal space only when the buffer is empty.
- New mode needs Space to be at least three things: confirm the conversion, separate Chinese from English, and be a literal space that survives into the output (`你好嗎 Hello!`). The buffer cannot hold a space today.
- Double-space-period (`WubiImeService.kt:302-304`) and autocorrect-on-space (`:306-308`) are tied to `Mode.ENGLISH` and to editor text; they will not fire in the Quick mode unless ported, and quick-period timing (350 ms between spaces) would collide with "Space confirms, Space again inserts a space".

### 3.4 Enter
- Today Enter with a non-empty buffer commits the **raw code** and clears (`WubiImeService.kt:259-261`), and never sends the editor action.
- In mixed mode this is a useful "I meant these letters as English" escape, but it conflicts with the common expectation that Enter confirms the conversion, and in chat apps a second Enter sends the message. Needs a decision. Z+Enter currently finishes the buffer with the first candidate and then inserts a newline (`:269-272`).

### 3.5 Long-press capitals
- A long-pressed letter in a composing mode **commits the current composition with its first candidate, then commits the capital** (`WubiImeService.kt:236-239`). With Wubi the composition is a few letters; with a continuous sentence, resting on a key for 450 ms silently finalises an unreviewed sentence.
- Mixed input wants the opposite: a capital should be able to enter the composition as a literal English letter (`iPhone`, `MTR`, `HK`), and arguably acts as a strong "this run is English" signal for the segmenter.
- Letters are resolved on key-up, so the decoder sees each letter slightly later than the press; this is existing behaviour and only matters for perceived latency.

### 3.6 English autocorrect, suggestions and next-word
- All of it is gated on `engine.mode == ENGLISH` (`WubiImeService.kt:289-290`) and operates on committed editor text, not on the buffer. In the Quick mode: no completion, no autocorrect, no next-word for the English part of a mixed stream.
- After a mixed commit, the in-place machinery could misfire if the user then toggles to English: `EnglishWord.atCursor` treats CJK as a word boundary (`EnglishDictionary.kt:103-105`, covered by `EnglishDictionaryTest.kt:25`), so that part is safe.
- **Auto-capitalize will not produce the example as written.** `EnglishCursor.startsSentence()` (`EnglishDictionary.kt:118-123`) returns true only at the start of text, after a newline, or after `. ! ?` + whitespace. After `你好嗎 ` it returns false, and full-width `。！？` are not recognised. So `ofvdrf hello!` -> `你好嗎 Hello!` needs a newly defined rule, not just a switch on the existing one. An existing switch named "句首自动大写" (`english_capitalize`) already exists and defaults to off; the new setting must be clearly distinct from it or replace it.
- `EnglishDictionary` has ranks but no counts, so English word cost for the decoder must be estimated from rank or the list must be regenerated with counts from the same SymSpell source.
- The 30,000-word English list contains many short tokens that are also valid Quick code sequences. Every 1–2 letter string is potentially a Quick code, so English-vs-Chinese ambiguity is the norm, not the exception. That is the algorithm research's problem, but it means the UI needs a cheap "no, this run is English / is Chinese" correction.

### 3.7 Privacy: learning, password fields, `IME_FLAG_NO_PERSONALIZED_LEARNING`
- The IME never reads `EditorInfo.imeOptions` for `IME_FLAG_NO_PERSONALIZED_LEARNING`; it is only set on the app's own test field (`SettingsActivity.kt:240`).
- **Composition is not disabled in password fields.** `hasTextInput` only excludes `TYPE_NULL` (`WubiImeService.kt:111-112`), and Wubi composes and shows candidates regardless of variation. Only the English features consult `allowsEnglishTextFeatures`. A continuous decoder that also learns must not run, display, or learn in password-type fields; today nothing enforces that.
- Needed gate for learning (new code): skip when the flag is set, when the variation is any password type (text or number class), and probably for URI/email/`NO_SUGGESTIONS` fields. `EditorBridge.allowsEnglishTextFeatures` is the natural place to generalise.
- `android:allowBackup="true"` with no rules (`AndroidManifest.xml:5`) means a learning database in app-private storage would be included in Android backup / device-transfer. That is a data-leaves-device path the "offline" positioning does not currently account for.
- The debug key log prints key codes, not text (`KeyMapper.kt:12-25`, debug builds only: `WubiImeService.kt:373-375`); any decoder debug logging must keep to that.

### 3.8 Startup and per-keystroke cost
- `onCreate` blocks on reading + strict-decoding + parsing the Wubi file (`WubiImeService.kt:82-83`). Each `ParsedDictionary` also retains the full source text. A Quick table, a phrase lexicon and an n-gram model loaded the same way would add a visible stall at IME start (worst on the Android 11 Passport) and a large heap footprint of boxed strings.
- The Wubi dictionary is loaded even when the active profile never uses it; a Quick profile would pay for both unless loading becomes profile-driven.
- First run copies each asset into `filesDir` (`DictionaryRepository.kt:26-30`), doubling storage for large data, and an upgraded APK never replaces the private copy. That policy suits small user-editable lists but is wrong for a shipped language model that should update with the app.
- Wubi prefix lookup is O(entries) per keystroke (`DictionaryParser.kt:23-25`). Acceptable at 23k entries; do not copy the pattern for the decoder.
- `render()` runs on every action batch on the main thread (`WubiImeService.kt:277`). A decoder invoked there must be incremental or bounded.
- No threading primitives exist in the app; there is a single main-thread `Handler` (`WubiImeService.kt:23`).

### 3.9 Storage for a user-learning DB
- Nothing reusable exists: SharedPreferences and whole-file `AtomicFile` rewrites only.
- No AndroidX (`gradle.properties:2`), so Room is unavailable without a dependency policy change. Framework `SQLiteDatabase` works on minSdk 23 with no dependency.
- The IME service and `SettingsActivity` run in the same process (no `android:process` in the manifest), so one connection or in-memory model can be shared, and "clear learned data" from Settings can reach the live service through the existing preference-listener pattern (`WubiImeService.kt:58-78`).
- The existing dictionary editor edits whole text files with full re-validation; it can serve a user phrase list but not a frequency database.

### 3.10 Other risks found while reading
- **Composition loss on focus change**: `onStartInput`/`onFinishInput` discard the buffer (`WubiImeService.kt:116,154`). Losing four letters is tolerable; losing a sentence is not.
- **Strip width**: on the 1440 px / 440 dpi Passport the scroll area is roughly 400 dp. A raw 20-letter buffer in 18 sp bold takes about half of it before any candidate is drawn (`CandidateStripView.kt:33-40,123-124`).
- **Unconsumed keys during composition**: for non-phonetic modes, a key the interpreter does not consume (digit, physical punctuation, DPAD) passes straight to the app while the buffer stays pending (`WubiImeService.kt:203-208`), so the character lands before the composition. Harmless for 2-letter codes, wrong for sentences. Which such keys the P26 has is unrecorded (`docs/device-keymap.md`).
- **Backspace** removes one letter from the end (`WubiEngine.kt:63-68`); there is no "undo last segment choice" or delete-at-cursor.
- **Candidate text identity**: the pick callback passes text only; two alternatives with the same text in different segments are indistinguishable.
- **Licensing**: current data is LGPL-3.0 (RIME) + Apache-2.0 + MIT-derived English lists, each documented in an asset header or notice. New data must be compatible and needs the same notice treatment; the repo has no top-level LICENSE file to anchor this (none tracked in git).
- **Frozen spec**: the handoff explicitly lists "自动学习、词频排序、联想补全、数字/字母选候选" as out of scope for V1 (section 13) and requires a spec version bump before changing Space/Enter/X rules (section 15). The feature contradicts several frozen rules by design, so the spec needs a new version, ideally scoped so Wubi behaviour stays frozen.

---

## 4. Candidate refactors (all provisional)

### 4.1 Engine interface

Option A — **`InputEngine` interface, one implementation per mode family** (recommended starting point).
Sketch: `onLetter(char, uppercase)`, `onSpace()`, `onEnter()`, `onBackspace()`, `onPick(candidateId)`, `finish()` (for Fn chars / toggle), `reset()`, each returning a small result (`commit: String?`, `handled: Boolean`), plus `val composition: CompositionState`. Wrap today's `WubiEngine` unchanged behind it for Wubi/Japanese/Korean/English; add `QuickEngine`.
- For: isolates the new work; Wubi behaviour and its tests stay frozen; the service loses its `isPhonetic`/`ENGLISH` special cases over time.
- Against: `WubiEngine.space(visiblePageFirst)` and `finishBuffer(visiblePageFirst)` depend on the UI's current page (`WubiEngine.kt:44,52`), so the "current selection" concept has to move into the engine or a shared composition state first.

Option B — add `Mode.QUICK` branches inside `WubiEngine`.
- For: smallest diff. Against: the buffer/candidate model cannot express segments, so the real logic would end up in the service; it deepens the existing `when` sprawl. Not recommended beyond a throwaway spike.

Companion refactor: extract an `InputSession`/controller from `WubiImeService.applyActions`, `pressSpace`, `pickCandidate`, `render` so Space/Enter/capital/pick rules are JVM-testable against a fake editor. This is the highest-value refactor regardless of engine choice, because the new behaviour is mostly policy at exactly this layer.

### 4.2 Composition model with segments

Replace `State(mode, buffer, candidates)` with something like:

```
CompositionState(
  mode, rawInput,                 // exactly what was typed, incl. spaces/capitals if allowed in-buffer
  segments: List<Segment>,        // span in rawInput, kind (HAN / ENGLISH / LITERAL), chosen text, locked?
  focus: Int,                     // segment whose alternatives are shown
  alternatives: List<Candidate>,  // for the focused segment (or whole-sentence options)
  preview: String                 // concatenated conversion
)
Candidate(id, text, hint?)        // id replaces text-only picking; hint keeps Wubi's nextKey
```

- Wubi maps onto it trivially (one segment, alternatives = today's list), so `CandidateStripView` needs only one data type.
- Open design axis for the algorithm/UX research: does picking a candidate commit a prefix immediately (classic phrase-IME behaviour, simplest, keeps buffer short) or lock the segment and keep composing? The first needs far less UI.
- Tradeoff: the richer the in-buffer model (spaces, capitals, punctuation inside the composition), the more `KeyInterpreter` actions must be re-routed. `FnCharacter` currently always finishes the buffer first (`WubiImeService.kt:244-247`), and that is the simplest rule to keep: **punctuation terminates and commits the sentence**, which already yields `…Hello!` without putting `!` in the buffer.

### 4.3 Where the preedit is displayed

- Strip-only (today's model): no editor compatibility risk, X layer and selection logic unchanged; but the strip must show raw input + preview + alternatives in about 400 dp.
- Inline composing text (`setComposingText` for the preview, strip for alternatives): frees the strip, matches what users of phrase IMEs expect; costs new `EditorBridge` methods, `onUpdateSelection` handling (the Japanese/Korean cursor-moved logic at `WubiImeService.kt:173-177` shows the shape), `finishComposingText` on focus loss (which also fixes the composition-loss risk in 3.10), and per-app quirks to test on both devices.
- Hybrid: inline preview, strip shows `raw code of focused segment + its alternatives`.
Recommendation deferred to the prior-art research; the codebase supports either, with inline costing roughly one extra work item in `EditorBridge` + service.

### 4.4 Candidate selection from the keyboard

Needed in some form. Options that fit the existing interpreter:
- Z+Q…P are digits 1–0 (`FnMap.kt:7-10`). While a composition is active, route them to "pick candidate N" instead of "finish buffer, then type digit". Familiar to Chinese IME users; contradicts the frozen "Fn 数字不选候选" rule, so scope it to the Quick profile and number the visible candidates.
- Repurpose the X layer during composition (X+J/L = previous/next segment or alternative, X+I/K = page). Requires relaxing `compositionEmpty` for a profile-specific map and accepting the x-prefix ambiguity inside a composition, where `x` is a live code letter; riskier than the Z option.
- Space cycles/accepts, with a separate key to confirm. Cheap, but slow with heavy collisions.
`KeyInterpreter` would need either a second "composition-active" map or a new action type; its structure (pure function of key + time + flags) accommodates this cleanly and stays unit-testable.

### 4.5 Dictionary / model loading

- Keep the existing text + `DictionaryRepository` pipeline for **small user-editable lists** (user phrases, maybe a Quick override table), where import/export/edit is a feature.
- Ship the **base Quick table, lexicon and LM as read-only binary assets**, built at build time by a Gradle task or a checked-in script from the licensed text sources, and loaded off the main thread (memory-mapped where possible; assets must be stored uncompressed to map them, otherwise copy once to `filesDir`/`noBackupFilesDir` keyed by `versionCode` so upgrades refresh them).
- Make loading profile-driven so Wubi is not parsed when the Quick profile is active and vice versa; the engine must have a defined "not ready yet" behaviour (pass letters through, or show the raw buffer) for the first moments after service start.
- Tradeoffs: a binary format adds a build step and a format to maintain, and loses "edit the dictionary in the app" for the base data; staying with text keeps the tooling trivial but caps data size and hurts cold start on the old device. A middle path is a text table parsed on a background thread into compact arrays, viable if the algorithm research lands on a small model.
- Add one background executor to the service; none exists today.

### 4.6 Learning store

- Framework SQLite in app-private storage (no new dependency), or an append-only log compacted into a small map on start. Choice depends on the learning design (unigram boosts vs. phrase creation vs. bigram context).
- Gate writes through a single `LearningPolicy` built from `EditorInfo` (flag, password variations, input class) plus a user switch; add "clear learned data" and ideally export.
- Exclude the store from backup (`noBackupFilesDir` or backup rules) or ask the user (see questions).
- Tradeoff: SQLite gives atomicity and easy pruning but puts I/O near the typing path, so writes must be batched off the main thread.

### 4.7 Settings and strings

- New keys in `InputPreferences`: mixed-mode English capitalization (with a defined rule, see question 3), learning enabled, possibly "Space behaviour" and "candidate pick keys" if the UX research wants them configurable.
- The English card is global and shown for all profiles (`SettingsActivity.kt:90`); a Quick card should be shown only for the new profile, following the per-profile `when` pattern.
- Consider making Z-layer customisation per profile, or adding a full-width punctuation variant for the Quick profile (3.2).
- Add `values-zh-rHK/strings.xml` (complete, since fallback is Simplified), move `XFnMap.HINT` and the hard-coded parser/repository messages into resources, add a `docs/README.zh-HK.md` if READMEs stay per-language.
- `method.xml` could gain a `zh_HK` subtype, but profiles are deliberately internal today; adding a subtype without wiring `onCurrentInputMethodSubtypeChanged` would only add a confusing system entry. Leave as is unless the user wants system-level language switching.

### 4.8 Suggested sequencing (provisional)

1. Extract the session/controller from the service and add tests that pin today's Wubi/English/ja/ko behaviour.
2. Introduce the engine interface and `CompositionState`; port the strip to it with no behaviour change.
3. Add profile, mode, strings, and a single-code Quick lookup using the existing pipeline (gives a usable non-continuous Quick early and validates the table).
4. Add the continuous decoder, mixed English, keyboard selection, then learning and its privacy gate.
5. Binary/background loading when data size requires it (may need to move before 4).

---

## 5. Open questions for the user

**Interaction**
1. **Space**: in `ofvdrf hello!`, is the space typed *inside* one composition (the IME keeps composing across it and decides later), or does Space confirm `你好嗎` and a following space/English word starts fresh? The answer determines whether the buffer must hold spaces.
2. **Enter** during composition: keep "commit the raw letters" (handy for English), or make it "confirm the conversion"? What should Z+Enter do?
3. **Auto-capitalize rule**: `Hello` after `你好嗎 ` is not a sentence start under the current rule. Which rule is intended: first English word in the message; first English word after Chinese text; after `。！？.!?`; or every English run? Should it replace or sit beside the existing "句首自动大写" switch?
4. **Choosing a non-first candidate without touching the screen**: is touch acceptable, or should keys do it (Z+number row to pick N, or X+J/L/I/K to move between segments/pages while composing)? The X option means the edit layer changes meaning during composition.
5. **Long-press capital mid-composition**: add the capital to the composition as English (`iPhone`, `MTR`), or keep "commit everything, then type the capital"?
6. **Punctuation in the Quick profile**: should Z-layer symbols become full-width (`，。？！`) in this profile, stay ASCII, or be separately customisable per profile? Should `z`-prefixed codes produce punctuation as in the Wubi table?
7. **Preedit location**: is it acceptable for the in-progress conversion to appear underlined in the text field (standard phrase-IME behaviour), or must everything stay in the one-line strip as today?
8. **Z+Space** in the new profile: keep it as the switch to pure English mode (useful for passwords/URLs), given that mixed mode already handles English?
9. Should **English completion / autocorrect / next-word** work for English typed inside the mixed stream, or is plain recognition of English words enough for this round?

**Scope and product**
10. Is the new profile **one combined "UI language + input method" entry** like the others (UI switches to Traditional Chinese), and should Simplified-UI users be able to use Quick, or Traditional-UI users Wubi? Today UI language and input method cannot be chosen separately.
11. Should a **non-continuous Quick** (classic: one code, pick a character) remain available as a setting or fallback?
12. Is the frozen V1 spec (`docs/PassportWubi86_Codex_Handoff.md`) still authoritative for Wubi, with the new behaviour specified separately for the Quick profile only?

**Learning and privacy**
13. What may be learned: candidate choice frequency only, or also new phrases and context? Is a visible "clear learned data" control enough, or is export/import wanted?
14. Should learned data be **excluded from Android backup/device transfer** (the app currently allows backup of everything)?
15. Confirm learning is off in password fields and any field that sets the no-personalized-learning flag; should composition itself also be bypassed in password fields (it is not today, even for Wubi)?

**Engineering constraints**
16. Is adding dependencies acceptable (AndroidX/Room, coroutines), or should the app stay dependency-free with framework SQLite and plain threads?
17. Rough budget for **APK size and memory** for the Quick table + lexicon + language model (the whole asset set is about 0.6 MB today)?
18. Must the base Quick data remain **user-editable in the app** like the Wubi table, or is a read-only shipped model plus an editable user phrase list acceptable?
19. Which **non-letter physical keys** does the P26 keyboard actually send (Shift, Alt/Sym, digits, punctuation)? `docs/device-keymap.md` has no recorded values, and the design for selection keys and in-stream punctuation depends on it.
20. Is a cold-start delay tolerable on the Android 11 Passport smoke-test device, or does it need the same responsiveness as the G99?
