# Quality Assurance & Verification Report

**Project:** Uyghur Lexicon — Offline Old Uyghur Dictionary (Wilkens 2021)  
**Package ID:** `com.aistudio.olduyghurdict.qxmvkr`  
**App Version:** `1.0.0` (`versionCode = 1`)  
**SDK Levels:** `minSdk = 24` (Android 7.0), `compileSdk = 37`, `targetSdk = 37` (compatible with Android 16 / Samsung Galaxy A26)  
**Build Type Verified:** **Debug-signed test APK** (`deliverables/UyghurLexicon-1.0.0-debug-test.apk`) — NOT release-signed.  
**Report Date (UTC):** `2026-12-30`

---

## 1. Source Verification (Immutable Input)

- **Work:** Jens Wilkens (2021), *Handwörterbuch des Altuigurischen. Altuigurisch – Deutsch – Türkisch / Eski Uygurcanın El Sözlüğü. Eski Uygurca – Almanca – Türkçe*, ed. Akademie der Wissenschaften zu Göttingen, Universitätsverlag Göttingen.
- **ISBN:** `978-3-86395-481-9` (verified on PDF p. 3)
- **DOI:** `https://doi.org/10.17875/gup2021-1590` (verified on PDF p. 3)
- **License:** CC BY-SA 4.0 (`https://creativecommons.org/licenses/by-sa/4.0/`, verified on PDF p. 3)
- **Source URL:** `https://univerlag.uni-goettingen.de/bitstream/handle/3/isbn-978-3-86395-481-9/Wilkens_handwoerterbuch.pdf?sequence=4`
- **File Signature & Integrity:** `%PDF-1.5`, `10,894,386` bytes, `946` total pages
- **PDF SHA-256:** `4f61ac8db2a7cd5a60f3b454b0524b1c598de6e6e9681008576f84087e383c94`
- **Page Map Verification:** Every printed dictionary page `1` through `929` was verified programmatically against its visible footer page number (`y0 = 642.9pt`):
  - Verified dictionary pages: **929 / 929** (`0` unverified pages)
  - Printed `1–929` → Physical PDF pages `17–945`
  - Roman front matter `I–IX` → Physical PDF pages `7–15` (abbreviations & symbol key on Roman `VII–IX` → PDF `13–15`)

---

## 2. Extraction, Structuring & Indexing Coverage (Non-Double-Counted)

### 2.1 Raw Extraction (`tools/extract_raw.py`)
- Extracted dictionary body lines across 929 pages: **`102,675`**
- Empty dictionary pages: **`0`**
- Broken / replacement characters (`U+FFFD`): **`0`**
- Documented non-entry exclusions: **`961`** (`929` printed page footers + `31` single-letter section headers + `1` `*****` end-of-book marker on p. 929)
- Front-matter reference tables (Roman VII–IX): **`119`** abbreviations, **`14`** symbols
- Embedded non-`ToUnicode` fonts decoded and visually checked against rendered PDF glyphs: `SimSun-GBK-EUC-H` (BMP CJK `+0x49D0`, Ext A `-8868`), `CambriaMath` (GID 1533 → `~`), `SegoeUIEmoji` (GID 12/3 → `)`/` `), `PMingLiU-ETen-B5-H` (GID 289 → ` `), `YuGothicUI` (GID 23395 → ` `).

### 2.2 Entry Counts (Exact Partition — Zero Double-Counting)

Every row in `entries` belongs to **exactly one** disjoint `entry_type`:

| Disjoint `entry_type` | Count | Notes |
|---|---:|---|
| `main` | `20,666` | Main headwords with definitions/senses |
| `redirect_main` | `9,205` | Main headwords redirecting (`→`) to another entry |
| `subentry` | `19,339` | Indented phrases/compounds with definitions under a parent main entry |
| `redirect_subentry` | `382` | Indented phrases/compounds redirecting (`→`) to another entry |
| **Total distinct entries** | **`49,592`** | Sum of the 4 disjoint types above (`20,666 + 9,205 + 19,339 + 382`) |

Derived non-disjoint aggregates (explicitly noted as sums of disjoint rows above):
- All main-level entries (`main + redirect_main`): **`29,871`**
- All subentries/phrases (`subentry + redirect_subentry`): **`19,721`**
- All redirect entries (`redirect_main + redirect_subentry`): **`9,587`**

### 2.3 Relational & Search Index Counts (`deliverables/old_uyghur_dict.db`)
- `senses`: **`45,796`** ordered German–Turkish sense records
- `variants`: **`1,285`** attested variant forms (`~`)
- `entry_references`: **`13,936`** (`12,984` `resolved`, `219` `ambiguous`, `730` `unresolved`, `3` `cyclic`)
- `source_spans`: **`49,863`** page/column bounding boxes (`134` cross-page entries)
- `search_keys`: **`194,255`** strict/relaxed/editorial-expanded/digraph/phrase-suffix keys
- `reverse_fts`: **`99,229`** FTS4 rows (`unicode61 remove_diacritics=0`) partitioned by `lang_scope` (`de`, `tr`, `etym`, `note`)
- Empty headwords: **`0`**
- Layout anomalies logged: **`2`**
- SQLite `PRAGMA integrity_check`: **`ok`**
- SQLite `PRAGMA foreign_key_check`: **`0` violations**
- Uncompressed SQLite DB: `deliverables/old_uyghur_dict.db` — **`73,424,896`** bytes, SHA-256 `c350b93ad1f1d33b9b099c36a953b186863cbe5b23f0bc1aa845d18b4a51d2bc`
- Compressed Android asset: `app/src/main/assets/old_uyghur_dict.db.bin` (gzip level 6; `.bin` suffix prevents Android AAPT2 from stripping `.gz`) — **`24,179,843`** bytes, SHA-256 `9880dd69c7634b2debb14c83d109d28ec558418e4895a7637a0cd6be9c353016` (round-trip decompressed SHA-256 verified identical)

### 2.4 Review Queue (`deliverables/review_queue.csv`)
- **Distinct entries flagged for review:** **`328`** (`0.66%` of `49,592`)
- **Total issue rows:** **`336`** (8 entries carry two flags; both counts reported separately to avoid double-counting)
  - `redirect_unresolved`: `213`
  - `ambiguous_semicolon_in_multi_pair`: `43`
  - `no_parallel_bar_delimiter`: `42`
  - `unbalanced_parens`: `31`
  - `uncertain_multi_pair_boundary`: `5`
  - `redirect_cyclic`: `2`

All flagged entries remain intact with their verbatim `original_text` preserved so users can always inspect the unmodified book text.

---

## 3. Stratified Sample Audit (`deliverables/audit_sample_108.csv`)

> **Important Distinction — Coverage vs. Verified Accuracy:**  
> Having 100% page extraction coverage (929/929 pages, 49,592 entries) is **not** equivalent to 100% human scholarly verification of every entry. Below we strictly distinguish between automated programmatic validation, visual comparison against rendered PDF images, and full human philological review.

- **Sampling Method:** Deterministic stratified sample (`seed = 2021`, `tools/audit_stratified.py`) across 11 strata (`108` real entries total): beginning/middle/end pages, numbered homographs, multi-sense entries, nested phrases/subentries, redirects, cross-page entries, non-Latin etyma, uncertain `(?)`/`*`/`†` readings, long entries (`¹iki`), and review-queue items.
- **Automated Structural & Integrity Checks on Sample:** **`108 / 108` PASS** (headword non-empty, `original_text` present, printed-to-PDF page mapping valid, zero `U+FFFD`, valid sense/reference structure).
- **Direct Visual Comparison Against Rendered PDF PNGs:** **`29 / 108` records** (plus full-page visual inspections of printed pages `1`, `300`, `450`, `929` and edge-glyph crops of pages `84`, `270`, `319`, `456`, `616`, `929`) were visually inspected against rendered PDF crops (`data/work/audit_crops/composite_12.png` and full-page PNGs) with all inspected headwords, diacritics, superscripts, `|` sense pairs, CJK glyphs (`符䌁`, `㼾甎`, `絨錦`, `閏`), and page numbers matching the printed PDF.
- **Human Philological Scholarly Review:** **Not yet performed (`0 / 49,592`)** — the `328` review-queue records in `deliverables/review_queue.csv` and the remaining `79` non-visually-checked records in `deliverables/audit_sample_108.csv` are prepared for optional future human inspection, and `tools/patches.json` supports non-destructive reproducible corrections.

---

## 4. Automated Test Execution Results (Unit + Robolectric)

Command executed: `./gradlew :app:testDebugUnitTest --max-workers=1 --console=plain`  
Result: **`15 / 15` tests PASSED (`0` failed, `0` skipped)**

| Test Suite | Tests | Result | Scope Verified |
|---|---:|---|---|
| `QueryNormalizerTest` | 5 | PASS | Strict vs. relaxed Unicode, NFC canonical equivalence, Turkish `İ/I/ı/i` casing, editorial parens, FTS4 punctuation safety, citation & copyable entry (excluding private notes) |
| `DictionaryAcceptanceRobolectricTest` | 7 | PASS | Acceptance criteria **A, B, C, D, E1 (real hard cases), E2 (synthetic test-only redirect failure fixture), F** against the real bundled `assets/old_uyghur_dict.db.bin` |
| `MainUiRobolectricTest` | 1 | PASS | Persian default RTL layout, Turkish LTR strings, dark theme + text scaling, `isolateLtr()` Bidi markers, scholarly character bar clicks |
| `ExampleRobolectricTest` + `ExampleUnitTest` | 2 | PASS | App resource sanity |

### Acceptance Criteria Checklist (A–F)

- **A (Page 1 homographs & `a-`):** PASS — Strict `a` returns `¹a`, `²a`, `³a`, `⁴a` distinctly; `¹a` keeps multiple ordered German–Turkish pairs (p. 1 / PDF 17); `a-` remains distinct and resolves `→ ²ar-`.
- **B (Reverse Turkish & German):** PASS — Turkish `harf` and German `Buchstabe` both retrieve `³a` (p. 1 / PDF 17) with matching sense immediately visible; translation senses outrank etymology/notes.
- **C (Interior phrase & editorial parentheses):** PASS — `bölök nom` retrieves `iki y(e)g(i)rmi bölök nom` (p. 300 / PDF 316) under `¹iki` (p. 298 / PDF 314); relaxed `iki yegirmi bölök nom` retrieves the same child with original parentheses preserved.
- **D (Final page 929 entry):** PASS — `žüŋim` and relaxed `zhungim` both retrieve `žüŋim † → žünkim` (p. 929 / PDF 945), preserving `†`, target, and unambiguous resolution to `žünkim` without altering displayed form.
- **E (Difficult real entries + synthetic failure fixtures):** PASS — Real cross-page `¹ač` (pp. 2–3 / PDF 18–19), numbered target `a- → ²ar-`, non-Latin etymon `žünkim` (`絨錦`), uncertain `žilu` (`(?)`), plus test-only synthetic SQLite fixture verifying `unresolved`, `ambiguous` (candidate list), and `cyclic` redirects (fixture deleted after test and never shipped in APK).
- **F (Safety, large entry, Turkish casing, durability, latency):** PASS — Punctuation queries (`-`, `"`, `(`, `)`, `*`), zero-result handling, large entry `¹iki` (`>= 40` subentries), Turkish uppercase `HARF`, page map (`1→17`, `300→316`, `929→945`), abbreviations (`119`), symbols (`14`), Room `user_data.db` favorite & private note survival across deletion and re-extraction of `old_uyghur_dict.db`.

### Measured Warm Search Latency (Host JVM / Robolectric — NOT Phone Hardware)

- **Environment:** Linux container Host JVM running Robolectric API 36 over the real `73.4 MB` SQLite database (`n = 20` mixed strict/relaxed/phrase/reverse queries, `limit = 30` results each):
  - **p50:** `5.97 ms`
  - **p95:** `57.66 ms`
  - **max:** `57.66 ms`
- **Important Note:** These figures are **Host JVM / Robolectric measurements**, NOT on-device Samsung Galaxy A26 (Android 16) timings.

---

## 5. APK Verification & Merged Manifest Inspection

- **Artifact:** `deliverables/UyghurLexicon-1.0.0-debug-test.apk`
- **Byte Size:** `44,490,945` bytes (~42.4 MB)
- **APK SHA-256:** `78c09e3ec2ef5eeb917fc599270f26b3ca90bf98dd028221811b929bcaf94c92`
- **Bundled Asset Inside APK:** `assets/old_uyghur_dict.db.bin` (stored uncompressed in ZIP, `24,179,843` bytes; verified gzip-decompressed SHA-256 matches `c350b93ad1f1d33b9b099c36a953b186863cbe5b23f0bc1aa845d18b4a51d2bc`)
- **Signature Verification (`apksigner verify --verbose --print-certs`):**
  - Status: **`Verifies`** (APK Signature Scheme v2)
  - Signer DN: `CN=Android Debug, O=Android, C=US` (**Debug-signed test build only**)
  - Certificate SHA-256: `6a8377abe6268cc05d71b33754b750cb88463252de167074573c34fefa77ea12`
- **Merged Manifest Inspection (`app/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml`):**
  - `INTERNET` permission: **ABSENT (verified)**
  - `ACCESS_NETWORK_STATE` permission: **ABSENT (verified)**
  - Storage / Location / Camera / Contacts / Microphone permissions: **ALL ABSENT (verified)**
  - Only permission present: AndroidX internal signature-level `com.aistudio.olduyghurdict.qxmvkr.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`.

### Important Bug Caught & Fixed During QA
During initial Robolectric execution against packaged Android assets, `AssetManager.open("old_uyghur_dict.db.gz")` threw `FileNotFoundException` because Android AAPT2 automatically strips the `.gz` suffix when packaging assets into APKs. Renaming the pre-gzipped asset to `old_uyghur_dict.db.bin` with `androidResources { noCompress += "bin" }` resolved this completely and was re-verified both in Robolectric tests and by direct ZIP inspection of the final APK.

---

## 6. Explicit List of Unrun / Hardware-Dependent Tests

Because this build environment has **no physical Android device, no Samsung Galaxy A26, no Android Emulator, and no ADB**, the following checks **were NOT executed** and should be verified directly on the target phone:

1. **Physical Installation & Airplane-Mode Cold Start on Samsung Galaxy A26 (Android 16):** Sideloading `UyghurLexicon-1.0.0-debug-test.apk`, verifying first-run decompression time of `old_uyghur_dict.db.bin` (~24 MB → ~73 MB) in airplane mode, and checking actual on-device warm p95 search latency.
2. **Real Touch Interaction, Keyboard & System Font Scaling on Android 16:** Verifying Persian/Turkish IME switching alongside the in-app scholarly character bar, clipboard copy-paste into external apps, system dark/light toggle, predictive back gesture, and large system accessibility font scale (`1.3x–1.5x`) on the Galaxy A26 display.
3. **Visual Screenshots on Device:** No real emulator or device screenshots were captured in this environment (and no fabricated mockups were substituted).
4. **Release-Signed Build Verification:** Only the debug-signed test APK was built here; release signing requires the user's private keystore (instructions in `deliverables/REPRODUCE_POWERSHELL.md`).
