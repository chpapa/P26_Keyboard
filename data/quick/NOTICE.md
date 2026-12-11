# Quick (速成) data: sources and licences

This directory holds the text sources of `quick.bin`, the data file of the Hong Kong 速成 + English
profile. `quick.bin` is compiled from these files by `./gradlew :dictgen:compileQuickData` (code in
`dictgen/`, reader in `quickcore/`). The data file is a separate work from the app's program code and
keeps its own licences, listed here. Anyone can change the text files below and compile a replacement.

The exact URL, pinned commit or retrieval date, and SHA-256 of every upstream file are in
`sources.lock`. `./gradlew :dictgen:prepareQuickData` downloads them, verifies them and regenerates
`quick-table.tsv`, `zh-words.tsv`, `en-words.tsv`, `zh-bigrams.tsv.gz` and `bench/heldout.tsv`. Raw
downloads are never committed.

## Licence of the compiled data

`quick.bin` and the generated intermediates combine material under the licences below. The data file
as a whole is offered under **CC BY-SA 4.0** (the bigram counts, which derive from Cantonese
Wikipedia), **LGPL-3.0** (rime-essay and what derives from it) and **CC BY 4.0** (rime-cantonese,
CanCLID, HKCanCor), each as applicable to its parts, with the attribution notices in this file. It is
a separate work from the app's program code: the app only reads it. Its text sources are the files
of this directory (`data/quick/`), its compiler is `dictgen/`, and both are published with the app's
source code, so a recipient can change the sources and build a replacement.

Which part carries which terms:

| Part of `quick.bin` | Built from | Terms |
|---|---|---|
| characters, codes, character frequencies (`WORD`, `TEXT`, `COD3`, `COD5`, `CHRS`) | `quick-table.tsv` | Unicode License v3, DATA.GOV.HK terms, LGPL-3.0 and CC BY 4.0 for the frequencies |
| words and word frequencies (`WORD`, `TEXT`, `PHRK`, `PHRV`) | `zh-words.tsv` | LGPL-3.0, CC BY 4.0 |
| bigram costs (`BIGO`, `BIGR`) | `zh-bigrams.tsv.gz` | **CC BY-SA 4.0** (adapted from Cantonese Wikipedia; also HKCanCor, CC BY 4.0, and CC0 sources) |
| English words (`ENGW`, `ENGT`) | `en-words.tsv`, `en-hk.tsv` | MIT and others (see `EnglishWords-NOTICE.txt`), CC0 |

Licence texts: CC BY-SA 4.0 https://creativecommons.org/licenses/by-sa/4.0/legalcode ·
CC BY 4.0 https://creativecommons.org/licenses/by/4.0/legalcode ·
LGPL-3.0 https://www.gnu.org/licenses/lgpl-3.0.html

## Sources used in this version

| Source | Pinned at | Licence | Used for |
|---|---|---|---|
| [Unicode Han Database (Unihan)](https://www.unicode.org/Public/18.0.0/ucd/Unihan.zip): `kCangjie`, `kHKGlyph`, `kBigFive`, `kTraditionalVariant` | Unicode 18.0.0 | Unicode License v3 (text below) | Cangjie 3 codes; Big5 character set; Hong Kong common-character flag; detection of simplified-only forms |
| [HKSCS-2016 character list](https://www.digitalpolicy.gov.hk/open_data/ccli/HKSCS2016.json), Digital Policy Office, HKSAR Government | retrieved 2026-12-11 | [DATA.GOV.HK Terms and Conditions](https://data.gov.hk/en/terms-and-conditions) | character set; cross-check of Cangjie codes |
| [cin-tables](https://github.com/chinese-opendesktop/cin-tables/tree/e547575871bc5994dc558652f30db91f5150a833) `cangjie.cin` (from Taiwan CNS 11643 全字庫) | commit e547575 | repository CC0-1.0; file header: Open Government Data License (Taiwan) | cross-check of Cangjie codes |
| [ibus-table-chinese](https://github.com/mike-fabian/ibus-table-chinese/tree/c7fcdcb822fba6bfabefe865a2c85ce0d339bf6b) `tables/cangjie/cangjie3.txt` | commit c7fcdcb | table header: "Freely redistributable without restriction" | cross-check of Cangjie 3 codes |
| ibus-table-chinese `tables/cangjie/cangjie5.txt` (chinesecj.com 倉頡之友‧馬來西亞) | commit c7fcdcb | table header: "Freely redistributable without restriction" | Cangjie 5 variant |
| [words.hk analysis datasets](https://words.hk/faiman/analysis/) `charcount`, `existingwordcount` | retrieved 2026-12-11 | "Data License: public domain. Credits to words.hk appreciated." | character and word counts |
| [rime-essay](https://github.com/rime/rime-essay/tree/d95eeae056df429ecf993038c325a216f0b28c5b) `essay.txt` | commit d95eeae | LGPL-3.0 | word and character weights |
| [rime-cantonese](https://github.com/rime/rime-cantonese/tree/259f0e48bba840c3a2e0d117539e96937f3d89bc) `essay-cantonese.txt` | commit 259f0e4 | CC BY 4.0; derived from rime-essay (LGPL-3.0) | Cantonese word and character weights |
| [CanCLID rime-cantonese-upstream](https://github.com/CanCLID/rime-cantonese-upstream/tree/4cb67a486312e5f0f13cc842433617104d75de87) `word.csv` | commit 4cb67a4 | CC BY 4.0 | lexicon entries (words only; the Jyutping column is not used) |
| [OpenCC](https://github.com/BYVoid/OpenCC/tree/e527f74fb3074be6e3ef7b3ccf79ce0153ccd00d) `HKVariants.txt`, `HKVariantsPhrases.txt` | commit e527f74 | Apache-2.0 | build-time normalisation to Hong Kong character forms (`t2hk`); a pair is turned round where the words.hk character counts show that Hong Kong usage prefers the other form (說, 衛, 搵, …; listed in the Stage A report); the tables are not shipped |
| [Cantonese Wikipedia](https://zh-yue.wikipedia.org/) (粵文維基百科), [CirrusSearch dump](https://dumps.wikimedia.org/other/cirrus_search_index/20261206/index_name=zh_yuewiki_content/) `zh_yuewiki_content-20261206-00000.json.bz2`, article text only | dump of 2026-12-06 | CC BY-SA 4.0 (also GFDL), see https://dumps.wikimedia.org/legal.html | bigram counts |
| [Hong Kong Cantonese Corpus (HKCanCor)](https://github.com/fcbond/hkcancor/tree/39aeadf920e0b5ca93d0ad7792c59e740e7bdd65) `data/hkcancor-utf8.zip` | commit 39aeadf | CC BY 4.0 (`data/LICENSE`) | bigram counts, including all pairs that follow an English word; held-out benchmark cases |
| [Common Voice](https://github.com/common-voice/common-voice/tree/515f410c166238975e54b24896b4e03c9f246419) sentence files `server/data/zh-HK/` (`sentence-collector.txt`, `hkgov.txt`, `mtr.txt`, `advertise.txt`) and `server/data/yue/sentence-collector.txt` | commit 515f410 | CC0-1.0 (`server/data/LICENSE`) | bigram counts; held-out benchmark cases |
| [zoengjyutgaai](https://huggingface.co/datasets/CanCLID/zoengjyutgaai/tree/829b30725811cabe9b8e2fd0513966470b304f12) (張悦楷講古語音數據集, CanCLID), transcripts `opus/saamgwokjinji/metadata.csv` (三國演義) and `opus/seoiwuzyun/metadata.csv` (水滸傳) | revision 829b307 | CC0-1.0 (dataset card) | bigram counts, at the lowest weight |
| `app/src/main/assets/EnglishWords.txt` (SymSpell v6.7.3 frequency dictionary) | file of this repository | MIT and others, see `app/src/main/assets/EnglishWords-NOTICE.txt` | English word list |

Hand-written for this project and dedicated to the public domain (CC0-1.0): `en-hk.tsv`,
`particles.txt`, `cj3-overrides.tsv`, `sources.lock`.

Not used, by decision: the words.hk dictionary content (non-commercial licence), the RIME
`cangjie5` table (its header says GPL), OpenVanilla tables and cin-tables `mscj3.cin` (no licence
statement of their own), the Hong Kong forum and news dumps on Hugging Face (their licence tags are
the uploaders' claims), OpenSubtitles, and any non-commercial or unlicensed corpus. Of zoengjyutgaai,
the transcripts of 鹿鼎記 and 走進毛澤東的最後歲月 are not used: the dataset is offered under CC0 as a
whole, but these two are readings of books that are still in copyright, unlike the two classical
novels.

## Attribution

- Unihan: Copyright © 1991-2026 Unicode, Inc. Used under the Unicode License v3, reproduced below.
- HKSCS-2016: the Hong Kong Supplementary Character Set data is provided by the Digital Policy Office
  of the Government of the Hong Kong Special Administrative Region through DATA.GOV.HK. The
  intellectual property rights in the data are owned by the Government of the HKSAR. Source:
  https://www.digitalpolicy.gov.hk/open_data/ccli/HKSCS2016.json
- cin-tables: `cangjie.cin` (正體倉頡輸入法 94.2) comes from the CNS 11643 全字庫 data
  (http://www.cns11643.gov.tw), Open Government Data License; format conversion by 趙惟倫.
- ibus-table-chinese Cangjie tables: chinesecj.com (倉頡之友‧馬來西亞); Cangjie 3 table by Roy Hiu-yueng Chan.
  The Cangjie input method is by 朱邦復 (Chu Bong-Foo).
- words.hk (粵典): character and word counts from the words.hk analysis datasets.
- rime-essay: © the RIME developers (Gong Chen, Kunki Chiu, ksqsf and contributors), LGPL-3.0,
  https://www.gnu.org/licenses/lgpl-3.0.html. It refines data from Chewing / 新酷音 (LGPL), OpenCC
  (Apache-2.0), Android Pinyin IME (Apache-2.0) and moedict.tw / 萌典 (CC0-1.0).
- rime-cantonese and rime-cantonese-upstream: © Cantonese Computational Linguistics Infrastructure
  Development Workgroup (CanCLID), CC BY 4.0, https://creativecommons.org/licenses/by/4.0/.
- OpenCC: © the OpenCC authors, Apache-2.0, https://www.apache.org/licenses/LICENSE-2.0.
- Cantonese Wikipedia: text from https://zh-yue.wikipedia.org/, © its contributors (the page
  histories list them), licensed under the Creative Commons Attribution-ShareAlike 4.0 International
  License, https://creativecommons.org/licenses/by-sa/4.0/. `zh-bigrams.tsv.gz` and the bigram
  sections of `quick.bin` are adaptations of that text (word-pair counts) and are offered under the
  same licence.
- HKCanCor: the Hong Kong Cantonese Corpus, created by K. K. Luke (陸鏡光) and collaborators. K. K. Luke
  and May L. Y. Wong (2015), "The Hong Kong Cantonese Corpus: Design and Uses", Journal of Chinese
  Linguistics Monograph Series 25, 312–333. Distributed at https://github.com/fcbond/hkcancor under
  CC BY 4.0, https://creativecommons.org/licenses/by/4.0/. Changes: words normalised to Hong Kong
  character forms and counted as pairs; `bench/heldout.tsv` holds short stretches of utterances with
  their words joined.
- Common Voice sentences: contributed to Mozilla Common Voice under CC0-1.0.
- zoengjyutgaai: The Zoeng Jyut Gaai Story-telling Speech Dataset, Cantonese Computational
  Linguistics Infrastructure Development Workgroup (CanCLID), https://canclid.github.io/zoengjyutgaai/,
  CC0-1.0; storyteller 張悦楷.

Changes made to the sources: Cangjie codes reduced to Quick codes (first and last letter) and
corrected by a vote between sources (`cj3-overrides.tsv` lists the hand-made corrections); characters
limited to Big5 + HKSCS-2016; counts normalised to Hong Kong character forms, mixed across sources,
rescaled and pruned to 100,000 words. For the bigrams: corpus text normalised the same way, split
into words of the word list by unigram Viterbi, adjacent pairs counted with a weight per source
(Wikipedia 2, HKCanCor and Common Voice 40, zoengjyutgaai 1 per occurrence), one line in 50 of
Common Voice and HKCanCor held out for the benchmark, and the pairs pruned to 400,000.

## Unicode License v3

```
UNICODE LICENSE V3

COPYRIGHT AND PERMISSION NOTICE

Copyright © 1991-2026 Unicode, Inc.

NOTICE TO USER: Carefully read the following legal agreement. BY
DOWNLOADING, INSTALLING, COPYING OR OTHERWISE USING DATA FILES, AND/OR
SOFTWARE, YOU UNEQUIVOCALLY ACCEPT, AND AGREE TO BE BOUND BY, ALL OF THE
TERMS AND CONDITIONS OF THIS AGREEMENT. IF YOU DO NOT AGREE, DO NOT
DOWNLOAD, INSTALL, COPY, DISTRIBUTE OR USE THE DATA FILES OR SOFTWARE.

Permission is hereby granted, free of charge, to any person obtaining a
copy of data files and any associated documentation (the "Data Files") or
software and any associated documentation (the "Software") to deal in the
Data Files or Software without restriction, including without limitation
the rights to use, copy, modify, merge, publish, distribute, and/or sell
copies of the Data Files or Software, and to permit persons to whom the
Data Files or Software are furnished to do so, provided that either (a)
this copyright and permission notice appear with all copies of the Data
Files or Software, or (b) this copyright and permission notice appear in
associated Documentation.

THE DATA FILES AND SOFTWARE ARE PROVIDED "AS IS", WITHOUT WARRANTY OF ANY
KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT OF
THIRD PARTY RIGHTS.

IN NO EVENT SHALL THE COPYRIGHT HOLDER OR HOLDERS INCLUDED IN THIS NOTICE
BE LIABLE FOR ANY CLAIM, OR ANY SPECIAL INDIRECT OR CONSEQUENTIAL DAMAGES,
OR ANY DAMAGES WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS,
WHETHER IN AN ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION,
ARISING OUT OF OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THE DATA
FILES OR SOFTWARE.

Except as contained in this notice, the name of a copyright holder shall
not be used in advertising or otherwise to promote the sale, use or other
dealings in these Data Files or Software without prior written
authorization of the copyright holder.
```
