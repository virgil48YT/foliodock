# FolioDock

An offline, zero-tracking Android document reader with a pure monochrome AMOLED-black UI, device-wide document discovery, native PDF zoom/navigation, and a real LibreOffice layout engine. Office pages are rendered with their original layouts rather than flattened into extracted text.

<p align="center">
  <img src="docs/screenshots/amoled-library.png" alt="FolioDock monochrome AMOLED homepage after storage scanning" width="240">
  &nbsp;&nbsp;
  <img src="docs/screenshots/pptx-slide-3.png" alt="FolioDock rendering the third slide with slide navigation and night page colors" width="240">
</p>

Actual Android screenshots. See the [QA record](docs/ANDROID_QA.md) for update-data retention, storage discovery, and multi-slide verification notes.

---

## Download the APK

Open [Releases](https://github.com/virgil48YT/foliodock/releases/latest) and download:

- **`FolioDock-arm64-v8a.apk`** — for modern 64-bit ARM Android phones
- **`FolioDock-x86_64.apk`** — for compatible Intel devices or Android emulators

Release assets are raw `.apk` files (not ZIP archives), accompanied by `SHA256SUMS.txt`. Requires **Android 8.0+** (no 32-bit ARM build). The APK bundles the native LibreOffice engine and fonts for fully offline rendering.

> **Updating:** Install the newer APK directly over your existing release-signed app — **do not uninstall first.** The package ID (`app.foliodock`) and persistent release signing key stay the same, while CI increments the internal Android version code on every build. Your imported copies, pinned files, reading positions, preferences, and device index are preserved.
>
> Only the earliest debug-signed prototype uses a different signing key and requires a one-time migration.

---

## Highlights & Reading Experience

### Library & Discovery
- **Monochrome AMOLED UI:** Pure `#000000` background, high-contrast white/gray controls, and no accent bloat. Adaptive launcher icon with Android 13+ themed-icon support.
- **Format Filters & Search:** Horizontally scrollable chips (`All`, `PDF`, `DOCX`, `PPTX`, `XLSX`, `DOC`, `PPT`, `XLS`, `ODT`, `ODS`, `ODP`, `TXT`, `CSV`, `RTF`, `MD`, `TSV`) plus `Word`, `Excel`, and `PowerPoint` family shortcuts. Instant filtering without rebuilding the screen, with debounced search and pagination (100 rows at a time with **Show more**).
- **Sort & Pin:** Sort documents by **Recent**, **Name (A–Z)**, **Size (largest)**, or **File type**. Long-press any document to **Pin to top** (`★`), share, or view details.
- **Live Device Scanning:** Walks accessible shared storage and mounted volumes with live progress counts (`documents found · files checked`), cancellation (**Stop**), and a persistent local index.
- **Preview Cache Control:** Opened device files are copied into an app-private cache automatically trimmed at 250 MB. Use **Library options → Clear preview cache** to free space anytime without touching original files.

### Readers
- **Native Multi-Page PDF Reader:** Exact viewport-based lazy rendering with a 6-page LRU bitmap cache so multi-page PDFs stay reliable and responsive. Supports **pinch-to-zoom (up to 5×)**, **double-tap zoom**, smooth panning/fling, high-resolution zoom re-rendering, a compact **48 dp bottom page bar** (`‹`, `Page X of Y ▾`, `›`), jump-to-page chooser, and **Print PDF** via Android's built-in `PrintManager`.
- **Full Office Layout Engine:** Powered offline by **LibreOffice 26.2.6.3**, rendering page geometry, styles, tables, images, drawings, and supported charts. Includes pinch-to-zoom, drag-to-pan, double-tap zoom, preserved zoom across same-size pages/slides, and horizontal **swipe left/right** between pages/slides when zoomed to fit.
- **Unified Multi-Part Navigation:** Compact bottom navigation bar for **all** multi-part documents — `Page X of Y` (Writer/PDF), `Sheet X of Y` (Calc), and `Slide X of Y` (Impress) — with a tappable chooser dialog.
- **Reading Position Memory:** Automatically remembers and restores your last page, slide, or sheet when you reopen a document.
- **Markdown Preview:** `.md` files render with lightweight native styling (headings, bold, italic, inline/fenced code blocks, bullet lists, and blockquotes). Toggle between **Rendered Markdown** and **Raw Markdown source** from the reader menu.
- **Night Page Colors:** Optional bitmap color inversion for PDF and Office pages without modifying the source file.
- **Focus Controls:** Single-tap to toggle fullscreen chrome (top bar & bottom navigation). Optional **Keep screen on** toggle and **Document info** dialog (size, modified time, page/part count, format).
- **Text Search:** TXT, Markdown, CSV, and TSV support searchable text and paginated table previews. Supported modern Office formats include an optional **Text preview** for search; return to LibreOffice rendering with **Full layout**.

---

## Supported Formats

| Family | Formats | Engine |
| --- | --- | --- |
| PDF | `PDF` | Native Android `PdfRenderer` (multi-page, zoom/pan, print) |
| Word / Writer | `DOC`, `DOCX`, `DOCM`, `DOT`, `DOTX`, `DOTM`, `ODT`, `OTT`, `FODT`, `RTF` | LibreOffice 26.2.6.3 |
| Excel / Calc | `XLS`, `XLSX`, `XLSM`, `XLT`, `XLTX`, `XLTM`, `XLSB`, `ODS`, `OTS`, `FODS` | LibreOffice 26.2.6.3 |
| PowerPoint / Impress | `PPT`, `PPTX`, `PPTM`, `PPS`, `PPSX`, `PPSM`, `POT`, `POTX`, `POTM`, `ODP`, `OTP`, `FODP` | LibreOffice 26.2.6.3 |
| Draw | `ODG`, `OTG`, `FODG` | LibreOffice 26.2.6.3 |
| Text / Data | `TXT`, `MD`, `CSV`, `TSV` | Bounded text, Markdown, & table reader |

> **Limitations:** Office mode is read-only (no editing, annotations, or saving) and is not guaranteed to be pixel-identical to Microsoft Office due to font substitution or advanced embedded objects. Macros and VBA are disabled. Password-protected/encrypted files require an external app. PDF text search and selection are not implemented.

---

## Storage Access

On first launch, FolioDock explains optional storage access:

- **Android 11+:** Opens the system **All files access** screen (`MANAGE_EXTERNAL_STORAGE`).
- **Android 8–10:** Requests read-only `READ_EXTERNAL_STORAGE`.

Granting access enables **Scan** to index supported documents across shared storage and mounted volumes (read-only; protected `Android/data` and `Android/obb` folders are excluded, and symlinks are never followed outside a root). Declining does not block the app — **Open** always works through Android's system document picker.

The index is capped at 50,000 documents per scan, and individual files are capped at 80 MB when opened. Originals are never modified, moved, or deleted.

---

## Privacy & Security

- **Zero network access:** No `INTERNET` permission, analytics, ads, crash reporting, cloud uploads, or background sync.
- **Minimal permissions:** Only `MANAGE_EXTERNAL_STORAGE` and `READ_EXTERNAL_STORAGE` (capped at API 29). Verified automatically on every release APK.
- **Zero runtime dependencies:** Built purely on Android platform APIs and the bundled LibreOfficeKit engine.
- **Hardened viewer:** LibreOffice runs with macro execution disabled and macro security set to *Very High* in an isolated private profile. Touch gestures never send editing, macro, keyboard, or save commands. Native rendering is serialized on a single worker thread with bounded bitmap/tile caches.
- **Backup exclusions:** Android backup and device-transfer rules exclude private document copies and engine profile data.
- **Safe fallback parser:** Enforces bounded ZIP/XML expansion, UTF-8-only XML, DTD/entity rejection, and row/column caps.

---

## Build Locally

Requirements: **JDK 17**, **Android SDK platform 35**, **Build Tools 35.0.0**, `curl`, `unzip`, and `sha256sum`.

```sh
export ANDROID_HOME=/path/to/android-sdk
./scripts/prepare-office-engine.sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

`prepare-office-engine.sh` downloads the pinned F-Droid LibreOffice APKs, verifies their SHA-256 checksums, and extracts only the required assets and native libraries.

For a signed release build:

```sh
export FOLIODOCK_STORE_FILE=/secure/path/release.jks
export FOLIODOCK_STORE_PASSWORD=...
export FOLIODOCK_KEY_PASSWORD=...
# Expected alias: foliodock
./gradlew testDebugUnitTest lintRelease assembleRelease
```

---

## CI & Release Signing

- **Pushes to `main` / manual runs:** Run unit tests, lint, build non-debuggable signed ARM64 & x86_64 APKs, verify signature, permissions, and uncompressed Office assets via `scripts/verify-release-apk.sh`, and publish raw APK assets + `SHA256SUMS.txt` to GitHub Releases.
- **Pull requests:** Run tests, lint, and debug builds without release secrets.

GitHub Actions secrets: `FOLIODOCK_KEYSTORE_BASE64`, `FOLIODOCK_STORE_PASSWORD`, `FOLIODOCK_KEY_PASSWORD`.

Release certificate SHA-256:

```text
46:A7:66:F3:06:54:E8:CF:E5:E3:A7:CE:D4:18:95:DE:4E:45:F6:2D:3D:64:DE:9E:9E:F0:DD:B4:B1:93:F4:5A
```

---

## License

FolioDock's original code is **MIT** licensed. LibreOfficeKit bindings retain **MPL-2.0** headers, and the unmodified native engine, fonts, and libraries retain their respective licenses. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and `app/src/main/assets/licenses/`. FolioDock is not affiliated with LibreOffice, The Document Foundation, F-Droid, Google, or Microsoft.
