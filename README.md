# FolioDock

An offline, zero-tracking Android document reader with **Default** (pure `#000000` AMOLED) and **Liquid Glass** (iOS-inspired translucent blur & refraction) themes, device-wide document discovery, native multi-page PDF viewing with thumbnail grids, and a real **LibreOffice** layout engine. Office pages are rendered with their original layouts rather than flattened into extracted text.

<p align="center">
  <img src="docs/screenshots/home-default.png" alt="FolioDock 4.4 Default AMOLED homepage with format chips and folder filter pills" width="220">
  &nbsp;&nbsp;
  <img src="docs/screenshots/home-liquid-glass.png" alt="FolioDock 4.4 Liquid Glass homepage with floating dock and frosted header" width="220">
  &nbsp;&nbsp;
  <img src="docs/screenshots/settings-liquid-glass.png" alt="FolioDock 4.4 Settings tab in Liquid Glass theme" width="220">
</p>

<p align="center">
  <img src="docs/screenshots/pdf-reader-glass.png" alt="FolioDock 4.4 multi-page PDF reader with floating Liquid Glass navigation pill" width="220">
  &nbsp;&nbsp;
  <img src="docs/screenshots/pdf-thumbnail-grid.png" alt="FolioDock 4.4 PDF thumbnail grid modal sheet" width="220">
  &nbsp;&nbsp;
  <img src="docs/screenshots/reader-menu-sheet.png" alt="FolioDock 4.4 grouped-card Reader options sheet" width="220">
</p>

<p align="center"><sub>Real Android 15 (API 35) screenshots captured from the signed <strong>v4.4</strong> release build.</sub></p>

---

## Download the APK

Open [Releases](https://github.com/virgil48YT/foliodock/releases/latest) and download:

- **`FolioDock-arm64-v8a.apk`** — for modern 64-bit ARM Android phones
- **`FolioDock-x86_64.apk`** — for compatible Intel devices or Android emulators

Release assets are raw `.apk` files (not ZIP archives), accompanied by `SHA256SUMS.txt`. Requires **Android 8.0+** (no 32-bit ARM build). The APK bundles the native LibreOffice engine and fonts for fully offline rendering.

> **Updating:** Install the newer APK directly over your existing release-signed app — **do not uninstall first.** The package ID (`app.foliodock`) and persistent release signing key stay the same, while CI increments the internal Android version code on every build (`44xxxx` for 4.4). Your imported copies, pins, bookmarks, reading positions, theme/accent choices, and device index are preserved.

---

## Highlights in 4.4

### Themes & Navigation
- **Default & Liquid Glass Themes:** Switch between **Default** (pure `#000000` AMOLED monochrome cards) and **Liquid Glass** (subtle ambient obsidian backdrop, frosted top header, translucent cards, and real GPU blur/refraction).
- **Interactive Floating Liquid Glass Dock:** Centered 3-tab stadium pill (**Files**, **Recent**, **Settings**) with frosted charcoal glass, specular rim, bold filled icons, and a draggable lens bubble that magnifies icons, splits colors dynamically (accent inside the lens, white outside), and runs a 5-band chromatic dispersion AGSL shader on Android 13+. Press, hold, and slide between tabs with damped spring physics and subtle haptics.
- **Accent Color Picker:** Choose **iOS Blue**, **Pure White**, **Mint**, **Amber**, or **Coral** with live swatches — applied across active tabs, dock lens, switches, Continue Reading, checkmarks, folder pills, and thumbnail outlines.
- **Grouped-Card Menus & Settings Tab:** Clean slide-up `SettingsSheet` panels with uppercase section headers, inset dividers, crisp Canvas vector line icons, animated iOS-style `GlassSwitch` toggles, and Android 12+ hardware `RenderEffect` backdrop blur behind modal sheets.
- **Home Screen App Shortcuts:** Long-press the FolioDock launcher icon to jump straight to **Resume reading**, **Recent**, or **Open file**.

### Library & Discovery
- **Format Chips & Folder Filter Pills:** Horizontally scrollable format chips (`All`, `PDF`, `DOCX`, `PPTX`, `XLSX`, `DOC`, `PPT`, `XLS`, `ODT`, `ODS`, `ODP`, `TXT`, `CSV`, `RTF`, `MD`, `TSV`, plus `Word`, `Excel`, and `PowerPoint` family shortcuts) paired with automatic **Folder Filter Pills** (`All folders`, `Imported`, and discovered storage folders sorted by count).
- **Colored Folded-Corner Badges:** Distinct file-type badges across document rows and filter chips (`PDF` red, `Word` blue, `PowerPoint` orange, `Excel`/`CSV` green, `Text`/`MD` slate).
- **Continue Reading Card:** Jump straight back into your last opened document and saved page from the top of **Files**.
- **Sort, Pin & Search:** Sort by **Recent**, **Name (A–Z)**, **Size**, or **File type**. Long-press any document to **Pin to top** (`★`), share, or view details. Debounced search and in-place filtering keep large libraries responsive.
- **Live Device Scanning:** Walks accessible shared storage and mounted volumes with live progress counts (`documents · files checked`), cancellation (**Stop**), and a persistent local index.
- **Preview Cache Management:** Opened device files are cached privately with an automatic 250 MB LRU trim, plus **Settings → Clear preview cache** to free space anytime without touching originals.

### Readers
- **Multi-Page PDF Reader:** Custom viewport-based lazy renderer with a 6-page LRU bitmap cache, **pinch-to-zoom (up to 5×)**, double-tap zoom, smooth fling scrolling, high-resolution zoom re-rendering, and **Print PDF** via Android's `PrintManager`.
- **Full Office Layout Engine:** Powered offline by **LibreOffice 26.2.6.3**, rendering page geometry, styles, tables, images, drawings, and supported charts. Supports pinch-to-zoom, pan, double-tap zoom, preserved zoom across same-size pages/slides, and horizontal swipe left/right when zoomed to fit.
- **Thumbnail Grid for PDF & PowerPoint / Office:** Tap the bottom bar counter or grid button (`⊞`) to visually browse lazy-rendered page/slide thumbnails (2-column landscape / 3–4-column portrait), with current-page accent rings, bookmark dots, bounded LRU caching, and a **List** switcher.
- **Floating Liquid Glass Reader Bar:** Compact smoky glass bottom pill (`‹`, `Page X of Y`, `⊞`, `›`) in **Liquid Glass** mode with real backdrop blur/refraction over the live page, and a clean full-width `#000000` bar in **Default** mode.
- **Bookmarks & Reading Position:** Bookmark any page, slide, or sheet from the Reader 3-dot sheet, jump back from the saved **Bookmarks** list, and automatically resume where you left off.
- **Share Page as PNG:** Export the currently viewed PDF page or Office view as a PNG directly from the Reader menu.
- **Markdown Preview:** `.md` files render with lightweight native styling (headings, bold, italic, inline/fenced code blocks, lists, blockquotes), with a toggle to view raw source.
- **Focus Controls:** Single-tap to toggle fullscreen chrome, optional **Keep screen on**, **Night page colors** (non-destructive bitmap inversion), **Document info**, and **Check for updates** link (opens GitHub Releases in your browser; zero `INTERNET` permission).

---

## Supported Formats

| Family | Formats | Engine |
| --- | --- | --- |
| PDF | `PDF` | Native Android `PdfRenderer` (multi-page, zoom/pan, thumbnail grid, print) |
| Word / Writer | `DOC`, `DOCX`, `DOCM`, `DOT`, `DOTX`, `DOTM`, `ODT`, `OTT`, `FODT`, `RTF` | LibreOffice 26.2.6.3 |
| Excel / Calc | `XLS`, `XLSX`, `XLSM`, `XLT`, `XLTX`, `XLTM`, `XLSB`, `ODS`, `OTS`, `FODS` | LibreOffice 26.2.6.3 |
| PowerPoint / Impress | `PPT`, `PPTX`, `PPTM`, `PPS`, `PPSX`, `PPSM`, `POT`, `POTX`, `POTM`, `ODP`, `OTP`, `FODP` | LibreOffice 26.2.6.3 |
| Draw | `ODG`, `OTG`, `FODG` | LibreOffice 26.2.6.3 |
| Text / Data | `TXT`, `MD`, `CSV`, `TSV` | Bounded text, Markdown & table reader |

> **Limitations:** Office mode is read-only (no editing, annotations, or saving) and is not guaranteed to be pixel-identical to Microsoft Office due to font substitution or complex embedded objects. Macros and VBA are disabled. Password-protected/encrypted files require an external app. PDF text search and selection are not implemented.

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
