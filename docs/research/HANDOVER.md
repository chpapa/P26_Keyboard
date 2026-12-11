# Handover: implement HK 速成 (Quick) + English, milestones M0–M7

Use this note to start a new Claude Code session in `/Users/chpapa/Workspaces/P26_Keyboard`. Research finished on 2026-12-11 and the plan is approved, so this session implements it.

## 1. Read first, in this order

1. `docs/research/05-implementation-plan.md`: **the plan, and the source of truth.** Where it disagrees with anything else, including `docs/PassportWubi86_Codex_Handoff.md`, the plan wins.
2. `docs/research/01-codebase-integration.md`: code map with `file:line` references, and the conflicts with today's key rules.
3. `docs/research/03-algorithm-and-db.md`: lattice, binary format, learning, and the 34 benchmark cases. Section 4.1 of the plan lists what was removed from this design. Its paper citations were written from memory: check them before you cite them.
4. `docs/research/02-data-sources.md`: data sources, licences, URLs, and the Cangjie 3 vs 5 findings.
5. `docs/research/04-prior-art-ux.md`: background only. The interaction is already decided.
6. `docs/research/prototypes/`: throwaway Python prototypes and a draft Quick table (see its README).

## 2. What we are building (summary of plan §1)

A new **Hong Kong Traditional (HKSCS) profile** with 速成 and English in one stream, following **OmuType's model**:

- Letters compose **inline** in the text field.
- **Space** commits the raw letters as English, then a space. **Enter** commits the raw letters. Neither one ever converts.
- Chinese is committed **only** when the user picks a candidate, by touch or with **Z + Q…O (1–9)**. **Z+P** goes to the next page while composing.
- Candidates mix whole-run readings and prefixes. For `ofvdrfhello`: 1 = 你好嗎hello, 2 = 你好嗎, then shorter prefixes and single characters. A prefix pick leaves the rest composing.
- A capital letter (long-press) forces English for that token. Backspace deletes the last letter. **Backspace straight after a pick undoes it** and restores the codes, even when a remainder is still composing.
- The X edit layer works only with an empty buffer, as today. Never use holding Space as a gesture: the P26's hardware keys are only A–Z, Space, Enter and Backspace.
- **Settings:**
  - Quick variant: Cangjie 3 (default) or Cangjie 5
  - Auto-space between Chinese and English: **off**
  - Full-width punctuation after Chinese: **off**
  - English auto-capitalise: the existing switch, applied only at real sentence starts
  - Learning: **on**, with a switch and a "clear learned data" action
- **Learning** comes only from explicit picks. It is off in password and URL fields and when `IME_FLAG_NO_PERSONALIZED_LEARNING` is set. Store it in `noBackupFilesDir`.
- **Out of scope:** Cangjie input, Traditional output for Wubi, typo tolerance, fixed-order mode. Wubi behaviour stays frozen.
- **Data:** LGPL, CC BY, CC BY-SA and ODbL are all acceptable; keep a notice for each source. APK growth of about 3 MB is acceptable.

## 3. Milestones and order (plan §6)

| # | Milestone | Depends on | Can run with |
|---|---|---|---|
| M0 | Extract `InputSession` + `EditorPort` + `FakeEditor`, write characterisation tests first, add the `Candidate` model, `FnCharacter(text, keyCode)`, and scaffold `:quickcore` / `:dictgen`. **No behaviour change.** | — | M1 |
| M1 | `:dictgen` Stage A/B, Quick table (Unihan Cangjie 3 with HKSCS-2016 / cin-tables corrections, plus a Cangjie 5 index), `quick.bin`, notices | — | M0 |
| M2 | HK profile, phrase lookup only, inline composing, all key rules in plan §2.6, undo, field policy, zh-HK strings. **First usable release.** | M0, M1 | M3, M4 |
| M3 | Continuous decoder (lattice, unigram), benchmark runner and baseline | M1 | M2 |
| M4 | Bigram LM from corpora, size check | M1, lands after M3 | M2, M3 |
| M5 | Learning (in-memory model, SQLite store, undo rollback, settings) | M2, M3 | M6 |
| M6 | Auto-capitalise, auto-space and full-width rules (`TextPolicies`) | M2 | M5 |
| M7 | Device checks, tuning on the benchmark, READMEs, CHANGELOG, NOTICE index | all | — |

**Suggested way to run it.** Do M0 and M1 in parallel, for example as two agents in separate git worktrees: they share no code. Then M2 and M3 (and M4 data prep) in parallel, then M5 and M6, then M7. Review and merge one milestone at a time. Each milestone must leave the app releasable with all tests green.

## 4. Working rules

- **Build and test:** JDK 21 and Android SDK 36. Run `./gradlew testDebugUnitTest assembleDebug` (on Windows: `.\gradlew.bat`). The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
- **Branches:**
  - Work on a branch per milestone (`quick/m0-session`, `quick/m1-dictgen`, …), never directly on `main`.
  - Commit only when the user agrees, and never push without asking.
  - `origin` is the user's fork; `upstream` is `coffeemirror/P26_Keyboard`. Don't open PRs against upstream.
- **M0 discipline:** write tests that pin today's Wubi and English behaviour before moving any logic. Never change behaviour in the same commit as a refactor.
- **Data downloads** are untrusted. Put each in its own empty directory outside the repo (the session scratchpad), never execute anything from them, and run Python with `-I`. Only compiled outputs and notices go into the repo. The source URLs and the maintainer-run "prepare" step are documented in plan §3.
- **Device testing:** only the user can run the P26 / G99 device checks (plan §5.3). Ask for them at the end of M2 and in M7. Check early in M2 that HKSCS characters outside the BMP render on the Android 11 device.

## 5. Open items outside the code

- **Licence:** the repo and upstream have no LICENSE file (plan §3.6). The user should ask upstream to add one (Apache-2.0 or MIT suggested) before a public release. It does not block development.
- **Git state at handover:** `gradlew` has a staged mode change (100644 → 100755; harmless, the user's own). `docs/research/` is untracked: commit it as the first commit on the M0 branch, or on `main` if the user agrees.

## 6. Kick-off prompt for the new session

> Read `docs/research/HANDOVER.md` and `docs/research/05-implementation-plan.md`, then implement M0–M7 in the order and parallel tracks given there. Start with M0 and M1 in parallel. Stop for my review after each milestone, show me the test results, and ask before committing or pushing. Ask me to run the device checks when M2 is ready.
