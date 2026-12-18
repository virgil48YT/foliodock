# FolioDock 4.2

## Download

- **FolioDock-arm64-v8a.apk:** Most modern 64-bit ARM Android phones.
- **FolioDock-x86_64.apk:** Compatible Intel devices and Android emulators.
- **SHA256SUMS.txt:** SHA-256 checksums for this build.

Direct `.apk` assets (not ZIP archives). Requires **Android 8.0+**.

## What's new in 4.2

- **True iOS-style Liquid Glass optics:** Real-time `RenderNode` backdrop blur (Android 12+) plus custom AGSL `RuntimeShader` edge refraction, subtle rim chromatic dispersion, and directional Fresnel specular highlights (Android 13+) across both the floating bottom dock and top header. Graceful fallback on Android 8–11.
- **Optical lens magnification:** Pressing, holding, and sliding the floating dock pill physically magnifies icons and labels underneath with zero ghosting on all Android 8.0+ devices.
- **Damped spring physics & droplet squish:** Velocity-aware `Choreographer` spring simulation with horizontal stretch proportional to drag speed and rubber-band edge resistance.
- **Scroll-linked glass chrome:** Lists scroll behind the frosted top header, and the floating dock subtly compacts on scroll down and restores on scroll up.
- **Ambient obsidian glass backdrop:** Subtle deep sapphire/teal/violet orbs give Liquid Glass real depth even over dark cards.
- **Unified glass sheets & switches:** Theme picker, Sort picker, Bookmarks, About, Document info, and error sheets now share the blurred `SettingsSheet` surface with checkmarks, and `GlassSwitch` thumbs inflate into liquid pills when pressed.

## Update without uninstalling

Install this APK directly over your existing release-signed FolioDock. The package ID (`app.foliodock`) and signing key are unchanged, and the internal version code is higher (`42xxxx`). Your imported copies, pins, bookmarks, reading positions, preferences, and index are preserved.

## Privacy & Limits

- Zero `INTERNET` permission, zero analytics, zero ads, and read-only access to originals.
- Local index is capped at 50,000 documents; opening is capped at 80 MB per file.
- Office rendering is read-only and may differ slightly from Microsoft Office on complex layouts.

See the full [CHANGELOG.md](https://github.com/virgil48YT/foliodock/blob/main/CHANGELOG.md) and [README.md](https://github.com/virgil48YT/foliodock#readme) for details.
