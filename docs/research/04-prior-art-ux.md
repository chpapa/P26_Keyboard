# 04 — Prior-art UX: continuous 速成 (Quick) input mixed with English

Research date: 2026-12-11. Desk research only. I did not install or run any app. Every claim is tagged:

- **[F]** Confirmed fact. The source URL is in the same bullet or in the source table of that section.
- **[V]** Vendor claim. The vendor's own site, store listing or changelog says it, and nobody has checked it independently.
- **[I]** My inference from the evidence. Not verified.
- **[?]** Unknown. This goes into the hands-on checklist (§4) or the open questions (§5).

Target behaviour, as briefed: `ofvdrf` → 你好嗎, and `ofvdrf hello!` → `你好嗎 Hello!` (the space and punctuation are kept; English auto-capitalisation is a setting). The output is Hong Kong Traditional with HKSCS. The UI is one candidate row, driven from physical keys. The repo's key handler (`KeyInterpreter.kt`) only sees **A–Z, Space, Enter and Backspace**. There is no Shift, no Alt and no number row. Digits and symbols come only from the held‑Z layer.

Quick code sanity check, used throughout this document: 你 = 人弓火 → `of`, 好 = 女弓木 → `vd`, 嗎 = 口尸手火 → `rf` (OmuType's own page gives "人火 女木 口火"). A Quick code is 1–2 letters per character, so **segmenting a run of letters is inherently ambiguous**. `ofvdrf` can be read as `of|vd|rf`, `o|fv|d|rf`, and so on.

---

## 1. Per-product findings

### 1.1 OmuType (Android / iOS / Mac), by Alano Tech Pte. Ltd.

OmuType is very new and changes quickly. Its release notes for continuous Quick and Cangjie run from 20 Oct to 10 Dec 2026, with near-daily releases, so behaviour may already differ from what is documented here. **I found no public source code**: a GitHub search found nothing, and the site links to no repository.

| Topic | Finding | Tag / source |
|---|---|---|
| Continuous Quick | "一路打速成碼，唔使逐隻揀，打完成句自動出" ("type Quick codes straight through without picking each character; the sentence comes out when you finish"). You type each character's first and last code. The candidate row shows the whole sentence while you type. Example from the listing: "ofvdrf gives 你好嗎". | [V] https://omutype.co/quick , https://omutype.co/en/quick , Play listing https://play.google.com/store/apps/details?id=com.omutype.keyboard |
| Name / setting | 速成連打. Path: Settings › 中文輸入法 › 速成 › 打法 › **智能排序**, the default on new installs. The alternative, **「跟 Windows」**, picks one character at a time with fixed positions, "just like Microsoft Quick". Example: "竹戈 7 = 我". | [V] same pages |
| Accuracy claim | 92% sentence accuracy, measured as "the correct sentence appears among the first 8 candidates" on everyday HK sentences. **Top‑1 accuracy is not given**, so the strip must make alternatives easy to reach. | [V] /en/quick; [I] for the design conclusion |
| Engine | Ranking for 速成/倉頡 連打 "參考開源輸入法 Rime 嘅「八股文」做法". Phrase statistics come from JACKCHAN000's public Cantonese language model. Since 1066 (23 Nov 2026) it uses an in-house "專有技術" engine. It runs on-device and works offline. | [V] https://omutype.co/en/technology , https://omutype.co/updates |
| English mixing | "英文同速成碼喺同一行出，唔使轉鍵盤，冇中／英鍵" ("English and Quick codes share one row, no keyboard switch, no 中/英 key"). Example: 我今日好 busy. Release 1033: "中英夾雜連打：短英文字、人名同品牌名都打到". Release 1062: "成句準咗好多，中英夾雜都得". **The detection is automatic**: English and Chinese are ranked together and there is no mode key. | [V] /quick, /updates |
| English-first option | Release 1023 (20 Oct): "速成新增英文先決" ("New English-first option for Quick"). So the default is Chinese-first, and an opt-in English-first ranking exists. Release 1056: under English-first, letters typed after a word no longer turn into a Keyword. Cangjie also ranks common English words (if/in/do/go) ahead of rare radicals. | [V] /updates; [I] that the default is Chinese-first |
| Commit | On the touch keyboard you tap the sentence in the candidate row. Mac release 1035m: "速成打一個碼，撳空格就出字" (one Quick code + Space outputs the character). Mac release 1072m: "撳住 Shift + 1–9 揀聯想，空格轉頁，直接撳數字就打數字" (Shift+1–9 picks a suggestion, Space pages, bare digits type digits; this is a setting). For physical keyboards, release 1029 says "實體鍵盤 Enter 更似電腦" ("Enter behaves more like a computer"). | [V] /updates. [?] exactly what Space and Enter do on an Android hardware keyboard |
| Partial commit | "想先揀頭幾個字都得，剩低嘅碼會留住等你繼續" (you can pick just the first few characters; the remaining codes stay for you to continue). | [V] /quick |
| Per-character correction | Release 1062 (20 Nov): "選字列表：成句入面邊個字唔啱，可以逐個字換" (in the candidate list you can swap any wrong character of the sentence one by one). The gesture or layout is not described. | [V] /updates; [?] UI |
| Typo tolerance | A neighbouring key hit during fast typing still finds the sentence. Cangjie: "打錯一兩粒碼，都搵得返". | [V] /en/quick, /updates |
| Backspace on English | Releases 1070 / 1072m: "刪咗英文字尾再補返，會駁返做一個字（例如 prob 刪一下再打 lem，會變 problem）" (delete the end of an English word and retype it, and it rejoins into one word). | [V] /updates |
| Spaces | Play listing: "Auto spaces between Chinese and English". Release 1050: on iPhone, English words typed in sequence no longer gain an extra space. Mac 1050m: "揀字後唔會多咗個空格". Release 1030: "改字唔會食咗空格". **Auto-spacing caused several bugs.** | [V] Play listing, /updates |
| Capitalisation | Release 1030: "大楷英文唔會亂改" / "Capitals you type stay as typed". Mac 1035m: "中文入面撳實 Shift 打英文，唔會成個字變大楷". | [V] /updates |
| Stable strip | Release 1069: "the candidate bar no longer jumps as you type" (Android). Release 1045: "揀過嘅字，喺選字列同展開都排得一樣". | [V] /updates |
| Learning | "上次揀過嘅讀法，下次打同樣嘅碼就排先" (the reading you picked last time ranks first next time). Release 1047: a backup file "carries what typing has learnt". User Keywords (names and brands) are recognised mid-sentence. Release 1097: a Keyword can have a shortcut (e.g. `ad` → an address). The technology page says automatic learning from typing was tried and removed, and that only user-added or user-confirmed vocabulary is kept. **This partly contradicts the "remembers your picks" claim.** [?] | [V] /quick, /updates, /technology |
| Physical keyboard | Release 1023: "新：支援實體鍵盤". The comparison page lists "Physical keyboards: Bluetooth, USB" as Android-only. | [V] /updates, https://omutype.co/en/compare |
| Privacy fields | Passwords, usernames and number fields get no AI and nothing leaves the phone. | [V] Play listing |

### 1.2 Kaiboard 中英混合鍵盤 (iOS), by Alpha Tech HK Limited

Kaiboard is closed source: I found no repository, and the App Store lists Alpha Tech HK Limited as the developer. It is an iOS keyboard extension, and **Apple does not deliver hardware-keyboard events to third-party keyboard extensions** (Cantoboard FAQ, https://github.com/Cantoboard/Cantoboard). Kaiboard is therefore a touch-only reference, and none of its behaviour carries over directly to physical keys. [F for the API limit, I for applying it to Kaiboard]

| Topic | Finding | Tag / source |
|---|---|---|
| Continuous Quick | 「速成詞語連打」 and 「倉頡詞語連打」 were added in v1.3 (2015). Release 2.0.0 (Oct 2026) says "better phrase typing". Release 1.9.11 (Sep 2024) says "速成：新增三碼模式". Cantonese-Jyutping 詞語連打 is a paid add-on (HK$22). Quick chaining appears to be free. | [F] App Store https://apps.apple.com/hk/app/kaiboard-中英混合鍵盤/id946910980 ; newmobilelife 2015/2023 articles |
| Chain length | A LIHKG thread reportedly says Kaiboard only chains about two words, and that mixing Chinese and English needs a space between them. **This is low confidence**: I could not open LIHKG (it returned HTTP 402), so this comes from a search-engine summary of https://lihkg.com/thread/3638116/page/1 . Another poster in the same thread says Gboard predicts better. | [?] |
| English mixing | "從此只需一個鍵盤，便可以同時輸入中文及英文". One write-up says that when the 首碼+尾碼 forms Chinese, a Chinese 選字表 appears, and otherwise the input is English by default. | [V] https://kaiboard.app/ ; [F] the article https://www.newmobilelife.com/2023/10/16/kaiboard-input-method/ |
| Returning to Chinese after English | The features page has an FAQ entry, 「如何在打英文後轉回輸入中文字碼？」. The answers are: tap Ⓧ beside the candidate bar or the space bar, **tap Space and then type the code**, or swipe up on the candidate bar. **[I]** This suggests that once the buffer is treated as an English word, later letters keep extending the English word until a delimiter. In other words, Space is the token boundary. | [F] https://kaiboard.app/features/ |
| Commit / selection | You turn on 「空白鍵字輔助鍵」 in settings. A 選字 key then selects the first candidate, and you swipe left or right on the space bar to choose other candidates. For English, a left-to-right swipe on the space bar shows 英文詞彙修正 (spelling corrections). Candidate order follows the priority of the IMEs in the 包含 list. | [F] /features/ |
| Kaiboard-like clone (evidence for the model) | Mixboard (Android, open source on GitHub, licence not stated) says it is modelled on Kaiboard: "type English as normal, and the bar above the keys shows 速成 characters for the same letters at the same time". **Tapping a candidate converts the letters to Chinese. The leftmost grey candidate keeps the English with no space. Space keeps the English and adds a space.** | [F] https://github.com/KevinWg128/Mixboard ; [I] that Kaiboard itself behaves this way |
| Learning / settings | v1.3 added "自動根據常用度排列候選字" (candidates ordered by frequency of use). A phrase-prediction feature exists. You can import CIN tables. Everything works offline, and the listing says "Data Not Collected". | [F] App Store, newmobilelife 2015 |
| User sentiment | Praise: "type both Chinese and English seamlessly" (2025 review). Complaints: "the typing is very inaccurate" (Mar 2025), and a 連打 purchase that did not work after a restore (2020). | [F] App Store reviews |

### 1.3 Gboard (Android / iOS), 速成

- [F] Gboard includes 速成, 倉頡 3/5, 粵拼 and others. Source: HK01, https://www.hk01.com/數碼生活/182857/ .
- [V] OmuType's comparison page says Gboard's Quick and Cangjie need a keyboard switch to type English. Source: https://omutype.co/en/compare . This is a competitor's claim.
- [?] I found no source on whether Gboard 速成 decodes continuous multi-character runs. I also found nothing on how it behaves with a hardware keyboard. The user can check both (§4).

### 1.4 iOS built-in 速成

- [F] It is enabled under Settings › General › Keyboard. Quick takes the first and last Cangjie codes, at most 2. Source: https://www.xn--0vqu8au0tro7d.com/sucheng .
- [?] I found no evidence of a sentence-level 連打 or of mixing English into the same row. The OmuType comparison says English needs a switch. With a hardware keyboard, the iPad and Mac Chinese IMEs typically use Shift or Caps Lock to toggle Chinese and English. That is not verified for iPhone 速成.

### 1.5 RIME family (librime, rime-quick, melt_eng / rime-ice, Cantoboard, TypeDuck)

- [F] RIME has an 〖八股文〗 grammar plugin, librime-octagram (BSD-3-Clause), which adds a sentence-level language model to composition. Source: https://github.com/lotem/librime-octagram . OmuType says its ranking follows this approach.
- [F] **melt_eng** ("Easy English Nano") puts English words into the same candidate list as Chinese. **Capitalisation is driven by the typed case**: input `To` gives `Tool`, and `TO` gives `TOOL`. You add words by typing `word--`, which saves them to `melt_eng_custom.dict.yaml`. "不会生成自造词" (no automatic words are created, which avoids pollution from typos). If Chinese candidates get in the way of an English word, you press Shift partway through to force English. Sources: https://github.com/tumuyan/rime-melt , https://github.com/iDvel/rime-ice .
- [F] **Cantoboard** (iOS, uses librime) supports 粵拼, 速成, 倉頡, 筆劃 and 普通話拼音, and mixes Chinese and English without switching. Swiping up on the candidate bar re-sorts candidates by radical, stroke count or Jyutping. **It has no hardware keyboard support** because of the iOS API limit. Source: https://github.com/Cantoboard/Cantoboard .
- [F] **TypeDuck** (EdUHK, all platforms) focuses on Jyutping. It offers "混合英文輸入，不需轉換鍵盤", and **English is confirmed with Enter**. Multi-character words need no per-character picking, and it remembers combinations you have typed. Source: https://typeduck.hk/features/ . I found no evidence of Quick 連打.
- [I] General RIME behaviour, which I know well but did not fetch for this report: choosing a candidate that covers only the first part of the input commits that part and keeps the rest composing. This is the same "pick first few characters" pattern OmuType uses. On desktop, number keys select, `-`/`=` or `,`/`.` page, and Left/Right move the caret between segments.

### 1.6 Other Hong Kong / Android mixed keyboards

- [F] **GInput** (Android, Apache-2.0, https://github.com/JetPiggy/GInput) has 「連打：速成和倉頡可以連續打幾個字的碼，候選列出整句（hivddpof →「我好想你」），會記住你打過的搭配；**預設關閉**」. **Its space bar is split in two: one half selects Chinese, the other half writes English.** It also has 智能刪空格 and 智能全形標點. Quick punctuation uses Windows codes (e.g. `zd` → 。). It is pure Kotlin with SQLite. **It is the most directly reusable open-source reference for an Android 速成連打 engine and UX.**
- [F] **Mixboard** (see §1.2) puts password and email fields into plain English automatically and learns nothing there. Punctuation follows context: Chinese sentences get ，。 and all-English sentences get , . .
- [F] DCFever's roundup (https://www.dcfever.com/news/readnews.php?id=36947) covers Mixed Chinese Keyboard Plus and Mixed Simplified Cangjie (Android 速成+English, English→Chinese translation) as well as Kaiboard and Cantoboard. It does not describe their interaction mechanics.

### 1.7 Physical-keyboard precedents

- **Microsoft Quick / Changjie (Windows).** [F] In the conversion window, number keys select, Space pages down, ↑/↓ move the focus, and Enter selects the focused candidate. Associated phrases are picked with **Shift+number**. A "Use previous version" toggle exists. Source: https://support.microsoft.com/help/5001290 . [I, common knowledge] It works one character at a time, with Shift toggling Chinese/English mode. OmuType's 「跟 Windows」 mode exists because experienced Quick users rely on these **fixed positions and number selection**.
- **BlackBerry.** [F] The Passport (BB10) supports Cangjie, handwriting and Wubihua. Quick is not listed. Source: Passport manual, https://www.manualsdir.com/manuals/696551/blackberry-passport.html?page=170 . The BlackBerry Keyboard for Android (Priv/KEYone/Key2) added Pinyin and Cangjie with quick language switching on the physical keyboard (https://blogs.blackberry.com/2016/08/...). Its prediction bar sits above the keyboard, and you **swipe across the touch-sensitive keyboard or bar to scroll predictions**. [I] BB10's signature interaction, flicking a prediction up from the capacitive keyboard, depends on touch-sensitive keys. The handoff (§13) excludes Passport capacitive gestures from V1.

---

## 2. Synthesised patterns and pitfalls

### 2.1 Patterns that recur

1. **Whole-sentence top candidate, with alternatives in the same row** (OmuType, GInput). The first slot is the decoded sentence. Later slots are other sentences, prefixes or single characters.
2. **Prefix commit.** Picking a shorter candidate commits only the characters it covers and leaves the remaining codes in the buffer (OmuType, RIME). **This is the cheapest form of per-segment correction, and it fits a single row well.**
3. **Per-character swap inside the sentence.** OmuType added this in Nov 2026, which suggests prefix commit alone was not enough. On touch screens it lives in an expanded list. Physical keys need a dedicated focus-and-cycle mechanism.
4. **English detection.** There are three approaches:
   - Implicit ranking, where English and Chinese compete in one row (OmuType, Cantoboard, melt_eng).
   - Literal English as a fixed slot, with Space meaning "keep English" (the Kaiboard/Mixboard model).
   - A key split: half the space bar picks Chinese and half picks English (GInput).
   Every product also offers a **ranking bias toggle** (OmuType's 英文先決) or a **force key** (Shift in RIME and Windows).
5. **Typed case as the force-English signal** (melt_eng: `To` → Tool). A capital letter can't be a Quick code, so it is an unambiguous signal.
6. **Auto-spacing at the Chinese/English boundary** (OmuType). It is a feature, but it is also the area with the most follow-up bug fixes.
7. **A fixed-position mode for experts** (OmuType's 「跟 Windows」, Kaiboard's Windows order in an unwire review). Muscle memory beats a "smart" order for single characters.
8. **Learning from user picks**, with opt-in or explicit dictionaries (melt_eng `--`, OmuType Keywords, GInput's default-off 連打 with pair learning).

### 2.2 Pitfalls (complaints, and fixes vendors had to ship)

| Pitfall | Evidence | Implication for us |
|---|---|---|
| Quick codes collide with short English words (`if`, `in`, `do`, `go`, `hi`, `on`, `an`, `is`, `we`, `me`) | OmuType 1056 had to rank "if/in/do/go" English first in Cangjie, and added 英文先決 | Never decide a 1–2 letter token automatically without showing the other reading in slot 2. Provide a force key. |
| Chinese typed straight after English becomes English letters | OmuType Mac 1036m fix | The boundary between an English token and the next codes needs an explicit or well-tested rule. Kaiboard reportedly needs a space. |
| Extra or eaten spaces | OmuType 1030, 1050, 1050m | Make space handling deterministic and visible. Do not insert spaces the user did not type unless a setting allows it. |
| Capitals mangled | OmuType 1030, 1035m | Typed case wins. Auto-capitalisation applies only to an all-lowercase token at the start of a sentence. |
| The strip jumps or reorders as you type | OmuType 1045, 1069 | Keep slot widths stable and keep the literal-code slot in a fixed position. |
| The same pick output twice | OmuType 1034m | Commit must clear the buffer atomically. |
| Low top-1 accuracy on long runs | OmuType counts success as "in the top 8" | Alternatives and correction are core, not an extra. Commit-as-you-go (shorter runs) is safer. |
| Accuracy regressions over time | Kaiboard 2025 review | Deterministic, testable decoding. Keep the HK phrase list and dictionary user-editable, as with Wubi. |
| Learning conflicts with fixed positions | OmuType has both "picks rank first" and the 「跟 Windows」 escape | Make learning optional, and never apply it in a fixed-order mode. |

---

## 3. Interaction proposals for P26 (one row, physical keys only)

Shared assumptions for all three proposals:

- A new **速成連打 profile**, alongside Wubi.
- **Z layer unchanged.** Z+letters still give ASCII digits and symbols, Z+Space toggles 中/EN, and Z+Enter gives a newline.
- Long-press of a letter still gives a capital.
- The X edit layer still requires an empty buffer.
- Rendering on the one row: `[segmented sentence with the focus underlined] │ alt1 alt2 … │ raw`. Codes are shown under or after the text only while composing. The raw code (e.g. `ofvdrf`) always sits in one fixed position (rightmost, or in a hint) so Enter's effect is predictable.

### Proposal A — Token-at-a-time (the Kaiboard/Mixboard model, simplest)

The buffer holds one *token*: letters up to the next Space or punctuation.

| Key | Behaviour |
|---|---|
| Letters | Append. The strip shows: slot 1 = best decode (a Chinese sentence, or the English word if the token is a dictionary word and the Chinese score is low); slot 2 = the other language's reading, which is **always present**; then shorter-prefix and single-character alternatives. |
| **Space** | Commit slot 1. Then insert a literal space **only if** the committed text or the next token is English, or as a setting ("space after Chinese: keep / drop"). Example: `ofvdrf␣hello␣` → `你好嗎 hello ` with the "keep" setting. To reproduce `你好嗎 Hello!` exactly, the setting must be "keep", and auto-capitalisation must treat a Chinese-to-English boundary as a sentence start. [?] |
| Enter | Commit the raw code, unchanged from Wubi (and the TypeDuck precedent). |
| Z+punctuation | Commit slot 1, then the ASCII symbol. `hello` + Z+B → `hello!`. |
| Long-press the first letter of a token | **Forces English.** The token starts with a capital, which can never be a Quick code (melt_eng precedent). The rest of the token is shown as literal English. Today a long press commits the capital immediately. In this profile the capital would start an English token instead. |
| Force Chinese | Slot 2 covers the English-ranked case. Proposed shortcut: **double-tap Space** within 300 ms of a commit means "the last commit was English, swap it to the Chinese reading", and vice versa. [I] This needs testing. It is mainly a safety net. |
| Backspace | Removes the last code letter and re-decodes. Directly after a commit, see the cross-cutting rule below. |
| Alternatives | Touch tap, as Wubi already allows, or the Space-hold correction mode from Proposal B. |

- Pros: easy to explain, and the Space semantics stay close to Wubi. Short tokens mean higher top‑1 accuracy and less need for per-segment correction. It reproduces the brief's example.
- Cons: you must press Space between phrases, which Kaiboard users reportedly also have to do. There is no cross-token context. `ofvdrfhello` with no space would be decoded as one Chinese-or-mixed token.

### Proposal B — Sentence buffer with a Space-hold correction mode (the OmuType model on physical keys)

The buffer holds codes, English tokens and typed spaces until an explicit commit, so the whole clause can be corrected before it reaches the editor.

| Key | Behaviour |
|---|---|
| Letters / Space while composing | Letters append. A typed Space is a literal separator inside the buffer and marks a hard token boundary. It is shown as a space in the strip. |
| **Z+punctuation** or **Enter** | Enter commits the decoded clause. Z+punctuation commits the decoded clause plus the symbol. **This changes Enter's meaning in this profile.** Raw-code commit would move to a new chord, e.g. Z+Enter while composing (today Z+Enter "finishes coding then newline"). |
| **Hold Space ≥ 450 ms while composing** (unused today; hold Space with an empty buffer keeps auto-repeat) | Enters **correction mode**. The first segment gets focus, and the strip shows that segment's alternatives. Inside the mode: **J/L** move the focus left or right; **K/I** or **Space** cycle the alternatives; **H** or **;** split/merge the segment boundary (re-segment `o|fv` ↔ `of|v`); **E** toggles the focused token between English and Chinese; **Enter** commits the whole clause; **Backspace** or Space-hold again leaves the mode. Letters are commands only inside the mode, so there is no conflict with Quick codes, unlike reusing the X layer mid-buffer. |
| Backspace (normal) | Removes the last code letter. If the buffer ends in an English token, that token is edited, with OmuType-style rejoin. |
| Prefix commit | A **tap** on slot 2+ commits the prefix it covers and leaves the rest in the buffer. |

- Pros: closest to the apps the user likes (full-sentence decoding, per-character swap). The correction mode gives physical-key access to every segment without touch. There is no collision with `x` as a code.
- Cons: a mode, with discoverability problems, so a hint is needed in the strip, like the existing Z/X hints. Enter changes meaning. Text reaches the editor later, which matters in chat apps that read draft text. The decoder is harder to build: it needs a phrase LM to beat the 92%-in-top‑8 accuracy.

### Proposal C — Commit-as-you-go hybrid (A's keys, B's correction)

Same keys as A: Space commits plus a separator, and Enter commits raw. The changes are:

1. **Auto-commit of a stable prefix.** When the buffer exceeds N characters (e.g. 6) and the decoder's first k characters have not changed for the last 2 keystrokes, those k characters are committed silently. This keeps the strip short and bounds the latency of the decoder.
2. **Hold Space ≥ 450 ms** opens B's correction mode over the current buffer *and* the last committed token, which is still remembered.
3. **Backspace immediately after a commit** (before any other key, within the same field) **reverts** the last committed Chinese text to its codes in the buffer. This is the Gboard/Japanese-IME "undo conversion" pattern. A second Backspace deletes a code letter as usual. A setting turns this off for people who expect a raw delete.

- Pros: it keeps Wubi's mental model (Space = accept, Enter = raw) and still offers a sentence-level fix path. The revert-on-Backspace makes wrong conversions cheap to fix.
- Cons: the auto-commit thresholds need tuning on the device. Revert-on-Backspace surprises some users, so it should be off by default or announced in the strip ("⌫ 還原碼").

### Cross-cutting recommendations

- **Keep the raw-code slot fixed**, and keep a fixed-position single-character mode (「跟 Windows」 equivalent) as a setting.
- **Typed case wins.** Auto-capitalise only an all-lowercase English token at the start of a sentence, and only if the setting is on.
- **No automatic spaces** that the user did not type, except as an opt-in. Today's Wubi rule is "no space appended", and the OmuType fixes show the risk.
- **Learning** (raising a reading the user picked) conflicts with handoff §13 (no auto-learning or frequency sorting). Make it opt-in and stored locally, or limit it to explicit additions to a user dictionary, in the style of melt_eng `--`.
- **Password and email fields:** plain English, no decoding and no learning (Mixboard/OmuType precedent).

Recommendation: **ship A first**, which reproduces the brief's example with the least risk. Design the decoder API around B's segment model (a list of segments, each with a code span and ranked readings) so that the Space-hold correction mode (B/C) can be added without rework.

---

## 4. Hands-on checklist (for the user, who owns the apps)

Run each input in a plain notes app. Note (a) what the strip shows after **each** key, (b) what Space, Enter and Backspace do, and (c) exactly what text reaches the field, including spaces. **Important:** OmuType supports hardware keyboards on Android, so install it **on the P26 itself** and run the list with the physical keys. Then repeat on touch. Kaiboard can only be tested on touch, because of the iOS limit.

| # | Input | Observe |
|---|---|---|
| 1 | `ofvdrf` | Is the top candidate 你好嗎? What else is in the row (prefixes, single characters, English)? Is the raw `ofvdrf` visible anywhere? |
| 2 | `ofvdrf` then Space; repeat with Enter | Does Space commit the sentence, page, or insert a space? Does Enter commit Chinese or raw letters? (OmuType says "Enter more like a computer".) |
| 3 | `ofvdrf hello!` (type the space; ! via the symbol key) | The exact output: is there a space between 你好嗎 and Hello? Is hello capitalised? Is ! half-width or full-width? |
| 4 | `ofvdrfhello` (no space) | Does it split into 你好嗎 + hello automatically? Is a space inserted? |
| 5 | `hello` then `ofvdrf` | Is Chinese typed straight after English read as Chinese or appended to English (the OmuType 1036m bug)? Does Kaiboard need Space or Ⓧ? |
| 6 | Single tokens `if`, `go`, `do`, `hi`, `on`, `me`, `we` followed by Space | Which language wins? Is the other reading visible? Repeat with OmuType 英文先決 on and off. |
| 7 | `ofvdrf`, then change only 好 to another `vd` character | How do you reach a per-character alternative (OmuType 1062)? Count keystrokes or taps. Is it possible with physical keys? |
| 8 | `ofvdrf`, pick only the 你 prefix | Do `vdrf` stay in the buffer? How does the row re-render? |
| 9 | `ofvdrg` (typo in the last key) | Does it still give 你好嗎 (typo tolerance)? Is the typo-tolerant result marked? |
| 10 | A long sentence, e.g. 我今日好忙 then `busy` (look up the codes) and a 10+ character run | How long a run decodes correctly? Is there a length limit? Does the strip scroll or truncate? |
| 11 | Backspace mid-composition, and Backspace right after a commit | Does it delete a code letter, a character, or revert to codes? Try `problem` → delete 3 → retype (the OmuType 1070 rejoin). |
| 12 | A capital first letter (Shift or long-press) on a token that is also a Quick code, e.g. `If` | Does a capital force English? Does Shift-held mid-Chinese avoid all-caps (1035m)? |
| 13 | Choose a non-first reading 3 times, then retype the same codes | Is it ranked first now (learning)? Does that survive "跟 Windows" mode? Can learning be turned off or cleared? |
| 14 | Settings screen | List every setting related to 速成 and mixing (打法, 英文先決, auto-space, capitalisation, punctuation width, learning). Screenshot them. |
| 15 | Password field, URL/email field | Is decoding suppressed? |
| 16 | HKSCS / HK forms: 冇, 嘅, 咗, 啲, 㗎, 裏/裡, 着/著 | Are they reachable through Quick, and which glyph form comes first? |
| 17 | Kaiboard: enable 空白鍵字輔助鍵 and test 1–8 | Confirm the Mixboard-described model (Space = keep English + space, tap = Chinese). How many characters does 詞語連打 actually chain? |
| 18 | Gboard 速成 (on the P26 with the hardware keyboard) | Does it decode multi-character runs? Can you type English without switching? What do Space and Enter do? |

---

## 5. Open questions for the user

1. **Space semantics.** In `ofvdrf hello!`, should the space after 你好嗎 always reach the editor (Proposal A, "keep"), or only at a Chinese/English boundary? Should `ofvdrf␣ofvdrf` give `你好嗎 你好嗎` or `你好嗎你好嗎`?
2. **Enter.** Keep "Enter = raw code" (Wubi-consistent), or let Enter commit the decoded clause (OmuType-like, and needed for Proposal B)?
3. **Auto-capitalisation scope.** In `你好嗎 Hello!` the H is capitalised mid-paragraph. Should any English token that follows Chinese count as a sentence start, or only a token after `.!?` or at the start of the field?
4. **Physical resources.** Does the P26 have keys besides A–Z, Space, Enter and Backspace (Shift, Alt, Sym, a capacitive touch surface)? Is **Space-hold** acceptable as the correction-mode gesture?
5. **Learning.** Handoff §13 forbids auto-learning and frequency sorting. Is opt-in "remember my picks" acceptable for this mode, or only an explicit user phrase dictionary?
6. **Fixed-order mode.** Do you want a 「跟 Windows」-style single-character Quick with stable positions as a fallback setting?
7. **Punctuation.** The target keeps ASCII `!`. Should punctuation after Chinese ever become full-width (，。！), as in GInput, Mixboard and Cantoboard, or stay ASCII as in today's Z layer?
8. **Data and licensing.** For an offline phrase model, are LGPL (rime-quick) and ODbL (rime-cantonese) data acceptable, or must everything be permissive? GInput (Apache-2.0) and JACKCHAN000's model are candidates to check.
9. **The two apps.** What exactly do you like in Kaiboard and OmuType: the decoding accuracy, the no-toggle English, or the correction UI? Running §4 rows 2, 3, 7 and 11 on OmuType on the P26 would settle most of the key-binding choices.
