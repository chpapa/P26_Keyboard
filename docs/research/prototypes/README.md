# Research prototypes (throwaway)

These are the scripts from the research phase (2026-12-11), copied here so they survive scratchpad cleanup. They are **not product code**. Use them as references for `:dictgen` (M1, M4) and the decoder (M3), then delete them.

- `data-scripts/`: measurements behind `02-data-sources.md`. `unihan.py` and `derive_quick.py` turn Unihan `kCangjie` into Quick codes. `hkscs.py` builds the HKSCS character list. The other scripts compare tables and analyse corpora.
- `decoder/`: the unigram-only lattice prototype behind `03-algorithm-and-db.md`. `cases.py` holds the hand-written benchmark cases.
- `out_quick_unihan_hk.csv`: a draft Quick table (Cangjie 3, `code,cand1,cand2`), not yet corrected against the HKSCS-2016 data. Expect about 80 wrong entries.

The scripts expect source downloads (Unihan, HKSCS-2016 JSON, rime tables, words.hk analysis data, HKCanCor and others) in local folders that are not in the repo. `02-data-sources.md` lists the URLs and licences. Run any of them with `python3 -I`.
