# 05 — Implementation plan: Hong Kong 速成 (Quick) + English profile

Status: final, approved by the user 2026-12-11 (all open questions resolved, section 7). Planning only; no source code was changed.
Inputs: `01-codebase-integration.md` (code map), `02-data-sources.md` (data and licences), `03-algorithm-and-db.md` (decoder, format, learning), `04-prior-art-ux.md` (prior art), and the user's decisions after testing OmuType on the P26.
Where this plan and reports 01–04 or `docs/PassportWubi86_Codex_Handoff.md` disagree, this plan wins: the user's decisions override them.

Paths are relative to `app/src/main/java/com/passport/wubi86/` unless they start with `app/`, `data/`, `tools/` or `docs/`.

---

## 1. Decisions

### 1.1 Interaction (OmuType model)

| Topic | Decision |
|---|---|
| Composition | Letters compose **inline in the text field** as raw letters (composing text). The candidate row no longer needs to show the raw buffer in this profile. |
| Space | Commits the **raw letters as English**, then a space. Never converts. With an empty buffer: a plain space. |
| Enter | Commits the **raw letters as English**. Never converts. With an empty buffer: the normal editor Enter. |
| Chinese | Committed **only by explicitly selecting a candidate**. |
| Candidate row | Mixes whole-run readings and prefix readings. `ofvdrfhello` → 1 = `你好嗎hello`, 2 = `你好嗎`, then shorter prefixes and single characters. |
| Prefix commit | Picking a candidate that covers only the first part commits it and keeps the remaining codes composing (pick 你 from `ofvdrf` → `vdrf` remains, row re-decodes). |
| Selection | Touch on the row, plus **Z + number** for candidates 1–9 of the visible page, using the existing Z-layer digit positions (Q…O). |
| Capitals | A capital letter (long press) **forces English for that token** and stays in the composition; it no longer commits the buffer in this profile. Typed case is never changed. |
| Backspace | While composing: deletes the last letter. **Immediately after a candidate pick: undoes the pick** and restores the codes. Otherwise: normal backspace. |
| X edit layer | Unchanged: only with an empty buffer. |
| Not used | No Space-hold gesture, no typo tolerance, no fixed-order (跟 Windows) mode, no segment-focus or correction mode. |
| Hardware | The P26 keys are A–Z, Space, Enter, Backspace only. Everything else is touch. |

Consequences worth stating once:
- The decoder **never decides the language on commit**. It only ranks candidates. A wrong ranking costs one different pick, not a wrong commit.
- The brief's `你好嗎 Hello!` is produced as: type `ofvdrf`, pick 你好嗎, Space, type `hello`, then Z+B. The `!` commits the raw letters first. With auto-capitalise on, `hello` stays lower case there: capitalisation applies only at a real sentence start (decided, section 7).

### 1.2 Settings

| Setting | Default | Notes |
|---|---|---|
| English auto-capitalise | existing switch, off | One switch for English mode and for English committed from the Quick profile. |
| Auto-space between Chinese and English | **off** | Decided. |
| Full-width punctuation after Chinese | **off** | Decided. |
| Quick variant | **Cangjie 3** | Alternative: Cangjie 5. |
| Learning | **on** | With a switch and a "clear learned data" action. Candidate order follows learning. |

### 1.3 Scope, data, licences

- One new profile: Hong Kong Traditional (HKSCS coverage), 速成 + English. No Cangjie input. No Traditional output for Wubi.
- Learning is allowed; this overrides handoff section 13 for the new profile. Wubi behaviour stays frozen.
- LGPL, CC BY, CC BY-SA and ODbL data are acceptable. Attribution notices are kept per asset.
- APK growth of about 3 MB is acceptable.
- Learning respects password fields and `IME_FLAG_NO_PERSONALIZED_LEARNING`; learned data is kept out of Android backup.
- The repository has no LICENSE file (section 3.6).

---

## 2. Architecture changes

### 2.1 Target shape

```
WubiImeService          Android lifecycle only: key events in, view, threads
  └─ InputSession       pure Kotlin; all key semantics; JVM-tested          (new)
       ├─ KeyInterpreter      unchanged except one action field
       ├─ EditorPort          interface; EditorBridge implements it          (new interface)
       ├─ LegacyBehavior      today's Wubi / English / ja / ko rules, moved  (moved code)
       └─ QuickBehavior       the OmuType rules in section 1.1               (new)
            ├─ QuickDecoder + StaticModel       :quickcore module            (new)
            ├─ UserModel (in-memory) + store    learning                      (new)
            └─ TextPolicies   auto-cap, auto-space, full-width punctuation   (new)
CandidateStripView      renders StripState; reports the picked index
```

### 2.2 New Gradle modules

| Module | Type | Contents | Why |
|---|---|---|---|
| `:quickcore` | Kotlin JVM library, no Android imports | `StaticModel` (binary reader), `QuickDecoder`, `Candidate`, `UserModel`, learning arithmetic, `TextPolicies` | The app and the data tool must share one reader; a JVM module makes "no Android in the engine" a compile-time fact and lets the benchmark run without the Android plugin. |
| `:dictgen` | Kotlin JVM application | Source parsers, t2hk normaliser, table derivation, corpus counting, binary writer, self-check | Build-time only; never packaged. |

`settings.gradle.kts:18` gains `include(":quickcore", ":dictgen")`. `app/build.gradle.kts:38-40` gains `implementation(project(":quickcore"))`. The app still has no third-party runtime dependency.

Fallback if the extra modules cause Gradle trouble: keep the engine under `app/src/main/java/.../quick/` and have `:dictgen` compile that source directory. Same code, weaker isolation.

### 2.3 Session extraction (prerequisite, no behaviour change)

Today `WubiImeService.kt:223-361` holds the semantics of every key and has no tests. Move it before changing it.

**New `InputSession.kt`**
- Owns: `KeyInterpreter`, the current behaviour object, `lastManualSpace`, English context, mode.
- API: `onKeyDown(keyCode, eventTime, repeat, shift)`, `onKeyUp(...)`, `onXHintTimeout(pressId)`, `onPick(index)`, `onSelectionChanged(...)`, `onStartInput(fieldInfo)`, `onFinishInput()`, `onProfileChanged()`, and `val strip: StripState`.
- Receives its collaborators as interfaces: `EditorPort`, a preferences snapshot provider, dictionary lookups, a clock, and a scheduler for the X-hint delay (`WubiImeService.kt:250-256`).

**New `EditorPort` interface** (declared beside `EditorBridge`, which implements it)
- Existing operations: `commit`, `normalEnter`, `normalBackspace`, `literalNewline`, `performXCommand`, `englishCursor`, `replaceEnglishWord`, `replaceSpaceWithPeriod`, `allowsEnglishTextFeatures`.
- New operations for section 2.5: `setComposing(text)`, `finishComposing()`, `commitReplacingComposition(text, newComposing)`, `undoCommit(expected, restoreComposing)`, `textBeforeCursor(n)`, `fieldPolicy()`.

**`WubiImeService.kt` after the move**: lifecycle, `KeyMapper`, view creation, preference listener, dictionary loading, and forwarding. Target under 200 lines.

**Tests added in this step** (`InputSessionTest`, with a `FakeEditor` that models text, selection and a composing region): characterisation tests that pin today's Wubi, English, Japanese and Korean behaviour for Space, Enter, Backspace, long-press capital, Z characters, Z+Space, Z+Enter, candidate pick, quick period, autocorrect and auto-capitalise. These tests are the safety net for everything after.

### 2.4 Candidate model and strip

| Change | File | Detail |
|---|---|---|
| Candidate type | `DictionaryParser.kt:3-6` → new `Candidate` in `:quickcore` | `Candidate(text, consumed, hint, kind)`. `consumed` = number of raw letters the candidate covers. `WubiCandidate(text, nextKey)` becomes `Candidate(text, consumed = whole buffer, hint = nextKey)`; keep a typealias during the transition to limit the diff. |
| Strip input | `CandidateStripView.kt:94-102` | `update(state: StripState)` where `StripState(modeLabel, buffer, candidates, numbered)` replaces `WubiEngine.State`. `buffer` is empty for the Quick profile because the letters are inline, which frees the width noted as a risk in report 01 section 3.10. |
| Pick callback | `CandidateStripView.kt:45,66,156` | `(Int) -> Unit` carrying the index in the full list, not the text. Fixes the "same text, different candidate" ambiguity. |
| Numbers | `CandidateStripView.kt:176-183` | When `numbered`, prefix each visible candidate with a small 1–9 label, styled like the existing `nextKey` hint. Numbering restarts on each page. |
| Page lookup | `CandidatePager.kt:11` | Add `indexOnPage(n): Int?` so Z+number resolves against the visible page. `currentFirst` stays for the legacy behaviours. |
| Hints | `FnMap.kt:45` | Move `XFnMap.HINT` to a string resource so it can be Traditional. |

### 2.5 Inline composing text

New in `EditorBridge.kt` (currently `commitText` only, `:14`):

| Operation | InputConnection calls | Used for |
|---|---|---|
| `setComposing(text)` | `setComposingText(text, 1)` | every letter and Backspace while composing |
| `finishComposing()` | `finishComposingText()` | focus loss, cursor moved away, mode or profile change |
| `commitReplacingComposition(text, newComposing)` | batch: `commitText(text, 1)`, then `setComposingText(newComposing, 1)` if not empty | Space, Enter, candidate pick, prefix pick |
| `undoCommit(expected, restore)` | batch: clear composing, verify `getTextBeforeCursor(expected.length) == expected`, `deleteSurroundingText(expected.length, 0)`, `setComposingText(restore, 1)`; returns false if the check fails | Backspace undo |

Service and session rules:
- `onStartInput` / `onFinishInput` (`WubiImeService.kt:109-120`, `:149-158`): the Quick behaviour calls `finishComposing()` instead of discarding. The raw letters stay in the field as English, consistent with the Space/Enter rule, and nothing is lost on a focus change.
- `onUpdateSelection` (`WubiImeService.kt:165-179`): if the composing region reported by the framework is gone, or the cursor is no longer at its end, finish the composition and reset the session. The existing phonetic branch shows the pattern.
- A key the interpreter does not consume while composing (touch-surface symbols, DPAD from another device): finish the composition first, then let the key through. Today such a key overtakes the buffer (`WubiImeService.kt:203-208`).
- Fields where composing is not attempted: see section 4.6.
- Wubi, Japanese and Korean keep the strip-only buffer. Converting them to inline composition is out of scope.

### 2.6 Quick behaviour: key semantics

Implemented in `QuickBehavior` inside the session. `raw` is the composition (letters with their typed case, max 48).

| Input | `raw` empty | `raw` not empty |
|---|---|---|
| Letter, short | append, `setComposing`, decode | same |
| Letter, long press | append as a capital (English-forced), `setComposing`, decode | same |
| Space | commit `" "` | commit `raw` + space (auto-capitalise policy applies), clear |
| Enter | `normalEnter()` | commit `raw`, clear; no editor action |
| Backspace | undo the last pick if it is still valid, else `normalBackspace()` | if the last action was a pick: undo it (restores `consumedLetters + raw`); else drop the last letter, `setComposing`, decode |
| Touch pick / Z+Q…O (1–9) | Z+key types the digit as today | commit the candidate, keep `raw.drop(consumed)` composing, decode the remainder, record the undo entry |
| Z+P | type `0` as today | **next candidate page** (wraps to the first page) |
| Z + other symbol key | type the symbol; full-width policy may apply | commit `raw`, then the symbol |
| Z+Space | toggle Quick ⇄ English mode | commit `raw`, then toggle |
| Z+Enter | newline | commit `raw`, then newline |
| Z+Backspace | as Backspace | as Backspace |
| X layer | as today | disabled, `x` is a letter (`KeyInterpreter.kt:89`) |

Supporting changes:
- `KeyInterpreter.kt:15`: `FnCharacter` gains the key code (`FnCharacter(text, keyCode)`) so the session can map Q…O to 1…9 by position. Selection uses the key position even if the user customised that key's Z output. `KeyInterpreterTest` and `FnMapTest` assertions that construct `FnCharacter` need the extra argument.
- `WubiImeService.kt:236-239` (capital commits the buffer first) stays in `LegacyBehavior` only.
- English mode in this profile (after Z+Space) is today's English mode unchanged: direct commit, suggestions, autocorrect, next word.

**Undo entry.** After a pick the session stores `(committedText, consumedLetters, remainderAtPick)`. It is valid only for the very next action. Backspace then calls `undoCommit(committedText, consumedLetters + currentRaw)` and rolls back the pending learning update. Any other key, a selection change, or a field change clears the entry and flushes the learning update. If the editor text no longer matches, the Backspace is an ordinary one.
Decided: undo also applies when a remainder is still composing after a prefix pick (the pick was the last action).

### 2.7 Composition and segment model

No pins, no focus, no segment editing: prefix commits replace all of that.

```
Composition(raw: String)                       // the only editable state
Candidate(text, consumed, kind, segments)      // kind: WHOLE_RUN, PREFIX, CHAR
Segment(start, end, text, lang)                // lang: ZH, EN; used for learning, auto-space, auto-cap
```

Segments exist only inside a candidate, as the decoder's explanation of how it read the letters. The session never mutates them.

### 2.8 Engine interface

```
interface CompositionEngine {
    fun candidates(raw: String, leftContext: String?): List<Candidate>
    fun onPicked(raw: String, picked: Candidate, leftContext: String?)   // learning hook
    fun onRawCommitted(raw: String)                                      // learning hook
    fun onUndo()
}
```

- `QuickEngine` implements it over `QuickDecoder`, `StaticModel` and `UserModel`. It is stateless with respect to the composition; the session passes `raw` each time. The decoder caches its lattice columns keyed by `raw` so an append computes one column.
- `WubiEngine` is **not** rewritten. `LegacyBehavior` keeps using it as it does today. `WubiEngine.Mode` gains `QUICK("速")` only as a mode label and toggle target (`WubiEngine.kt:9-13`); `refreshCandidates` and `reading` do not get Quick branches. The unused `toggleMode()` (`WubiEngine.kt:70`) can go once its two test calls are replaced.
- Until the model file has finished loading, `candidates()` returns an empty list. Letters still compose and Space/Enter still commit them, so a cold start degrades to plain English typing rather than blocking.

### 2.9 Profile, mode, settings, strings

| Change | Where |
|---|---|
| `CHINESE_HK("zh-HK", "繁體中文（香港）", Mode.QUICK, listOf(ENGLISH, NEXT_WORD))` | `InputProfile.kt:13-20` |
| Summary and guide branches | `SettingsActivity.kt:93-98`, `:137-142` |
| Remove the "Japanese else Korean" assumption | `WubiImeService.kt:87` |
| New preference keys: `quick_variant` (`cj3`/`cj5`), `quick_auto_space` (false), `quick_fullwidth_punct` (false), `quick_learning` (true); `KEY_QUICK_VARIANT` and `KEY_QUICK_LEARNING` public so the service listener can react | `InputPreferences.kt` |
| New "速成" card, shown only for the HK profile: variant picker, auto-space, full-width punctuation, learning switch, "clear learned data" with a confirmation dialog | `SettingsActivity.kt`, new `quickCard()` beside `englishCard()` (`:176-185`) |
| The existing auto-capitalise switch stays in the English card and also governs the Quick profile | `SettingsActivity.kt:182` |
| `values-zh-rHK/strings.xml`, complete (the fallback is Simplified Chinese) | `app/src/main/res/` |
| New strings in `values`, `values-en`, `values-ja`, `values-ko`: profile summary, guide, the card and its items, clear-data dialog | same |
| Parser and repository messages that are hard-coded Simplified Chinese (`DictionaryParser.kt:56,58,63`, `DictionaryRepository.kt:59,70,87`) move to resources | optional, with the string work |
| `docs/README.zh-HK.md`, README table rows, CHANGELOG, version bump | docs, `app/build.gradle.kts:14-15` |
| A separate spec for the Quick profile; add a note in the handoff that its sections 6 and 13 apply to Wubi only | `docs/` |
| `method.xml` | unchanged; profiles stay internal |

The base Quick data is read-only and is not a `DictionaryKind`. The dictionary card for the HK profile lists only the English word and next-word lists.

### 2.10 Text policies (`TextPolicies`, pure functions)

| Policy | Rule |
|---|---|
| Auto-capitalise | Applies to an English token only when the switch is on, the token is all lower case, and it starts a sentence. Extend `EnglishCursor.startsSentence()` (`EnglishDictionary.kt:118-123`) to accept `。！？` as terminators. Applied to raw commits by Space, Enter and symbol keys, and to a leading English segment of a picked candidate. Typed capitals are never altered. |
| Auto-space | When on: insert one space between a Han character and a Latin letter or digit at a commit boundary and between segments of a mixed candidate, unless a space is already there. When off: never add a space the user did not type. |
| Full-width punctuation | When on and the character before the cursor is Han or full-width punctuation: a Z-layer output that is exactly one of `, . ? ! : ; ( )` is replaced by `，。？！：；（）`. Customised Z outputs and all other characters are untouched. After English text the ASCII form is kept. |

---

## 3. Data pipeline

### 3.1 Two stages

Sources are large (Unihan, rime-essay at about 6 MB, the Cantonese Wikipedia dump at 132 MB compressed), so they are not downloaded in the normal build.

| Stage | Command | Runs | Input | Output |
|---|---|---|---|---|
| A. Prepare | `./gradlew :dictgen:prepareQuickData` | by a maintainer, when sources change | pinned upstream files, downloaded to a cache and checked against recorded SHA-256 values | compact text intermediates committed under `data/quick/` |
| B. Compile | `./gradlew :dictgen:compileQuickData`, wired before `mergeAssets` | every build, offline, deterministic | `data/quick/*` | `build/generated/quickAssets/quick.bin`, registered as an assets source directory; plus `build/reports/dictgen/stats.txt` |

Committed intermediates (`data/quick/`), each with a licence header:

| File | Content | Approx. size |
|---|---|---|
| `quick-table.tsv` | `char  cj3Quick  cj5Quick  freq  flags` for about 17.6k HKSCS characters | 0.4 MB |
| `zh-words.tsv` | `word  count`, 80–100k entries, HK-normalised | 1.5 MB |
| `zh-bigrams.tsv.gz` | `w1  w2  count`, about 500k pairs after pruning | 3 MB |
| `en-words.tsv` | `word  rank  surface` from the existing English list | 0.4 MB |
| `en-hk.tsv` | hand-written HK embedded English, brands and abbreviations with casing (`OK`, `WhatsApp`, `MTR`, `iPhone`, `hea`) | small, CC0 |
| `sources.lock` | URL, commit or dump date, SHA-256, licence for every upstream file | small |
| `NOTICE.md` | attribution text (section 3.5) | small |

Keeping the text intermediates and the compiler in the repository is also what makes the LGPL data replaceable by a recipient.

### 3.2 Stage A steps

1. **Character set**: Big5 plus HKSCS-2016 from the official JSON (not the Python `big5hkscs` codec, which stops at HKSCS-2004). Drop simplified-only characters.
2. **Cangjie 3 codes**: Unihan `kCangjie`, cross-checked by majority vote against the HKSCS-2016 Cangjie fields and `cin-tables`; ibus `cangjie3` and OpenVanilla tables are used for cross-checking only. Known fixes such as 煲 (`of`) are recorded in a small overrides file with a reason per line. Parse the HKSCS field defensively (alternates, Chinese radical names).
3. **Cangjie 5 codes**: from ibus `cangjie5` (header "freely redistributable"), avoiding the RIME file whose header says GPL. Drop `x…` and `z…` prefixed entries before reduction.
4. **Quick reduction**: first and last letter; one- and two-letter codes unchanged. Emit both variants per character. About 100 of 15k characters differ.
5. **Normalisation**: OpenCC `t2hk` applied to every frequency source and corpus. Implemented in `:dictgen` directly from the pinned OpenCC table files (`HKVariants.txt`, `HKVariantsPhrases.txt`, `HKVariantsRevPhrases.txt`): longest-match phrase replacement, then per-character mapping. No OpenCC binary or native dependency. `s2hk` is only needed if a Simplified corpus is added later.
6. **Character frequency**: words.hk `charcount` mixed with essay-cantonese (normalised), ties broken by `kHKGlyph` membership.
7. **Word unigrams**: essay-cantonese and rime-essay (normalised) combined with words.hk `existingwordcount`; CanCLID `word.csv` entries added at a floor weight. Drop words containing characters outside the table (report them). Prune to 80–100k.
8. **Bigrams**: segment Cantonese Wikipedia, HKCanCor, Common Voice zh-HK/yue and zoengjyutgaai (down-weighted) by unigram Viterbi over the step-7 lexicon; count adjacent pairs; prune to about 500k, keeping first the pairs that change the top candidate under Quick ambiguity. For Wikipedia, use the CirrusSearch JSON dump, which carries plain text, to avoid a wikitext stripper.
9. **Held-out split**: reserve Common Voice and HKCanCor lines for the benchmark before counting (section 5.3).
10. **Report**: candidates per code, the count of common characters under `xa/xc/xv/xj/xl/xk/xi` (the X-layer exposure from report 01 section 3.1), and CJ3/CJ5 differences.

### 3.3 Binary format

Report 03 section 5.2 stands, with these changes:

| Section | Change |
|---|---|
| `CODE1` / `CHARS` | Two index tables over one shared character list: one for CJ3 codes, one for CJ5. |
| `PHRK` / `PHRV` | Each key row carries two flag bits: valid for CJ3, valid for CJ5. Words whose characters all share one code in both variants get one row with both bits; only words containing a differing character get a second row. The runtime filters by the selected variant. |
| `ENG3` (English-likeness trigrams) | Removed. Unknown English never needs detecting: Space commits it. |
| `CLSS` | Reduced to the two switch costs, the backoff constant and the particle list. |
| Header | Adds the variant capability flags and the stage-A `sources.lock` hash for traceability. |

Unchanged: little-endian fixed-width arrays, `WORD`/`TEXT` with UTF-16 text (HKSCS characters outside the BMP as surrogate pairs), phrase keys packed five bits per letter into a `u64` (max 12 letters), bigram rows sorted by right word id with 8-bit quantised costs, sorted English word array with preferred surface forms.

Expected size: about 5 MB uncompressed, about 3 MB added to the APK.

### 3.4 Loading at runtime

- The asset is shipped compressed. On first use per build id it is inflated on a background thread to `noBackupFilesDir/quick-<buildId>.bin` and memory-mapped read-only; older files are deleted. Cost: about 5 MB of device storage, no Java heap proportional to the data.
- The service gets one single-thread executor (none exists today) for model loading and for learning writes.
- Only the active profile's data is loaded: the Wubi dictionary parse in `onCreate` (`WubiImeService.kt:82-83`) becomes conditional on the profile.
- Alternative if the extra copy is unwanted: mark `.bin` as uncompressed and map it straight from the APK. Simpler, but the APK grows by about 5 MB instead of 3 MB.

### 3.5 Attribution

`data/quick/NOTICE.md`, copied into assets as `QuickData-NOTICE.txt` in the style of `EnglishWords-NOTICE.txt`, with pinned commits from report 02 section 7:

| Source | Licence | Used for |
|---|---|---|
| Unihan (`kCangjie`, `kHKGlyph`) | Unicode License v3 | codes, HK-common flag |
| HKSCS-2016 JSON | data.gov.hk terms, attribution to HKSAR Government / DATA.GOV.HK | character set, code cross-check |
| cin-tables | CC0 / Taiwan Open Government Data License | code cross-check |
| ibus-table-chinese `cangjie5` | "freely redistributable" (table header) | Cangjie 5 variant |
| words.hk analysis datasets | public domain, credit given | character and word counts |
| rime-essay | LGPL-3.0 | word weights |
| rime-cantonese essay-cantonese | CC BY 4.0, derived from LGPL-3.0 data | Cantonese word weights |
| CanCLID rime-cantonese-upstream | CC BY 4.0 | lexicon entries |
| Cantonese Wikipedia | CC BY-SA 4.0 | bigram counts |
| HKCanCor | CC BY 4.0 | bigram counts, evaluation |
| Common Voice zh-HK / yue sentences | CC0 | bigram counts, evaluation |
| zoengjyutgaai | CC0 | bigram counts |
| OpenCC tables | Apache-2.0 | build-time normalisation |

The compiled `quick.bin` combines LGPL-3.0, CC BY and CC BY-SA material. State in the notice that the data file as a whole is offered under CC BY-SA 4.0 and LGPL-3.0 terms as applicable to its parts, that it is a separate work from the app code, and where the text sources and the compiler live. Not shipped, evaluation at most: words.hk dictionary content, the Hugging Face LIHKG/news dumps, OpenSubtitles, any NC-licensed set.

### 3.6 Repository licence

The repository has no LICENSE file, and it is a fork (`origin` is the user's fork; `upstream` is `coffeemirror/P26_Keyboard`). Recommendations:
1. Ask the upstream owner to add a licence. Without one, nobody has a clear grant to modify and redistribute the existing code, including this fork.
2. Suggested choice for the code: Apache-2.0 (or MIT). Either is compatible with shipping the data as separately licensed assets. GPL-family data is not needed by this plan.
3. Add a top-level `NOTICE` or `THIRD_PARTY.md` indexing the per-asset notices that already exist (`Minimal.txt` header, `EnglishWords-NOTICE.txt`) plus the new Quick data notice.
This does not block development, but it should be settled before a public release that adds more third-party data.

---

## 4. Decoder, language model, learning

### 4.1 What was removed from report 03

Because Space and Enter always commit raw letters and Chinese needs an explicit pick, these parts of the algorithm report are **not built**: the commit-time language decision and its `enPrior` table; pending-space logic; prefix arcs and preedit anti-flicker rules (the preedit is the raw letters); pinned arcs, segment focus and resize; automatic commit of a stable prefix; the unknown-English trigram model; display hysteresis; the `lang_pref` and `reject` tables.

### 4.2 Lattice

Positions are letter offsets in `raw`. Arcs:

| Arc | Source | Span | Rule |
|---|---|---|---|
| `ZH_CHAR` | code table for the selected variant | 1–2 letters | top 12 by cost inside the search; the full list is used for the character candidates |
| `ZH_WORD` | phrase keys, exact match of the letter span | 2–12 letters | top 6 per key |
| `EN_WORD` | English array plus user words, case-insensitive | 2–24 letters; 1 letter only for `a` and `I` | surface form from the lexicon unless the user typed capitals |
| `LITERAL` | any span that starts at a capital letter | to any later position | passes the letters through as typed; cost = base + per-letter |

Constraints: a capital letter can only be covered by `EN_WORD` or `LITERAL` (this is "a capital forces English"). The letter `z` is not a Quick letter, so only English arcs can cover it. There is no whole-run raw arc: the raw reading is what Space gives.

### 4.3 Scoring and search

```
cost(arc | prev) = lm(arc | prev) + switch(prev.lang, arc.lang) + shape(arc) − user(arc | prev)
```

- `lm`: word bigram with backoff to word unigram (backoff about 0.9 nats); characters without counts get a floor cost. English words use a rank-derived cost and enter bigrams only through the `<en>` class token (`<en> 咗`, `<en> 啦`).
- `switch`: two constants to start: Chinese→English and English→Chinese inside a run, the second reduced to zero before aspect markers and particles; English→English with no space is heavily penalised.
- `shape`: a small penalty for splitting two letters into two one-letter codes when the pair is itself a valid code.
- Search: beam Viterbi with state (position, last word), beam 24, three back-pointers per state. Columns are cached; an append computes one column, a Backspace drops one, a prefix pick re-decodes the remainder with the picked text as left context.
- Left context at the start of a run: the last committed word if the session knows it, else the characters before the cursor from the editor.
- Cap: 48 letters. Beyond the cap, letters still compose but only the first 48 are decoded, so prefix candidates remain available.

### 4.4 Candidate list

The forward pass already holds the best reading of every prefix, so prefix candidates cost nothing extra.

Order (duplicates removed by text and `consumed`):
1. Best whole-run reading.
2. Up to two more whole-run readings from the n-best list, when they differ from the best.
3. Prefix readings, longest first: the best reading ending at each earlier position that is a word boundary of the best path, and other dictionary words that start at offset 0 (for `vdrf`: 好嗎, 好啦).
4. An English word starting at offset 0, if one exists and is not already shown.
5. Single characters for the first two-letter code, then for the first one-letter code, complete list, by cost. This is the paged tail and guarantees every character is reachable.

A trailing unpaired letter needs no special case: the reading of the first n−1 letters appears in group 3.

Learning adjusts cost and therefore order within and across groups 1–4. One hard rule on top: if the user previously picked text T for exactly this `raw` (same variant), T is placed first.

### 4.5 Learning

Recorded only on an explicit pick, and for English words on a raw commit:

| Event | Update |
|---|---|
| Candidate picked | `entry(code span, text)` weight +1 for each segment; `pair(prev, text)` +1 for adjacent segments including the left context |
| Picked candidate was not the first one shown | extra +2 on its segments; the exact `(raw prefix, text)` is stored as a user phrase so the "placed first" rule applies next time |
| Multi-segment candidate picked | the whole `(code, text)` is stored as a user phrase |
| Raw letters committed by Space or Enter, two letters or more | English `entry` +1; an unknown word becomes a user English word on its second occurrence, with the typed casing |
| Backspace undo | the pending update for that pick is discarded |

Scoring uses the Dirichlet-smoothed interpolation from report 03 section 6.2 (the static model is the prior; context-specific evidence dominates quickly, general evidence slowly). Weights decay lazily with calendar time (half-lives: entries 90 days, pairs 45 days). A daily maintenance pass evicts the weakest rows over the caps (20k entries, 40k pairs).

Nothing else is stored: no sentences, no app identifiers, no timestamps finer than a day.

### 4.6 User database and privacy

- **Store**: framework SQLite (`android.database.sqlite`, no dependency), tables `meta`, `entry` and `pair` from report 03 section 5.5 without `lang_pref` and `reject`. `entry` gains a `variant` column because codes differ between Cangjie 3 and 5.
- **Access**: the whole user model is loaded into in-memory maps at start; the decode path never runs SQL. Writes are queued to the background executor in batches.
- **Interface**: `UserModelStore` with an in-memory implementation for JVM tests. If instrumented tests are unwanted, a journal-file store behind the same interface is an acceptable substitute.
- **Location**: `noBackupFilesDir`. That keeps learned data out of cloud backup and device transfer without touching `allowBackup` (`AndroidManifest.xml:5`), so existing dictionary and settings backup behaviour is unchanged.
- **Settings**: turning learning off stops reads of the user model for ranking as well as writes. "Clear learned data" deletes all rows and resets the in-memory maps in the running service through the existing preference-listener route (`WubiImeService.kt:58-78`).

`FieldPolicy`, computed once in `onStartInput` from `EditorInfo` (new code next to `EditorBridge.allowsEnglishTextFeatures`, `EditorBridge.kt:16-30`):

| Field | Composition and candidates | Learning |
|---|---|---|
| Password variations (text and number classes) | off: letters commit directly, as in English mode | off |
| URI, email address, number, phone, date classes | off | off |
| `IME_FLAG_NO_PERSONALIZED_LEARNING` set | on; the user model is still read | off |
| `TYPE_TEXT_FLAG_NO_SUGGESTIONS` | on | off |
| Ordinary text | on | on, if the setting is on |

The debug key log stays limited to key codes (`KeyMapper.kt:12-25`); the decoder logs nothing about text.

---

## 5. Tests and benchmark

### 5.1 Unit tests (JVM, JUnit 4, as today)

| Suite | Module | Covers |
|---|---|---|
| `InputSessionTest` (legacy) | app | characterisation of current behaviour, written before any change (section 2.3) |
| `QuickSessionTest` | app | every row of the table in section 2.6 against `FakeEditor`: inline composing text, Space/Enter raw commit, pick, prefix pick with remainder, Z+1…9 on page 1 and page 2, Z+symbol commits raw first, capital handling, Backspace undo and its expiry, undo refused when the editor text changed, focus loss finishing the composition, cursor move, password and URL fields, model not yet loaded |
| `TextPoliciesTest` | quickcore | auto-capitalise, auto-space and full-width rules, including typed capitals and customised Z outputs |
| `StaticModelTest` | quickcore | reader against a tiny fixture file built in the test; both variants; non-BMP characters |
| `QuickDecoderTest` | quickcore | lattice constraints (capitals, `z`), candidate grouping and order, incremental append equals full decode, the 48-letter cap |
| `UserModelTest` | quickcore | learning scenarios scripted as (input, action) sequences with a fake clock: picked-first rule, context separation, decay, caps, undo rollback, clear |
| `DictgenTest` | dictgen | each source parser on small fixtures, Quick reduction, t2hk tables, CJ3/CJ5 flags, writer round trip |
| `KeyInterpreterTest`, `FnMapTest` | app | updated for the `FnCharacter` key code; one new test that the key code is reported |

`FakeEditor` models a string, a selection and a composing region, and implements `EditorPort`. It is the piece that makes key semantics testable without a device.

### 5.2 Benchmark runner

`./gradlew :quickcore:quickBench` (also a JUnit test for the core set) loads case files, encodes the Chinese parts with the built table for the selected variant, drives the decoder, and writes a report with a diff against a committed baseline.

Case format (survives a table or variant change because Chinese is written as characters):

```
# keys-template <TAB> expected text <TAB> tags <TAB> optional left context
{你好嗎}	你好嗎	basic
{你好嗎}hello	你好嗎hello	mixed
hello{你好嗎}	hello你好嗎	mixed,english-first
```

Sets: a hand-written **core set** (the cases in report 03 section 7.2, re-expressed for this interaction, about 150 over time; gates CI); a **held-out sentence set** from Common Voice zh-HK/yue and HKCanCor (300–500 lines, excluded from counting); a hand-written **code-mixing set** (100–200 lines, CC0); **learning scenarios**.

Metrics, replacing the language-decision metrics of report 03:

| Metric | Definition |
|---|---|
| Whole-run top-1 | the first candidate equals the expected text |
| First-page hit | the expected text is within the first 9 candidates |
| Picks per sentence | a simulated user repeatedly picks the first-page candidate with the longest correct prefix, paging when needed, until the sentence is done |
| Keystrokes per character | letters + selection chords + page actions, compared with classic one-character Quick computed by the same simulator |
| Character top-1 for single codes | isolated characters, frequency-weighted |
| Learning gain | picks per sentence before and after replaying a user's earlier picks; no regression on the generic set beyond 0.5 points |
| Latency | per-keystroke decode time, p50 / p95 / max, on the JVM |
| Footprint | data file size, section sizes |

Stage B runs the core set as a self-check and fails the build on a regression, so a bad data update cannot be packaged.

### 5.3 Device checks (manual, both devices)

- Inline composing in: the Settings test fields, a chat app, a browser text field, a search box, a notes app.
- Cold start to first candidate; per-keystroke latency from a debug counter; heap after first decode.
- Rendering of HKSCS characters outside the BMP on the Android 11 Passport.
- Z+number timing with fast typing; X layer still correct with an empty buffer.

---

## 6. Milestones

Sizes: S = up to 2 days, M = 3–5 days, L = 1–2 weeks of focused work. Each milestone leaves the app releasable.

| # | Milestone | Deliverable | Depends on | Size | Risk |
|---|---|---|---|---|---|
| M0 | Session extraction | `InputSession`, `EditorPort`, `FakeEditor`, characterisation tests; `Candidate` and index-based pick; `FnCharacter` key code; modules scaffolded. No user-visible change. | — | M | Medium: regression in Wubi/English. Controlled by writing the tests first. |
| M1 | Quick table and binary v1 | Stage A for characters and words (no bigrams), Stage B compiler, `StaticModel`, notices, stats report. | — | M | Low to medium: source parsing quirks. |
| M2 | Quick profile, lookup only | HK profile and strings; inline composing; all key semantics of section 2.6; candidates from exact phrase-key match, dictionary words at offset 0 and single characters (no lattice); prefix commit; Z+number; undo; field policy; variant setting. **First usable release.** | M0, M1 | L | Medium to high: composing-text behaviour differs between apps; undo edge cases. |
| M3 | Continuous decoder | Lattice, unigram costs, English and literal arcs, n-best, candidate grouping; benchmark runner with core set and baseline. Replaces the M2 lookup behind the same `CompositionEngine`. | M1 (develops against the JVM, independent of M2) | L | Medium: ranking quality with unigrams only; function-word collisions remain. |
| M4 | Bigrams | Stage A corpus step, pruning, format section filled, size check against the 3 MB budget, benchmark comparison. | M1; lands after M3 | M | Medium: corpus preparation and segmentation quality; share-alike notice. |
| M5 | Learning | In-memory user model with scenarios, SQLite store, field policy for learning, settings switch and clear action, undo rollback. | M2 for hooks, M3 for scoring | M | Medium: entrenching a mistaken pick; handled by decay, undo and clear. |
| M6 | Text options | Auto-capitalise extension, auto-space, full-width punctuation, with tests. | M2 | S | Low. |
| M7 | Release hardening | Device checks on both devices, tuning of the constants on the benchmark, READMEs, CHANGELOG, Quick spec, licence/NOTICE index. | all | M | Low. |

Parallel tracks:
- **M0 and M1** have no code in common and can start together.
- **M3** needs only M1; it can run alongside **M2** (one person on session and UI, one on `:quickcore`).
- **M4** is data work and can run alongside M2 and M3 from the moment M1 is done.
- **M6** can be done any time after M2, alongside M5.
- The licence question (section 3.6) runs alongside everything.

Suggested releases: M2 ("Quick with phrase lookup"), M3+M4 ("continuous"), M5+M6 ("learning and options").

---

## 7. Remaining risks and open questions

### Risks

| Risk | Mitigation |
|---|---|
| Inline composing text misbehaves in some apps (web views, terminals, custom editors). | Finish the composition on any unexpected selection change; device checklist in section 5.3; password/URL fields already bypass composition. |
| Z rollover: a fast `z` followed by a letter is read as a Z-layer chord and commits the raw buffer with a symbol. More costly now that buffers are longer. | Existing behaviour and not Quick-specific (`z` is not a Quick letter). Measure on the device; the commit is of raw letters, so the fix is Backspace, not a lost sentence. |
| `x` as the first code letter with a slow second key triggers the X layer. | Rule kept by decision. Stage A reports how many common characters sit under `xa/xc/xv/xj/xl/xk/xi`; revisit only if the number is material. |
| Ranking of very short runs (`hi`, `of`, `on`) is ambiguous by nature. | Accepted by the user; learning orders them; nothing is committed without a pick. |
| Bigram quality from Wikipedia-heavy text may not match chat-style Cantonese. | Source weighting in Stage A; learning; the benchmark's code-mixing set shows the gap. |
| HKSCS characters outside the BMP may render as missing glyphs on the Android 11 device. | Check early in M2; rank them last or hide them on devices without a glyph (`Paint.hasGlyph`). |
| Undo after a pick relies on the editor text being unchanged. | `undoCommit` verifies the text before deleting and falls back to a normal Backspace. |
| The session extraction touches all existing behaviour. | Characterisation tests first; no behaviour edits in the same change. |
| No project licence. | Section 3.6. |

### Decisions on the former open questions (2026-12-11)

1. **Auto-capitalise after Chinese:** capitalise only at a real sentence start (start of field, new line, after `. ! ?` or `。！？`). `你好嗎 hello!` stays lower case.
2. **Undo with a remainder composing:** yes. Backspace straight after a prefix pick restores the full codes (`你` + `vdrf` → `ofvdrf`).
3. **Paging from the keyboard:** Z+P is "next page" while composing; with an empty buffer it still types `0`.
4. **Full-width punctuation:** the option defaults to **off**.

No open questions remain. The only external dependency is the licence request in section 3.6.
