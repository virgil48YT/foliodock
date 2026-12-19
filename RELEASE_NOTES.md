# FolioDock 4.3

## Download

- **FolioDock-arm64-v8a.apk:** Most modern 64-bit ARM Android phones.
- **FolioDock-x86_64.apk:** Compatible Intel devices and Android emulators.
- **SHA256SUMS.txt:** SHA-256 checksums for this build.

Direct `.apk` assets (not ZIP archives). Requires **Android 8.0+**.

## What's new in 4.3

- **Exact iOS 26-style Liquid Glass navigation pill:** Compact centered floating stadium capsule with frosted charcoal glass, crisp specular rim, darker recessed smoky oval behind the active tab at rest, bold filled SF-style icons, crisp white inactive tabs, and electric iOS sky-blue (`#12A8FF`) active tint.
- **Prism refraction & live dual-color lens masking:** Holding or dragging lifts the glass bubble above and below the capsule edge, turns it crystal clear, dynamically masks icons and letters (electric blue inside the lens, pure white outside), magnifies the interior, and runs a real 5-band chromatic dispersion AGSL shader (Android 13+) over the live scrolled backdrop, capsule rim, and tabs.
- **Cleaner 3-tab navigation bar:** Removed the duplicate `Scan` tab in both **Default** and **Liquid Glass** themes (`Files`, `Recent`, `Settings`).
- **Uninterrupted spring animations:** Switching tabs swaps content in place while keeping the dock alive so the release shrink and dispersion fade finish smoothly.

## Update without uninstalling

Install this APK directly over your existing release-signed FolioDock. The package ID (`app.foliodock`) and signing key are unchanged, and the internal version code is higher (`43xxxx`). Your imported copies, pins, bookmarks, reading positions, preferences, and index are preserved.

## Privacy & Limits

- Zero `INTERNET` permission, zero analytics, zero ads, and read-only access to originals.
- Local index is capped at 50,000 documents; opening is capped at 80 MB per file.
- Office rendering is read-only and may differ slightly from Microsoft Office on complex layouts.

See the full [CHANGELOG.md](https://github.com/virgil48YT/foliodock/blob/main/CHANGELOG.md) and [README.md](https://github.com/virgil48YT/foliodock#readme) for details.
