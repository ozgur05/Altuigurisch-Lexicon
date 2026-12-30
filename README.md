# Uyghur Lexicon — Old Uyghur Dictionary (Wilkens 2021)

An offline Android dictionary of **Old Uyghur → German** with Turkish support, built from Jens Wilkens, *Handwörterbuch des Altuigurischen* (Universitätsverlag Göttingen, 2021; ISBN 978-3-86395-481-9; DOI [10.17875/gup2021-1590](https://doi.org/10.17875/gup2021-1590); CC BY-SA 4.0). The interface is available in Persian and Turkish.

> [!NOTE]
> This is an independent project. Jens Wilkens, the Akademie der Wissenschaften zu Göttingen and Universitätsverlag Göttingen have not endorsed it and are not affiliated with it.

## Features

- **Fully offline**: the app does not request the `INTERNET` permission
- **49,592 entries**: 20,666 main entries, 19,339 subentries and 9,587 cross-reference redirects
- 45,796 senses, 1,285 variants and 13,936 references
- Fast search across 194,255 normalized search keys (strict and relaxed matching), plus reverse full-text search over translations
- Each entry links back to its printed and PDF page and column in the source
- Browse, bookmarks/saved entries, an abbreviation and symbol reference, and settings
- Scholarly typography with bundled fonts: Gentium Plus, Vazirmatn (Persian RTL) and Noto Sans
- Nothing is invented: every form and translation is taken from Wilkens (2021)

## Download

Get the latest version from the [Releases](https://github.com/ozgur05/Altuigurisch-Lexicon/releases) page. No signed APK is published yet. Build it from source using the steps below.

## Requirements

- Android 7.0+ (minSdk 24; target/compile SDK 37)
- To build: JDK 17+, Android SDK, and Android Studio (recommended)
- To regenerate the dictionary database: Python 3.11+ and the official source PDF

## Building

The prebuilt dictionary database is already included at `app/src/main/assets/old_uyghur_dict.db.bin`, so you can build the app right away.

**Android Studio (recommended, works on any OS):** open the project folder, let Gradle sync, then run the `app` configuration or use *Build → Build APK(s)*.

**Command line (Linux/macOS):**

```bash
./gradlew :app:testDebugUnitTest   # unit + Robolectric acceptance tests
./gradlew :app:assembleDebug       # -> app/build/outputs/apk/debug/app-debug.apk
```

For low-RAM Windows machines, release signing with your own keystore, and the full data pipeline, see [`deliverables/REPRODUCE_POWERSHELL.md`](deliverables/REPRODUCE_POWERSHELL.md). For a Persian-language guide, see [`deliverables/GUIDE_FA.md`](deliverables/GUIDE_FA.md).

## Regenerating the dictionary data

The database is built from the official PDF (SHA-256 `4f61ac8db2a7cd5a60f3b454b0524b1c598de6e6e9681008576f84087e383c94`) in three deterministic stages:

| Stage | Script | Purpose |
|---|---|---|
| 1 | `tools/extract_raw.py` | Extract embedded text, geometry and formatting from the PDF |
| 2 | `tools/parse_entries.py` | Structure entries, pair senses, resolve cross-references, build the review queue |
| 3 | `tools/build_sqlite.py` | Build and validate the SQLite database and the gzipped Android asset |
| (opt.) | `tools/audit_stratified.py` | Regenerate the stratified 108-record audit sample |

Dependencies are pinned in `tools/requirements.txt`. For exact commands, see [`REPRODUCE_POWERSHELL.md`](deliverables/REPRODUCE_POWERSHELL.md).

## Repository layout

```
app/            Android app (Kotlin, Jetpack Compose, Room, DataStore)
data/extracted/ Intermediate extraction outputs (abbreviations, symbols, page map, …)
deliverables/   QA report, audit sample, review queue, manifests, licenses, guides
tools/          Python extraction & database build pipeline
```

## Quality status

- 15/15 automated tests and acceptance tests A–F pass
- All 108 records in the stratified audit sample pass automated checks; 29 of them were also checked visually against the PDF
- **Known limitations:** no human philological review has been done yet (328 entries are flagged in [`deliverables/review_queue.csv`](deliverables/review_queue.csv)), and the app has not been tested on Android 16 devices.

For details, see [`deliverables/QA_REPORT.md`](deliverables/QA_REPORT.md).

## License

- **Dictionary data** (including `app/src/main/assets/old_uyghur_dict.db.bin`): adapted from Wilkens (2021) under **CC BY-SA 4.0**. See [`ATTRIBUTION.md`](deliverables/ATTRIBUTION.md) and [`LICENSE_DATA_CC_BY_SA_4.0.txt`](deliverables/LICENSE_DATA_CC_BY_SA_4.0.txt).
- **Application code and tools** (`app/src/`, `tools/`): **MIT License**
- **Bundled fonts**: SIL Open Font License 1.1

For full details, see [`LICENSE_SOFTWARE_AND_FONTS.md`](deliverables/LICENSE_SOFTWARE_AND_FONTS.md).
