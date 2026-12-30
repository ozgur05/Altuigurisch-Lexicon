# Reproducible Build & Extraction Guide (Windows 10 PowerShell)

All commands below are designed for a **low-power 2-thread Windows 10 laptop with limited RAM and limited free space on `C:`**:
- Heavy steps run **sequentially**, with **1 Python worker** and **1 Gradle worker (`--max-workers=1`)**.
- All paths are quoted so they work safely with **spaces and Unicode characters**.
- No Android emulator is launched alongside builds.

## 0. Check Disk Space & Tooling First

```powershell
# Inspect free space on drives before choosing a working directory
Get-PSDrive -PSProvider FileSystem | Select-Object Name, @{N='FreeGB';E={[math]::Round($_.Free/1GB,2)}}

# Verify Python 3.11+, JDK 17+, and Android SDK
python --version
java -version
$env:ANDROID_HOME
```

Move into your extracted project root (replace with your actual drive/folder):

```powershell
$ProjectRoot = "D:\OldUyghurDictionary"
Set-Location -LiteralPath $ProjectRoot
```

## 1. Obtain & Verify Official Source PDF (Immutable Input)

Place the official PDF at `data\raw\Wilkens_handwoerterbuch.pdf`, or download it once from the official publisher URL:

```powershell
$RawDir = Join-Path $ProjectRoot "data\raw"
New-Item -ItemType Directory -Force -Path $RawDir | Out-Null
$PdfPath = Join-Path $RawDir "Wilkens_handwoerterbuch.pdf"

if (-not (Test-Path -LiteralPath $PdfPath)) {
    Invoke-WebRequest `
        -Uri "https://univerlag.uni-goettingen.de/bitstream/handle/3/isbn-978-3-86395-481-9/Wilkens_handwoerterbuch.pdf?sequence=4" `
        -OutFile $PdfPath
}

# Verify exact SHA-256 checksum
$Hash = (Get-FileHash -LiteralPath $PdfPath -Algorithm SHA256).Hash.ToLowerInvariant()
Write-Host "PDF SHA-256: $Hash"
if ($Hash -ne "4f61ac8db2a7cd5a60f3b454b0524b1c598de6e6e9681008576f84087e383c94") {
    throw "Unexpected PDF SHA-256! Check that the official 2021 Universitätsverlag Göttingen PDF was downloaded."
}
```

## 2. Reproduce Dictionary Extraction, Structuring & SQLite Indexing

Create a local virtual environment on the writable drive with pinned dependencies (`tools\requirements.txt`):

```powershell
$VenvDir = Join-Path $ProjectRoot ".venv"
python -m venv $VenvDir
$PyExe = Join-Path $VenvDir "Scripts\python.exe"
& $PyExe -m pip install --upgrade pip
& $PyExe -m pip install -r (Join-Path $ProjectRoot "tools\requirements.txt")
```

Run the three deterministic pipeline stages sequentially (resumable checkpoints are written under `data\extracted\`):

```powershell
# Stage 1: Raw embedded text + geometry + faux-bold + Roman VII-IX extraction (~35-60s)
& $PyExe (Join-Path $ProjectRoot "tools\extract_raw.py") `
    (Join-Path $ProjectRoot "data\raw\Wilkens_handwoerterbuch.pdf") `
    (Join-Path $ProjectRoot "data\extracted")

# Stage 2: Entry structuring, sense pairing, reference resolution & review queue (~10-20s)
& $PyExe (Join-Path $ProjectRoot "tools\parse_entries.py") `
    (Join-Path $ProjectRoot "data\extracted") `
    (Join-Path $ProjectRoot "deliverables")

# Stage 3: Build & validate SQLite DB + gzipped Android asset (app\src\main\assets\old_uyghur_dict.db.bin)
& $PyExe (Join-Path $ProjectRoot "tools\build_sqlite.py") `
    (Join-Path $ProjectRoot "data\extracted") `
    (Join-Path $ProjectRoot "deliverables")

# Optional: Regenerate stratified 108-record audit sample (seed=2021)
& $PyExe (Join-Path $ProjectRoot "tools\audit_stratified.py") `
    (Join-Path $ProjectRoot "deliverables\old_uyghur_dict.db") `
    (Join-Path $ProjectRoot "data\raw\Wilkens_handwoerterbuch.pdf") `
    (Join-Path $ProjectRoot "deliverables\audit_sample_108.csv") `
    (Join-Path $ProjectRoot "data\work\audit_crops")
```

## 3. Run Unit & Robolectric Acceptance Tests (Low-RAM Single Worker)

Set `GRADLE_USER_HOME` to a drive with sufficient free space if `C:` is tight:

```powershell
# Optional if C: has limited space:
# $env:GRADLE_USER_HOME = "D:\gradle-cache"
$env:GRADLE_OPTS = "-Xmx1536m -Dorg.gradle.daemon=false"

& (Join-Path $ProjectRoot "gradlew.bat") :app:testDebugUnitTest --max-workers=1 --no-daemon --console=plain
```

## 4. Build Debug-Signed Test APK

```powershell
& (Join-Path $ProjectRoot "gradlew.bat") :app:assembleDebug --max-workers=1 --no-daemon --console=plain
```

Output APK:
`app\build\outputs\apk\debug\app-debug.apk`

## 5. Build a Release-Signed APK with Your Own Keystore

The supplied `deliverables\UyghurLexicon-1.0.0-debug-test.apk` is **debug-signed for testing only**. To produce a release-signed APK for long-term personal installation or distribution:

```powershell
# 1. Generate a private release keystore once (keep this file and passwords private & backed up!)
keytool -genkeypair -v `
    -keystore "D:\keys\uyghur-lexicon-release.jks" `
    -keyalg RSA -keysize 2048 -validity 10000 `
    -alias upload

# 2. Point Gradle to your keystore via environment variables (never commit passwords or keystores!)
$env:KEYSTORE_PATH = "D:\keys\uyghur-lexicon-release.jks"
$env:STORE_PASSWORD = "<your-keystore-password>"
$env:KEY_PASSWORD = "<your-key-password>"

# 3. Build release APK (single worker, low RAM)
& (Join-Path $ProjectRoot "gradlew.bat") :app:assembleRelease --max-workers=1 --no-daemon --console=plain
```

Output release APK:
`app\build\outputs\apk\release\app-release.apk`

## 6. Verify APK Signature & Merged Permissions

```powershell
$BuildTools = Get-ChildItem -LiteralPath (Join-Path $env:ANDROID_HOME "build-tools") | Sort-Object Name -Descending | Select-Object -First 1
$ApkSigner = Join-Path $BuildTools.FullName "apksigner.bat"
& $ApkSigner verify --verbose --print-certs (Join-Path $ProjectRoot "deliverables\UyghurLexicon-1.0.0-debug-test.apk")
```
