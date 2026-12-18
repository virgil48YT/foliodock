# Changelog

## 4.1 · 2026-12-19

### Added
- **Floating Liquid Glass dock** with an interactive iOS-style lens bubble — press, hold, and slide across **Files**, **Scan**, **Recent**, and **Settings** with smooth tracking, subtle haptics, and spring snap-back.
- **Bookmarks inside documents** — bookmark or remove bookmarks on any page, slide, or sheet from the Reader 3-dot sheet, with a jump-to list persisted per file.
- **Continue reading card** at the top of **Files** showing the last opened document and saved page.
- **Real frosted blur** behind modal sheets on Android 12+ (`RenderEffect`) when **Liquid Glass** is enabled.
- **Share current page / view as PNG** from the Reader 3-dot menu (auto-cleaned temporary exports).
- **Haptic feedback** on toggles, tabs, theme changes, pins, and bookmarks.
- **Check for updates** row in Settings and Library Info (opens GitHub Releases in your browser; zero `INTERNET` permission).

### Fixed
- Fixed bottom navigation label alignment so icons and labels are perfectly centered in both **Default** and **Liquid Glass** themes.
- Fixed `DocBadgeView` shadowing and `PdfReaderView` export return handling.

---

## 4.0 · 2026-12-19

### Added
- **Redesigned UI** with grouped rounded-card menus, uppercase section headers, inset dividers, crisp Canvas vector line icons, and animated iOS-style toggle switches.
- **Settings tab** in the bottom navigation bar (**Files**, **Scan**, **Recent**, **Settings**).
- **App theme picker**: **Default** (pure `#000000` AMOLED monochrome) and **Liquid Glass** (subtle translucent layers with specular highlights).
- **Colored folded-corner file badges** across document cards and filter chips (`PDF`, `DOCX`/`Word`, `PPTX`/`PowerPoint`, `XLSX`/`Excel`, etc.).
- **Multi-page PDF overhaul** — replaced the `ScrollView` stack with a custom viewport-based lazy renderer, 6-page LRU cache, **pinch-to-zoom (up to 5×)**, double-tap zoom, smooth fling, high-resolution zoom re-rendering, bottom page bar (`‹ Page X of Y ▾ ›`), jump-to-page chooser, and **Print PDF**.
- **Unified Office navigation** — bottom bar for multi-page Writer docs, multi-sheet Calc workbooks, and multi-slide decks; zoom preservation across same-size pages/slides; horizontal swipe left/right between pages/slides when zoomed to fit.
- **Library upgrades** — sort picker (`Recent`, `Name`, `Size`, `File type`), **Pin to top** (`★`), live scan progress counts, automatic 250 MB preview cache trim + **Clear preview cache** option, debounced search, and in-place filter chip updates.
- **Reader upgrades** — reading position persistence, lightweight rendered **Markdown** preview toggle, fullscreen tap-to-toggle chrome, **Keep screen on** toggle, and **Document info** dialog.
- Expanded `VIEW` intent-filter MIME types (`md`, `tsv`, `odg`, `ppsx`, `docm`, `xlsm`, `xlsb`, `pptm` — lowercased for Android Lint).

---

## 3.0 · 2026-11-06

### Added
- Optional first-launch storage-access explanation and device-wide scanning of accessible shared storage and mounted volumes (up to 50,000 documents), with persistent local indexing and cancellation.
- Direct `PDF`, `DOCX`, `PPTX`, `XLSX`, and other extension chips, plus `Word`, `Excel`, and `PowerPoint` family filters.
- Visible previous/next slide buttons and a tappable slide counter for multi-slide presentations.
- Adaptive monochrome launcher icon with Android 13+ themed-icon support.

---

## 2.0.0

- Added offline LibreOffice full-layout rendering, compact AMOLED readers, optional night page colors, persistent release signing, and direct GitHub APK releases.
