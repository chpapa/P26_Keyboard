# Third-party data

The app has no third-party code dependencies at run time. It ships data from other projects; each asset carries its own notice.

| Asset in the APK | Notice | Summary |
|---|---|---|
| `assets/Minimal.txt` (Wubi 86 dictionary) | header lines of [`app/src/main/assets/Minimal.txt`](app/src/main/assets/Minimal.txt) | rime-wubi and rime-essay (LGPL-3.0), plus an Apache-2.0 character list |
| `assets/EnglishWords.txt`, `assets/EnglishNextWords.txt` | [`app/src/main/assets/EnglishWords-NOTICE.txt`](app/src/main/assets/EnglishWords-NOTICE.txt) | SymSpell frequency lists (MIT), derived from Google Books Ngram (CC BY 3.0) and SCOWL |
| `assets/quick.bin` (速成 table, words, language model) | [`data/quick/NOTICE.md`](data/quick/NOTICE.md), shipped as `assets/QuickData-NOTICE.txt` | Unihan, HKSCS-2016, cin-tables, ibus-table-chinese, words.hk analysis data, rime-essay, rime-cantonese, CanCLID, OpenCC tables and the corpora listed there |
| `assets/Emoji.txt` (emoji pane) | header lines of [`app/src/main/assets/Emoji.txt`](app/src/main/assets/Emoji.txt) | Unicode `emoji-test.txt` 15.1 (Unicode License v3), reduced by [`data/emoji/make_emoji.py`](data/emoji/make_emoji.py) |

`quick.bin` is a separate work from the app code. Its text sources are in `data/quick/` and the compiler is the `:dictgen` module, so the data can be rebuilt or replaced: `./gradlew :dictgen:compileQuickData`.

The repository itself has no licence file yet; see `docs/research/05-implementation-plan.md` section 3.6.
