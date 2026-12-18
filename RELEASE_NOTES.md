# FolioDock 4.1

## Download

- **FolioDock-arm64-v8a.apk:** Most modern 64-bit ARM Android phones.
- **FolioDock-x86_64.apk:** Compatible Intel devices and Android emulators.
- **SHA256SUMS.txt:** SHA-256 checksums for this build.

Direct `.apk` assets (not ZIP archives). Requires **Android 8.0+**.

## What's new in 4.1

- **Redesigned UI & Themes:** Grouped-card menus, full **Settings** tab, crisp line icons, colored folded-corner file badges, and **App theme** switching between **Default** (pure `#000000` AMOLED) and **Liquid Glass**.
- **Interactive Floating Liquid Glass Dock:** Translucent rounded capsule with a smooth press-hold-and-drag glass lens that slides between **Files**, **Scan**, **Recent**, and **Settings** with subtle haptics and spring snap-back.
- **Fixed Navigation Alignment:** Centered icons and labels cleanly in both themes.
- **Multi-Page PDF Reader:** Rebuilt with exact viewport-based lazy rendering, 6-page LRU cache, **pinch-to-zoom (up to 5×)**, double-tap zoom, fling scrolling, bottom page bar (`‹ Page X of Y ▾ ›`), jump-to-page chooser, and **Print PDF**.
- **Bookmarks & Continue Reading:** Bookmark any page/slide/sheet inside a document and jump right back in from the **Continue reading** card on **Files**.
- **Android 12+ Frosted Blur:** Real hardware `RenderEffect` blur behind modal sheets when **Liquid Glass** is enabled.
- **Share Page as PNG:** Export the current PDF page or Office view as an image from the Reader 3-dot menu.
- **Library & Reader Upgrades:** Sort options (`Recent`, `Name`, `Size`, `Type`), **Pin to top** (`★`), live scan progress, 250 MB auto-trimmed preview cache + manual cleanup, rendered **Markdown** toggle, reading position memory, fullscreen tap toggle, **Keep screen on**, **Document info**, and **Check for updates** link (zero `INTERNET` permission).

## Update without uninstalling

Install this APK directly over your existing release-signed FolioDock. The package ID (`app.foliodock`) and signing key are unchanged, and the internal version code is higher (`41xxxx`). Your imported copies, pins, bookmarks, reading positions, preferences, and index are preserved.

## Privacy & Limits

- Zero `INTERNET` permission, zero analytics, zero ads, and read-only access to originals.
- Local index is capped at 50,000 documents; opening is capped at 80 MB per file.
- Office rendering is read-only and may differ slightly from Microsoft Office on complex layouts.

See the full [CHANGELOG.md](https://github.com/virgil48YT/foliodock/blob/main/CHANGELOG.md) and [README.md](https://github.com/virgil48YT/foliodock#readme) for details.
