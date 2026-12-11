# 02 — Data sources for a Hong Kong 速成 (Quick) input mode

Status: research only, 2026-12-11. No repo code was changed.
Scope: the Quick code table, character and word frequencies, corpora for a small bigram/phrase LM (Cantonese + Standard Written Chinese as used in HK), code-mixed Chinese–English material, and variant normalisation. Cangjie input itself is out of scope, but the Cangjie table that Quick is derived from matters and is covered.

Measurement scripts and downloads are in the session scratchpad (not part of the repo, may be cleared):
`/private/tmp/claude-501/s/157473459445/scratchpad/scripts/` (`analyze.py`, `derive_quick.py`, `compare.py`, `compare2.py`, `unihan.py`, `hkscs.py`, `wordshk.py`, `hkcancor.py`, `phrase_amb.py`, `cv.py`) and `/private/tmp/claude-501/s/157473459445/scratchpad/data/<source>/`.
A prototype Quick table derived from Unihan and limited to the HKSCS set (`code,cand1,cand2,...`, frequency-ordered, 62 KB) is at `/private/tmp/claude-501/s/157473459445/scratchpad/out_quick_unihan_hk.csv`.

---

## 0. Summary

1. **Quick codes: derive them from Cangjie 3, not Cangjie 5, using Unihan `kCangjie` as the main source.** HK Quick users learned on Microsoft's and older HK tables, which follow Cangjie 3 conventions. Unihan's `kCangjie` agrees with the Cangjie 3 table on 99.9% of the 3,000 most frequent HK characters. It covers 17,525 of the 17,574 Big5-HKSCS ideographs and all 56 Cantonese test characters. It is under the permissive Unicode License v3. Cross-check it against two more sources to fix the roughly 80 Unihan errors: the official HKSCS-2016 JSON (which includes Cangjie codes) and `cin-tables` (CC0 / Taiwan Open Government Data License).
2. **The OpenVanilla table the user suggested is usable as a reference but not as the source.** `simplex.cin` lacks the core Cantonese characters (嘅 咗 啲 嘢 喺 嚟 are all missing). `simplex-ext.cin` has them but is a 57k-character CNS dump, and neither file states a licence of its own; the repo's MIT licence explicitly defers to each table's own licence.
3. **Frequencies: there is a usable public-domain Cantonese source.** The words.hk *analysis* datasets are public domain: character counts and word counts over its Cantonese literature corpus (2.47 M CJK tokens), plus the full headword list with Jyutping. The words.hk dictionary itself is non-commercial and must not be shipped. Use these together with rime-essay (LGPL-3.0, already credited in the app) for Standard Written Chinese, and CanCLID's word lists (CC BY 4.0) for Cantonese vocabulary.
4. **Bigrams need a corpus. The cleanly licensed ones are small or share-alike:** Cantonese Wikipedia (CC BY-SA 4.0, about 35 M words), HKCanCor (CC BY 4.0, 160k tokens), Common Voice zh-HK and yue sentences (CC0, about 300k chars), and zoengjyutgaai transcripts (CC0, 2.9 M chars). The large HK web dumps on Hugging Face (LIHKG, Apple Daily, Stand News, OpenRice) carry licence tags their uploaders cannot grant. Use them for evaluation at most.
5. **Continuous input is far less ambiguous at the word level than at the character level.** A single Quick code averages 3.8 candidates among the 2,000 most frequent characters and 27 across all of HKSCS. But a multi-character word's code string picks out that word as the top candidate for 88.7% (essay-cantonese lexicon) to 97.1% (words.hk lexicon) of word tokens. `ofvdrf` → 你好嗎 is the unique entry for its code in essay-cantonese.

---

## 1. Quick / Cangjie code tables

The Quick code is the first and last letter of the Cangjie code. Codes of 1 or 2 letters stay unchanged. RIME implements this as `derive/^([^z])\w+(\w)$/$1$2/` in `quick5.schema.yaml`. Every source below was parsed and measured the same way: distinct ideographs, Quick codes, candidates per code, and coverage of the Cantonese test lists. The short list is 嘅咗啲嘢冇佢喺唔咁嚟. The extended list has 56 characters, including 㗎 𠵼 𨋢 𡃁 㩒 𢳂 𠝹 㷫 嚡 唞 嬲 閪.

### 1.1 Measured comparison

"Agree w/ CJ3" means the Quick code matches the one derived from Unihan/Cangjie 3, checked over the 15,115 HKSCS characters that appear in essay-cantonese's frequency list. The first figure is for the top 3,000 characters, the second for all 15,115.

| Source | Licence | Ideographs | HKSCS (17,574) covered | Avg / max per Quick code | Short Cantonese list missing | Agree w/ CJ3 |
|---|---|---|---|---|---|---|
| **Unihan `kCangjie`** (Unicode 18.0, 2026-07-31) | Unicode License v3 (permissive) | 29,189 | 17,525 | 27.4 / 93 (HKSCS subset) | none (56/56 present) | — (reference) |
| HKSCS-2016 JSON (OGCIO / Digital Policy Office) | data.gov.hk terms (free commercial use, attribution) | 5,033 supplementary chars, 4,629 with Cangjie | supplementary only | — | 冇佢唔咁 are Big5, not in it | 4,495/4,534 Quick-equal with Unihan |
| `cin-tables` `simplecj.cin` (Taiwan CNS 11643 全字庫) | repo CC0; file header says Open Government Data License (TW) | 70,489 | 17,448 | 112.8 / 508 | none | 98.0% / 97.8% (TW conventions: 幾 vi/vo, 機, 流, 雨, 七) |
| OpenVanilla `simplex.cin` | none in file; repo MIT "except data tables" | 13,060 (Big5 only) | 13,059 | 21.0 / 70 | 嘅咗啲嘢喺嚟 (34 of 56 missing) | 99.9% / 99.4% |
| OpenVanilla `simplex-ext.cin` | none in file; "based on opendesktop.org.tw simplex.cin" | 57,692 | 16,562 | 93.6 / 422 | none (52/56) | 99.8% / 99.1% |
| OpenVanilla `qcj.cin` (Janus Ng, from scj2000.com, "extended to HKSCS") | none stated | 16,008 | 16,006 | 30.9 / 108 | none (49/56) | 99.9% / 99.3%; ordering looks frequency-based |
| ibus-table-chinese `quick3.txt` / `quick-classic.txt` (same character set, different ordering) | header: "Freely redistributable without restriction"; package GPL-3.0 | 16,891 | 16,861 | 26.5 / 91 | none (53/56) | 99.9% / 99.5% |
| ibus-table-chinese `quick5.txt` (chinesecj.com 五倉世紀) | same as above | 63,921 | 17,546 | 102.5 / 480 | none (56/56) | 99.4% / 98.8% |
| RIME `rime-quick` = `rime-cangjie/cangjie5.base` derived + `quick5.supplement` | repo LGPL-3.0; **the `cangjie5.base` file header says "License: GPL"**; AUTHORS says "derived from ibus-table (LGPL), original by 朱邦復 (Public Domain)" | 21,470 (base) / 28,080 (+suppl.) | — | 35.5 / 114 (base) | base: 㗎 and the extension-B characters | 99.4% / 98.8% |

Also checked: `fcitx5-table-extra` ships the same `quick3`, `quick5` and `quick-classic` tables (same lineage as ibus, no SPDX licence detected). `libchewing` (LGPL-2.1) has no Quick table; it is Zhuyin with Taiwan phrase data and not relevant.

### 1.2 Cangjie 3 or Cangjie 5: why it matters

- Unihan `kCangjie` comes from Christian Wittern's `cangjie-table.b5`, which is Cangjie 3. It agrees with ibus `cangjie3.txt` on 99.9% of full codes among the top 3,000 HK characters, but only 97.5% with Cangjie 5.
- After reduction to Quick, Cangjie 3 and Cangjie 5 differ on 17 of the top 3,000 HK characters and about 100 of 15k. The frequent ones are visible to users: 怎 hp (CJ3) vs op (CJ5), 吞 hr/mr, 靈 mm/mo, 贏 yn/yc, 撐 qq/qh, 捏 qm/qg, 丟 hi/mi, 毋 wj/wh, 瀅 eg/ei, 筑 hj/hn, and the HK-specific 曱甴 al/wl and la/lm.
- Cangjie 5 tables also put alternates and simplified characters under an `x` prefix (1,604 `x…` entries in `cangjie5.base`: 晖 `xabkq`, 暧 `xabbe`) and collision codes under a `z` prefix. RIME skips `z…` codes when deriving Quick, but `x…` codes become spurious Quick codes such as `xq`. Drop both, and drop simplified-only characters, before deriving Quick from any Cangjie 5 source.
- **Recommendation:** use Cangjie 3 codes as primary. Optionally accept the Cangjie 5 code as a secondary, lower-ranked code for the roughly 100 characters where the two differ. Users trained on newer tables then still find 怎 under `op`. This is an open product question (§8).

### 1.3 Known data defects to fix during the build

- Unihan has a few clear errors. Example: 煲 is `FB` in Unihan, but `of` (CJ3 OKF) in every other table. A majority vote across Unihan, ibus cangjie3, OpenVanilla `cj.cin` and the HKSCS-2016 JSON resolves these. There are about 80 Quick-level disagreements over 15k characters, and most are rare characters.
- HKSCS-2016 Cangjie fields sometimes list alternates (`RHKP, RMKP`) or contain radicals in Chinese (`口尸卜日`). Parse defensively.
- Python's `big5hkscs` codec is HKSCS-2004. HKSCS-2016 adds 525 code points beyond what that codec accepts. Use the JSON, not the codec, as the definition of "HKSCS".

### 1.4 Conversion effort

The work is low: all sources are line-oriented text. Unihan is `U+XXXX<TAB>kCangjie<TAB>CODE`. The HKSCS JSON is a list of `{char, cangjie, hkscs-ver, cantonese, H-Source}`. For `.cin` files, take the lines between `%chardef begin` and `%chardef end`. ibus tables are `code<TAB>char<TAB>freq` between `BEGIN_TABLE` and `END_TABLE`. RIME tables are `char<TAB>code` after `...`. Output in the app's format (`code,cand1,cand2,...`, ordered by frequency) for about 17.6k characters is about 60–70 KB. The prototype file listed above was produced in roughly 20 lines of Python.

---

## 2. Character and word frequencies, and lexicons

| Source | URL | Licence | What it provides | Size | Notes / HK suitability |
|---|---|---|---|---|---|
| **words.hk analysis data** | https://words.hk/faiman/analysis/ (`charcount.csv`, `existingwordcount.csv`, `wordslist.csv`, `charlist`, `englishindex`) | **"Data License: public domain. Credits to words.hk appreciated."** (stated on each dataset page; data refreshed 2026-11-29) | Character counts and dictionary-word counts over 粵文庫 (Cantonese literature corpus); all 粵典 headwords with Jyutping; an English→Cantonese index | 5,597 CJK chars / 2.47 M tokens; 36,908 words / 3.33 M counts; about 62.7k headwords | Genuinely Cantonese. Top characters: 係我一唔嘅個有人都好你佢. Word counts are unsegmented substring counts (overlaps are double-counted). Includes some English tokens (`in`, `er`). **Different from the words.hk dictionary content, which is under a Non-Commercial Open Data Licence and unusable in the APK.** |
| **rime-essay** `essay.txt` | https://github.com/rime/rime-essay | LGPL-3.0 (draws on Chewing LGPL, OpenCC Apache-2.0, Android Pinyin IME Apache-2.0, moedict CC0) | Word and character weights | 442,682 entries (20.7k chars, 169k 2-char words) | Already credited in `Minimal.txt`. Mandarin-weighted (的 4.8 M, 嘅 836). Uses OpenCC-standard character forms (爲 着 裏 僞), so it needs `t2hk` normalisation (§6). |
| **rime-cantonese** `essay-cantonese.txt` | https://github.com/rime/rime-cantonese | Repo: CC BY 4.0, except `jyut6ping3.maps` (ODbL). The file is derived from rime-essay (LGPL), so **treat it as CC BY 4.0 + LGPL-3.0**. | Essay with Cantonese re-weighting: 245k shared entries (53k reweighted) + 21k Cantonese-only (但係 而家 即係 唔到 係咪 …) | 266,868 entries | The best ready-made Cantonese unigram table. Noisy: given names from a fiction-like source rank high (俊俊, 芷純, 皓臻). Unchanged essay weights remain for many SWC words (你好 21,493 in both files). |
| **CanCLID rime-cantonese-upstream** | https://github.com/CanCLID/rime-cantonese-upstream | CC BY 4.0 | `word.csv` (93.7k words + Jyutping), `char.csv` (34k), `phrase_fragment.csv`, `fixed_expressions.csv`, `variant.csv` | about 137k rows | Curated HK Cantonese lexicon, no frequencies. `variant.csv` lists variant characters to rank lower. |
| HKSCS-2016 JSON | https://www.digitalpolicy.gov.hk/open_data/ccli/HKSCS2016.json | data.gov.hk Terms and Conditions: reproduce and distribute for commercial and non-commercial use, with attribution to the HKSAR Government and DATA.GOV.HK; no warranty | Character set definition with Cangjie and Jyutping | 5,033 | Authoritative "which characters are HK". |
| Unihan `kHKGlyph` | Unihan_DictionaryLikeData | Unicode License v3 | HK 常用字字形表 membership | 4,823 chars | Useful flag for "common in HK" when ranking ties. |
| jieba `dict.txt.big` / jieba-zh_TW | https://github.com/fxsjy/jieba, https://github.com/ldkrsi/jieba-zh_TW | MIT | Mandarin word frequencies | about 584k / about 300k | Fallback for SWC words only. Taiwan/PRC usage, not HK. |
| wordfreq | https://github.com/rspeer/wordfreq | Code Apache-2.0, data CC BY-SA 4.0 | Multi-source frequencies | — | **Not suitable.** Chinese is folded to "oversimplified" (Traditional mapped to Simplified), it is Mandarin, and the project is frozen. |
| CKIP (ckip-transformers) | https://github.com/ckiplab/ckip-transformers | GPL-3.0 | Taiwan Mandarin segmentation models | — | Not needed. Mainly useful offline at build time for segmenting SWC text. |

---

## 3. Corpora for n-gram / bigram counts

| Corpus | URL | Licence | Size (measured or reported) | Register | Can derived n-gram counts ship? |
|---|---|---|---|---|---|
| **Cantonese Wikipedia** (`zh_yuewiki`) | https://dumps.wikimedia.org/zh_yuewiki/latest/ | CC BY-SA 4.0 | 132 MB bz2 (2026-12-02 dump); 154,593 articles; about 34.9 M "words" (CirrusSearch count) | Mixed: many articles are SWC-like, some are fully colloquial | Yes. Counts derived from it are arguably an adapted database: ship that data file under CC BY-SA 4.0 with attribution. The share-alike applies to the data file, not to the app code. |
| Chinese Wikipedia (zh, converted with zh-hk) | https://dumps.wikimedia.org/zhwiki/ | CC BY-SA 4.0 | Several GB | SWC (Mandarin) | Same as above. Convert with OpenCC `t2hk`/`s2hk` first. |
| **HKCanCor** | https://github.com/fcbond/hkcancor (also bundled in PyCantonese, MIT) | CC BY 4.0 | Measured: 58 files, 10,801 utterances, 160,836 tokens, 210,892 chars; segmented, POS-tagged, Jyutping | Spontaneous HK speech, 1997–98 | Yes, with attribution. Too small to use alone, but gold-segmented. Also useful as an evaluation set. |
| **Common Voice sentences** zh-HK + yue | https://github.com/common-voice/common-voice/tree/main/server/data/zh-HK and `/yue` | CC0 (sentence collector) | Measured: zh-HK 19,021 sentences / 205k chars (35% contain Cantonese markers) + hkgov/mtr/advertise 650 lines; yue 9,444 / 98k chars (62% Cantonese) | Short HK sentences, mixed registers | Yes, without restriction. Best clean **evaluation** set for continuous decoding. |
| **zoengjyutgaai** (CanCLID) | https://huggingface.co/datasets/CanCLID/zoengjyutgaai | CC0 | 116,587 clips, 2.90 M chars of transcripts | Guangzhou storytelling of classical novels; colloquial but old-fashioned vocabulary | Yes. Downweight it: the content and dialect differ from HK texting. |
| UD Cantonese-HK / UD Chinese-HK | https://universaldependencies.org/treebanks/yue_hk | CC BY-SA 4.0 | about 1k sentences each, parallel; from films and LegCo | Parallel Cantonese/SWC | Evaluation only (too small). |
| Leipzig Corpora Collection | https://wortschatz.uni-leipzig.de/en/download | Downloadable corpora: CC BY. Other Wortschatz data and services: CC BY-NC. | Not verified: the site's anti-bot gate blocked fetching, so it is unconfirmed whether a yue or zh-HK corpus exists | — | Probably fine if a suitable corpus exists. Re-check by hand. |
| HK web dumps on Hugging Face: `SolarisCipher/hk_content_corpus` (Apple Daily, Stand News, InMedia, LIHKG, OpenRice, wiki_hk; 9.44 GB, tagged cc-by-4.0), `AlienKevin/LIHKG` (tagged MIT), `izhx/yue-lihkg-topic` (tagged cc-by-4.0) | huggingface.co | **Licence tags are the uploaders' claims.** The underlying text belongs to news publishers and forum users, and LIHKG's terms apply. | Large | The most realistic HK Cantonese + code-mixing text | **Evaluation / research only.** Shipping n-gram counts derived from them is a legal judgement call: statistics are arguably non-expressive, but the provenance cannot be documented. Not recommended for shipped data. |
| OpenSubtitles (OPUS) | https://opus.nlpl.eu/OpenSubtitles | No clear licence (OPUS asks for a link to opensubtitles.org); Hugging Face lists it as "unknown" | zh_TW / zh_CN only; no zh_HK / yue config found | Subtitles | Evaluation only. |
| `hon9kon9ize/yue-alpaca`, `AlienKevin/sbs_cantonese` | huggingface.co | CC BY-NC 4.0 | — | — | **Unusable** (NC). |
| words.hk dictionary content (definitions, examples) | https://words.hk | Non-Commercial Open Data Licence 1.0 (Hong Kong Lexicography Ltd) | — | High-quality Cantonese examples | **Unusable in the APK**; at most for private evaluation. (The analysis datasets in §2 are public domain and fine.) |

---

## 4. Mixed Chinese–English (HK code-mixing) material

No open, written, HK Cantonese–English code-mixing corpus was found. Available options, best first:

1. **HKCanCor** (CC BY 4.0): 11.6% of utterances (1,257 / 10,801) contain an English word. There are 2,174 Latin tokens, mostly short HK loans: cd, form, call, ok, friend, group, project, oral, interview, postgrad, tvb, sem, department, account, marketing. This is the best licensed source for "which English words appear inside Cantonese".
2. **Common Voice zh-HK** (CC0): 114 of 19k sentences contain Latin words (`A餐係咩嚟我唔記得咗`, `Common Voice你班人譯啲唔譯啲`). Small, but clean and licence-free. Good for evaluation.
3. **words.hk `englishindex`** (public domain): an English→Cantonese mapping, not code-mixing. Its `existingwordcount` includes English tokens found in Cantonese text.
4. **ASCEND** (HKUST; https://huggingface.co/datasets/CAiRE/ASCEND; CC BY-SA 4.0): spontaneous **Mandarin**–English conversation recorded in HK, about 10k utterances. Shows switching patterns but not Cantonese.
5. **MCE / Whisper_MCE** (https://github.com/Shelton1013/Whisper_MCE): Cantonese–English, partly GPT-generated text. **Research only, no commercial use.** Evaluation at most.
6. LIHKG / OpenRice dumps (above): the most realistic code-mixing text, but evaluation only.
7. CUMIX (CUHK, 2005): Cantonese–English speech corpus. Not publicly available.

Practical suggestion: build a small hand-written, CC0 evaluation set of HK code-mixed messages, seeded from patterns in HKCanCor and Common Voice. The English side can reuse the existing `EnglishWords.txt`. Add a short list of HK loanwords (`ok`, `call`, `send`, `check`, `sem`, `project`, `present`, `deadline`, `whatsapp`, `fb`, `ig`) as high-prior English arcs.

---

## 5. Measured decoding statistics (from the prototype table)

Quick table derived from Unihan CJ3 (煲 fixed), limited to Big5-HKSCS, ordered by essay-cantonese character frequency.

| Measure | Top 2,000 chars | Top 4,000 | Top 6,000 | All HKSCS (17,574) |
|---|---|---|---|---|
| Quick codes used | 533 | 603 | 624 | 639 |
| Avg / max candidates per code | 3.8 / 21 | 6.6 / 24 | 9.6 / 41 | 27.4 / 93 |
| Codes with more than 9 candidates (more than one page) | 20 | 147 | 261 | — |
| Token mass where the character is first in its code | 77.4% | 76.8% | 76.4% | — |
| Token mass within the first 9 candidates | 99.8% | 99.6% | 99.3% | — |

Phrase level, using multi-character words whose characters all have codes:

| Lexicon | Words | Distinct code strings | Ambiguous code strings | Token mass where the word is top-1 for its code |
|---|---|---|---|---|
| words.hk `existingwordcount` | 32,273 | 29,577 | 7.6% | 97.1% |
| essay-cantonese | 246,295 | 196,678 | 14.3% | 88.7% |

Examples:
- `ofvdrf` → 你好嗎 (the only entry in essay-cantonese).
- `ofvd` → 你好 (21,493) vs 無好 (622).
- `yrrr` → 商品, 迴路, 過唔, 高喊, 過路.
- Per-character options for `of`/`vd`/`rf` are 95/86/60. `rf` alone covers 嗎 and 喺, so context decides.

---

## 6. Variant normalisation (OpenCC)

- **OpenCC** (https://github.com/BYVoid/OpenCC, Apache-2.0) ships `t2hk`, `s2hk`, `hk2t` and `hk2s` configs. The tables are `HKVariants.txt` (78), `HKVariantsPhrases.txt` (289), `HKVariantsRevPhrases.txt` (327) and `HKPhrases.txt` (91; HK transliterations of foreign names, e.g. 伊利諾伊→伊利諾).
- **This is needed.** rime-essay and essay-cantonese use OpenCC-standard forms, while HK text uses HK forms. Measured: 爲 has 211,329 occurrences in essay against 684 for 為; words.hk, which is real HK text, has 155 for 爲 and 10,172 for 為. `t2hk` maps 爲→為, 僞→偽 and 啓→啓/啟. It keeps 着 and 裏, which is correct for HK. Normalise every frequency source and corpus with `t2hk` before merging, and `s2hk` for any Simplified corpus. Otherwise the wrong variant ranks first under its Quick code.
- Run the conversion at build time only; no OpenCC runtime dependency is needed. The output data then carries only an Apache-2.0 notice.

---

## 7. Recommended data stack

**Code table (`quick_hk.txt`, `code,cand1,cand2,...`)**
1. Character set: Big5 + HKSCS-2016 from the official JSON, about 17.6k characters. Optionally add the 4,823 `kHKGlyph` characters to tag "HK common" chars. Exclude simplified-only characters.
2. Codes: Unihan `kCangjie` (CJ3) → Quick. Majority vote with HKSCS-2016 Cangjie, ibus `cangjie3` (header: "freely redistributable") and/or `cin-tables` (CC0/OGDL) to fix outliers. Optional low-ranked CJ5 alternates for the roughly 100 characters that differ (from the ibus `cangjie5` table, avoiding the RIME GPL/LGPL header ambiguity).
3. Ordering: character frequency = a mix of words.hk `charcount` (PD) and essay-cantonese (normalised with t2hk), tie-broken by `kHKGlyph`.

**Lexicon + LM**
4. Word unigrams: essay-cantonese (CC BY 4.0 + LGPL-3.0) and rime-essay (LGPL-3.0) for SWC, both t2hk-normalised, combined with words.hk `existingwordcount` (PD). Add CanCLID `word.csv` (CC BY 4.0) entries with a floor weight. Prune to about 60–100k entries for the APK.
5. Word bigrams: segment Cantonese Wikipedia (CC BY-SA 4.0), HKCanCor (CC BY 4.0), Common Voice zh-HK/yue (CC0) and zoengjyutgaai (CC0, downweighted) with the step-4 lexicon (max-match or unigram Viterbi). Count, then prune heavily. If SWC coverage is too thin, add zh Wikipedia converted with `s2hk`/`t2hk`.
6. Evaluation: a held-out Common Voice zh-HK/yue split + HKCanCor + a hand-written code-mixing set. LIHKG/news dumps may be used for private evaluation only.

**Notices to add**, in the style of `Minimal.txt` and `EnglishWords-NOTICE.txt`, with pinned commit URLs:
- Unicode License v3 (Unihan)
- data.gov.hk attribution (HKSCS-2016)
- words.hk credit
- rime-essay LGPL-3.0
- rime-cantonese / CanCLID CC BY 4.0
- Wikipedia CC BY-SA 4.0 (for the bigram file)
- HKCanCor CC BY 4.0
- OpenCC Apache-2.0 (as a build-time tool)

Commits used in this research:

| Repo | Commit |
|---|---|
| rime-essay | d95eeae (2026-11-12), the same commit already cited in `Minimal.txt` |
| rime-cantonese | 259f0e4 (2026-08-13) |
| CanCLID upstream | 4cb67a4 (2026-08-10) |
| rime-quick | 207d1ef |
| rime-cangjie | fcb3d7d |
| openvanilla | 4a5ccb7 |
| ibus-table-chinese | c7fcdcb (mike-fabian upstream, 2026-11-23) |
| cin-tables | e547575 |
| OpenCC | e527f74 |

---

## 8. Licence compatibility summary

| Licence class | Sources | Obligation in an APK |
|---|---|---|
| Public domain / CC0 | words.hk analysis data, Common Voice sentences, zoengjyutgaai, cin-tables (repo CC0) | None (credit appreciated) |
| Permissive with attribution | Unihan (Unicode v3), HKSCS-2016 (data.gov.hk terms, includes an indemnity clause), Taiwan OGDL (cin-tables file headers), CC BY 4.0 (CanCLID, HKCanCor), OpenCC (Apache-2.0), jieba (MIT) | Notice file with attribution |
| Weak copyleft | rime-essay, rime-quick, rime-cangjie (LGPL-3.0; the app already ships LGPL-3.0 data from rime-wubi/essay); essay-cantonese (CC BY + derived from LGPL essay) | Provide the data in a replaceable form (assets + the existing import/export feature), include the licence text, and publish source and modifications |
| Strong copyleft / unclear | `cangjie5.base.dict.yaml` header says "License: GPL" despite the repo LGPL; ibus-table-chinese package GPL-3.0 (but the table headers say "freely redistributable"); OpenVanilla `.cin` tables (no per-file licence) | Avoid as primary sources; use for cross-checking only |
| Share-alike | Wikipedia dumps, UD treebanks, ASCEND (CC BY-SA 4.0) | Release the derived n-gram data file under CC BY-SA 4.0 with attribution; keep it a separate asset |
| **Unusable** (NC / research-only / unclear provenance) | words.hk dictionary (NC), yue-alpaca and sbs_cantonese (CC BY-NC), MCE (research only), OpenSubtitles (no licence), LIHKG / Apple Daily / Stand News / OpenRice dumps (uploader-asserted licences) | Evaluation at most, never shipped |

Note: the repo has **no top-level LICENSE file**. The app's own licence determines how cleanly GPL data could be combined. With the recommended stack, no GPL data is needed.

---

## 9. Open questions

1. **Cangjie 3 vs 5 for Quick codes.** Should 怎 be `hp` (CJ3, Microsoft-HK style) or `op` (CJ5), or both, with CJ3 ranked first? This needs a decision from HK users. Microsoft's current HK Quick table was not inspected: it is not redistributable, but it is the de-facto user expectation.
2. **Character-set scope.** Big5+HKSCS only (about 17.6k), or also CJK Ext-B for rare Cantonese characters? 𠵼 𨋢 𡃁 𢳂 𠝹 are in HKSCS and covered; beyond HKSCS, Unihan covers 29k characters. Larger sets lengthen candidate lists (avg 27 vs about 100 per code).
3. **Ambiguous word counts in words.hk `existingwordcount`.** They are substring counts, so short words are inflated. Decide whether to re-segment, or use them only as a lexicon and weight signal.
4. **Wikipedia share-alike.** Does the project accept shipping one CC BY-SA asset? If not, bigrams must come from CC0/CC BY sources only (about 3.5 M chars in total), which is thin for SWC.
5. **Using the HK web dumps (LIHKG, news) even for derived counts.** This needs an explicit risk decision. The recommendation is no for shipped data and yes for private evaluation.
6. **Leipzig yue / zh-HK availability** could not be verified (anti-bot gate). Check manually.
7. **The project licence** (no LICENSE file) should be settled before any GPL-tagged data is considered, and before deciding how LGPL "replaceability" is satisfied. The existing in-app import/export of tables may already satisfy it.
