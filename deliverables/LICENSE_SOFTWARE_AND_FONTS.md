# Software, Build Tools, Dependencies, and Bundled Font Licenses

This file documents licenses for the software components, Android libraries, Python extraction tooling, and bundled offline fonts separately from the CC BY-SA 4.0 dictionary data (`LICENSE_DATA_CC_BY_SA_4.0.txt`).

## 1. Application Source Code & Extraction Scripts

- Files under `app/src/` and `tools/` (original Kotlin, Jetpack Compose, SQLite schema/query layer, and Python extraction/structuring scripts) are provided under the **MIT License** (copyright © 2026 project contributors).
- Note: The bundled dictionary data asset (`app/src/main/assets/old_uyghur_dict.db.bin`) remains governed by **CC BY-SA 4.0** (see `ATTRIBUTION.md` and `LICENSE_DATA_CC_BY_SA_4.0.txt`).

## 2. Bundled Offline Fonts (`app/src/main/res/font/`)

All fonts bundled inside the APK are licensed under the **SIL Open Font License 1.1 (OFL-1.1)** (<https://openfontlicense.org/>):

- **Gentium Plus** (`gentium_plus.ttf`) — SIL International. Used for scholarly Old Uyghur transcription with combining diacritics, superscripts, subscripts, and symbols. License: SIL OFL 1.1.
- **Vazirmatn** (`vazirmatn.ttf`) — Saber Rastikerdar. Used for Persian RTL user interface typography. License: SIL OFL 1.1.
- **Noto Sans** (`noto_sans.ttf`) — Google LLC. Used for Turkish, German, and UI secondary typography. License: SIL OFL 1.1.

## 3. Android Runtime Dependencies (Apache License 2.0)

All active runtime dependencies declared in `app/build.gradle.kts` / `gradle/libs.versions.toml` are licensed under **Apache License 2.0** unless otherwise noted:

- Kotlin Standard Library & Kotlinx Coroutines (`org.jetbrains.kotlin`, `org.jetbrains.kotlinx`) — Apache-2.0
- AndroidX Core KTX (`androidx.core:core-ktx`) — Apache-2.0
- AndroidX Activity Compose (`androidx.activity:activity-compose`) — Apache-2.0
- Jetpack Compose UI, Graphics, Material 3, Material Icons (`androidx.compose.*`, BOM `2026.03.01`) — Apache-2.0
- AndroidX Lifecycle Runtime / ViewModel Compose (`androidx.lifecycle:*`) — Apache-2.0
- AndroidX Room Runtime & KTX (`androidx.room:*`, `2.8.4`) — Apache-2.0
- AndroidX DataStore Preferences (`androidx.datastore:datastore-preferences`, `1.2.1`) — Apache-2.0

Unused network, Firebase, Retrofit, OkHttp, and Camera dependencies are commented out in `app/build.gradle.kts` and excluded from the APK.

## 4. Test Dependencies (Not Shipped in APK)

- JUnit 4 (`junit:junit`) — Eclipse Public License 1.0
- Robolectric (`org.robolectric:robolectric`, `4.16.1`) — MIT / Apache-2.0
- AndroidX Test Core / JUnit / Compose UI Test (`androidx.test.*`, `androidx.compose.ui:ui-test-junit4`) — Apache-2.0
- Kotlinx Coroutines Test (`org.jetbrains.kotlinx:kotlinx-coroutines-test`) — Apache-2.0

## 5. Offline Python Extraction Tooling (Build-Time Only, Not Shipped in APK)

- **PyMuPDF (`pymupdf==1.25.5`)** — Artifex Software, Inc. Licensed under **GNU AGPL v3.0** (or commercial license). Used solely offline as a build-time PDF text/geometry extraction tool in `tools/extract_raw.py` and `tools/audit_stratified.py`; no PyMuPDF code or binaries are linked into or distributed inside the Android application or APK.
- Python 3 Standard Library (`sqlite3`, `json`, `csv`, `gzip`, `hashlib`, `re`, `unicodedata`) — Python Software Foundation License.
