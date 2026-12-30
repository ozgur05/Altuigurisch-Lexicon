# Attribution and Source Notice

## Source Work

- **Author:** Jens Wilkens
- **Title:** *Handwörterbuch des Altuigurischen. Altuigurisch – Deutsch – Türkisch / Eski Uygurcanın El Sözlüğü. Eski Uygurca – Almanca – Türkçe*
- **Editor:** Akademie der Wissenschaften zu Göttingen
- **Publisher:** Universitätsverlag Göttingen, 2021
- **ISBN:** 978-3-86395-481-9
- **DOI:** <https://doi.org/10.17875/gup2021-1590>
- **Publisher Record:** <https://univerlag.uni-goettingen.de/handle/3/isbn-978-3-86395-481-9>
- **OAPEN Record:** <https://library.oapen.org/handle/20.500.12657/51341>
- **Official PDF URL:** <https://univerlag.uni-goettingen.de/bitstream/handle/3/isbn-978-3-86395-481-9/Wilkens_handwoerterbuch.pdf?sequence=4>
- **Copyright Notice (from source PDF p. 3):** © 2021 Universitätsverlag Göttingen
- **License:** Creative Commons Attribution-ShareAlike 4.0 International (CC BY-SA 4.0) — <https://creativecommons.org/licenses/by-sa/4.0/>

## Verified Source File Metadata

- **Filename:** `Wilkens_handwoerterbuch.pdf`
- **Retrieved (UTC):** `2026-12-30T11:07:40Z`
- **Byte Size:** `10,894,386` bytes
- **Page Count:** `946` PDF pages (dictionary body: printed pages `1–929`, mapped to PDF pages `17–945`; Roman front matter `I–IX` on PDF pages `7–15`)
- **SHA-256:** `4f61ac8db2a7cd5a60f3b454b0524b1c598de6e6e9681008576f84087e383c94`

## Statement of Adaptation and Changes Made

The structured dictionary data packaged in `dictionary_entries.jsonl`, `old_uyghur_dict.db`, `app/src/main/assets/old_uyghur_dict.db.bin`, and `page_map.json` is an **adapted digital edition** derived directly from the embedded text layer of the official publisher PDF above, distributed under **CC BY-SA 4.0** with no additional legal or technical restrictions:

1. **Extraction & Reading Order:** Extracted programmatically from the embedded text, span geometry, baseline coordinates, font style (including Word-synthesized faux-bold fill+stroke strokes for main headwords), and two-column mirror-margin indentation using PyMuPDF (`tools/extract_raw.py`). Covers, introductory prose, running section headers, printed page footers, and back matter were excluded from dictionary entries; Roman pages VII–IX (abbreviations and symbol key) were extracted into separate reference tables.
2. **Font Glyph Decoding:** Embedded Type0 fonts in the source PDF lacking `/ToUnicode` tables (`SimSun-GBK-EUC-H`, `CambriaMath`, `SegoeUIEmoji`, `PMingLiU-ETen-B5-H`, `YuGothicUI`) were decoded using visually verified TrueType glyph-ID mappings against rendered PDF pages (`0` replacement characters `U+FFFD` remain across 102,675 extracted body lines).
3. **Structuring & Indexing:** Entries were structured into main entries, indented subentries/phrases, redirects, ordered German–Turkish sense pairs (preserving the original `|` delimiter and original text verbatim), attested variants (`~`), etymology/labels, cross-references with conservative resolution (`resolved`, `ambiguous`, `unresolved`, `cyclic`), and both printed and PDF page/column bounding spans (`tools/parse_entries.py`, `tools/build_sqlite.py`). Separate strict and relaxed search keys and FTS4 reverse indexes were added without modifying any displayed scholarly form.
4. **No Invented Content:** No Persian definitions, new etymologies, new attestations, or automatic Old Uyghur-script conversions were generated or added. All displayed forms and translations remain faithful to Wilkens (2021).
5. **No Endorsement:** This independent offline Android application and structured dataset are **not** officially endorsed by, affiliated with, or published by Jens Wilkens, the Akademie der Wissenschaften zu Göttingen, or Universitätsverlag Göttingen. No separately credited cover artwork or institutional logos from the printed book are used; the application uses an original icon.

## Separate Licenses

- **Adapted Dictionary Data:** CC BY-SA 4.0 (see `LICENSE_DATA_CC_BY_SA_4.0.txt`).
- **Application Code, Extraction Scripts, Dependencies, and Bundled Fonts:** Documented separately in `LICENSE_SOFTWARE_AND_FONTS.md`.
