# 03 — Algorithm and on-device database for continuous 速成 + English mixed input

Status: research / design proposal, 2026-12-11. No repo code was changed.
Scope: decoding algorithm, static and user data model, learning, evaluation plan, risks.
Out of scope: sourcing of the Quick table and HK corpus (parallel research track), UI details.

Conventions used below:

- "Code" = a 1–2 letter Quick code (first + last Cangjie letter). "Run" = a maximal string of letters with no space, digit or punctuation in it.
- `{你好嗎}` in a test input means "the Quick codes for these characters, looked up in the shipped table". With the table used for prototyping it expands to `ofvdrf`.
- Costs are negative natural-log probabilities; lower is better.

---

## 0. Summary of recommendations

1. **One unified lattice per run**, containing Chinese word arcs (from a code-keyed phrase dictionary), English word arcs (from the existing 30k word list plus user words), and a raw pass-through arc. Language choice is not a separate classifier: it falls out of the best path, steered by a small number of explicit priors.
2. **Word-bigram language model with a word-unigram and character fallback**, decoded with a beam-pruned Viterbi whose state is (position, last word). The forward pass is append-only, so each keystroke only computes one new lattice column.
3. **Pure Kotlin, no JNI, no new runtime dependencies.** All the reusable open-source engines are C++; none is worth the APK and build cost here. The data is the valuable part, not the code.
4. **Static data as one memory-mapped binary file** (about 4–7 MB uncompressed, built by a Gradle/JVM task from text sources), shipped compressed in the APK and inflated to `filesDir` once per version.
5. **User data in SQLite** (framework API, no dependency), loaded fully into in-memory maps at start, written asynchronously. Learning is a Dirichlet-smoothed cache model on top of the static model, with exponential decay and an explicit "last explicit choice wins" rule.
6. **Short tokens are the hard problem, not long ones.** Measured on prototype data: 98% of the 30k English words are also valid Quick letter strings, so validity tells us nothing; but for English words of 4+ letters the English reading beats the best Chinese reading almost always, while 1–3 letter tokens collide constantly (`hi` is 我, 的 and 等; `of` is 你 and 係; `spa` is 聽日; `adm` is 日本). The design therefore defaults short ambiguous tokens to Chinese and relies on context, explicit signals and learning to flip them.

---

## 1. What the prototype measured

Throwaway scripts are in `/private/tmp/claude-501/s/157473459445/scratchpad/algo/src/` (`proto.py`, `decode.py`, `stats2.py`, `cases.py`). They are not part of the repo and the scratchpad may be cleared.

Data used for the prototype only (the data track decides what actually ships):

| Data | Source | Licence as reported |
|---|---|---|
| Quick codes, derived as first+last letter of Cangjie 5 codes | `rime/rime-cangjie` `cangjie5.base.dict.yaml` + `rime/rime-quick` `quick5.supplement.dict.yaml` | Repos are LGPL-3.0; the header of `cangjie5.base.dict.yaml` itself says "License: GPL". This discrepancy needs resolving by the data track. |
| Word and character frequencies (unigram only) | `rime/rime-cantonese` `essay-cantonese.txt` | CC-BY-4.0 |
| English words by rank | repo `app/src/main/assets/EnglishWords.txt` | see `EnglishWords-NOTICE.txt` |

Results:

| Measurement | Result |
|---|---|
| Distinct Quick codes | 649 (25 one-letter, 624 of the 676 possible two-letter) |
| Characters in table | 27,688; 18,040 have a non-zero frequency |
| Candidates per code | median 43, max 161 (all characters); median 27, max 102 (characters with frequency) |
| Isolated character, pick by unigram frequency | top-1 75.1%, top-3 93.4%, top-6 96.8%, top-9 97.7% (frequency-weighted) |
| Exact code string of a 2–6 character dictionary word, pick most frequent word | top-1 88.7% (frequency-weighted) |
| English words (alphabetic, of 29,935) that are fully segmentable into valid Quick codes | 98.1%. The only blocker is the letter `z`. 998 of the top 1,000 are segmentable. |
| Number of ways to segment a run | Fibonacci-like: `ofvdrf` 13, `hello` 8, `whatsapp` 34 |
| Share of Chinese word frequency mass whose code string is also an English word | about 5% (2 one-letter, 35 two-letter, 367 three-letter, 590 four-letter collisions, only 3 of five letters or more) |
| Top-5k English words typed alone: best all-Chinese path beats the English unigram | 2 letters: 6 of 35; 3 letters: 6 of 305; 4 letters: 1 of 668 (`hire` vs 我嚟); 5+ letters: 0 of 3,953. Median margin for 4+ letters is about 18 nats in favour of English. |
| 20 hand-written HK sentences, word-unigram lattice, no bigram | 13 of 20 exactly right, 89.6% character accuracy |
| 1,500 held-out 4–8 character phrases decoded from words of 3 characters or fewer, unigram only | 35.1% exact, 65.3% character accuracy; character-unigram baseline 1.9% exact, 29.4% character accuracy |
| Decode time, 40-letter run, unigram, CPython on a laptop | 0.24 ms |

How to read these:

- The held-out phrase test is pessimistic: the held-out set is skewed toward names and idioms, and the model had no bigrams. It is useful as a relative comparison (word lattice roughly doubles character accuracy over a character-only model), not as a product estimate.
- The seven sentence failures were all function-word collisions that a unigram cannot resolve: 你/係 (`of`), 我/的/等 (`hi`), 咗/咁 (`rm`), 哋/㗎 (`rd`), 戲/詩, 交/放. This is the concrete argument for shipping bigrams (and for the learning layer).
- The collision examples are real and frequent: `spa` 聽日, `adm` 日本, `ohm` 人生, `maj` 一早, `go` 走, `at` 開, `or` 個, `do` 來, `is` 成, `my` 下, `chat` 分開, `army` 問下, `hint` 特登.
- Unknown English is the opposite failure: `iphone` decoded as 、+`phone`, `whatsapp` as `what`層比, `mtr` as 一落, `hea` as 後日. An English lexicon without brand names, abbreviations and HK romanised slang will produce visible garbage.

---

## 2. Prior art

Licences marked "API" were read from the GitHub repository metadata on 2026-12-11. Items marked "from memory" were not re-verified and should be checked before being cited anywhere public.

### 2.1 Engines

| Project | What it does that is relevant | Licence | Verdict |
|---|---|---|---|
| **librime** (`rime/librime`) | `script_translator` builds a syllable graph from the input using a "prism" (spelling-algebra trie), looks up dictionary words on every edge, and `Poet` makes a sentence by dynamic programming over word weights. Table schemas can enable sentence mode (`enable_sentence`). `rime-quick` is exactly this: the Cangjie dictionary with an algebra rule `derive/^([^z])\w+(\w)$/$1$2/` deriving Quick codes, run through the script translator ("速成、倉頡詞句連打"). User dictionary (`userdb`, LevelDB) records committed phrases with a commit count, a decayed "dee" value and a tick counter. | BSD-3-Clause (API) | **Inspiration and data format compatibility, not code.** C++ with Boost, LevelDB, marisa, OpenCC, yaml-cpp; a JNI build (as Trime does) adds several MB per ABI and a native toolchain to a project that today has zero dependencies. The architecture (prism + word graph + DP + user dict overlay) is what this proposal re-implements at small scale. |
| **librime-octagram** (`lotem/librime-octagram`) | Grammar plugin: adds a character/word n-gram score between adjacent words during sentence making, with collocation penalties. Shows that RIME's base sentence model is effectively unigram and that an n-gram term is what fixes function-word errors. | BSD-3-Clause (API) | **Inspiration.** The prebuilt grammar models distributed separately have unclear licensing and are Mandarin-oriented. Train our own. |
| **rime-ice `melt_eng`**, originally `tumuyan/rime-melt` | Mixed input in RIME: an English dictionary is mounted as a second `table_translator` beside the Chinese translator, with a fixed `initial_quality` so English words interleave with Chinese candidates; spelling algebra lets lower-case input match capitalised words. No joint decoding: the two translators each propose candidates for the same segment and a static weight orders them. | rime-ice GPL-3.0, rime-melt Apache-2.0 (API) | **Inspiration only.** Confirms the two things users expect: English words appear as candidates without a mode switch, and Enter commits the raw letters. Static interleaving is not good enough for Quick because of the collision rates in section 1. The rime-melt English list (Apache-2.0) is a possible source for brand and mixed-case words. |
| **libime** (`fcitx/libime`) | Pinyin and table engines for fcitx5. Segment graph over the input, lattice of dictionary words, Viterbi plus n-best with a KenLM-format n-gram model, DATrie dictionaries, a history bigram model (`HistoryBigram`) for user adaptation that is interpolated with the static model. Its table engine supports "auto phrase" and commit-on-unique rules. | LGPL-2.1-or-later (repo `LICENSES/` directory) | **Best architectural reference** for the lattice, the n-best and the user-history model. Not reusable: C++, LGPL, depends on KenLM and Boost. |
| **Mozc** (`google/mozc`) | Japanese conversion: lattice of dictionary nodes, Viterbi with word cost + part-of-speech class transition costs (a class bigram in a small matrix), n-best by backward A*, separate "segment" boundaries the user can resize, per-segment candidate lists, a rewriter chain, `UserHistoryPredictor` for learning, and incognito mode. Data is compiled at build time into one embedded image with LOUDS tries. | BSD-3-Clause for code (repo `LICENSE`); bundled data has mixed terms | **Inspiration for the interaction model**: whole-sentence first, then per-segment correction with segment resizing, is the model this proposal copies. Also the model for build-time data compilation. |
| **ibus-table** (`mike-fabian/ibus-table`) | Table IME on SQLite: a system table plus a user table with `user_freq`; candidates are sorted by user frequency then system frequency; optional auto-commit. No sentence decoding. | LGPL-2.1 (API) | **Inspiration for the user DB schema** and proof that SQLite is fast enough for a table IME's learning store. |
| **KenLM** (`kpu/kenlm`) | Compact n-gram storage (probing hash, trie with quantisation). | LGPL (repo `COPYING.LESSER.3`) | Use as a **build-time tool only** if we estimate n-grams with Kneser-Ney; never linked into the app. |
| **marisa-trie**, DATrie, LOUDS | Compact static tries. | BSD-2-Clause / LGPL dual (from memory) | Not needed: Quick keys are at most 12 letters over a 25-letter alphabet and pack into a 64-bit integer, so a sorted array with binary search is enough (section 5). |
| **OpenCC** (`BYVoid/OpenCC`) | Traditional/Simplified and HK variant conversion tables. | Apache-2.0 (API) | Build-time only: normalise corpus text to HK variants (`t2hk`) before counting. |
| **Trime / fcitx5-android** | Android front ends around librime / fcitx5. | GPL-3.0 / LGPL-2.1 (from memory) | Existence proof that the native route works, and a measure of its cost (tens of MB installed). |

### 2.2 Papers and product write-ups (from memory; verify before citing)

- **Chen and Lee, "A New Statistical Approach to Chinese Pinyin Input", ACL 2000.** The classic noisy-channel formulation: a typing model times a language model, decoded over a lattice; it also covers inline English and typo tolerance in the same framework. This is the theoretical basis for putting English arcs in the same lattice.
- **Ouyang et al., "Mobile Keyboard Input Decoding with Finite-State Transducers", 2017 (Gboard).** Decoder as a composition of a key/spatial model, a lexicon and an n-gram LM, with beam search; on-device models are heavily pruned and quantised n-gram FSTs of a few MB. Supports the "few MB quantised bigram is enough" budget.
- **Gboard multilingual typing (Google blog, about 2018).** Runs several language models in parallel and picks per word using model scores plus a prior from recent language use. Supports "per-token language decision from competing scores plus a sticky prior" rather than a separate language-ID classifier.
- **Hard et al., "Federated Learning for Mobile Keyboard Prediction", 2018.** Not applicable (offline only), but its privacy rules for what a keyboard may learn from (no password fields, no incognito) are the accepted baseline.
- **SwiftKey** (product behaviour, no paper): up to several languages active at once with no switching; per-user dynamic model layered over static models. Same interpolation idea as section 6.
- **Cantonese–English code-switching**: work by Joyce Y. C. Chan, P. C. Ching, Tan Lee and others (CUHK, about 2005–2009) on code-mixing speech recognition, and descriptive linguistics by Brian Chan and David C. S. Li. The findings that matter for design: switching is overwhelmingly intra-sentential, the matrix language is Cantonese, the embedded English is mostly single content words (nouns and verbs such as "book", "check", "send", "meeting", "OK", "sorry") that take Cantonese aspect markers and particles (`book 咗`, `OK 啦`). This justifies a cheap model: a switch penalty, a boost for English immediately before aspect markers and particles, and a curated HK "embedded English" list with elevated prior.
- **Neural IMEs** (for example the "Moon IME" paper, 2018, and later transformer-based pinyin decoders): better accuracy for long sentences, but tens of MB and a runtime dependency. Not for v1; the lattice design leaves room to re-rank n-best with a small model later.

### 2.3 What is actually reusable

- **Data, subject to the data track's licence review:** Quick/Cangjie tables (rime-cangjie, rime-quick), word frequencies (rime-essay LGPL-3.0, rime-cantonese CC-BY-4.0), English lists (the existing asset, rime-melt Apache-2.0). The project already ships LGPL-3.0 RIME data in `Minimal.txt` with attribution in the file header; the repo has no top-level `LICENSE` file, which should be fixed before adding more third-party data.
- **Code: nothing.** Everything relevant is C++ and most is LGPL/GPL. The algorithm is small (about 800–1,200 lines of Kotlin including the binary reader) and re-implementing it keeps the project dependency-free and JVM-testable, which matches how `WubiEngine`, `EnglishDictionary` and `PhoneticInput` are written and tested today.

---

## 3. Input model and interaction contract

The decoder design depends on a few interaction decisions. These are the assumptions; items the user should confirm are repeated in section 9.

1. **The composition is a sentence fragment, not a single code.** Letters accumulate in a composing buffer. The preedit shows the current best conversion; the candidate row shows alternatives.
2. **Hard boundaries.** Space, digits, punctuation and Enter split the buffer into runs. A run is the unit of language decision and of lattice decoding. Context flows across runs through the LM history.
3. **Space commits.** Pressing Space commits the best path of the current run (as today's `WubiEngine.space` commits the first candidate). A space typed after a Chinese run is a *pending space*: it is emitted only if the next run resolves to English (`{你好嗎} hello!` gives `你好嗎 Hello!`), and dropped if the next run is Chinese. A space after an English run is always literal. Whether a space is auto-inserted between Chinese and inline English with no typed space (`{聽日}meeting{改期}`) is a setting, default off.
4. **Punctuation commits and is kept.** Mapping to full-width forms after Chinese (`,` to `，`) is a setting outside this document; the decoder only reports the language of the preceding segment.
5. **Enter commits the raw letters** of the current run (the universal escape hatch, as in RIME and Gboard).
6. **Explicit English signals** always win: an upper-case letter (the long-press path, `Action.Letter(uppercase = true)`), an apostrophe inside a run, or the letter `z` (not a Quick letter) force the run, or the word containing it, to English.
7. **Explicit mode toggle (Z+Space)** remains. In the new mode it cycles Mixed → English-only → Mixed (and Quick-only if the user wants strict Chinese). Toggling with a non-empty buffer re-decodes the current run under the new mode instead of clearing it.
8. **Fields where conversion is off**: password, URL, email-address and number fields get raw English with no decoding and no learning.
9. **Buffer length cap** of 48 letters per run. Beyond that the leading stable words are committed automatically.

---

## 4. Decoding algorithm

### 4.1 Pipeline per keystroke

```
key event
  -> buffer edit (append / delete / pin)
  -> tokeniser: split into runs at hard boundaries (only the last run is live)
  -> lattice column update for the live run
  -> beam Viterbi forward step (one new column)
  -> backtrace: best path, n-best, segment list
  -> candidate row assembly
  -> preedit + candidates to the UI
```

### 4.2 Lattice construction

For a run `s[0..n)`, nodes are letter positions `0..n`. An arc `(i, j, kind, text, wordId, cost)` covers letters `s[i..j)`.

| Arc kind | Source | Span | Notes |
|---|---|---|---|
| `ZH_CHAR` | code table, key `s[i..j)` of 1 or 2 letters | 1–2 | Top `C1` characters by unigram cost (default 12 inside the beam; the full list is still available for the candidate row). |
| `ZH_WORD` | phrase table, key = concatenated codes of a 2–6 character word | 2–12 | A phrase is matched by its whole letter string, so no segmentation is needed to find it. Top `C2` per key (default 6). Characters with more than one valid code (variants across Cangjie versions) produce more than one key at build time. |
| `EN_WORD` | English lexicon, exact case-insensitive match of `s[i..j)` | 1–24 | Includes user words, brand names and abbreviations with their preferred casing (`iPhone`, `MTR`, `WhatsApp`). One- and two-letter words only from a whitelist (`a`, `i`, `ok`, `on`, `in`, `to`, ...). |
| `EN_PREFIX` | English lexicon prefix range | to `n` only | Only allowed to end at the end of the run. Represents "the user is still typing an English word". Cost = best completion cost + a prefix penalty. Keeps `hel` from flickering through Chinese readings. |
| `ZH_PREFIX` | phrase table prefix range, or a first letter of a 2-letter code | to `n` only | Same idea for Chinese: the last letter may be the first half of a code, and the tail may be the start of a known phrase. Used for scoring stability and for completion candidates. |
| `EN_OOV` | letter-trigram "English-likeness" model | 3–24 | One arc per (i, j) at most, only generated when the run or the span is flagged as likely English (explicit signal, or no Chinese path under a cost threshold). Lets unknown names pass through as typed. |
| `RAW` | always | whole run | The run as typed. Guarantees the lattice is connected and gives Enter something to commit. |
| `PINNED` | user selection | any | Replaces all arcs overlapping a span the user has confirmed (section 4.7). |

Lookup cost per new column `j`: one code-table probe for spans 1 and 2, one phrase-table binary search for each start `i` in `j-12..j-2`, one English lookup per start in `j-24..j-1`. The English lookups are done incrementally by keeping, for every start position, the current `[lo, hi)` range in the sorted word array and narrowing it by one letter (a start position whose range becomes empty is dropped), so the cost is proportional to the number of still-viable starts, typically 2–5.

### 4.3 Scoring

Path cost is the sum over arcs of

```
cost(arc | prev) = lm(arc | prev)                 # language model, section 4.4
                 + switch(prev.kind, arc.kind)    # language switch model
                 + shape(arc)                     # segmentation / length shaping
                 - user(arc | prev)               # learned adjustment, section 6
```

**Switch model.** A 3×3 table over {BOS, ZH, EN} plus a few context features. Starting values, to be tuned on the dev set:

| Transition | Cost (nats) | Reason |
|---|---|---|
| ZH → ZH | 0 | |
| ZH → EN inside a run | 3.0 | Embedded English is possible but uncommon. |
| EN → ZH inside a run | 1.5 | After embedded English, returning to Chinese is the norm. Reduced to 0 if the Chinese word is an aspect marker or particle (咗, 緊, 過, 啦, 喎, 囉, 嘅, 呀, 嗎, 未). |
| EN → EN inside a run | 8.0 | Two English words with no space is almost always a wrong segmentation. |
| BOS → EN | `enPrior(len, context)` | See below. |
| BOS → ZH | 0 | The mode's matrix language is Chinese. |

`enPrior` is where the short-token policy lives:

- Length 1–2: +4.0. `a`, `i`, `on`, `of`, `or`, `go`, `at` resolve to Chinese unless something else says English.
- Length 3: +2.0. Length 4+: 0.
- Previous committed token was English and a space was typed (the user is "in English"): −3.0. This makes `I` and `a` work inside an English phrase (`this is a test`).
- Previous committed token was Chinese: +1.0.
- Field hint is Latin-oriented (`TYPE_TEXT_VARIATION_PERSON_NAME`, a search box in a Latin locale): −1.0.
- Per-token learned preference (section 6): unbounded in either direction.

**Shape terms.**

- Word-length reward: none needed, because a word arc's LM cost is already lower than the sum of its characters. Keeping this at zero avoids double counting.
- 1-letter code followed by another arc, where the two letters together are also a valid 2-letter code: +0.7. Users type 1-letter codes mostly for the 25 radical characters; splitting `of` into 人+火 should be rare.
- `RAW` arc: 30 + 1.0 per letter, so it only wins when nothing else connects.
- `EN_OOV`: trigram cost + 6.0.
- `EN_PREFIX` / `ZH_PREFIX`: best completion + 2.0.

**English word cost.** `−ln P_en(w)` from the rank-ordered list, modelled as Zipf, `P(rank) ≈ 0.08 / (rank + 2)`, until the data track supplies real counts. A curated HK "embedded English" list (ok, sorry, call, book, check, send, meeting, lunch, email, WhatsApp, iPhone, MTR, hea, chur, ...) gets its own counts from HK informal text, because general English frequency badly underestimates these.

### 4.4 Language model

Requirements: must fix function-word collisions (needs at least bigram context), must fit in a few MB, must be evaluated a few thousand times per keystroke.

Proposed model: **word bigram with stupid backoff to word unigram, with a character fallback.**

```
lm(w | v) = bigramCost(v, w)                      if the pair is stored
          = backoff + unigramCost(w)              otherwise   (backoff ≈ 0.9 nats)
unigramCost(single char not in lexicon with a count) = floor (≈ 18 nats)
```

- Vocabulary: all table characters plus words from the frequency list (target 60k–120k entries after pruning words that the lattice composes correctly anyway).
- Bigrams: pruned to the top 300k–800k pairs by count, with priority to pairs whose right-hand side is ambiguous under Quick (pairs that change the decoder's top-1 against the unigram-only decode of the training corpus). This "discriminative pruning" is cheap to do at build time (decode the corpus with unigrams, keep bigrams that occur at error sites) and is the main lever on accuracy per MB.
- Costs quantised to 8 bits (`round(cost × 8)`, range 0–31.9 nats).
- English words are in the same vocabulary space for bigram purposes only through two class tokens, `<en>` and `<num>`, so `book 咗`, `<en> 啦`, `<num> 點` can be modelled without an English–Chinese bigram table. If the data track provides a code-switched HK corpus, specific English-word-to-particle pairs can be added to the same table at no format cost.
- If only unigram word counts are available at launch (the minimum the data track promised), the model degrades to exactly the prototype in section 1: usable, about 90% character accuracy on common sentences, and the learning layer then carries more weight. The format and decoder do not change.

Why not character bigram only: it cannot represent 聽日 vs 聽我 as cheaply and the lexicon is needed anyway for phrase arcs. Why not trigram: 3–5 times the size for a gain that the user-history model captures for the phrases that matter to the individual user. Why not class-based (Mozc style): needs POS-tagged Cantonese data, which does not exist under an open licence at useful scale.

### 4.5 Search

Beam-pruned Viterbi, bigram state.

```
columns[0] = { (BOS, ctx) : cost 0 }      # ctx = last committed word before the cursor
for j in 1..n:
    for each arc a ending at j, starting at i:
        for each state (v, c) in columns[i]:
            c' = c + cost(a | v)
            relax columns[j][a.word] with (c', backpointer (i, v), a)   # keep K best per state
    prune columns[j] to the B best states; drop states worse than best + Δ
```

- `B = 24` states per column, `Δ = 14` nats, `K = 3` back-pointers per state for n-best.
- Complexity per keystroke: `O(A × B)` where `A` is the number of arcs ending at the new column (typically 30–150), so about 1k–4k bigram probes, each a binary search in a short row. Whole-run re-decode (after a mid-buffer edit or a pin): `O(n × A × B)`, about 100k–200k probes for 48 letters. Estimated under 1 ms per keystroke and under 10 ms for a full re-decode on the G99; the old Android 11 device should stay within a 16 ms frame for the per-keystroke case. This must be measured (section 7.4).
- Memory: `n × B × K` small records in preallocated primitive arrays; no per-keystroke allocation in the hot path.
- **n-best**: backward traversal from the final column over the K-best back-pointers with a priority queue (lazy k-best). Produce up to 5 distinct surface strings.
- **Final-column rule**: the best path is chosen among complete states and prefix states. If a prefix arc wins, the preedit shows the conversion of the path before it plus the raw tail letters; this is the anti-flicker rule.

### 4.6 Incremental decoding

- **Append**: compute column `n+1` only. Earlier columns are immutable.
- **Backspace at the end**: drop the last column, backtrace again.
- **Edit in the middle / pin / unpin**: recompute columns from the first affected position.
- **Context change** (cursor moved, field changed): reset; the LM context is re-read with `getTextBeforeCursor` (the repo already does this for English in `EnglishCursor`).
- **Stability hysteresis**: the displayed path only switches a previously shown word if the new path is better by more than 0.5 nats, to stop equal-cost paths from alternating between keystrokes.
- **Auto-commit of the stable prefix**: when all states in the current beam share the same first word(s) and the run is over the length cap, that prefix is committed and removed from the lattice.

### 4.7 Candidate row (single row)

A single row of 6–9 slots has to serve three purposes. Proposed layout, left to right, de-duplicated:

1. **Best whole-run conversion** (what Space commits).
2. **The other-language reading of the whole run**, if it exists and differs: the raw letters with casing applied if the best is Chinese (`on` when the best is 今), or the best all-Chinese path if the best is English (我嚟 when the best is `hire`). This slot is what makes a wrong language guess a one-key fix; it is always in position 2 when the margin is under about 6 nats.
3. **Second and third n-best whole-run paths**, only if they differ from the best in at most two segments (otherwise they are noise).
4. **Prefix candidates for the focused segment** (initially the first unconfirmed segment): longest matching words first, then single characters for the first code, by cost. Selecting one *pins* that span and moves focus to the remainder, which is re-decoded with the new left context (RIME/Mozc behaviour). Paging continues this list through the full character list for the code.
5. **Completions** from `ZH_PREFIX` / `EN_PREFIX` when the focus is on the final segment.

Per-segment correction:

- Left/right (the X layer already maps direction keys) moves the focus between segments of the best path. The row then shows only items of type 4 for that segment.
- Shift+left/right, or picking a candidate of a different length, resizes the segment; the rest is re-decoded.
- A pin is a hard constraint in the lattice (all overlapping arcs removed, one `PINNED` arc inserted). Pins survive further typing at the end of the run.
- Backspace immediately after a commit re-opens the committed run with its pins (one level of undo), which is also when learning for that commit is rolled back.

### 4.8 Hard cases and how the design answers them

| Case | Mechanism |
|---|---|
| English word that is a valid Quick string, 4+ letters (`hello`, `meeting`) | Unified lattice; English unigram wins by a wide margin (section 1). Chinese reading in slot 2. |
| Short collisions (`on`, `ok`, `i`, `a`, `go`, `at`, `hi`) | `enPrior` defaults to Chinese; flips with English context, explicit signals, the HK embedded-English list (`ok`), or learned per-token preference. Other reading in slot 2. |
| Chinese word whose code is an English word (`spa` 聽日, `adm` 日本, `chat` 分開, `hire` 我嚟) | Decided by LM cost against English cost plus the prior; the genuinely close ones (`chat`, `hire`, `army`) are exactly where slot 2 and learning matter. These go into the benchmark as tracked "known ambiguous" items. |
| No space between Chinese and English (`{聽日}meeting{改期}`) | English arcs inside the run with switch costs. |
| English inside a Chinese phrase with particles (`book{咗枱}`, `ok{啦}`) | Reduced EN→ZH cost before particles; `<en>` class bigrams. |
| Abbreviations and brands (`MTR`, `iPhone`, `WhatsApp`, `HKD`) | Curated list with preferred casing; `EN_OOV` fallback; user words. |
| Unknown English (names, new slang) | `EN_OOV` plus `RAW`; Enter commits raw; committing raw twice creates a user word. |
| Numbers (`{今晚}7{點見}`, `iphone 16`) | Digits are hard boundaries and are emitted as typed; they contribute the `<num>` class to the LM context (`<num> 點`, `<num> 部`). |
| Partial input | Prefix arcs and the final-column rule. |
| Wrong guess | Slot 2, per-segment focus and pinning, Enter for raw, undo by Backspace. |
| Explicit switch | Z+Space cycles modes and re-decodes the live run. |
| Auto-capitalisation | A post-processing step on English segments only (setting): sentence-initial capital using the existing `EnglishCursor.startsSentence` logic, standalone `i` to `I`, and preferred casing from the lexicon. Never applied to raw commits by Enter. |

---

## 5. Static data model

### 5.1 Principles

- One binary file, little-endian, memory-mapped read-only (`FileChannel.map`), accessed through `ByteBuffer` absolute gets. No parsing at start-up, no Java heap proportional to dictionary size, pages shared with the page cache.
- Shipped compressed in the APK (ordinary asset) and inflated to `filesDir/quick-<contentHash>.bin` on first use; old versions deleted. This keeps the APK small at the cost of one extra copy on disk. (The alternative, an uncompressed asset mapped straight from the APK, saves the copy but grows the APK by the compression saving. APK size was stated as a priority.)
- The reader is plain Kotlin over `ByteBuffer`, so the same code runs in JVM unit tests against a file built by the same Gradle task.
- The existing user-editable text dictionaries (`DictionaryRepository`, `DictionaryKind`) stay as they are for Wubi/English/Japanese/Korean. User additions to Quick go to the user DB, not to an editable copy of the static file.

### 5.2 File layout

```
Header   magic "PQK1", formatVersion u16, flags u16, sectionCount u32,
         buildId (content hash) 16 bytes, then sectionCount × { tag u32, offset u32, length u32 }

WORD     per wordId (u32 index, sorted by text for stable ids):
           textOffset u24, textLen u8 (UTF-16 units), unigramCost u8, flags u8      = 6 bytes
TEXT     UTF-16LE blob of all word texts (HKSCS characters outside the BMP are surrogate pairs)
CODE1    650 slots (25 one-letter + 625 two-letter, direct index a..y × (none|a..y)):
           offset u32 into CHARS; each list = count u16, then wordId u24 sorted by unigramCost
CHARS    the lists for CODE1
PHRK     phrase keys: sorted array of u64, letters packed 5 bits each (max 12 letters) + 4-bit length
PHRV     parallel array: wordId u24 + rank-in-key u8 (keys with several words are adjacent, cost-sorted)
BIGO     per left wordId: offset u32 into BIGR (CSR row pointers); only words that have rows are indexed
         through a sorted (wordId u24 → row u24) table to avoid a full-vocabulary pointer array
BIGR     rows: (rightWordId u24, cost u8) sorted by rightWordId, binary-searched
ENGW     English words: sorted array of offsets into ENGT; parallel cost u8 and casing-form index u8
ENGT     ASCII blob, lower-case key followed by preferred surface form if different
ENG3     letter-trigram cost table for English-likeness: 27 × 27 × 27 × u8 = 19,683 bytes
CLSS     small tables: particle/aspect-marker word ids, <en>/<num> class rows, switch-cost defaults
```

Design notes:

- Phrase keys longer than 12 letters (words of 7+ characters) are not stored; the lattice composes them.
- A phrase lookup for a prefix (for `ZH_PREFIX` and completions) is a range query on the same sorted array, because packing puts the first letter in the most significant bits.
- Bigram row lookup: binary search the row table for the left word (about 16 steps), then binary search the row (about 4–8 steps). If profiling shows this is the bottleneck, replace the row table with a direct pointer array (+4 bytes per vocabulary entry) or cache the row range in the beam state, which is free since the state already identifies the left word.
- All structures are fixed-width arrays, so a format reader bug shows up immediately in the JVM tests; no pointer-chasing trie to debug.

### 5.3 Size estimate

| Section | Assumption | Uncompressed |
|---|---|---|
| WORD + TEXT | 28k characters + 80k words, average 2.4 characters | 0.65 MB + 0.5 MB |
| CODE1 + CHARS | 28k characters | 0.09 MB |
| PHRK + PHRV | 90k keys (some words have two keys) | 1.1 MB |
| BIGR + row table | 500k pairs × 4 bytes + 40k rows × 6 bytes | 2.25 MB |
| English | 35k words | 0.4 MB |
| ENG3 + CLSS | | 0.03 MB |
| **Total** | | **about 5 MB** (range 4–7 MB with 300k–800k bigrams) |

Expected about 55–65% of that after APK deflate, so roughly +3 MB of APK. For comparison the current assets total about 0.6 MB. If that is too much, the knob is the bigram count: at 150k pairs the file is about 3.4 MB (about +2 MB APK). A unigram-only build is about 2.7 MB.

Runtime memory: the mapped file is not Java heap. Heap use is the lattice arrays (under 200 KB), the user model maps (section 5.5, under 2 MB at the cap) and the English prefix-range state. Start-up cost is one `map` call and a header check; the first decode faults in the pages it touches.

### 5.4 Build pipeline

A JVM tool in the Gradle build (a `buildSrc` or `tools/dictgen` Kotlin module, run as a task that the `mergeAssets` step depends on), so there is no Python or native toolchain requirement and CI can rebuild the data.

```
inputs (text, checked in under data/ with licence headers)
  quick-table.tsv            char <TAB> code[,code]          from the data track
  zh-words.tsv               word <TAB> count                HK-normalised
  zh-bigrams.tsv             w1 <TAB> w2 <TAB> count          optional
  en-words.tsv               word <TAB> count|rank <TAB> surface form
  en-hk-embedded.tsv         word <TAB> count                curated
  particles.txt              aspect markers and sentence particles
steps
  1 normalise: NFC, OpenCC t2hk for corpus-derived text, drop words with characters missing from the table (report them)
  2 vocabulary: all table characters + words above a count threshold; assign ids
  3 codes: for each word, the cross product of its characters' codes (cap 4 keys per word), pack keys
  4 costs: unigram MLE with add-k smoothing; bigram costs with absolute discounting; quantise
  5 prune bigrams: keep pairs that fix a decoding error on the held-out corpus first, then by count, up to the budget
  6 English: merge lists, compute costs, attach surface forms, train the letter-trigram table
  7 write sections, header, content hash
  8 self-check: re-open with the runtime reader, run the benchmark set (section 7), fail the build on regression
outputs
  app/src/main/assets/quick.bin
  build/reports/dictgen/stats.txt   (sizes, ambiguity stats, benchmark scores)
```

If the data track delivers raw text rather than counts, an offline step (not in the Gradle build) segments it with forward maximum matching against the word list and counts unigrams and bigrams; KenLM may be used offline for Kneser-Ney estimates, with only the resulting numbers checked in.

### 5.5 User database

**Recommendation: SQLite through `android.database.sqlite`** (no new dependency), with the whole user model loaded into in-memory hash maps at start-up and all writes queued to a background thread in batched transactions (WAL mode).

Why SQLite rather than a custom file:

| | SQLite | Custom snapshot + append journal |
|---|---|---|
| Crash safety and atomic incremental updates | built in | about 150 lines to write and test |
| Reset, per-entry delete, "forget this word" | one statement | rewrite the snapshot |
| Schema migration | `user_version` | hand-rolled |
| Management UI (list learned words) | a query | load and sort |
| JVM unit tests | needs an interface with an in-memory fake (Robolectric is not in the project) | runs directly on the JVM |
| Fits the repo's current style (`AtomicFile`, text) | less | more |

The decode hot path must never issue SQL, so both options need the in-memory overlay anyway; with that in place SQLite is the lower-risk persistence layer. The learning logic is written against a small `UserModelStore` interface and is unit-tested with an in-memory implementation; the SQLite implementation is thin and covered by a handful of instrumented tests. If the project would rather stay 100% JVM-testable with no instrumented tests, the journal-file option is a legitimate substitute behind the same interface.

Schema:

```sql
PRAGMA user_version = 1;

CREATE TABLE meta (k TEXT PRIMARY KEY, v TEXT NOT NULL);
-- keys: created_day, static_build_id, total_events, schema notes

-- Unigram evidence: code -> text preference, and user-created words.
CREATE TABLE entry (
  id        INTEGER PRIMARY KEY,
  lang      INTEGER NOT NULL,          -- 0 zh, 1 en
  code      TEXT    NOT NULL,          -- letters as typed, lower case (for en: the lower-cased word)
  text      TEXT    NOT NULL,          -- surface form, with user casing for en
  weight    REAL    NOT NULL,          -- decayed count as of last_day
  last_day  INTEGER NOT NULL,          -- days since epoch
  picks     INTEGER NOT NULL DEFAULT 0,-- times explicitly selected over the engine's top-1
  flags     INTEGER NOT NULL DEFAULT 0,-- 1 user word (not in static lexicon), 2 pinned by user, 4 blocked
  UNIQUE (lang, code, text)
);

-- Bigram evidence between surface words (also <bos>, <en>, <num>).
CREATE TABLE pair (
  prev      TEXT    NOT NULL,
  text      TEXT    NOT NULL,
  weight    REAL    NOT NULL,
  last_day  INTEGER NOT NULL,
  PRIMARY KEY (prev, text)
) WITHOUT ROWID;

-- Per-token language preference for ambiguous letter strings.
CREATE TABLE lang_pref (
  token     TEXT PRIMARY KEY,          -- e.g. "on", "ok", "hire"
  zh        REAL NOT NULL,
  en        REAL NOT NULL,
  last_day  INTEGER NOT NULL
) WITHOUT ROWID;

-- Negative evidence: the engine proposed `text` for `code` after `prev` and the user replaced it.
CREATE TABLE reject (
  prev      TEXT    NOT NULL,
  code      TEXT    NOT NULL,
  text      TEXT    NOT NULL,
  weight    REAL    NOT NULL,
  last_day  INTEGER NOT NULL,
  PRIMARY KEY (prev, code, text)
) WITHOUT ROWID;
```

Caps: 20k `entry` rows, 40k `pair` rows, 2k `lang_pref`, 5k `reject`; over the cap, the rows with the lowest decayed weight are evicted during a daily maintenance pass. Expected file size under 3 MB at the caps, heap under 2 MB.

In-memory overlay: `HashMap<String, ...>` keyed by code for `entry` (so user words become lattice arcs with one lookup per span, alongside the static lookups), by `(prev, text)` for `pair`, by token for `lang_pref`.

Export/import: a single UTF-8 TSV file through the Storage Access Framework (the repo already has import/export for dictionaries), one section per table, human-readable and diff-able. Reset: delete all rows, or delete one category (for example only language preferences).

---

## 6. Learning algorithm

### 6.1 What is recorded

On every commit of a run (not on every keystroke), the engine has the final segment list: for each segment its code span, surface text, language, whether it was the engine's top-1, and whether the user pinned it. From that:

| Event | Update |
|---|---|
| Any committed segment | `entry(lang, code, text).weight += 1` |
| Adjacent committed segments, including the last committed word before the run and `<bos>` | `pair(prev, text).weight += 1`; English and numbers also update the class rows `<en>`, `<num>` |
| Segment explicitly selected by the user instead of the engine's top-1 | `entry.weight += 2` extra, `picks += 1`; `reject(prev, code, engineTop1).weight += 1` |
| Run committed in the non-default language for an ambiguous token (slot 2 chosen, or Enter for raw) | `lang_pref(token).en += 1` or `.zh += 1` |
| Run committed in the engine's chosen language for an ambiguous token | `lang_pref` for that language `+= 0.25` (weak confirmation, so one stray correction is eventually outvoted) |
| Two or more adjacent segments that the engine treated as separate words are committed together, and the same sequence has now been committed twice | create a user phrase: `entry` for the concatenated code and text, flag 1 |
| A raw letter string committed by Enter or slot 2 that is not in any lexicon, second occurrence | create a user English word with the casing the user typed, flag 1 |
| Backspace into a just-committed run | roll back that commit's updates (they are held in a pending transaction until the next commit or 5 seconds) |
| User long-presses a candidate and chooses "forget" / "never suggest" | delete the row / set flag 4 |

Nothing else is stored: no raw sentences, no timestamps finer than a day, no app identifiers, no n-grams longer than two.

### 6.2 How it affects scoring

A Dirichlet-smoothed cache model: user counts are interpolated with the static model, with the static probability acting as the prior.

```
P(w | v) = ( c_user(v, w) + μ₂ · P_uni'(w) ) / ( c_user(v, ·) + μ₂ )        when the user has seen v
P_uni'(w) = ( c_user(w) + μ₁ · P_static(w | v) ) / ( N_user + μ₁ )
```

with `c` the decayed weights, `μ₁ ≈ 2000`, `μ₂ ≈ 4` (to be tuned by replaying simulated sessions, section 7). Properties:

- With no user data it reduces exactly to the static model.
- A user word (static probability zero) gets probability purely from its own counts, so it becomes available immediately and competitive after 2–3 uses.
- Evidence in a specific context (`pair`) dominates quickly (`μ₂` is small), general evidence slowly (`μ₁` is large), which is the behaviour users expect: "after 聽日 I always mean 得", not "得 is now more common everywhere".

Two additional terms outside the probability model:

- **Rejects**: `+ρ · ln(1 + reject.weight)` added to the cost of the rejected text in that context (`ρ ≈ 1.5`). This is what stops the engine repeating the same wrong top-1.
- **Language preference**: `enPrior` for a token is shifted by `λ · ln((zh + 1) / (en + 1))` with `λ ≈ 2`, so about three consistent corrections flip a short token.

**Last explicit choice wins.** Independently of the arithmetic, after an explicit pick of Y over X for the same code with the same previous word, the next decode of that exact (prev, code) must rank Y above X. This is enforced by raising Y's `pair` weight to at least the amount that satisfies the inequality. Table-IME users rely on this determinism ("I fixed it once, it stays fixed").

### 6.3 Decay

- Weights are stored as of `last_day` and decayed lazily on read and on update: `w_now = w · 2^(−(today − last_day) / H)`.
- Half-lives: `entry` 90 days, `pair` 45 days, `lang_pref` 60 days, `reject` 30 days. Rows with flag 2 (user-pinned words added by hand) do not decay.
- Maintenance once a day (first commit of the day): delete rows with decayed weight below 0.05 and no flag 1/2; enforce caps.
- Calendar-time decay is used rather than event-count decay so that a burst of typing in one app in one evening does not erase older habits; `meta.total_events` is still kept for diagnostics.

### 6.4 Conflict resolution

- **Static vs user**: by construction of the smoothing; no special cases.
- **Competing user habits for one code** (the user types both 我 and 的 with `hi`): contexts separate them through `pair`; where contexts do not, the higher decayed weight wins and the other stays in the first few slots.
- **A correction that contradicts older learning**: reject + extra weight + last-choice-wins make the newest explicit action dominant in that context only.
- **Auto-created phrase that is wrong** (created from a coincidence): it needed two identical commits to exist, it decays in 90 days, and it can be forgotten from the candidate row.
- **User word shadowing a common word**: user words never get a cost lower than a floor relative to a static word with the same code unless they have at least one explicit pick.
- **Static data update** (`static_build_id` changes): the user DB is keyed by text, not word id, so it survives; rows whose text no longer encodes to their stored code under the new table are dropped.

### 6.5 Privacy

- **No learning and no decoding context retention** when any of these hold: the field's input type is a password variation (`TYPE_TEXT_VARIATION_PASSWORD`, `VISIBLE_PASSWORD`, `WEB_PASSWORD`, `TYPE_NUMBER_VARIATION_PASSWORD`); `EditorInfo.imeOptions` has `IME_FLAG_NO_PERSONALIZED_LEARNING` (API 26+; `minSdk` is 23, so guard the constant); the user has switched on the keyboard's own incognito setting.
- In those fields the user model is still *read* (so the keyboard does not behave differently in a way that reveals anything), except in password fields where decoding is off entirely.
- No learning from URL, email-address or number fields, or from tokens that contain digits or look like codes.
- Storage is app-private. Exclude the user DB from cloud backup and device transfer by default (`android:allowBackup` / data extraction rules), with export as the user-controlled way to move it.
- The app requests no network permission; keep it that way and state it in the README.
- Settings: learning on/off, reset all, reset by category, view and delete learned words, export, import.

---

## 7. Evaluation plan

### 7.1 Benchmark format

Cases are stored as text so that they survive a change of Quick table (Cangjie 3 vs 5 differences change some codes): the Chinese parts are written as characters in braces and encoded by the shipped table at test time.

```
# input-template <TAB> expected-output <TAB> tags <TAB> optional: left context
{你好嗎} hello!	你好嗎 Hello!	mixed,space,autocap
```

Sets:

- **Core set** (below, about 34 cases now, grow to about 150): hand-written, each tagged with the hard case it covers. Gate for CI.
- **HK sentence set** (300–500 sentences): held-out lines from the data track's corpus, HK written Chinese and colloquial Cantonese in roughly equal parts, never used for counts.
- **Code-switch set** (100–200 sentences): real Cantonese–English mixed messages (to be collected or written by the user and other native typists; this is the set that cannot be sourced from formal corpora).
- **Collision set** (generated): every English word in the top 5k and every Chinese word in the top 20k typed in isolation; reports the confusion matrix by length. Tracks the short-token policy.
- **Learning scenarios** (scripted sessions): sequences of (input, user action) with assertions on a later decode, for example "pick 的 for `hi` after 我 twice; then `{我}hi` must give 我的; then 100 days pass; assert the static ranking is back".

### 7.2 Initial core cases

Codes shown are from the prototype table (Cangjie-5-derived) and are illustrative. "Prototype" is the output of the unigram-only prototype for the letter runs, shown to indicate where the baseline already fails. Expected outputs assume: typed spaces are kept between Chinese and English, no automatic spacing, auto-capitalisation on.

| # | Input template | Keys | Expected | Tags | Prototype (unigram) |
|---|---|---|---|---|---|
| 1 | `{你好嗎}` | `ofvdrf` | 你好嗎 | basic | 你好嗎 |
| 2 | `{你好嗎} hello!` | `ofvdrf hello!` | 你好嗎 Hello! | mixed, space kept, punctuation, autocap | 你好嗎 · hello |
| 3 | `hello {你好嗎}` | `hello ofvdrf` | Hello 你好嗎 | English first | hello · 你好嗎 |
| 4 | `{我今日好忙}` | `hionavdpv` | 我今日好忙 | segmentation | correct |
| 5 | `{聽日}meeting{改期}` | `spameetingsktb` | 聽日meeting改期 | English inside Chinese, no spaces | correct |
| 6 | `{我用}iphone` | `hibqiphone` | 我用iPhone | brand, casing | 我用、phone |
| 7 | `ok` | `ok` | OK (做 in slot 2) | short collision, HK embedded English | 做 |
| 8 | `{好}ok` | `vdok` | 好OK | short English after Chinese | 好做 |
| 9 | `on` | `on` | Chinese best, `on` in slot 2; with left context "turn " expect `on` | short collision, context | on |
| 10 | `i` | `i` | Chinese best standalone; `I` when the previous token is English | one-letter | i |
| 11 | `a` | `a` | 日 standalone; `a` when the previous token is English | one-letter | a |
| 12 | `{我}` | `hi` | 我, with 的 and 等 in the first slots | three-way collision | 我 |
| 13 | `{我的}` | `hihi` | 我的 | same code twice, needs bigram | 我我 |
| 14 | `{你食咗飯未}` | `ofovrmoejd` | 你食咗飯未 | Cantonese, function words | 係食咁隻未 |
| 15 | `{多謝你}` | `niyiof` | 多謝你 | 你/係 collision | 多謝係 |
| 16 | `{我哋一齊去睇戲}` | `hirdmyxgibhyi` | 我哋一齊去睇戲 | Cantonese characters (HKSCS) | 我㗎一齊去睇詩 |
| 17 | `{聽日得唔得閒食飯}` | `spahirrhiabovoe` | 聽日得唔得閒食飯 | A-not-A pattern | 聽日我唔得閒食飯 |
| 18 | `{銅鑼灣地鐵站等}` | `crcgengdcgyrhi` | 銅鑼灣地鐵站等 | place name, 等/我 | 銅鑼灣地鐵站我 |
| 19 | `{請}call{我}` | `ybcallhi` | 請call我 | embedded verb | 講call我 |
| 20 | `whatsapp{我}` | `whatsapphi` | WhatsApp我 | brand not in general lexicon | what層比我 |
| 21 | `{我}book{咗枱}` | `hibookrmdr` | 我book咗枱 | English + aspect marker | 我book咁槍 |
| 22 | `{今晚}7{點見}` | `onau7wrbu` | 今晚7點見 | digit boundary, `<num>` context | 今晚 · 回見 |
| 23 | `{買}3{部}iphone 16` | `wc3yliphone 16` | 買3部iPhone 16 | digits, brand, typed space | 買 · 新、phone |
| 24 | `hire` | `hire` | hire (我嚟 in slot 2) | close call, 4 letters | 我嚟 |
| 25 | `chat` | `chat` | chat (分開 in slot 2) | close call | chat |
| 26 | `{聽日}` | `spa` | 聽日 (`spa` in slot 2) | Chinese word that is an English word | correct |
| 27 | `{日本}` | `adm` | 日本 | same | correct |
| 28 | `{人生}` | `ohm` | 人生 | same | correct |
| 29 | `{一早}` | `maj` | 一早 | same | correct |
| 30 | `{佢話}ok{啦}` | `osyrokrt` | 佢話OK啦 | English + particle | 佢話做啦 |
| 31 | `{我喺}mtr{等你}` | `hirfmtrhiof` | 我喺MTR等你 | abbreviation | 我喺一落我係 |
| 32 | `{好}hea` | `vdhea` | 好hea | HK romanised slang | 好後日 |
| 33 | `{香}` then `{港}` typed incrementally | `ha`, `hae`, `haeu` | 香 → stable preedit → 香港; no flicker to an unrelated reading at `hae` | incremental | n/a |
| 34 | `hel`, `hell`, `hello` incrementally | | preedit stays an English prefix from `hel` on | incremental, prefix arc | n/a |

Further cases to add when the interaction is implemented: Z+Space toggle mid-buffer; upper-case long-press forcing English (`Hi` vs 我); apostrophes (`don't`); password field (raw only, no learning); per-segment correction (decode `{多謝你}`, focus last segment, pick 你, assert learning); Backspace undo of a commit; a 60-letter run (auto-commit of the stable prefix); Enter committing raw.

### 7.3 Metrics

| Metric | Definition | Initial target |
|---|---|---|
| Sentence top-1 | exact match of the committed output with no corrections | report; expect 60–75% on the HK set with bigrams |
| Character accuracy | 1 − character error rate (edit distance) of the top-1 output | ≥ 95% on the HK set |
| Top-k sentence | reference is among the first k whole-run candidates (k = 3) | report |
| Language decision accuracy | per run: chosen language equals the reference language; reported by token length (1, 2, 3, 4+) and by direction (false English, false Chinese) | ≥ 99% for 4+; report for 1–3 |
| Slot-2 recovery | when the language decision is wrong, the correct reading is in slot 2 | ≥ 98% |
| Keystrokes per character (KSPC) | simulated user: types the codes, then performs the cheapest correction sequence the UI allows (slot pick, segment focus + pick, paging) until the output matches; total key presses / output characters | compare with classic one-character-at-a-time Quick on the same text (baseline computed by the same simulator: code + selection key + paging per character) |
| Corrections per 100 characters | from the same simulation | report |
| Learning gain | KSPC and top-1 on a user-specific held-out set after replaying N commits of that user's text, vs before | positive and monotone; no regression on the generic set greater than 0.5 points |
| Latency | per-keystroke decode time p50/p95/max over the benchmark, on JVM and on both devices | p95 under 5 ms on the G99, under 12 ms on the old device |
| Footprint | asset size, installed size, heap delta after first decode, cold start to first candidate | file ≤ 7 MB, heap delta ≤ 4 MB, first decode ≤ 80 ms |

### 7.4 JVM-testable harness

The existing tests are plain JUnit 4 on the JVM with no Android dependencies in the engines; the new engine should keep that property.

- `MixedDecoder` takes a `StaticModel` (interface over a `ByteBuffer`) and a `UserModel` (interface; in-memory in tests). No `Context`, no `InputConnection`.
- A `DecoderSession` class models the interaction: `type(char)`, `space()`, `enter()`, `backspace()`, `focus(±1)`, `pick(index)`, `toggle()`, exposing `preedit`, `candidates`, `committedText`. The IME service becomes a thin adapter, as `WubiImeService` is over `WubiEngine` today. All section 7.2 cases, including incremental and correction cases, are scripts against this class.
- `BenchmarkRunner` (a JUnit test and a Gradle task `./gradlew quickBench`): loads the TSV sets, encodes templates with the built table, runs the session and the user simulator, writes a Markdown/CSV report with all metrics and the diff against the previous checked-in baseline (`docs/research/bench-baseline.tsv`). CI fails if the core set regresses.
- `dictgen` self-check runs the core set at data build time, so a bad data update cannot be packaged.
- Parameter tuning (switch costs, `enPrior`, μ, ρ, λ, beam) is a coordinate search over the dev sets by the same runner, offline; the chosen values are constants in the data file's `CLSS` section so they version together with the data they were tuned on.
- Device measurements: one instrumented micro-benchmark that replays the benchmark keystrokes on the device and logs latency percentiles and heap, run manually on both devices before release.

---

## 8. Suggested implementation phases

1. **Data file + reader + unigram lattice** (the prototype, in Kotlin): `dictgen`, `StaticModel`, `MixedDecoder` with ZH and EN arcs, whole-run best only. Benchmark runner in place from day one.
2. **Session and candidate row**: space/Enter/punctuation contract, slot 2, prefix candidates and pinning, incremental columns.
3. **Bigrams** (when the data track delivers counts): format already supports them; add discriminative pruning.
4. **User model**: in-memory first with the scripted learning scenarios, then SQLite persistence, privacy gates, settings.
5. **Polish**: per-segment focus navigation, auto-capitalisation, prefix arcs and hysteresis, tuning, device measurements.

Each phase is shippable behind the mode toggle; the existing Wubi and English paths are untouched.

---

## 9. Risks, unknowns and open questions

### Risks

1. **Bigram data may not exist under an open licence for HK text.** Without it, function-word collisions (你/係, 我/的/等, 咗/咁) stay wrong until the user's own history fixes them. Mitigation: the format and decoder work unigram-only; learning is designed to converge fast in context; a small hand-curated bigram list for the top few hundred colliding function-word pairs would recover much of the gap.
2. **Short-token language decisions will be wrong some of the time whatever we do.** About 5% of Chinese word mass collides with English words, concentrated in 1–3 letters. The design goal is "one key to fix, and it stays fixed", not zero errors.
3. **Cangjie 3 vs 5.** Most Hong Kong users learned Quick on the Microsoft table (Cangjie 3 based). Some characters have different first/last letters between versions. The prototype used a Cangjie-5-derived table. The shipped table should accept both where they differ (multiple codes per character are already supported by the format) or follow the user's choice.
4. **English coverage for HK usage**: brands, abbreviations, romanised Cantonese (hea, chur, sor), names. A general 30k list is not enough (see prototype failures). Needs a curated list plus fast user-word creation.
5. **Flicker and trust.** Whole-run re-ranking as the user types can change earlier characters. Mitigations are in the design (hysteresis, prefix arcs, auto-commit of stable prefix) but need tuning with a real user on the device.
6. **Single candidate row is tight** for whole-sentence alternatives plus per-segment candidates. The slot order in 4.7 is a proposal; it needs a usability pass.
7. **Performance on the old device** is estimated, not measured. The beam and candidate caps are the knobs.
8. **Licences.** RIME tables are LGPL-3.0 (one file header says GPL); frequency data is LGPL-3.0 / CC-BY-4.0. The repo has no top-level licence file. Compiling LGPL data into a binary asset needs the text sources and build tool to remain available, which the proposed pipeline does by design.
9. **Learning can entrench mistakes** (a wrong pick accepted by accident). Mitigations: weak weights for non-explicit commits, decay, undo on Backspace, "forget" action.
10. **`z`.** It is not a Quick letter and the device uses Z as a function-layer key. If a short tap on Z produces a letter, it is a free English signal; if some users expect `z` as a wildcard or for symbols (as in some Quick implementations), that conflicts.

### Open questions for the user

1. **Space semantics**: is "Space commits the current run; a space after Chinese is only emitted if English follows" the behaviour you want? Or should Space select the first candidate for the focused segment only (classic Quick feel)?
2. **Automatic spacing** between Chinese and inline English typed with no space (`聽日meeting改期` vs `聽日 meeting 改期`): off, on, or a setting?
3. **Default for short ambiguous tokens** (`on`, `ok`, `i`, `a`, `go`): Chinese by default with English in slot 2, as proposed? Any tokens you want pinned to English from the start (`ok`)?
4. **How long do you typically type before committing** — a phrase (4–8 characters) or a whole sentence? This sets the buffer cap, the auto-commit rule and how much n-best matters.
5. **One-letter codes**: do you type characters such as 日, 月, 人 as single letters mid-stream, or do you expect to add a separator? (The design assumes no separator.)
6. **Which Quick table do your fingers know** — Microsoft/Cangjie 3 or Cangjie 5 — and should both be accepted?
7. **Candidate selection keys** on the physical keyboard: digits, or the existing paging scheme? Needed to finalise the KSPC simulator.
8. **APK budget**: is about +3 MB (500k bigrams) acceptable, or should the first version stay near +2 MB?
9. **Learning defaults**: on by default? Is automatic phrase creation after two identical commits acceptable, or should new words need an explicit action?
10. **Punctuation**: should `,` `.` `?` `!` after Chinese become full-width automatically in mixed mode?
11. **Simplified output or Mandarin-oriented vocabulary**: out of scope, or should the data keep the option open?
12. **Backup**: should the learned data be included in Android cloud backup, or stay device-only with manual export (proposed)?
