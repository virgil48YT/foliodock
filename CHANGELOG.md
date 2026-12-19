# Changelog

## 4.4 · 2026-12-19

### Added
- **PDF & PowerPoint / Office Thumbnail Grid:** Tap the bottom bar counter or grid button (`⊞`) — or **Reader options → Page thumbnails / Thumbnail grid** — to visually browse lazy-rendered page/slide thumbnails (responsive 2-column landscape / 3-column portrait grid, bounded LRU cache, current-page accent outline, bookmark dot, instant cancel on dismiss, and **List** toggle for classic sheet/page list).
- **Liquid Glass Floating Reader Bottom Bar:** Shared `ReaderNavBar` upgrades PDF and Office readers with a centered floating smoky frosted stadium pill in **Liquid Glass** mode (real `RenderNode` blur on API 31+ + AGSL edge refraction on API 33+ over the live scrolling page), crisp vector controls, and smooth fade/slide chrome toggle. Keeps a clean full-width `#000000` bar in **Default** mode.
- **Folder Filter Pills on Files:** Compact scrollable folder row (`All folders`, `Imported`, plus discovered storage folders sorted by document count) shown automatically when 2+ folders exist, filtering in place alongside format chips and search.
- **Accent Color Picker:** Choose **iOS Blue**, **Pure White**, **Mint**, **Amber**, or **Coral** under **Settings → Appearance** (and Library options) with color swatches — applied across active tabs, Liquid Glass dock lens, switches, Continue Reading, checkmarks, folder pills, and active thumbnail rings.
- **Home Screen App Shortcuts:** Long-press the FolioDock launcher icon for instant access to **Resume reading** (shows your last opened document when available), **Recent**, and **Open file**.

---

## 4.3 · 2026-12-19

### Changed
- **iOS 26-exact Liquid Glass navigation pill:** Compact centered floating stadium capsule with frosted dark charcoal glass, crisp perimeter specular rim, a darker recessed smoky oval pill behind the active tab at rest, bold filled icons (`Files`, `Recent`, `Settings`), pure white inactive tabs, and electric iOS sky-blue (`#12A8FF`) active tint.
- **Real prism refraction & dual-color masking on hold/drag:** Holding or dragging expands the water-droplet lens bubble above and below the capsule bounds, smoothly morphs it to crystal clear, dynamically splits every icon and letter (blue inside the lens, white outside!), magnifies content inside, and runs a 5-band chromatic dispersion AGSL shader on Android 13+ over the live backdrop, capsule edge, and tabs (with smooth glossy fallback on Android 8–12).
- **Removed duplicate `Scan` tab** from the bottom navigation bar in both **Default** and **Liquid Glass** themes (scanning stays accessible from the homepage header and Settings).
- **Seamless in-place tab switching:** Keeps the `LiquidNavBar` instance alive while swapping tab content so spring settle and prism fade-out play uninterrupted at full frame rate.

---

## 4.2 · 2026-12-19

### Added
- **Real GPU backdrop blur & AGSL Liquid Glass refraction:** On Android 13+, both the floating bottom dock and the frosted top header capture the live scrolling content into a hardware `RenderNode`, blur it, and run a custom AGSL `RuntimeShader` for Snell-like edge warping, subtle rim chromatic dispersion, and directional Fresnel specular highlights. Android 12 uses real `RenderEffect` frosted blur; Android 8–11 falls back cleanly to layered translucent glass.
- **Optical magnification inside the draggable dock lens:** Holding or dragging the Liquid Glass pill physically magnifies icons and labels underneath (`clipOutPath` + scaled `clipPath` pass) with zero ghosting on **all** Android 8.0+ devices, paired with a 3D inner shadow and shifting top light glint.
- **Velocity-aware damped spring physics:** Replaced `ValueAnimator` bounce on the dock with a custom spring solver (`Choreographer`), velocity-driven horizontal droplet stretch/squish, and rubber-band resistance past the first/last tab.
- **Scroll-linked frosted chrome:** Document lists scroll smoothly behind the floating Liquid Glass header, and the dock gently compacts when scrolling down and expands when scrolling up.
- **Ambient glass backdrop orbs:** Very subtle deep sapphire/teal/violet obsidian orbs let blurred glass visibly breathe even over dark document lists.
- **Consistent glass UI everywhere:** Upgraded **App theme**, **Sort**, **Bookmarks**, **About**, **Document info**, and message dialogs to blurred `SettingsSheet` cards with blue checkmarks, plus liquid-inflating `GlassSwitch` thumbs on press.

---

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
